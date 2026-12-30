// Pure validation and deterministic squarified treemap geometry (DOM-free).

import {
  MAX_GRAPH_NODES,
  MAX_TREE_DEPTH,
  RelationValidationError,
  approxUnits,
  nonNegativeWeight,
  cleanUnit,
} from './relation-core.js'

export const OVERVIEW_NODE_ID = '__rikka_overview__'

export const TREEMAP_PALETTE = [
  '#3b82f6',
  '#8b5cf6',
  '#10b981',
  '#f59e0b',
  '#ef4444',
  '#06b6d4',
  '#ec4899',
  '#84cc16',
]

function fail(code, message, details) {
  throw new RelationValidationError(code, message, details)
}

function readLeafWeight(raw, label) {
  const v = raw.weight !== undefined ? raw.weight : raw.value
  return nonNegativeWeight(v, label)
}

// The same traversal feeds the table on failure. Never revisit an object through a cyclic children list.
export function* nestedTreeRows(root) {
  const seen = new WeakSet()
  const stack = [{ raw: root, parentId: null, path: 'root', depth: 0 }]
  while (stack.length) {
    const {raw, parentId, path, depth} = stack.pop()
    const id = raw?.id ?? `t_${path}`
    const repeated = raw && typeof raw === 'object' && seen.has(raw)
    yield {raw, id, parentId, repeated, depth}
    if (repeated || !Array.isArray(raw?.children)) continue
    seen.add(raw)
    for (let i = raw.children.length - 1; i >= 0; i--) {
      stack.push({raw: raw.children[i], parentId: id, path: depth < MAX_TREE_DEPTH ? `${path}_${i}` : '', depth: depth + 1})
    }
  }
}

// Normalize a nested `root` tree or flat `nodes` list into a flat record list without mutating input.
function normalizeFlatNodes(spec) {
  if (Array.isArray(spec.nodes) && spec.nodes.length > 0) {
    if (spec.nodes.length > MAX_GRAPH_NODES) fail('budget', `Treemap supports at most ${MAX_GRAPH_NODES} nodes`)
    return spec.nodes.map((raw, idx) => {
      const id = typeof raw?.id === 'string' ? raw.id : ''
      if (!id.trim()) fail('empty-id', `Treemap node id at index ${idx} must be a non-empty string`)
      const rawParent = raw.parentId
      const parentId = rawParent == null || rawParent === '' ? null : String(rawParent)
      if (parentId !== null && !parentId.trim()) fail('empty-id', `Treemap node "${id}" has blank parentId`)
      const label = typeof raw.label === 'string' && raw.label.trim() ? raw.label.trim() : id
      return { raw, id, parentId, label, sourceRow: Number.isInteger(raw.sourceRow) && raw.sourceRow >= 1 ? raw.sourceRow : idx + 1, order: idx }
    })
  }
  if (spec.root && typeof spec.root === 'object') {
    const out = []
    for (const {raw, id, parentId, repeated, depth} of nestedTreeRows(spec.root)) {
      if (repeated) fail('cycle', 'Repeated treemap node reference')
      if (out.length >= MAX_GRAPH_NODES) fail('budget', `Treemap supports at most ${MAX_GRAPH_NODES} nodes`)
      if (depth > MAX_TREE_DEPTH) fail('depth', `Treemap depth exceeds maximum ${MAX_TREE_DEPTH}`)
      if (!raw || typeof id !== 'string' || !id.trim()) fail('empty-id', 'Treemap node id must be a non-empty string')
      const label = String(raw.label ?? '').trim() || `Node ${out.length + 1}`
      out.push({raw, id, parentId, label, sourceRow: Number.isInteger(raw.sourceRow) ? raw.sourceRow : out.length + 1, order: out.length})
    }
    return out
  }
  fail('empty', 'RikkaEdu.treemap requires a non-empty nodes array or root object')
}

