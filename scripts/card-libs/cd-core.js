const finite = (v, name) => {
  if (typeof v !== 'number' || !Number.isFinite(v)) throw new RangeError(`Expected finite ${name}`)
  return v
}

function estimateTextSize(raw, isTex) {
  let s = String(raw ?? '')
  if (isTex) {
    s = s.replace(/\\[a-zA-Z]+/g, 'm').replace(/[{}_^$]/g, '')
  }
  const len = Math.max(1, s.trim().length)
  return {w: Math.max(24, Math.min(220, len * 8.5 + 10)), h: 24}
}

function rectHit(cx, cy, hw, hh, ux, uy) {
  if (Math.abs(ux) < 1e-9 && Math.abs(uy) < 1e-9) return [cx, cy]
  const tx = Math.abs(ux) > 1e-9 ? hw / Math.abs(ux) : Infinity
  const ty = Math.abs(uy) > 1e-9 ? hh / Math.abs(uy) : Infinity
  const t = Math.min(tx, ty)
  return [cx + ux * t, cy + uy * t]
}

const r2 = n => Math.round(n * 100) / 100

export function resolveCD(spec) {
  if (!spec || typeof spec !== 'object') throw new TypeError('CD spec must be an object')
  if (!Array.isArray(spec.cells) || spec.cells.length === 0) throw new RangeError('CD requires at least one cell')

  const cells = []
  const byCoord = new Map()
  const byId = new Map()

  for (const [idx, raw] of spec.cells.entries()) {
    if (!raw || typeof raw !== 'object') throw new TypeError(`Invalid cell at ${idx}`)
    const c = finite(raw.c, 'cell.c')
    const r = finite(raw.r, 'cell.r')
    if (!Number.isInteger(c) || !Number.isInteger(r)) throw new RangeError('Cell c/r must be integers')
    const key = `${c},${r}`
    if (byCoord.has(key)) throw new Error(`Duplicate cell at (${c},${r})`)
    const text = raw.tex != null ? String(raw.tex) : String(raw.text ?? raw.label ?? '')
    const isTex = raw.tex != null
    const sz = estimateTextSize(text, isTex)
    const cell = {
      c, r, id: raw.id != null ? String(raw.id) : null,
      text, isTex, w: Math.max(32, sz.w + 8), h: Math.max(28, sz.h + 4),
    }
    cells.push(cell)
    byCoord.set(key, cell)
    if (cell.id) {
      if (byId.has(cell.id)) throw new Error(`Duplicate cell id: ${cell.id}`)
      byId.set(cell.id, cell)
    }
  }

  const colVals = [...new Set(cells.map(x => x.c))].sort((a, b) => a - b)
  const rowVals = [...new Set(cells.map(x => x.r))].sort((a, b) => a - b)
  const colIdx = new Map(colVals.map((v, i) => [v, i]))
  const rowIdx = new Map(rowVals.map((v, i) => [v, i]))

  const colW = colVals.map(c => Math.max(...cells.filter(x => x.c === c).map(x => x.w)))
  const rowH = rowVals.map(r => Math.max(...cells.filter(x => x.r === r).map(x => x.h)))
  const colGap = new Array(Math.max(0, colVals.length - 1)).fill(spec.colGap ?? 108)
  const rowGap = new Array(Math.max(0, rowVals.length - 1)).fill(spec.rowGap ?? 80)

  const resolveRef = ref => {
    if (typeof ref === 'string') {
      const hit = byId.get(ref)
      if (!hit) throw new Error(`Unknown cell id: ${ref}`)
      return hit
    }
    if (Array.isArray(ref) && ref.length >= 2) {
      const hit = byCoord.get(`${finite(ref[0], 'from/to c')},${finite(ref[1], 'from/to r')}`)
      if (!hit) throw new Error(`No cell at (${ref[0]},${ref[1]})`)
      return hit
    }
    if (ref && typeof ref === 'object' && 'c' in ref && 'r' in ref) {
      const hit = byCoord.get(`${finite(ref.c, 'c')},${finite(ref.r, 'r')}`)
      if (!hit) throw new Error(`No cell at (${ref.c},${ref.r})`)
      return hit
    }
    throw new TypeError(`Invalid cell reference: ${JSON.stringify(ref)}`)
  }

  const rawArrows = spec.arrows ?? []
  const preArrows = rawArrows.map(a => {
    if (!a || typeof a !== 'object') throw new TypeError('Invalid arrow object')
    const from = resolveRef(a.from)
    const to = resolveRef(a.to)
    if (from === to) throw new RangeError('Self-loop arrows require distinct endpoints')
    const hasLabel = a.label != null && a.label !== ''
    const labelIsTex = a.tex !== undefined ? !!a.tex : true
    const lsz = hasLabel ? estimateTextSize(a.label, labelIsTex) : {w: 0, h: 0}
    const ci1 = colIdx.get(from.c), ci2 = colIdx.get(to.c)
    if (hasLabel && Math.abs(ci2 - ci1) >= 1 && rowIdx.get(from.r) === rowIdx.get(to.r)) {
      const lo = Math.min(ci1, ci2), hi = Math.max(ci1, ci2)
      const needed = (lsz.w + 36) / (hi - lo)
      for (let i = lo; i < hi; i++) colGap[i] = Math.max(colGap[i], needed)
    }
    return {raw: a, from, to, hasLabel, labelIsTex, lsz}
  })

  const padX = 36, padY = 30
  const colCenterX = []
  let cx = padX
  for (let i = 0; i < colVals.length; i++) {
    cx += colW[i] / 2
    colCenterX.push(cx)
    cx += colW[i] / 2 + (i < colGap.length ? colGap[i] : 0)
  }
  const rowCenterY = []
  let cy = padY
  for (let i = 0; i < rowVals.length; i++) {
    cy += rowH[i] / 2
    rowCenterY.push(cy)
    cy += rowH[i] / 2 + (i < rowGap.length ? rowGap[i] : 0)
  }

  for (const cell of cells) {
    cell.x = r2(colCenterX[colIdx.get(cell.c)])
    cell.y = r2(rowCenterY[rowIdx.get(cell.r)])
  }

  const arrows = preArrows.map(({raw, from, to, hasLabel, labelIsTex}) => {
    const dx = to.x - from.x, dy = to.y - from.y
    const dist = Math.hypot(dx, dy)
    const ux = dx / dist, uy = dy / dist
    // In screen y-down coords, left of from->to is (uy, -ux).
    const lx = uy, ly = -ux
    const shiftPx = finite(raw.shift ?? 0, 'shift') * 7
    const ax = from.x + lx * shiftPx, ay = from.y + ly * shiftPx
    const bx = to.x + lx * shiftPx, by = to.y + ly * shiftPx

    const bend = finite(raw.bend ?? raw.curve ?? 0, 'bend')
    const midX = (ax + bx) / 2, midY = (ay + by) / 2
    const ctrlUnclippedX = midX + lx * bend * dist
    const ctrlUnclippedY = midY + ly * bend * dist

    const t0 = [ctrlUnclippedX - ax, ctrlUnclippedY - ay]
    const t0Len = Math.hypot(t0[0], t0[1]) || 1
    const t1 = [ctrlUnclippedX - bx, ctrlUnclippedY - by]
    const t1Len = Math.hypot(t1[0], t1[1]) || 1

    const [p0x, p0y] = rectHit(ax, ay, from.w / 2 + 5, from.h / 2 + 5, t0[0] / t0Len, t0[1] / t0Len)
    const [p2x, p2y] = rectHit(bx, by, to.w / 2 + 5, to.h / 2 + 5, t1[0] / t1Len, t1[1] / t1Len)

    // Quadratic Bezier control point matching intended sagitta at t = 0.5.
    const sagittaX = midX + lx * (bend * dist * 0.5)
    const sagittaY = midY + ly * (bend * dist * 0.5)
    const cxPt = 2 * sagittaX - 0.5 * (p0x + p2x)
    const cyPt = 2 * sagittaY - 0.5 * (p0y + p2y)

    const shape = raw.shape ?? 'single'
    if (!['single', 'equal', 'two'].includes(shape)) throw new RangeError(`Unknown arrow shape: ${shape}`)
    const tail = raw.tail ?? (raw.hook === 'tail' ? 'hook' : 'none')
    const head = raw.head ?? (raw.hook === 'head' ? 'hook' : (shape === 'equal' ? 'none' : 'normal'))

    const pos = finite(raw.pos ?? 0.5, 'pos')
    const omt = 1 - pos
    const px = omt * omt * p0x + 2 * omt * pos * cxPt + pos * pos * p2x
    const py = omt * omt * p0y + 2 * omt * pos * cyPt + pos * pos * p2y
    const tx = 2 * omt * (cxPt - p0x) + 2 * pos * (p2x - cxPt)
    const ty = 2 * omt * (cyPt - p0y) + 2 * pos * (p2y - cyPt)
    const tLen = Math.hypot(tx, ty) || 1
    const tux = tx / tLen, tuy = ty / tLen
    const nlx = tuy, nly = -tux

    let sideSign = 1
    const side = raw.side ?? raw.labelPos
    if (side === 'center') sideSign = 0
    else if (side === 'right') sideSign = -1
    else if (side === 'left') sideSign = 1
    else if (bend < -1e-6) sideSign = -1

    const labelOffset = sideSign === 0 ? 0 : 13
    const labelAnchor = hasLabel ? {
      text: String(raw.label),
      tex: labelIsTex,
      x: r2(px + nlx * sideSign * labelOffset),
      y: r2(py + nly * sideSign * labelOffset),
      center: sideSign === 0,
    } : null

    const endTx = p2x - cxPt, endTy = p2y - cyPt
    const endLen = Math.hypot(endTx, endTy) || 1
    const startTx = cxPt - p0x, startTy = cyPt - p0y
    const startLen = Math.hypot(startTx, startTy) || 1

    return {
      p0: [r2(p0x), r2(p0y)],
      ctrl: [r2(cxPt), r2(cyPt)],
      p2: [r2(p2x), r2(p2y)],
      curved: Math.abs(bend) > 1e-6,
      bend,
      startDir: [startTx / startLen, startTy / startLen],
      endDir: [endTx / endLen, endTy / endLen],
      shape, tail, head,
      dashed: !!raw.dashed,
      dotted: !!raw.dotted,
      color: raw.color ?? null,
      label: labelAnchor,
    }
  })

  // Expand canvas bounds so outer bent curves & labels never clip.
  let minX = 0, minY = 0
  let maxX = cx + padX, maxY = cy + padY
  for (const a of arrows) {
    for (const [x, y] of [a.p0, a.ctrl, a.p2]) {
      minX = Math.min(minX, x - 26)
      minY = Math.min(minY, y - 22)
      maxX = Math.max(maxX, x + 26)
      maxY = Math.max(maxY, y + 22)
    }
    if (a.label) {
      minX = Math.min(minX, a.label.x - 30)
      minY = Math.min(minY, a.label.y - 16)
      maxX = Math.max(maxX, a.label.x + 30)
      maxY = Math.max(maxY, a.label.y + 16)
    }
  }
  const shiftX = minX < 0 ? -minX : 0
  const shiftY = minY < 0 ? -minY : 0
  if (shiftX || shiftY) {
    for (const cell of cells) { cell.x = r2(cell.x + shiftX); cell.y = r2(cell.y + shiftY) }
    for (const a of arrows) {
      a.p0 = [r2(a.p0[0] + shiftX), r2(a.p0[1] + shiftY)]
      a.ctrl = [r2(a.ctrl[0] + shiftX), r2(a.ctrl[1] + shiftY)]
      a.p2 = [r2(a.p2[0] + shiftX), r2(a.p2[1] + shiftY)]
      if (a.label) { a.label.x = r2(a.label.x + shiftX); a.label.y = r2(a.label.y + shiftY) }
    }
    maxX += shiftX
    maxY += shiftY
  }

  return {width: Math.ceil(maxX), height: Math.ceil(maxY), cells, arrows}
}
