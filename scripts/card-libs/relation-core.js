// Pure validation and deterministic geometry for flow/relation diagrams (DOM-free, no imports).

export const MAX_GRAPH_NODES = 100
export const MAX_GRAPH_EDGES = 200
export const MAX_TREE_DEPTH = 12

export class RelationValidationError extends Error {
  constructor(code, message, details = {}) {
    super(message)
    this.name = 'RelationValidationError'
    this.code = code
    Object.assign(this, details)
  }
}

function fail(code, message, details) {
  throw new RelationValidationError(code, message, details)
}

export function approxUnits(text) {
  let units = 0
  for (const ch of String(text ?? '')) {
    units += ch.codePointAt(0) > 0x2e00 ? 1.85 : 1.0
  }
  return units
}

export function approxLabelWidth(text, minW = 84, maxW = 210, pxPerUnit = 7.6, pad = 26) {
  return Math.round(Math.max(minW, Math.min(maxW, approxUnits(text) * pxPerUnit + pad)))
}

export function truncateLabel(text, maxUnits = 22) {
  const raw = String(text ?? '')
  if (approxUnits(raw) <= maxUnits) return raw
  const chars = Array.from(raw)
  let units = 0
  let out = ''
  for (const ch of chars) {
    const u = ch.codePointAt(0) > 0x2e00 ? 1.85 : 1.0
    if (units + u > maxUnits) break
    units += u
    out += ch
  }
  return `${out}…`
}

export function formatFlowNumber(value) {
  const n = Number(value)
  if (!Number.isFinite(n)) return String(n)
  if (n !== 0 && (Math.abs(n) >= 1e9 || Math.abs(n) < 1e-3)) return n.toExponential(2)
  return String(Number(n.toFixed(3)))
}