export function layoutTreemap(spec) {
  const flat = normalizeFlatNodes(spec)
  const unit = cleanUnit(spec.unit)
  const units = new Set(unit ? [unit] : [])
  const byId = new Map()
  for (const f of flat) {
    if (byId.has(f.id)) fail('duplicate-id', `Duplicate treemap node id: "${f.id}"`, { nodeId: f.id })
    f.children = []
    byId.set(f.id, f)
  }

  const roots = []
  for (const f of flat) {
    if (f.parentId === null) {
      roots.push(f)
    } else {
      const parent = byId.get(f.parentId)
      if (!parent) fail('orphan', `Treemap node "${f.id}" has missing parent "${f.parentId}"`, { nodeId: f.id, parentId: f.parentId })
      parent.children.push(f)
    }
  }

  // Iterative cycle and depth pre-check before any recursive computation.
  const state = new Map() // 0/undefined = unvisited, 1 = visiting, 2 = done
  let maxDepth = 0
  for (const root of roots) {
    const stack = [{ node: root, depth: 0, exiting: false }]
    while (stack.length) {
      const top = stack[stack.length - 1]
      const id = top.node.id
      if (!top.exiting) {
        const st = state.get(id)
        if (st === 1) fail('cycle', `Treemap parent cycle involves "${id}"`, { nodeId: id })
        if (st !== 2) {
          state.set(id, 1)
          maxDepth = Math.max(maxDepth, top.depth)
          if (maxDepth > MAX_TREE_DEPTH) {
            fail('depth', `Treemap depth ${maxDepth} exceeds maximum ${MAX_TREE_DEPTH}`)
          }
          stack.push({ node: top.node, depth: top.depth, exiting: true })
          for (let i = top.node.children.length - 1; i >= 0; i--) {
            stack.push({ node: top.node.children[i], depth: top.depth + 1, exiting: false })
          }
          continue
        }
        stack.pop()
      } else {
        state.set(id, 2)
        stack.pop()
      }
    }
  }

  // Any node unreachable from a null-parent root while every node has at most one parent sits on a cycle.
  const unreachable = flat.filter(f => state.get(f.id) !== 2)
  if (unreachable.length > 0) {
    fail('cycle', `Treemap cycle detected involving: ${unreachable.map(n => n.id).join(', ')}`, {
      cycleNodes: unreachable.map(n => n.id),
    })
  }

  const dataNodes = []
  const mismatches = []
  function computeWeights(node) {
    const rawWeight = node.raw.weight !== undefined ? node.raw.weight : node.raw.value
    const nodeUnit = cleanUnit(node.raw.unit)
    if (nodeUnit || !node.children.length || (rawWeight != null && rawWeight !== '')) units.add(nodeUnit || unit)
    if (units.size > 1) fail('mixed-unit', 'Cannot combine treemap weights with different units')
    if (node.children.length === 0) {
      node.totalWeight = readLeafWeight(node.raw, node.label)
      node.isLeaf = true
      node.declaredTotal = null
      node.totalMismatch = false
      node.declaredInvalid = false
    } else {
      let sum = 0
      for (const ch of node.children) sum += computeWeights(ch)
      if (!Number.isFinite(sum) || sum > 1e150) fail('invalid-weight', `Treemap total overflow at "${node.label}"`)
      node.totalWeight = sum
      node.isLeaf = false
      const declared = rawWeight == null || rawWeight === '' ? null : nonNegativeWeight(rawWeight, node.label)
      node.declaredTotal = declared
      node.declaredInvalid = false
      node.totalMismatch = declared != null && Math.abs(declared - sum) > 1e-9 * Math.max(declared, sum)
      if (node.totalMismatch) mismatches.push(node)
    }
    // Stable descending weight sort; ties broken by original input order.
    node.children.sort((a, b) => (b.totalWeight - a.totalWeight) || (a.order - b.order))
    return node.totalWeight
  }
  for (const r of roots) computeWeights(r)

  let root
  const virtualRoot = roots.length !== 1
  if (virtualRoot) {
    const total = roots.reduce((s, r) => s + r.totalWeight, 0)
    if (total > 1e150) fail('invalid-weight', 'Treemap overview total overflow')
    root = {
      id: OVERVIEW_NODE_ID,
      label: typeof spec.overviewLabel === 'string' && spec.overviewLabel.trim() ? spec.overviewLabel.trim() : 'Overview',
      virtual: true,
      isLeaf: false,
      totalWeight: total,
      declaredTotal: null,
      totalMismatch: false,
      children: roots.slice(),
    }
  } else {
    root = roots[0]
    root.virtual = false
  }

  // Assign top-level group color keys: each direct child of the root context gets its own group;
  // deeper descendants inherit their ancestor's top-level group.
  const topColorIndex = new Map()
  root.children.forEach((ch, idx) => { topColorIndex.set(ch.id, idx) })
  function assignGroups(node, topGroup, groupIndex) {
    node.topGroup = topGroup
    node.groupIndex = groupIndex
    node.descendants = 0
    for (const ch of node.children) {
      const childTop = node.virtual ? ch.id : (node === root ? ch.id : topGroup)
      const childIdx = node === root ? root.children.indexOf(ch) : groupIndex
      assignGroups(ch, childTop, childIdx)
      node.descendants += 1 + ch.descendants
    }
  }
  assignGroups(root, root.id, 0)

  const dataNodeList = []
  const collect = node => {
    if (!node.virtual) dataNodeList.push(node)
    for (const ch of node.children) collect(ch)
  }
  collect(root)
  for (const n of dataNodeList) {
    dataNodes.push({
      id: n.id,
      parentId: n.parentId,
      label: n.label,
      weight: n.totalWeight,
      declaredTotal: n.declaredTotal,
      totalMismatch: n.totalMismatch,
      declaredInvalid: n.declaredInvalid,
      isLeaf: n.isLeaf,
      topGroup: n.topGroup,
      sourceRow: n.sourceRow,
    })
  }

  return {
    root,
    unit: [...units][0] || '',
    virtualRoot,
    total: root.totalWeight,
    maxDepth,
    dataNodes,
    mismatches: mismatches.map(m => ({ id: m.id, label: m.label, declaredTotal: m.declaredTotal, declaredInvalid: m.declaredInvalid, computed: m.totalWeight })),
  }
}

