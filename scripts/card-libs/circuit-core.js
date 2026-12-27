const EPS = 1e-6

export function finite(v, label = 'coordinate') {
  if (typeof v !== 'number' || !Number.isFinite(v)) {
    throw new RangeError(`Expected finite ${label}, got ${v}`)
  }
  return v
}

export function xy(p) {
  if (Array.isArray(p) && p.length >= 2) return [finite(p[0], 'x'), finite(p[1], 'y')]
  if (p && typeof p === 'object' && 'x' in p && 'y' in p) return [finite(p.x, 'x'), finite(p.y, 'y')]
  throw new TypeError(`Invalid point: ${JSON.stringify(p)}`)
}

export function normalizeRotate(r = 0) {
  finite(r, 'rotate')
  if (!Number.isInteger(r) || r % 90 !== 0) {
    throw new RangeError(`Component rotate must be a multiple of 90, got ${r}`)
  }
  return ((r % 360) + 360) % 360
}

export function normalizeMirror(m = false) {
  if (m === false || m == null || m === '') return ''
  if (m === true || m === 'x') return 'x'
  if (m === 'y') return 'y'
  if (m === 'xy') return 'xy'
  throw new RangeError(`Invalid mirror mode: ${m}`)
}

/**
 * Locked local-to-world transform order:
 * 1) mirror ('x'|'y'|'xy'), 2) rotate CCW in y-up coords (0|90|180|270), 3) translate by at.
 */
export function transformDir(dir, {rotate = 0, mirror = false} = {}) {
  const rot = normalizeRotate(rotate)
  const mir = normalizeMirror(mirror)
  let [x, y] = xy(dir)
  if (mir === 'x' || mir === 'xy') x = -x
  if (mir === 'y' || mir === 'xy') y = -y
  if (rot === 90) [x, y] = [-y, x]
  else if (rot === 180) [x, y] = [-x, -y]
  else if (rot === 270) [x, y] = [y, -x]
  return [Math.abs(x) < EPS ? 0 : x, Math.abs(y) < EPS ? 0 : y]
}

export function transformPoint(pt, {at = [0, 0], rotate = 0, mirror = false} = {}) {
  const [tx, ty] = xy(at)
  const [dx, dy] = transformDir(pt, {rotate, mirror})
  return [tx + dx, ty + dy]
}

const snap = v => Math.round(v * 1000) / 1000
const ptKey = (x, y) => `${Math.round(x * 1000)},${Math.round(y * 1000)}`

const ANCHOR_DIR = {
  n: [0, 1], s: [0, -1], e: [1, 0], w: [-1, 0],
  ne: [0.7, 0.7], nw: [-0.7, 0.7], se: [0.7, -0.7], sw: [-0.7, -0.7],
}
const TEXT_ANCHOR_FOR_POS = {
  n: 's', s: 'n', e: 'w', w: 'e', ne: 'sw', nw: 'se', se: 'nw', sw: 'ne',
}

function chooseLabelSides(comp, symPins) {
  if (comp.labelPos) {
    if (!ANCHOR_DIR[comp.labelPos]) throw new RangeError(`Invalid labelPos: ${comp.labelPos}`)
    const opp = {n: 's', s: 'n', e: 'w', w: 'e', ne: 'sw', nw: 'se', se: 'nw', sw: 'ne'}[comp.labelPos]
    return [comp.labelPos, opp]
  }
  const used = new Set()
  for (const p of Object.values(symPins)) {
    const [dx, dy] = p.dir
    if (dx > 0.5) used.add('e')
    if (dx < -0.5) used.add('w')
    if (dy > 0.5) used.add('n')
    if (dy < -0.5) used.add('s')
  }
  // Supply rails & ground have obvious single free ends.
  if (comp.canonicalType === 'gnd') return ['s', 's']
  if (comp.canonicalType === 'vcc') return ['n', 'n']
  // Op-amps with power pins keep labels off vertical power wires.
  if (comp.canonicalType === 'opamp_pwr') return ['ne', 'se']
  const order = ['n', 'e', 's', 'w']
  const free = order.filter(s => !used.has(s))
  if (free.length >= 2) return [free[0], free[1]]
  if (free.length === 1) return [free[0], free[0]]
  return ['ne', 'se']
}

