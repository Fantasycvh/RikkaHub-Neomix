// Pure validation, layout, and sanitization helpers for RikkaEdu (DOM-free for Node testing).

export const SAFE_SVG_TAGS = new Set([
  'svg', 'g', 'defs', 'symbol', 'use', 'title', 'desc', 'path', 'rect', 'circle', 'ellipse',
  'line', 'polygon', 'polyline', 'text', 'tspan', 'marker', 'clippath', 'mask',
  'lineargradient', 'radialgradient', 'stop', 'pattern',
])

const SAFE_SVG_ATTRS = new Set([
  'id', 'class', 'viewbox', 'width', 'height', 'x', 'y', 'x1', 'y1', 'x2', 'y2',
  'cx', 'cy', 'r', 'rx', 'ry', 'dx', 'dy', 'd', 'points',
  'fill', 'fill-opacity', 'fill-rule', 'stroke', 'stroke-width', 'stroke-opacity',
  'stroke-linecap', 'stroke-linejoin', 'stroke-dasharray', 'stroke-dashoffset',
  'opacity', 'transform', 'font-size', 'font-family', 'font-weight',
  'text-anchor', 'dominant-baseline', 'preserveaspectratio',
  'markerwidth', 'markerheight', 'refx', 'refy', 'orient', 'markerunits',
  'marker-end', 'marker-start', 'clip-path', 'mask', 'offset',
  'stop-color', 'stop-opacity', 'gradientunits', 'gradienttransform', 'patternunits', 'xmlns',
])