const SAFE_COLOR_RE = /^(?:#[0-9a-fA-F]{3,8}|var\(--[a-zA-Z0-9-]+(?:\s*,\s*#[0-9a-fA-F]{3,8})?\)|rgb\(\s*\d{1,3}\s*,\s*\d{1,3}\s*,\s*\d{1,3}\s*\)|rgba\(\s*\d{1,3}\s*,\s*\d{1,3}\s*,\s*\d{1,3}\s*,\s*(?:0|1|0?\.\d+)\s*\)|currentColor)$/i

function safeFill(raw, fallback) {
  if (typeof raw !== 'string') return fallback
  const t = raw.trim()
  return SAFE_COLOR_RE.test(t) ? t : fallback
}

function round2(v) {
  return Math.round(v * 100) / 100
}

function nonEmptyString(value, code, message) {
  if (typeof value !== 'string' || value.trim() === '') fail(code, message)
  return value
}

function finiteWeight(value, allowMissing = false) {
  if (value == null || (typeof value === 'string' && value.trim() === '') || !['number', 'string'].includes(typeof value)) {
    if (allowMissing && (value == null || value === '')) return null
    fail('invalid-weight', `Invalid weight: ${String(value)}`)
  }
  const n = Number(value)
  if (!Number.isFinite(n) || Math.abs(n) > 1e150 || (n === 0 && /[1-9]/.test(String(value).split(/[eE]/)[0]))) {
    fail('invalid-weight', `Weight must be a finite number, got ${String(value)}`)
  }
  return n
}

export function nonNegativeWeight(value, label) {
  const n = finiteWeight(value)
  if (n < 0) fail('invalid-weight', `Weight for ${label} must be non-negative, got ${n}`)
  return n
}

export function cleanUnit(value) {
  if (value == null) return ''
  return String(value).trim()
}

function sourceRowOf(raw, fallbackIndex) {
  const sr = raw?.sourceRow
  if (typeof sr === 'number' && Number.isInteger(sr) && sr >= 1) return sr
  return fallbackIndex + 1
}

// Detect directed cycles on non-self edges (Kahn). Self loops are tracked separately.
export function analyzeGraphCycles(nodeIds, edges) {
  const ids = new Set(nodeIds)
  const outgoing = new Map(nodeIds.map(id => [id, []]))
  const indegree = new Map(nodeIds.map(id => [id, 0]))
  let selfLoops = false
  for (const e of edges) {
    if (!ids.has(e.from) || !ids.has(e.to)) continue
    if (e.from === e.to) {
      selfLoops = true
      continue
    }
    outgoing.get(e.from).push(e.to)
    indegree.set(e.to, indegree.get(e.to) + 1)
  }
  const queue = nodeIds.filter(id => indegree.get(id) === 0)
  const order = []
  const indeg = new Map(indegree)
  for (let head = 0; head < queue.length; head++) {
    const u = queue[head]
    order.push(u)
    for (const v of outgoing.get(u)) {
      indeg.set(v, indeg.get(v) - 1)
      if (indeg.get(v) === 0) queue.push(v)
    }
  }
  const cycleNodes = nodeIds.filter(id => indeg.get(id) > 0)
  return { hasCycle: selfLoops || cycleNodes.length > 0, selfLoops, cycleNodes }
}

function rectBoundaryPoint(n, tx, ty) {
  const dx = tx - n.x
  const dy = ty - n.y
  if (dx === 0 && dy === 0) return { x: n.x, y: n.y }
  const sx = dx !== 0 ? (n.w / 2) / Math.abs(dx) : Infinity
  const sy = dy !== 0 ? (n.h / 2) / Math.abs(dy) : Infinity
  const s = Math.min(sx, sy)
  return { x: round2(n.x + dx * s), y: round2(n.y + dy * s) }
}

function bezierPoint(x1, y1, cx1, cy1, cx2, cy2, x2, y2, t) {
  const mt = 1 - t
  return {
    x: mt * mt * mt * x1 + 3 * mt * mt * t * cx1 + 3 * mt * t * t * cx2 + t * t * t * x2,
    y: mt * mt * mt * y1 + 3 * mt * mt * t * cy1 + 3 * mt * t * t * cy2 + t * t * t * y2,
  }
}

function routeRelationEdge(e, nodeMap, direction, layoutMode) {
  const u = nodeMap.get(e.from)
  const v = nodeMap.get(e.to)
  if (e.from === e.to) {
    const x1 = u.x + u.w * 0.2
    const y1 = u.y - u.h / 2
    const x2 = u.x - u.w * 0.2
    const y2 = u.y - u.h / 2
    const loopH = 38 + e.parallelIndex * 22
    const cx1 = u.x + u.w * 0.6 - 6
    const cy1 = y1 - loopH
    const cx2 = u.x - u.w * 0.6 + 6
    const cy2 = y2 - loopH
    const mid = bezierPoint(x1, y1, cx1, cy1, cx2, cy2, x2, y2, 0.5)
    return {
      ...e, selfLoop: true, x1, y1, x2, y2, cx1, cy1, cx2, cy2,
      labelX: round2(mid.x), labelY: round2(mid.y - 5),
    }
  }
  // Reversing endpoints also reverses the path normal. Keep lane offsets in a fixed frame.
  const lane = (e.parallelIndex - (e.parallelCount - 1) / 2) * (e.from < e.to ? 1 : -1)
  let x1, y1, x2, y2, cx1, cy1, cx2, cy2
  if (layoutMode === 'tiered') {
    const forward = direction === 'LR' ? v.x >= u.x : v.y >= u.y
    if (direction === 'LR') {
      x1 = forward ? u.x + u.w / 2 : u.x - u.w / 2
      y1 = u.y
      x2 = forward ? v.x - v.w / 2 : v.x + v.w / 2
      y2 = v.y
    } else {
      x1 = u.x
      y1 = forward ? u.y + u.h / 2 : u.y - u.h / 2
      x2 = v.x
      y2 = forward ? v.y - v.h / 2 : v.y + v.h / 2
    }
    const dx = x2 - x1
    const dy = y2 - y1
    const len = Math.hypot(dx, dy) || 1
    const bend = e.parallelCount > 1
      ? lane * 44
      : forward ? 0 : 42
    const nx = (-dy / len) * bend
    const ny = (dx / len) * bend
    const mx = (x1 + x2) / 2 + nx
    const my = (y1 + y2) / 2 + ny
    cx1 = round2((x1 + mx) / 2)
    cy1 = round2((y1 + my) / 2)
    cx2 = round2((x2 + mx) / 2)
    cy2 = round2((y2 + my) / 2)
  } else {
    const p1 = rectBoundaryPoint(u, v.x, v.y)
    const p2 = rectBoundaryPoint(v, u.x, u.y)
    x1 = p1.x; y1 = p1.y; x2 = p2.x; y2 = p2.y
    const dx = x2 - x1
    const dy = y2 - y1
    const len = Math.hypot(dx, dy) || 1
    const bend = lane * 44 + (e.parallelCount === 1 ? 18 : 0)
    const nx = (-dy / len) * bend
    const ny = (dx / len) * bend
    cx1 = round2(x1 + dx * 0.33 + nx)
    cy1 = round2(y1 + dy * 0.33 + ny)
    cx2 = round2(x1 + dx * 0.67 + nx)
    cy2 = round2(y1 + dy * 0.67 + ny)
  }
  const mid = bezierPoint(x1, y1, cx1, cy1, cx2, cy2, x2, y2, 0.5)
  return {
    ...e, selfLoop: false,
    x1: round2(x1), y1: round2(y1), x2: round2(x2), y2: round2(y2), cx1, cy1, cx2, cy2,
    labelX: round2(mid.x), labelY: round2(mid.y - 5),
  }
}

function computeGroupBoxes(nodes, spec, onlyNonEmpty = true) {
  const groupLabels = new Map(
    (Array.isArray(spec.groups) ? spec.groups : [])
      .filter(g => g != null)
      .map(g => [String(g.id ?? ''), String(g.label ?? g.id ?? '')]),
  )
  const buckets = new Map()
  for (const n of nodes) {
    if (onlyNonEmpty && !n.group) continue
    if (!buckets.has(n.group)) buckets.set(n.group, [])
    buckets.get(n.group).push(n)
  }
  const groupBoxes = []
  for (const [gid, members] of buckets) {
    if (!gid) continue
    const gx1 = Math.min(...members.map(m => m.x - m.w / 2)) - 14
    const gy1 = Math.min(...members.map(m => m.y - m.h / 2)) - 24
    const gx2 = Math.max(...members.map(m => m.x + m.w / 2)) + 14
    const gy2 = Math.max(...members.map(m => m.y + m.h / 2)) + 12
    groupBoxes.push({ id: gid, label: groupLabels.get(gid) || gid, x: round2(gx1), y: round2(gy1), w: round2(gx2 - gx1), h: round2(gy2 - gy1) })
  }
  return groupBoxes
}

function finalizeBounds(nodes, groupBoxes, edges, pad) {
  if (!nodes.length) return { width: 260, height: 160, bounds: [0, 0, 260, 160] }
  // A cubic lies inside the convex hull of its control points.
  const ex = edges.flatMap(e => {
    const half = e.label ? approxLabelWidth(truncateLabel(e.label, 24)) / 2 : 0
    return [e.cx1, e.cx2, e.labelX - half, e.labelX + half]
  })
  const ey = edges.flatMap(e => [e.cy1, e.cy2, e.labelY])
  const minX = Math.min(...ex, ...nodes.map(n => n.x - n.w / 2), ...groupBoxes.map(g => g.x)) - pad
  const minY = Math.min(...ey, ...nodes.map(n => n.y - n.h / 2), ...groupBoxes.map(g => g.y - 8)) - pad
  const maxX = Math.max(...ex, ...nodes.map(n => n.x + n.w / 2), ...groupBoxes.map(g => g.x + g.w)) + pad
  const maxY = Math.max(...ey, ...nodes.map(n => n.y + n.h / 2), ...groupBoxes.map(g => g.y + g.h)) + pad + 16
  const dx = -Math.min(0, minX)
  const dy = -Math.min(0, minY)
  if (dx !== 0 || dy !== 0) {
    for (const n of nodes) { n.x = round2(n.x + dx); n.y = round2(n.y + dy) }
    for (const e of edges) {
      for (const k of ['x1', 'x2', 'cx1', 'cx2', 'labelX']) e[k] = round2(e[k] + dx)
      for (const k of ['y1', 'y2', 'cy1', 'cy2', 'labelY']) e[k] = round2(e[k] + dy)
    }
    for (const gb of groupBoxes) { gb.x = round2(gb.x + dx); gb.y = round2(gb.y + dy) }
  }
  const width = Math.max(260, Math.ceil(maxX + dx))
  const height = Math.max(160, Math.ceil(maxY + dy))
  return { width, height, bounds: [0, 0, width, height] }
}

export function layoutGraph(spec) {
  if (!spec || !Array.isArray(spec.nodes) || spec.nodes.length === 0) {
    fail('empty', 'RikkaEdu.graph requires a non-empty nodes array')
  }
  if (spec.nodes.length > MAX_GRAPH_NODES) {
    fail('budget', `Graph supports at most ${MAX_GRAPH_NODES} nodes (got ${spec.nodes.length})`)
  }
  if (spec.edges != null && !Array.isArray(spec.edges)) {
    fail('validation', 'Graph edges must be an array')
  }
  const rawEdges = Array.isArray(spec.edges) ? spec.edges : []
  if (rawEdges.length > MAX_GRAPH_EDGES) {
    fail('budget', `Graph supports at most ${MAX_GRAPH_EDGES} edges (got ${rawEdges.length})`)
  }
  const direction = String(spec.direction ?? 'TB').toUpperCase() === 'LR' ? 'LR' : 'TB'
  const directed = spec.directed !== false

  const nodeMap = new Map()
  const nodes = spec.nodes.map((raw, idx) => {
    if (!raw || typeof raw !== 'object') fail('validation', `Invalid graph node at index ${idx}`)
    let id
    if (raw.id == null) id = `n${idx + 1}`
    else id = nonEmptyString(raw.id, 'empty-id', `Graph node id at index ${idx} must be a non-empty string`)
    const label = String(raw.label ?? id).trim() || id
    const sub = raw.sub != null ? String(raw.sub).trim() : ''
    const group = raw.group != null ? String(raw.group).trim() : ''
    const tier = typeof raw.tier === 'number' && Number.isFinite(raw.tier) ? Math.max(0, Math.round(raw.tier)) : null
    const kind = String(raw.kind ?? 'default').trim()
    const w = Math.max(approxLabelWidth(label, 96, 200, 7.6, 28), sub ? approxLabelWidth(sub, 96, 200, 6.2, 24) : 0)
    const h = sub ? 52 : 36
    return { id, label, sub, group, tier, kind, w, h, rank: tier ?? 0, x: 0, y: 0, color: raw.color ? safeFill(raw.color, '') : '' }
  })
  for (const n of nodes) {
    if (nodeMap.has(n.id)) fail('duplicate-id', `Duplicate graph node id: "${n.id}"`, { nodeId: n.id })
    nodeMap.set(n.id, n)
  }

  const parsedEdges = rawEdges.map((e, idx) => {
    if (!e || typeof e !== 'object') fail('validation', `Invalid graph edge at index ${idx}`)
    const from = nonEmptyString(e.from, 'missing-endpoint', `Graph edge ${idx + 1} missing source id`)
    const to = nonEmptyString(e.to, 'missing-endpoint', `Graph edge ${idx + 1} missing target id`)
    if (!nodeMap.has(from) || !nodeMap.has(to)) {
      fail('missing-endpoint', `Graph edge endpoint not found: ${!nodeMap.has(from) ? from : to}`, { from, to })
    }
    if (e.weight != null) finiteWeight(e.weight)
    return {
      id: e.id != null ? String(e.id) : `e${idx + 1}`,
      from,
      to,
      label: e.label != null ? String(e.label).trim() : '',
      dashed: Boolean(e.dashed),
      bidirectional: Boolean(e.bidirectional),
      directed: e.directed != null ? Boolean(e.directed) : directed,
      weight: e.weight != null ? Number(e.weight) : null,
      sourceRow: sourceRowOf(e, idx),
    }
  })

  const cycles = analyzeGraphCycles(nodes.map(n => n.id), parsedEdges)
  const hasGroups = nodes.some(n => n.group) || (Array.isArray(spec.groups) && spec.groups.length > 0)
  const requested = String(spec.layout ?? 'auto').toLowerCase()
  let layoutMode
  if (requested === 'tiered') layoutMode = 'tiered'
  else if (requested === 'circular' || requested === 'circle') layoutMode = 'circular'
  else if (requested === 'group' || requested === 'grouped') layoutMode = 'group'
  else if (!directed || cycles.hasCycle) layoutMode = hasGroups ? 'group' : 'circular'
  else layoutMode = 'tiered'

  // Parallel indexing uses unordered endpoint pairs so reciprocal edges never overlap and never merge.
  const pairCounts = new Map()
  for (const e of parsedEdges) {
    const key = JSON.stringify([e.from, e.to].sort())
    pairCounts.set(key, (pairCounts.get(key) || 0) + 1)
  }
  const pairSeen = new Map()
  parsedEdges.forEach((e, idx) => {
    e.index = idx
    const key = JSON.stringify([e.from, e.to].sort())
    const seen = pairSeen.get(key) || 0
    e.parallelIndex = seen
    e.parallelCount = pairCounts.get(key) || 1
    pairSeen.set(key, seen + 1)
  })

  const pad = 28
  let groupBoxes = []
  if (layoutMode === 'tiered') {
    const outgoing = new Map(nodes.map(n => [n.id, []]))
    const indegree = new Map(nodes.map(n => [n.id, 0]))
    for (const e of parsedEdges) {
      if (e.from === e.to) continue
      outgoing.get(e.from).push(e.to)
      indegree.set(e.to, indegree.get(e.to) + 1)
    }
    const remaining = new Set(nodes.map(n => n.id))
    const indeg = new Map(indegree)
    const topoOrder = []
    while (remaining.size > 0) {
      const ready = [...remaining].filter(id => indeg.get(id) === 0)
      const picked = ready.length > 0 ? ready[0] : [...remaining].sort((a, b) => indeg.get(a) - indeg.get(b))[0]
      remaining.delete(picked)
      topoOrder.push(picked)
      for (const next of outgoing.get(picked)) {
        if (remaining.has(next)) indeg.set(next, Math.max(0, indeg.get(next) - 1))
      }
    }
    const posInTopo = new Map(topoOrder.map((id, i) => [id, i]))
    for (const id of topoOrder) {
      const u = nodeMap.get(id)
      for (const vId of outgoing.get(id)) {
        if (posInTopo.get(vId) > posInTopo.get(id)) {
          const v = nodeMap.get(vId)
          if (v.tier == null) v.rank = Math.max(v.rank, u.rank + 1)
        }
      }
    }
    const layersMap = new Map()
    for (const n of nodes) {
      if (!layersMap.has(n.rank)) layersMap.set(n.rank, [])
      layersMap.get(n.rank).push(n)
    }
    const sortedRanks = [...layersMap.keys()].sort((a, b) => a - b)
    const layerGap = direction === 'LR' ? 62 : 52
    const itemGap = 20
    const layerMetrics = sortedRanks.map(rank => {
      const items = layersMap.get(rank)
      items.sort((a, b) => a.group.localeCompare(b.group))
      const totalCross = direction === 'LR'
        ? items.reduce((s, n) => s + n.h, 0) + itemGap * Math.max(0, items.length - 1)
        : items.reduce((s, n) => s + n.w, 0) + itemGap * Math.max(0, items.length - 1)
      const maxMain = direction === 'LR'
        ? Math.max(...items.map(n => n.w))
        : Math.max(...items.map(n => n.h))
      return { rank, items, totalCross, maxMain }
    })
    const maxCross = Math.max(...layerMetrics.map(l => l.totalCross), 180)
    let mainCursor = pad
    for (const layer of layerMetrics) {
      let crossCursor = pad + (maxCross - layer.totalCross) / 2
      for (const n of layer.items) {
        if (direction === 'LR') {
          n.x = round2(mainCursor + layer.maxMain / 2)
          n.y = round2(crossCursor + n.h / 2)
          crossCursor += n.h + itemGap
        } else {
          n.x = round2(crossCursor + n.w / 2)
          n.y = round2(mainCursor + layer.maxMain / 2)
          crossCursor += n.w + itemGap
        }
      }
      mainCursor += layer.maxMain + layerGap
    }
    groupBoxes = computeGroupBoxes(nodes, spec, true)
    const totalMain = mainCursor - layerGap + pad
    const totalCross = maxCross + pad * 2
    var width = Math.max(260, Math.ceil(direction === 'LR' ? totalMain : totalCross))
    var height = Math.max(160, Math.ceil(direction === 'LR' ? totalCross : totalMain))
  } else if (layoutMode === 'circular') {
    const n = nodes.length
    const maxNodeW = Math.max(...nodes.map(x => x.w))
    const radius = n === 1 ? 0 : Math.max(130, Math.ceil(Math.max((n * 104) / (2 * Math.PI), (maxNodeW + 40) / (2 * Math.sin(Math.PI / n)))))
    const cx = radius + maxNodeW / 2 + pad + 10
    const cy = radius + 70 + pad
    nodes.forEach((node, idx) => {
      const angle = -Math.PI / 2 + (idx * 2 * Math.PI) / n
      node.x = round2(cx + Math.cos(angle) * radius)
      node.y = round2(cy + Math.sin(angle) * radius)
    })
    groupBoxes = computeGroupBoxes(nodes, spec, true)
    width = Math.ceil(2 * cx)
    height = Math.ceil(2 * cy)
  } else {
    // Stable grouped layout: bucket order follows spec.groups then first appearance; members keep input order.
    const orderKeys = []
    const seenKeys = new Set()
    for (const g of Array.isArray(spec.groups) ? spec.groups : []) {
      const gid = String(g?.id ?? '')
      if (!seenKeys.has(gid)) { seenKeys.add(gid); orderKeys.push(gid) }
    }
    for (const n of nodes) {
      const gid = n.group || '__ungrouped__'
      if (!seenKeys.has(gid)) { seenKeys.add(gid); orderKeys.push(gid) }
    }
    const buckets = orderKeys
      .map(gid => ({ gid, members: nodes.filter(n => (n.group || '__ungrouped__') === gid) }))
      .filter(b => b.members.length > 0)
    const cols = Math.max(1, Math.ceil(Math.sqrt(buckets.length)))
    const colWidths = new Array(cols).fill(0)
    const laidOut = buckets.map(b => {
      const perRow = Math.max(1, Math.ceil(Math.sqrt(b.members.length)))
      const cellW = Math.max(...b.members.map(m => m.w)) + 30
      const cellH = Math.max(...b.members.map(m => m.h)) + 28
      const rows = Math.ceil(b.members.length / perRow)
      const bw = perRow * cellW
      const bh = rows * cellH
      b.members.forEach((m, i) => {
        m.x = round2((i % perRow) * cellW + cellW / 2)
        m.y = round2(Math.floor(i / perRow) * cellH + cellH / 2 + 18)
      })
      return { ...b, perRow, cellW, cellH, bw, bh }
    })
    laidOut.forEach((b, i) => {
      const col = i % cols
      colWidths[col] = Math.max(colWidths[col], b.bw)
    })
    const colX = []
    let cxAcc = pad
    for (let c = 0; c < cols; c++) {
      colX.push(cxAcc)
      cxAcc += colWidths[c] + 48
    }
    const rowHeights = new Array(Math.ceil(laidOut.length / cols)).fill(0)
    laidOut.forEach((b, i) => { rowHeights[Math.floor(i / cols)] = Math.max(rowHeights[Math.floor(i / cols)], b.bh) })
    const rowY = []
    let cyAcc = pad
    for (const rh of rowHeights) { rowY.push(cyAcc); cyAcc += rh + 50 }
    laidOut.forEach((b, i) => {
      const col = i % cols
      const row = Math.floor(i / cols)
      const ox = colX[col]
      const oy = rowY[row]
      for (const m of b.members) { m.x = round2(m.x + ox); m.y = round2(m.y + oy) }
    })
    groupBoxes = computeGroupBoxes(nodes, spec, false)
    width = Math.max(260, Math.ceil(cxAcc - 48 + pad))
    height = Math.max(160, Math.ceil(cyAcc - 50 + pad))
  }

  const routedEdges = parsedEdges.map(e => routeRelationEdge(e, nodeMap, direction, layoutMode))
  const b = finalizeBounds(nodes, groupBoxes, routedEdges, pad)
  width = Math.max(width, b.width)
  height = Math.max(height, b.height)
  return {
    width, height, bounds: [0, 0, width, height], direction, directed, layoutMode,
    hasCycle: cycles.hasCycle,
    nodes,
    edges: routedEdges,
    groupBoxes,
  }
}

export function layoutSankey(spec) {
  if (!spec || !Array.isArray(spec.nodes) || spec.nodes.length === 0) {
    fail('empty', 'RikkaEdu.sankey requires a non-empty nodes array')
  }
  if (spec.nodes.length > MAX_GRAPH_NODES) {
    fail('budget', `Sankey supports at most ${MAX_GRAPH_NODES} nodes (got ${spec.nodes.length})`)
  }
  if (!Array.isArray(spec.edges) || spec.edges.length === 0) {
    fail('empty', 'RikkaEdu.sankey requires a non-empty edges array')
  }
  if (spec.edges.length > MAX_GRAPH_EDGES) {
    fail('budget', `Sankey supports at most ${MAX_GRAPH_EDGES} edges (got ${spec.edges.length})`)
  }

  const nodeMap = new Map()
  const nodes = spec.nodes.map((raw, idx) => {
    if (!raw || typeof raw !== 'object') fail('validation', `Invalid sankey node at index ${idx}`)
    const id = nonEmptyString(raw.id, 'empty-id', `Sankey node id at index ${idx} must be a non-empty string`)
    const label = typeof raw.label === 'string' && raw.label.trim() ? raw.label.trim() : id
    const group = raw.group != null ? String(raw.group).trim() : ''
    return { id, label, group, index: idx, sourceRow: raw.sourceRow != null ? sourceRowOf(raw, idx) : null }
  })
  for (const n of nodes) {
    if (nodeMap.has(n.id)) fail('duplicate-id', `Duplicate sankey node id: "${n.id}"`, { nodeId: n.id })
    nodeMap.set(n.id, n)
  }

  const specUnit = cleanUnit(spec.unit)
  const explicitUnits = new Set()
  const edgeUnits = spec.edges.map(e => {
    const u = cleanUnit(e?.unit)
    if (u) explicitUnits.add(u)
    return u
  })
  const effectiveUnits = new Set(specUnit ? [specUnit] : [])
  edgeUnits.forEach(u => effectiveUnits.add(u || specUnit))
  if (explicitUnits.size > 1 || (explicitUnits.size === 1 && effectiveUnits.size > 1) || (specUnit && effectiveUnits.size > 1)) {
    fail('mixed-unit', `Cannot combine weights with different units: ${[...new Set([...explicitUnits, ...effectiveUnits].filter(Boolean))].join(', ')}`)
  }
  const unit = specUnit || (explicitUnits.size === 1 ? [...explicitUnits][0] : '')

  // Parallel links are merged strictly by (fromId, toId); constituent rows are kept in original order.
  const mergedMap = new Map()
  const links = []
  spec.edges.forEach((raw, idx) => {
    if (!raw || typeof raw !== 'object') fail('validation', `Invalid sankey edge at index ${idx}`)
    const from = nonEmptyString(raw.from, 'missing-endpoint', `Sankey edge ${idx + 1} missing source id`)
    const to = nonEmptyString(raw.to, 'missing-endpoint', `Sankey edge ${idx + 1} missing target id`)
    if (!nodeMap.has(from) || !nodeMap.has(to)) {
      fail('missing-endpoint', `Sankey edge endpoint not found: ${!nodeMap.has(from) ? from : to}`, { from, to })
    }
    const weight = nonNegativeWeight(raw.weight, `edge ${idx + 1} (${from} -> ${to})`)
    const sourceRow = sourceRowOf(raw, idx)
    const rowInfo = {
      weight,
      sourceRow,
      id: raw.id != null ? String(raw.id) : '',
      label: raw.label != null ? String(raw.label) : '',
      unit: edgeUnits[idx] || unit,
    }
    const key = JSON.stringify([from, to])
    let merged = mergedMap.get(key)
    if (!merged) {
      merged = {
        id: `link_${links.length + 1}`,
        from,
        to,
        weight: 0,
        unit,
        parts: [],
        sourceRows: [],
        labels: [],
        index: links.length,
        edgeId: raw.id != null ? String(raw.id) : '',
      }
      mergedMap.set(key, merged)
      links.push(merged)
    }
    merged.parts.push(rowInfo)
    merged.weight += weight
    if (!Number.isFinite(merged.weight)) fail('invalid-weight', `Merged weight overflow for ${from} -> ${to}`)
    if (!merged.sourceRows.includes(sourceRow)) merged.sourceRows.push(sourceRow)
    if (rowInfo.label && !merged.labels.includes(rowInfo.label)) merged.labels.push(rowInfo.label)
  })

  // Validate DAG (self-loops and back edges are cycles and never drawn as a broken Sankey).
  const outgoingLinks = new Map(nodes.map(n => [n.id, []]))
  const incomingLinks = new Map(nodes.map(n => [n.id, []]))
  for (const l of links) {
    if (l.from === l.to) {
      fail('cycle', `Sankey self-loop at "${l.from}"; open as relation graph instead`, { cycleKind: 'self', cycleNodes: [l.from] })
    }
    outgoingLinks.get(l.from).push(l)
    incomingLinks.get(l.to).push(l)
  }
  const indeg = new Map(nodes.map(n => [n.id, 0]))
  for (const l of links) indeg.set(l.to, indeg.get(l.to) + 1)
  const queue = nodes.filter(n => indeg.get(n.id) === 0).map(n => n.id)
  const topoOrder = []
  for (let head = 0; head < queue.length; head++) {
    const u = queue[head]
    topoOrder.push(u)
    for (const l of outgoingLinks.get(u)) {
      indeg.set(l.to, indeg.get(l.to) - 1)
      if (indeg.get(l.to) === 0) queue.push(l.to)
    }
  }
  if (topoOrder.length !== nodes.length) {
    const cycleNodes = nodes.filter(n => indeg.get(n.id) > 0).map(n => n.id)
    fail('cycle', `Sankey only renders DAGs; cycle detected at: ${cycleNodes.join(', ')}`, { cycleKind: 'cycle', cycleNodes })
  }

  // Stable longest-path topological depth; within a layer, input order breaks ties.
  const depth = new Map(nodes.map(n => [n.id, 0]))
  for (const id of topoOrder) {
    for (const l of outgoingLinks.get(id)) {
      depth.set(l.to, Math.max(depth.get(l.to), depth.get(id) + 1))
    }
  }
  const numLayers = Math.max(1, ...nodes.map(n => depth.get(n.id) + 1))
  const layers = Array.from({ length: numLayers }, () => [])
  for (const n of nodes) {
    n.depth = depth.get(n.id)
    n.inflow = incomingLinks.get(n.id).reduce((s, l) => s + l.weight, 0)
    n.outflow = outgoingLinks.get(n.id).reduce((s, l) => s + l.weight, 0)
    n.value = Math.max(n.inflow, n.outflow)
    n.balance = n.inflow - n.outflow
    n.difference = n.balance
    layers[n.depth].push(n)
  }

  // Uniform scale for every band and node. Minimum spacing is guaranteed by growing the canvas,
  // never by thickening a small-weight band.
  const nodeW = 16
  const colGap = 110
  const padX = 20
  const padY = 32
  const minGap = 22
  const basePlotH = 280
  const maxSum = Math.max(...layers.map(l => l.reduce((s, n) => s + n.value, 0)), 0)
  const gapsMax = Math.max(...layers.map(l => Math.max(0, l.length - 1) * minGap), 0)
  const scale = maxSum > 0 ? Math.max(basePlotH - gapsMax, 40) / maxSum : 1
  if (!Number.isFinite(scale)) fail('invalid-weight', 'Sankey weights are too small to scale')
  const stepGap = minGap + 0.1
  let plotH = 180
  for (const layer of layers) {
    const sum = layer.reduce((s, n) => s + n.value, 0)
    plotH = Math.max(plotH, sum * scale + Math.max(0, layer.length - 1) * stepGap)
  }

  for (let d = 0; d < layers.length; d++) {
    const layer = layers[d]
    const contentH = layer.reduce((s, n) => s + n.value * scale, 0) + Math.max(0, layer.length - 1) * stepGap
    let cursorY = padY + (plotH - contentH) / 2
    for (const n of layer) {
      n.x = round2(padX + d * (nodeW + colGap))
      n.w = nodeW
      n.h = n.value * scale
      n.y = round2(cursorY)
      n.cy = round2(n.y + n.h / 2)
      cursorY += n.value * scale + stepGap
      n.color = safeFill(n.color, '')
    }
  }

  // Stack incoming/outgoing offsets from the top of each node in link input order.
  const outCursor = new Map(nodes.map(n => [n.id, n.y]))
  const inCursor = new Map(nodes.map(n => [n.id, n.y]))
  for (const l of links) {
    const u = nodeMap.get(l.from)
    const v = nodeMap.get(l.to)
    l.thickness = l.weight * scale
    l.sourceOutflow = u.outflow
    l.targetInflow = v.inflow
    l.sourceShare = u.outflow > 0 ? l.weight / u.outflow : 0
    l.sourceSharePct = l.sourceShare * 100
    l.targetShare = v.inflow > 0 ? l.weight / v.inflow : 0
    l.zero = l.weight === 0
    l.y1 = round2(outCursor.get(l.from) + (l.weight * scale) / 2)
    l.y2 = round2(inCursor.get(l.to) + (l.weight * scale) / 2)
    l.x1 = u.x + nodeW
    l.x2 = v.x
    const dx = l.x2 - l.x1
    l.cx1 = round2(l.x1 + dx * 0.45)
    l.cy1 = l.y1
    l.cx2 = round2(l.x1 + dx * 0.55)
    l.cy2 = l.y2
    outCursor.set(l.from, outCursor.get(l.from) + l.weight * scale)
    inCursor.set(l.to, inCursor.get(l.to) + l.weight * scale)
  }

  const width = Math.max(260, Math.ceil(padX * 2 + numLayers * nodeW + (numLayers - 1) * colGap))
  const height = Math.max(160, Math.ceil(padY * 2 + plotH + 8))
  return {
    width, height, bounds: [0, 0, width, height],
    unit, scale, minGap, plotH, nodeW,
    layers: layers.map(l => l.map(n => n.id)),
    nodes,
    links,
  }
}