function worstRatio(row, side) {
  let sum = 0
  let max = 0
  let min = Infinity
  for (const r of row) {
    sum += r.area
    if (r.area > max) max = r.area
    if (r.area < min) min = r.area
  }
  if (sum <= 0 || min <= 0 || side <= 0) return Number.POSITIVE_INFINITY
  return Math.max((side * side * max) / (sum * sum), (sum * sum) / (side * side * min))
}

// Squarified treemap: area of every item is exactly (weight / total) * (w * h) up to float rounding.
function squarify(items, x, y, w, h, totalWeight) {
  const out = []
  const totalArea = w * h
  const rest = items.filter(it => it.weight > 0).map(it => ({ item: it, area: (it.weight / totalWeight) * totalArea })).filter(p => p.area > 0)
  let rx = x
  let ry = y
  let rw = w
  let rh = h
  let row = []

  function flushRow() {
    if (!row.length) return
    const rowArea = row.reduce((s, r) => s + r.area, 0)
    if (rw >= rh) {
      const stripW = Math.min(rw, rowArea / Math.max(rh, 1e-9))
      let cy = ry
      row.forEach((entry, i) => {
        const eh = i === row.length - 1 ? ry + rh - cy : (entry.area / rowArea) * rh
        out.push({ ...entry.item, x: rx, y: cy, w: stripW, h: Math.max(0, eh) })
        cy += eh
      })
      rx += stripW
      rw = Math.max(0, rw - stripW)
    } else {
      const stripH = Math.min(rh, rowArea / Math.max(rw, 1e-9))
      let cx = rx
      row.forEach((entry, i) => {
        const ew = i === row.length - 1 ? rx + rw - cx : (entry.area / rowArea) * rw
        out.push({ ...entry.item, x: cx, y: ry, w: Math.max(0, ew), h: stripH })
        cx += ew
      })
      ry += stripH
      rh = Math.max(0, rh - stripH)
    }
    row = []
  }

  while (rest.length) {
    const side = Math.min(rw, rh)
    const next = rest[0]
    if (!row.length || worstRatio([...row, next], side) <= worstRatio(row, side)) {
      row.push(rest.shift())
    } else {
      flushRow()
    }
  }
  flushRow()
  return out
}