function labelPlacement(bbox, side, stackOffset = 0) {
  const cx = (bbox.minX + bbox.maxX) / 2
  const cy = (bbox.minY + bbox.maxY) / 2
  const gap = 0.2 + stackOffset
  switch (side) {
    case 'n': return {x: cx, y: bbox.maxY + gap, anchor: 's'}
    case 's': return {x: cx, y: bbox.minY - gap, anchor: 'n'}
    case 'e': return {x: bbox.maxX + gap, y: cy + (stackOffset ? -stackOffset * 0.5 : 0), anchor: 'w'}
    case 'w': return {x: bbox.minX - gap, y: cy + (stackOffset ? -stackOffset * 0.5 : 0), anchor: 'e'}
    case 'ne': return {x: bbox.maxX + 0.12, y: bbox.maxY + 0.14 + stackOffset, anchor: 'sw'}
    case 'nw': return {x: bbox.minX - 0.12, y: bbox.maxY + 0.14 + stackOffset, anchor: 'se'}
    case 'se': return {x: bbox.maxX + 0.12, y: bbox.minY - 0.14 - stackOffset, anchor: 'nw'}
    case 'sw': return {x: bbox.minX - 0.12, y: bbox.minY - 0.14 - stackOffset, anchor: 'ne'}
    default: return {x: cx, y: bbox.maxY + gap, anchor: 's'}
  }
}

function resolveType(rawType, style, power, symbolTable) {
  const {symbols, typeAliases} = symbolTable
  let canonical = typeAliases[rawType] ?? rawType
  if (style === 'ansi') {
    if (canonical === 'resistor') canonical = 'resistor_ansi'
    else if (canonical === 'potentiometer') canonical = 'potentiometer_ansi'
  }
  if (power && canonical === 'opamp') canonical = 'opamp_pwr'
  const sym = symbols[canonical]
  if (!sym) throw new Error(`Unknown circuit component type: ${rawType}`)
  return {canonical, sym}
}

function resolveEndpoint(ep, compMap) {
  if (typeof ep === 'string') {
    const idx = ep.indexOf('.')
    if (idx <= 0 || idx === ep.length - 1) throw new Error(`Invalid pin reference: ${ep}`)
    const id = ep.slice(0, idx)
    const pinRaw = ep.slice(idx + 1)
    const comp = compMap.get(id)
    if (!comp) throw new Error(`Unknown component id in wire: ${id}`)
    const pinName = comp.aliases[pinRaw] ?? pinRaw
    const pin = comp.pins[pinName]
    if (!pin) throw new Error(`Unknown pin '${pinRaw}' on component '${id}' (${comp.canonicalType})`)
    return {x: pin.x, y: pin.y, dir: pin.dir, isPin: true}
  }
  const [x, y] = xy(ep)
  return {x: snap(x), y: snap(y), dir: null, isPin: false}
}

function pointHitsInteriorBox(pt, boxes) {
  const [x, y] = pt
  return boxes.some(b => x > b.minX + 0.05 && x < b.maxX - 0.05 && y > b.minY + 0.05 && y < b.maxY - 0.05)
}

function orthogonalizePair(a, b, bend, boxes) {
  const ax = snap(a.x), ay = snap(a.y), bx = snap(b.x), by = snap(b.y)
  if (Math.abs(ax - bx) < EPS && Math.abs(ay - by) < EPS) return []
  if (Math.abs(ax - bx) < EPS || Math.abs(ay - by) < EPS) return [[[ax, ay], [bx, by]]]
  let mode = bend
  if (mode !== 'hv' && mode !== 'vh') {
    if (a.dir) mode = Math.abs(a.dir[0]) > 0.5 ? 'hv' : 'vh'
    else if (b.dir) mode = Math.abs(b.dir[0]) > 0.5 ? 'vh' : 'hv'
    else {
      const hvClear = !pointHitsInteriorBox([bx, ay], boxes)
      const vhClear = !pointHitsInteriorBox([ax, by], boxes)
      mode = !hvClear && vhClear ? 'vh' : 'hv'
    }
  }
  const elbow = mode === 'hv' ? [bx, ay] : [ax, by]
  return [[[ax, ay], elbow], [elbow, [bx, by]]]
}

function isHoriz(s) {
  return Math.abs(s.y1 - s.y2) < EPS && Math.abs(s.x1 - s.x2) > EPS
}
function isVert(s) {
  return Math.abs(s.x1 - s.x2) < EPS && Math.abs(s.y1 - s.y2) > EPS
}