const SAFE_LOCAL_URL_RE = /^\s*url\(\s*(?:'#[A-Za-z0-9_.:-]+'|"#[A-Za-z0-9_.:-]+"|#[A-Za-z0-9_.:-]+)\s*\)\s*$/i
const SAFE_FRAGMENT_RE = /^#[A-Za-z0-9_.:-]+$/
const SAFE_DATA_IMAGE_RE = /^data:image\/(?:png|jpe?g|webp|gif);base64,[A-Za-z0-9+/=\s]+$/i
const ISO_DATE_RE = /^(\d{4})-(\d{2})-(\d{2})$/
const SAFE_COLOR_RE = /^(?:#[0-9a-fA-F]{3,8}|var\(--[a-zA-Z0-9-]+(?:\s*,\s*#[0-9a-fA-F]{3,8})?\)|rgb\(\s*\d{1,3}\s*,\s*\d{1,3}\s*,\s*\d{1,3}\s*\)|rgba\(\s*\d{1,3}\s*,\s*\d{1,3}\s*,\s*\d{1,3}\s*,\s*(?:0|1|0?\.\d+)\s*\)|currentColor)$/i

export function safeColor(raw, fallback = 'var(--md-primary, #3b82f6)') {
  if (typeof raw !== 'string') return fallback
  const trimmed = raw.trim()
  return SAFE_COLOR_RE.test(trimmed) ? trimmed : fallback
}

export function isAllowedMediaSrc(raw) {
  if (typeof raw !== 'string') return false
  const trimmed = raw.trim()
  if (!trimmed || /[\u0000-\u001f"'<>`\\]/.test(trimmed)) return false
  if (SAFE_DATA_IMAGE_RE.test(trimmed)) return true
  if (trimmed.toLowerCase().startsWith('blob:')) return true
  try {
    const parsed = new URL(trimmed)
    return parsed.protocol === 'https:' && !parsed.username && !parsed.password
  } catch {
    return false
  }
}

export function isAllowedSvgAttr(name, value) {
  const key = String(name ?? '').toLowerCase().trim()
  const val = String(value ?? '').trim()
  if (!key || key.startsWith('on') || key === 'style' || key === 'src' || key === 'xml:base') return false
  if (/javascript\s*:|expression\s*\(/i.test(val)) return false
  if (key === 'href' || key === 'xlink:href') return SAFE_FRAGMENT_RE.test(val)
  if (!SAFE_SVG_ATTRS.has(key)) return false
  if (/url\s*\(/i.test(val) && !SAFE_LOCAL_URL_RE.test(val)) return false
  return true
}

function parseTimePoint(value) {
  if (typeof value === 'number' && Number.isFinite(value)) return { value, isDate: false }
  if (typeof value === 'string') {
    const trimmed = value.trim()
    const m = ISO_DATE_RE.exec(trimmed)
    if (m) {
      const ms = Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]))
      if (Number.isFinite(ms)) return { value: ms / 86400000, isDate: true }
    }
    if (trimmed !== '' && Number.isFinite(Number(trimmed))) {
      return { value: Number(trimmed), isDate: false }
    }
  }
  return null
}

function formatDayNumber(day) {
  const d = new Date(Math.round(day) * 86400000)
  const mm = String(d.getUTCMonth() + 1).padStart(2, '0')
  const dd = String(d.getUTCDate()).padStart(2, '0')
  return `${mm}-${dd}`
}

function clamp(v, lo, hi) {
  return Math.max(lo, Math.min(hi, v))
}

function approxLabelWidth(text, minW = 84, maxW = 210, pxPerUnit = 7.6, pad = 26) {
  let units = 0
  for (const ch of String(text ?? '')) {
    units += ch.charCodeAt(0) > 0x2e00 ? 1.85 : 1.0
  }
  return Math.round(clamp(units * pxPerUnit + pad, minW, maxW))
}

export function layoutGantt(spec) {
  if (!spec || !Array.isArray(spec.tasks) || spec.tasks.length === 0) {
    throw new Error('RikkaEdu.gantt requires a non-empty tasks array')
  }
  if (spec.tasks.length > 200) throw new Error('RikkaEdu.gantt supports at most 200 tasks')

  let anyDate = false
  let anyNumber = false
  const parsedTasks = spec.tasks.map((raw, idx) => {
    const id = String(raw?.id ?? `t${idx + 1}`).trim() || `t${idx + 1}`
    const label = String(raw?.label ?? id).trim() || id
    const s = parseTimePoint(raw?.start)
    const milestone = Boolean(raw?.milestone)
    const e = raw?.end != null ? parseTimePoint(raw.end) : milestone ? s : null
    if (!s || !e || e.value < s.value) {
      throw new Error(`Invalid Gantt task time bounds for "${label}"`)
    }
    if (s.isDate || e.isDate) anyDate = true
    else anyNumber = true
    const progress = clamp(Number(raw?.progress ?? 0) || 0, 0, 100)
    const group = raw?.group != null ? String(raw.group).trim() : ''
    const deps = Array.isArray(raw?.dependsOn) ? raw.dependsOn.map(d => String(d).trim()).filter(Boolean) : []
    return {
      id,
      label,
      start: s.value,
      end: e.value,
      progress,
      group,
      milestone,
      dependsOn: deps,
      color: raw?.color ? safeColor(raw.color) : null,
      note: raw?.note != null ? String(raw.note) : '',
    }
  })

  const idSet = new Set(parsedTasks.map(t => t.id))
  for (const t of parsedTasks) {
    t.dependsOn = t.dependsOn.filter(dep => dep !== t.id && idSet.has(dep))
  }

  const isDateMode = anyDate && !anyNumber
  const unit = typeof spec.unit === 'string' ? spec.unit.trim() : ''
  let minT = Math.min(...parsedTasks.map(t => t.start))
  let maxT = Math.max(...parsedTasks.map(t => t.end))
  if (maxT <= minT) maxT = minT + (isDateMode ? 1 : 1)

  const leftCol = clamp(Math.max(...parsedTasks.map(t => approxLabelWidth(t.label, 88, 175, 6.8, 18))), 100, 180)
  const rightPad = 24
  const chartW = Math.max(320, Number(spec.chartWidth) || 380)
  const width = leftCol + chartW + rightPad
  const headerH = 34
  const rowH = 36
  const padBottom = 18
  const height = headerH + parsedTasks.length * rowH + padBottom
  const span = maxT - minT

  const toX = t => leftCol + ((t - minT) / span) * chartW
  const tickCount = clamp(isDateMode ? Math.round(span) + 1 : 6, 4, 7)
  const ticks = []
  for (let i = 0; i < tickCount; i++) {
    const val = minT + (span * i) / (tickCount - 1)
    const label = isDateMode
      ? formatDayNumber(val)
      : `${Number.isInteger(val) ? val : val.toFixed(1)}${unit ? ` ${unit}` : ''}`
    ticks.push({ value: val, x: Math.round(toX(val) * 10) / 10, label })
  }

  const rows = parsedTasks.map((t, index) => {
    const x1 = toX(t.start)
    const x2 = toX(t.end)
    const cy = headerH + index * rowH + rowH / 2
    const barW = t.milestone ? 0 : Math.max(8, x2 - x1)
    return {
      ...t,
      index,
      rowY: headerH + index * rowH,
      cy,
      x1,
      x2: t.milestone ? x1 : x1 + barW,
      barW,
      fillW: t.milestone ? 0 : (barW * t.progress) / 100,
    }
  })

  const byId = new Map(rows.map(r => [r.id, r]))
  const edges = []
  for (const r of rows) {
    for (const depId of r.dependsOn) {
      const from = byId.get(depId)
      if (from) {
        edges.push({
          fromId: from.id,
          toId: r.id,
          x1: from.milestone ? from.x1 + 7 : from.x2,
          y1: from.cy,
          x2: r.milestone ? r.x1 - 7 : r.x1,
          y2: r.cy,
        })
      }
    }
  }

  return { width, height, bounds: [0, 0, width, height], leftCol, chartW, headerH, rowH, minT, maxT, isDateMode, ticks, rows, edges }
}

export function layoutMindmap(spec, collapsedIds = new Set()) {
  if (!spec || !spec.root || typeof spec.root.label !== 'string') {
    throw new Error('RikkaEdu.mindmap requires a root object with label')
  }
  const mode = spec.layout === 'balanced' ? 'balanced' : 'right'
  const palette = [
    'var(--md-primary, #3b82f6)',
    'var(--md-tertiary, #8b5cf6)',
    '#10b981',
    '#f59e0b',
    '#ef4444',
    '#06b6d4',
  ]

  let counter = 0
  function cloneTree(raw, depth, branchIdx, prefix) {
    const id = String(raw?.id ?? prefix ?? `m${++counter}`)
    const label = String(raw?.label ?? '').trim() || id
    const note = raw?.note != null ? String(raw.note) : ''
    const rawChildren = Array.isArray(raw?.children) ? raw.children : []
    const collapsed = depth > 0 && collapsedIds.has(id) && rawChildren.length > 0
    const children = collapsed
      ? []
      : rawChildren.map((ch, idx) =>
          cloneTree(ch, depth + 1, depth === 0 ? idx % palette.length : branchIdx, `${id}_${idx}`),
        )
    return {
      id,
      label,
      note,
      depth,
      branchIdx,
      color: raw?.color ? safeColor(raw.color) : palette[branchIdx % palette.length],
      totalChildren: rawChildren.length,
      collapsed,
      w: approxLabelWidth(label, depth === 0 ? 104 : 84, 210, 7.2, 28),
      h: depth === 0 ? 38 : 30,
      children,
      side: 1,
      weight: 1,
      x: 0,
      y: 0,
    }
  }

  const root = cloneTree(spec.root, 0, 0, 'root')
  const vGap = 12
  const hGap = 40

  function measureWeight(node) {
    if (node.children.length === 0) {
      node.weight = 1
      return 1
    }
    node.weight = node.children.reduce((acc, ch) => acc + measureWeight(ch), 0)
    return node.weight
  }
  measureWeight(root)

  const unitY = 42
  function placeSubtree(node, xOffset, yTop, side) {
    node.side = side
    const spanH = node.weight * unitY
    node.y = yTop + spanH / 2
    node.x = side >= 0 ? xOffset + node.w / 2 : xOffset - node.w / 2
    let cursorY = yTop
    for (const ch of node.children) {
      const childSpan = ch.weight * unitY
      const nextX = side >= 0 ? node.x + node.w / 2 + hGap : node.x - node.w / 2 - hGap
      placeSubtree(ch, nextX, cursorY, side)
      cursorY += childSpan
    }
  }

  if (mode === 'balanced' && root.children.length > 1) {
    const right = []
    const left = []
    let rightWeight = 0
    let leftWeight = 0
    for (const ch of root.children) {
      if (rightWeight <= leftWeight) {
        right.push(ch)
        rightWeight += ch.weight
      } else {
        left.push(ch)
        leftWeight += ch.weight
      }
    }
    const maxWeight = Math.max(rightWeight, leftWeight, 1)
    root.x = 0
    root.y = (maxWeight * unitY) / 2
    let ry = ((maxWeight - rightWeight) * unitY) / 2
    for (const ch of right) {
      placeSubtree(ch, root.w / 2 + hGap, ry, 1)
      ry += ch.weight * unitY
    }
    let ly = ((maxWeight - leftWeight) * unitY) / 2
    for (const ch of left) {
      placeSubtree(ch, -root.w / 2 - hGap, ly, -1)
      ly += ch.weight * unitY
    }
  } else {
    placeSubtree(root, 0, 0, 1)
  }

  const nodes = []
  const edges = []
  function collect(node) {
    nodes.push(node)
    for (const ch of node.children) {
      const x1 = ch.side >= 0 ? node.x + node.w / 2 : node.x - node.w / 2
      const x2 = ch.side >= 0 ? ch.x - ch.w / 2 : ch.x + ch.w / 2
      const mx = (x1 + x2) / 2
      edges.push({ fromId: node.id, toId: ch.id, x1, y1: node.y, cx1: mx, cy1: node.y, cx2: mx, cy2: ch.y, x2, y2: ch.y, color: ch.color })
      collect(ch)
    }
  }
  collect(root)

  const padX = 20
  const padY = 20
  const minX = Math.min(...nodes.map(n => n.x - n.w / 2))
  const maxX = Math.max(...nodes.map(n => n.x + n.w / 2))
  const minY = Math.min(...nodes.map(n => n.y - n.h / 2))
  const maxY = Math.max(...nodes.map(n => n.y + n.h / 2))
  const dx = padX - minX
  const dy = padY - minY
  for (const n of nodes) {
    n.x = Math.round((n.x + dx) * 10) / 10
    n.y = Math.round((n.y + dy) * 10) / 10
  }
  for (const e of edges) {
    e.x1 += dx; e.x2 += dx; e.cx1 += dx; e.cx2 += dx
    e.y1 += dy; e.y2 += dy; e.cy1 += dy; e.cy2 += dy
  }

  return {
    bounds: [padX, padY, maxX - minX, maxY - minY],
    width: Math.max(240, Math.ceil(maxX - minX + padX * 2)),
    height: Math.max(120, Math.ceil(maxY - minY + padY * 2 + vGap)),
    nodes,
    edges,
    mode,
  }
}

export function layoutGraph(spec) {
  if (!spec || !Array.isArray(spec.nodes) || spec.nodes.length === 0) {
    throw new Error('RikkaEdu.graph requires a non-empty nodes array')
  }
  if (spec.nodes.length > 150) throw new Error('RikkaEdu.graph supports at most 150 nodes')
  const direction = String(spec.direction ?? 'TB').toUpperCase() === 'LR' ? 'LR' : 'TB'

  const nodeMap = new Map()
  const nodes = spec.nodes.map((raw, idx) => {
    const id = String(raw?.id ?? `n${idx + 1}`).trim()
    if (!id || nodeMap.has(id)) throw new Error(`Duplicate or empty graph node id: "${id}"`)
    const label = String(raw?.label ?? id).trim() || id
    const sub = raw?.sub != null ? String(raw.sub).trim() : ''
    const group = raw?.group != null ? String(raw.group).trim() : ''
    const tier = typeof raw?.tier === 'number' && Number.isFinite(raw.tier) ? Math.max(0, Math.round(raw.tier)) : null
    const kind = String(raw?.kind ?? 'default').trim()
    const w = Math.max(approxLabelWidth(label, 96, 200, 7.6, 28), sub ? approxLabelWidth(sub, 96, 200, 6.2, 24) : 0)
    const h = sub ? 52 : 36
    const n = { id, label, sub, group, tier, kind, w, h, rank: tier ?? 0, x: 0, y: 0 }
    nodeMap.set(id, n)
    return n
  })

  const rawEdges = Array.isArray(spec.edges) ? spec.edges.slice(0, 400) : []
  const edges = []
  const outgoing = new Map(nodes.map(n => [n.id, []]))
  const indegree = new Map(nodes.map(n => [n.id, 0]))
  for (const e of rawEdges) {
    const from = String(e?.from ?? '').trim()
    const to = String(e?.to ?? '').trim()
    if (!from || !to || from === to || !nodeMap.has(from) || !nodeMap.has(to)) continue
    edges.push({
      from,
      to,
      label: e?.label != null ? String(e.label).trim() : '',
      dashed: Boolean(e?.dashed),
      bidirectional: Boolean(e?.bidirectional),
    })
    outgoing.get(from).push(to)
    indegree.set(to, indegree.get(to) + 1)
  }

  // Cycle-safe Kahn rank assignment capped strictly by node count.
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
      // Only propagate forward DAG edges so cycles converge deterministically.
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
  const pad = 28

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
        n.x = mainCursor + layer.maxMain / 2
        n.y = crossCursor + n.h / 2
        crossCursor += n.h + itemGap
      } else {
        n.x = crossCursor + n.w / 2
        n.y = mainCursor + layer.maxMain / 2
        crossCursor += n.w + itemGap
      }
    }
    mainCursor += layer.maxMain + layerGap
  }

  const groupLabels = new Map(
    (Array.isArray(spec.groups) ? spec.groups : []).map(g => [String(g?.id ?? ''), String(g?.label ?? g?.id ?? '')]),
  )
  const groupBuckets = new Map()
  for (const n of nodes) {
    if (!n.group) continue
    if (!groupBuckets.has(n.group)) groupBuckets.set(n.group, [])
    groupBuckets.get(n.group).push(n)
  }
  const groupBoxes = []
  for (const [gid, members] of groupBuckets) {
    const gx1 = Math.min(...members.map(m => m.x - m.w / 2)) - 12
    const gy1 = Math.min(...members.map(m => m.y - m.h / 2)) - 22
    const gx2 = Math.max(...members.map(m => m.x + m.w / 2)) + 12
    const gy2 = Math.max(...members.map(m => m.y + m.h / 2)) + 12
    groupBoxes.push({ id: gid, label: groupLabels.get(gid) || gid, x: gx1, y: gy1, w: gx2 - gx1, h: gy2 - gy1 })
  }

  const routedEdges = edges.map(e => {
    const u = nodeMap.get(e.from)
    const v = nodeMap.get(e.to)
    let x1, y1, x2, y2, cx1, cy1, cx2, cy2
    if (direction === 'LR') {
      const forward = v.x >= u.x
      x1 = forward ? u.x + u.w / 2 : u.x - u.w / 2
      y1 = u.y
      x2 = forward ? v.x - v.w / 2 : v.x + v.w / 2
      y2 = v.y
      const mx = forward ? (x1 + x2) / 2 : x1 - 36
      cx1 = mx; cy1 = y1; cx2 = mx; cy2 = y2
    } else {
      const forward = v.y >= u.y
      x1 = u.x
      y1 = forward ? u.y + u.h / 2 : u.y - u.h / 2
      x2 = v.x
      y2 = forward ? v.y - v.h / 2 : v.y + v.h / 2
      const my = forward ? (y1 + y2) / 2 : y1 - 32
      cx1 = x1; cy1 = my; cx2 = x2; cy2 = my
    }
    return {
      ...e,
      x1, y1, x2, y2, cx1, cy1, cx2, cy2,
      labelX: (x1 + 2 * cx1 + 2 * cx2 + x2) / 6,
      labelY: (y1 + 2 * cy1 + 2 * cy2 + y2) / 6 - 4,
    }
  })

  const totalMain = mainCursor - layerGap + pad
  const totalCross = maxCross + pad * 2
  const width = Math.max(260, Math.ceil(direction === 'LR' ? totalMain : totalCross))
  const height = Math.max(160, Math.ceil(direction === 'LR' ? totalCross : totalMain))
  return { width, height, bounds: [0, 0, width, height], direction, nodes, edges: routedEdges, groupBoxes }
}

export function normalizeStepper(spec) {
  if (!spec || !Array.isArray(spec.steps) || spec.steps.length === 0) {
    throw new Error('RikkaEdu.stepper requires a non-empty steps array')
  }
  const code = typeof spec.code === 'string'
    ? spec.code.replace(/\r\n?/g, '\n').split('\n')
    : Array.isArray(spec.code) ? spec.code.map(l => String(l ?? '')) : []
  const steps = spec.steps.map((raw, idx) => {
    const lineList = Array.isArray(raw?.lines)
      ? raw.lines.map(n => Number(n)).filter(n => Number.isInteger(n) && n >= 1)
      : Number.isInteger(Number(raw?.line)) && Number(raw?.line) >= 1 ? [Number(raw.line)] : []
    const highlightSet = Array.isArray(raw?.highlight) ? raw.highlight.filter(n => Number.isInteger(n) && n >= 0) : []
    const pointers = raw?.pointers && typeof raw.pointers === 'object' ? raw.pointers : {}
    const vars = raw?.vars && typeof raw.vars === 'object' ? raw.vars : {}
    const array = Array.isArray(raw?.array) ? raw.array : null
    const bars = Array.isArray(raw?.bars) ? raw.bars.map(n => Number(n)).filter(Number.isFinite) : null
    return {
      index: idx,
      title: String(raw?.title ?? `Step ${idx + 1}`),
      note: raw?.note != null ? String(raw.note) : '',
      lines: lineList,
      highlight: highlightSet,
      pointers,
      vars,
      array,
      bars,
    }
  })
  return { title: spec.title != null ? String(spec.title) : '', code, steps }
}

export function normalizeFlashcards(spec) {
  if (!spec || !Array.isArray(spec.cards) || spec.cards.length === 0) {
    throw new Error('RikkaEdu.flashcards requires a non-empty cards array')
  }
  const cards = spec.cards.map((raw, idx) => {
    const front = raw?.front != null ? String(raw.front) : ''
    const back = raw?.back != null ? String(raw.back) : ''
    if (!front || !back) throw new Error(`Flashcard ${idx + 1} missing front or back`)
    return {
      index: idx,
      front,
      back,
      hint: raw?.hint != null ? String(raw.hint) : '',
      tag: raw?.tag != null ? String(raw.tag) : '',
      tex: Boolean(raw?.tex),
    }
  })
  return { title: spec.title != null ? String(spec.title) : '', cards }
}

export function normalizeQuiz(spec) {
  if (!spec || !Array.isArray(spec.questions) || spec.questions.length === 0) {
    throw new Error('RikkaEdu.quiz requires a non-empty questions array')
  }
  const questions = spec.questions.map((raw, idx) => {
    const prompt = String(raw?.prompt ?? '').trim()
    const options = Array.isArray(raw?.options) ? raw.options.map(o => String(o ?? '')) : []
    if (!prompt || options.length < 2) throw new Error(`Quiz question ${idx + 1} needs prompt and >= 2 options`)
    const multi = Boolean(raw?.multi) || Array.isArray(raw?.answers)
    const rawAnswers = Array.isArray(raw?.answers) ? raw.answers : [raw?.answer ?? 0]
    const answers = [...new Set(rawAnswers.map(n => Number(n)).filter(n => Number.isInteger(n) && n >= 0 && n < options.length))]
    if (answers.length === 0) throw new Error(`Quiz question ${idx + 1} missing valid answer index`)
    return {
      index: idx,
      prompt,
      options,
      answers,
      multi,
      explanation: raw?.explanation != null ? String(raw.explanation) : '',
      tex: Boolean(raw?.tex),
    }
  })
  return { title: spec.title != null ? String(spec.title) : '', questions }
}

export function normalizeBoard(spec) {
  if (!spec || !Array.isArray(spec.columns) || spec.columns.length === 0) {
    throw new Error('RikkaEdu.board requires a non-empty columns array')
  }
  const tagsSet = new Set()
  const columns = spec.columns.map((col, cIdx) => {
    const id = String(col?.id ?? `col${cIdx + 1}`)
    const title = String(col?.title ?? id)
    const color = col?.color ? safeColor(col.color) : 'var(--md-primary, #3b82f6)'
    const rawItems = Array.isArray(col?.items) ? col.items : []
    const items = rawItems.map((it, iIdx) => {
      const tags = Array.isArray(it?.tags) ? it.tags.map(t => String(t).trim()).filter(Boolean) : []
      tags.forEach(t => tagsSet.add(t))
      return {
        id: String(it?.id ?? `${id}_${iIdx + 1}`),
        title: String(it?.title ?? ''),
        desc: it?.desc != null ? String(it.desc) : '',
        priority: it?.priority != null ? String(it.priority) : '',
        meta: it?.meta != null ? String(it.meta) : '',
        tags,
      }
    })
    return { id, title, color, items }
  })
  return { title: spec.title != null ? String(spec.title) : '', columns, tags: [...tagsSet] }
}