export function treemapLevel(model, pathIds = []) {
  if (!model || !model.root) fail('validation', 'Invalid treemap model')
  const ids = Array.isArray(pathIds) ? pathIds.map(String) : []
  let current = model.root
  const crumbs = [{
    id: model.root.id,
    label: model.root.label,
    pathIds: [],
    virtual: Boolean(model.virtualRoot),
  }]
  const labels = [model.root.label]
  ids.forEach((id, idx) => {
    const next = current.children.find(ch => ch.id === id)
    if (!next) fail('validation', `Treemap drill-down id "${id}" is not a child of "${current.id}"`)
    current = next
    labels.push(current.label)
    crumbs.push({ id: current.id, label: current.label, pathIds: ids.slice(0, idx + 1), virtual: false })
  })

  const viewW = 480
  const viewH = 300
  const total = current.totalWeight
  const visible = current.isLeaf ? [current] : current.children
  const placed = squarify(
    visible.map(ch => ({
      id: ch.id,
      label: ch.label,
      fullLabel: ch.label,
      weight: ch.totalWeight,
      isLeaf: ch.isLeaf,
      childCount: ch.children.length,
      descendantCount: ch.descendants,
      topGroup: ch.topGroup,
      groupIndex: Math.max(0, ch.groupIndex) % TREEMAP_PALETTE.length,
      color: TREEMAP_PALETTE[Math.max(0, ch.groupIndex) % TREEMAP_PALETTE.length],
      declaredTotal: ch.declaredTotal,
      totalMismatch: ch.totalMismatch,
      declaredInvalid: ch.declaredInvalid,
      sourceRow: ch.sourceRow,
    })),
    0, 0, viewW, viewH, total,
  )

  const placedMap = new Map(placed.map(p => [p.id, p]))
  const allItems = visible.map(ch => {
    const p = placedMap.get(ch.id)
    if (p) {
      const share = total > 0 ? ch.totalWeight / total : 0
      const maxTextUnits = Math.max(3, Math.min(28, Math.floor((p.w - 14) / 7.2)))
      let displayLabel = ch.label
      if (approxUnits(displayLabel) > maxTextUnits || p.h < 22) {
        displayLabel = truncateToUnits(ch.label, maxTextUnits)
      }
      return {
        ...p,
        share,
        areaRatio: total > 0 && viewW * viewH > 0 ? (p.w * p.h) / (viewW * viewH) : 0,
        displayLabel: p.h >= 18 && p.w >= 28 ? displayLabel : '',
        hasRect: p.w > 0.05 && p.h > 0.05 && ch.totalWeight > 0,
      }
    }
    return {
      id: ch.id,
      label: ch.label,
      fullLabel: ch.label,
      displayLabel: '',
      weight: ch.totalWeight,
      share: 0,
      areaRatio: 0,
      x: 0, y: 0, w: 0, h: 0,
      isLeaf: ch.isLeaf,
      childCount: ch.children.length,
      descendantCount: ch.descendants,
      topGroup: ch.topGroup,
      groupIndex: Math.max(0, ch.groupIndex) % TREEMAP_PALETTE.length,
      color: TREEMAP_PALETTE[Math.max(0, ch.groupIndex) % TREEMAP_PALETTE.length],
      declaredTotal: ch.declaredTotal,
      totalMismatch: ch.totalMismatch,
      declaredInvalid: ch.declaredInvalid,
      sourceRow: ch.sourceRow,
      hasRect: false,
    }
  })

  const zeroItems = allItems.filter(it => it.weight === 0)
  const outsideList = allItems.filter(it => it.weight === 0 || !it.hasRect || it.share < 0.012 || it.w < 36 || it.h < 22)
  return {
    viewW,
    viewH,
    bounds: [0, 0, viewW, viewH],
    total,
    rootTotal: model.total,
    current: { id: current.id, label: current.label, virtual: Boolean(current.virtual), isLeaf: current.isLeaf },
    pathIds: ids.slice(),
    breadcrumbs: crumbs,
    pathLabel: labels.join(' / '),
    isRootView: ids.length === 0,
    items: allItems.filter(it => it.hasRect),
    allItems,
    outsideList,
    zeroItems,
  }
}

function truncateToUnits(text, maxUnits) {
  const raw = String(text ?? '')
  if (approxUnits(raw) <= maxUnits) return raw
  let units = 0
  let out = ''
  for (const ch of raw) {
    const u = ch.codePointAt(0) > 0x2e00 ? 1.85 : 1.0
    if (units + u > Math.max(1, maxUnits - 1)) break
    units += u
    out += ch
  }
  return `${out}…`
}