function splitSegmentsAtVertices(rawSegs, vertexPoints, dotKeys) {
  const out = []
  for (const seg of rawSegs) {
    const h = isHoriz(seg), v = isVert(seg)
    if (!h && !v) {
      out.push(seg)
      continue
    }
    const cuts = []
    if (h) {
      const minX = Math.min(seg.x1, seg.x2), maxX = Math.max(seg.x1, seg.x2)
      for (const vp of vertexPoints) {
        if (Math.abs(vp.y - seg.y1) < EPS && vp.x > minX + 1e-4 && vp.x < maxX - 1e-4) {
          cuts.push(vp.x)
          dotKeys.add(ptKey(vp.x, seg.y1))
        }
      }
      cuts.sort((a, b) => a - b)
      const xs = [minX, ...cuts.filter((c, i) => i === 0 || Math.abs(c - cuts[i - 1]) > 1e-4), maxX]
      for (let i = 0; i < xs.length - 1; i++) {
        out.push({...seg, x1: snap(xs[i]), y1: snap(seg.y1), x2: snap(xs[i + 1]), y2: snap(seg.y1)})
      }
    } else {
      const minY = Math.min(seg.y1, seg.y2), maxY = Math.max(seg.y1, seg.y2)
      for (const vp of vertexPoints) {
        if (Math.abs(vp.x - seg.x1) < EPS && vp.y > minY + 1e-4 && vp.y < maxY - 1e-4) {
          cuts.push(vp.y)
          dotKeys.add(ptKey(seg.x1, vp.y))
        }
      }
      cuts.sort((a, b) => a - b)
      const ys = [minY, ...cuts.filter((c, i) => i === 0 || Math.abs(c - cuts[i - 1]) > 1e-4), maxY]
      for (let i = 0; i < ys.length - 1; i++) {
        out.push({...seg, x1: snap(seg.x1), y1: snap(ys[i]), x2: snap(seg.x1), y2: snap(ys[i + 1])})
      }
    }
  }
  return out
}

export function resolveCircuit(spec, symbolTable) {
  if (!spec || typeof spec !== 'object') throw new TypeError('Circuit spec must be an object')
  const defaultStyle = spec.style === 'ansi' ? 'ansi' : 'iec'
  const grid = finite(spec.grid ?? 44, 'grid')
  if (grid <= 0) throw new RangeError('grid must be positive')

  const components = []
  const compMap = new Map()
  const pinPoints = []

  for (const [idx, raw] of (spec.components ?? []).entries()) {
    if (!raw || typeof raw !== 'object') throw new TypeError(`Invalid component at index ${idx}`)
    const id = raw.id != null ? String(raw.id) : `#${idx}`
    if (!id || compMap.has(id)) throw new Error(`Duplicate or empty component id: ${id}`)
    const at = xy(raw.at ?? [0, 0])
    const rotate = normalizeRotate(raw.rotate ?? 0)
    const mirror = normalizeMirror(raw.mirror ?? false)
    const style = raw.style ?? defaultStyle
    const {canonical, sym} = resolveType(String(raw.type), style, !!raw.power, symbolTable)
    const xf = {at, rotate, mirror}

    const paths = sym.paths.map(p => ({
      pts: p.pts.map(pt => transformPoint(pt, xf).map(snap)),
      fill: !!p.fill,
    }))
    const circles = sym.circles.map(c => {
      const [cx, cy] = transformPoint([c.cx, c.cy], xf)
      return {cx: snap(cx), cy: snap(cy), r: snap(c.r), fill: !!c.fill}
    })
    const glyphs = sym.glyphs.map(g => {
      const [gx, gy] = transformPoint([g.x, g.y], xf)
      return {text: g.text, x: snap(gx), y: snap(gy), size: g.size ?? 12}
    })

    const pins = {}
    for (const [name, p] of Object.entries(sym.pins)) {
      const [px, py] = transformPoint([p.x, p.y], xf)
      const dir = transformDir(p.dir, xf)
      pins[name] = {x: snap(px), y: snap(py), dir}
      pinPoints.push({x: snap(px), y: snap(py)})
    }

    const xs = [], ys = []
    for (const p of paths) for (const [x, y] of p.pts) { xs.push(x); ys.push(y) }
    for (const c of circles) { xs.push(c.cx - c.r, c.cx + c.r); ys.push(c.cy - c.r, c.cy + c.r) }
    const bbox = xs.length
      ? {minX: Math.min(...xs), minY: Math.min(...ys), maxX: Math.max(...xs), maxY: Math.max(...ys)}
      : {minX: at[0] - 0.3, minY: at[1] - 0.3, maxX: at[0] + 0.3, maxY: at[1] + 0.3}

    // Body bbox shrinks out lead stubs for wire-avoidance heuristics.
    const bodyBox = {
      minX: Math.min(at[0] - 0.45, ...circles.map(c => c.cx - c.r)),
      maxX: Math.max(at[0] + 0.45, ...circles.map(c => c.cx + c.r)),
      minY: Math.min(at[1] - 0.45, ...circles.map(c => c.cy - c.r)),
      maxY: Math.max(at[1] + 0.45, ...circles.map(c => c.cy + c.r)),
    }

    const labels = []
    const [primarySide, secondarySide] = chooseLabelSides({canonicalType: canonical, labelPos: raw.labelPos}, pins)
    if (raw.label != null && raw.label !== '') {
      const pos = labelPlacement(bbox, primarySide, 0)
      labels.push({text: String(raw.label), tex: !!raw.tex, ...pos, kind: 'label'})
    }
    if (raw.value != null && raw.value !== '') {
      const stack = primarySide === secondarySide && labels.length > 0 ? 0.36 : 0
      const pos = labelPlacement(bbox, secondarySide, stack)
      labels.push({text: String(raw.value), tex: !!raw.tex, ...pos, kind: 'value'})
    }

    const resolved = {
      id, type: raw.type, canonicalType: canonical, at, rotate, mirror,
      pins, aliases: sym.aliases, paths, circles, glyphs, bbox, bodyBox, labels,
    }
    components.push(resolved)
    compMap.set(id, resolved)
  }

  const bodyBoxes = components.map(c => c.bodyBox)
  const rawSegs = []
  const wireLabels = []

  for (const rawWire of spec.wires ?? []) {
    const wire = Array.isArray(rawWire) ? {points: rawWire} : rawWire
    if (!wire || !Array.isArray(wire.points) || wire.points.length < 2) {
      throw new Error('Wire must contain at least 2 points')
    }
    const pts = wire.points.map(p => resolveEndpoint(p, compMap))
    const segsBefore = rawSegs.length
    for (let i = 0; i < pts.length - 1; i++) {
      for (const [p, q] of orthogonalizePair(pts[i], pts[i + 1], wire.bend, bodyBoxes)) {
        rawSegs.push({
          x1: p[0], y1: p[1], x2: q[0], y2: q[1],
          dashed: !!wire.dashed, color: wire.color ?? null,
        })
      }
    }
    if (wire.label != null && rawSegs.length > segsBefore) {
      const midSeg = rawSegs[segsBefore + Math.floor((rawSegs.length - segsBefore) / 2)]
      wireLabels.push({
        text: String(wire.label), tex: !!wire.tex,
        x: snap((midSeg.x1 + midSeg.x2) / 2), y: snap((midSeg.y1 + midSeg.y2) / 2 + 0.16),
        anchor: 's', kind: 'wire',
      })
    }
  }

  // Deduplicate wire endpoints & explicit dots + component pins to discover T-junctions.
  const dotKeys = new Set()
  const explicitDots = [...(spec.dots ?? []), ...(spec.junctions ?? [])].map(xy)
  for (const [x, y] of explicitDots) dotKeys.add(ptKey(x, y))

  const vertexMap = new Map()
  const addVertex = (x, y) => {
    const k = ptKey(x, y)
    if (!vertexMap.has(k)) vertexMap.set(k, {x: snap(x), y: snap(y)})
  }
  for (const s of rawSegs) { addVertex(s.x1, s.y1); addVertex(s.x2, s.y2) }
  for (const p of pinPoints) addVertex(p.x, p.y)
  for (const [x, y] of explicitDots) addVertex(x, y)

  const segments = splitSegmentsAtVertices(rawSegs, [...vertexMap.values()], dotKeys)

  // Degree count at every grid vertex: each wire sub-segment contributes 1 per endpoint, each pin contributes 1.
  const degree = new Map()
  const bump = (x, y) => {
    const k = ptKey(x, y)
    degree.set(k, (degree.get(k) ?? 0) + 1)
  }
  for (const s of segments) { bump(s.x1, s.y1); bump(s.x2, s.y2) }
  for (const p of pinPoints) bump(p.x, p.y)
  for (const [k, deg] of degree.entries()) {
    if (deg >= 3) dotKeys.add(k)
  }

  // Non-connecting orthogonal crossings: strict interior intersections not in dotKeys.
  const horiz = segments.map((s, i) => ({s, i})).filter(({s}) => isHoriz(s))
  const vert = segments.map((s, i) => ({s, i})).filter(({s}) => isVert(s))
  const crossings = []
  for (const {s: hs, i: hi} of horiz) {
    const minX = Math.min(hs.x1, hs.x2), maxX = Math.max(hs.x1, hs.x2), hy = hs.y1
    const hops = []
    for (const {s: vs} of vert) {
      const vx = vs.x1, minY = Math.min(vs.y1, vs.y2), maxY = Math.max(vs.y1, vs.y2)
      if (vx > minX + 1e-4 && vx < maxX - 1e-4 && hy > minY + 1e-4 && hy < maxY - 1e-4) {
        if (!dotKeys.has(ptKey(vx, hy))) {
          hops.push(vx)
          crossings.push({x: snap(vx), y: snap(hy)})
        }
      }
    }
    hs.hops = hops.sort((a, b) => a - b)
  }

  const dots = [...dotKeys].map(k => {
    const [kx, ky] = k.split(',').map(Number)
    return {x: kx / 1000, y: ky / 1000}
  })

  const terminals = (spec.terminals ?? []).map(t => {
    const [x, y] = xy(t.at)
    const side = t.anchor ?? 'e'
    return {
      x: snap(x), y: snap(y),
      label: t.label != null ? String(t.label) : null,
      tex: !!t.tex,
      labelPos: {
        n: {x: snap(x), y: snap(y + 0.16), anchor: 's'},
        s: {x: snap(x), y: snap(y - 0.16), anchor: 'n'},
        e: {x: snap(x + 0.18), y: snap(y), anchor: 'w'},
        w: {x: snap(x - 0.18), y: snap(y), anchor: 'e'},
      }[side] ?? {x: snap(x + 0.18), y: snap(y), anchor: 'w'},
    }
  })

  const extraLabels = (spec.labels ?? []).map(l => {
    const [x, y] = xy(l.at)
    return {x: snap(x), y: snap(y), text: String(l.text ?? ''), tex: !!l.tex, anchor: l.anchor ?? 'center', kind: 'extra'}
  })

  const allLabels = [
    ...components.flatMap(c => c.labels),
    ...wireLabels,
    ...terminals.filter(t => t.label != null).map(t => ({text: t.label, tex: t.tex, ...t.labelPos, kind: 'terminal'})),
    ...extraLabels,
  ]

  // Compute bounding viewport in grid units.
  const bxs = [], bys = []
  for (const c of components) { bxs.push(c.bbox.minX, c.bbox.maxX); bys.push(c.bbox.minY, c.bbox.maxY) }
  for (const s of segments) { bxs.push(s.x1, s.x2); bys.push(s.y1, s.y2) }
  for (const t of terminals) { bxs.push(t.x - 0.2, t.x + 0.2); bys.push(t.y - 0.2, t.y + 0.2) }
  for (const l of allLabels) {
    const estW = Math.max(0.5, l.text.length * 0.19)
    if (l.anchor === 'w' || l.anchor === 'sw' || l.anchor === 'nw') { bxs.push(l.x, l.x + estW) }
    else if (l.anchor === 'e' || l.anchor === 'se' || l.anchor === 'ne') { bxs.push(l.x - estW, l.x) }
    else { bxs.push(l.x - estW / 2, l.x + estW / 2) }
    bys.push(l.y - 0.25, l.y + 0.25)
  }

  const minX = (bxs.length ? Math.min(...bxs) : -2) - 0.45
  const maxX = (bxs.length ? Math.max(...bxs) : 2) + 0.45
  const minY = (bys.length ? Math.min(...bys) : -2) - 0.45
  const maxY = (bys.length ? Math.max(...bys) : 2) + 0.45
  const width = Math.max(120, Math.ceil((maxX - minX) * grid))
  const height = Math.max(90, Math.ceil((maxY - minY) * grid))
  const toPx = (x, y) => [snap((x - minX) * grid), snap((maxY - y) * grid)]

  return {
    grid, width, height, bounds: [minX, minY, maxX, maxY], toPx,
    components, segments, dots, crossings, terminals, labels: allLabels,
    anchorTextMap: TEXT_ANCHOR_FOR_POS,
  }
}
