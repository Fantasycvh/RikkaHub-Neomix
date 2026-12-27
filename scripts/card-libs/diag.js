import SYMBOLS from 'rikka:symbols'
import {resolveCircuit} from './circuit-core.js'
import {resolveCD} from './cd-core.js'
import {compileQuantum} from './quantum-core.js'
import {formatInputs} from '@microsoft/quantum-viz.js/lib/formatters/inputFormatter.js'
import {formatGates} from '@microsoft/quantum-viz.js/lib/formatters/gateFormatter.js'
import {formatRegisters} from '@microsoft/quantum-viz.js/lib/formatters/registerFormatter.js'
import {
  processOperations,
  _opToMetadata,
  _splitTargetsY,
  _fillMetadataX,
} from '@microsoft/quantum-viz.js/lib/process.js'
import {style as qvizStyle} from '@microsoft/quantum-viz.js/lib/styles.js'
import {
  minGateWidth,
  regLineStart,
  leftPadding,
  startX,
} from '@microsoft/quantum-viz.js/lib/constants.js'
import {GateType} from '@microsoft/quantum-viz.js/lib/metadata.js'
import {RegisterType} from '@microsoft/quantum-viz.js/lib/register.js'

const NS = 'http://www.w3.org/2000/svg'
const INK = 'var(--md-on-surface,currentColor)'
const BG = 'var(--rikka-background,var(--md-surface-container-low,#fff))'
const OFFSETS = {
  n: [-50, -100], ne: [0, -100], e: [0, -50], se: [0, 0],
  s: [-50, 0], sw: [-100, 0], w: [-100, -50], nw: [-100, -100], center: [-50, -50],
}
const SVG_ANCHOR = {
  n: ['middle', 'hanging'], s: ['middle', 'auto'],
  e: ['end', 'central'], w: ['start', 'central'],
  ne: ['end', 'hanging'], nw: ['start', 'hanging'],
  se: ['end', 'auto'], sw: ['start', 'auto'],
  center: ['middle', 'central'],
}

let serial = 0
const quantumViews = new Map()

function el(target) {
  const node = typeof target === 'string' ? document.querySelector(target) : target
  if (!node) throw new Error('Missing diagram container')
  return node
}

function svgEl(tag, attrs = {}) {
  const node = document.createElementNS(NS, tag)
  for (const [k, v] of Object.entries(attrs)) {
    if (v != null) node.setAttribute(k, String(v))
  }
  return node
}

function addHtmlLabel(frame, px, py, width, height, text, tex, anchor = 'center', opts = {}) {
  const [ox, oy] = OFFSETS[anchor] ?? OFFSETS.center
  const span = document.createElement('span')
  span.style.cssText = 'position:absolute;pointer-events:none;white-space:nowrap;font-size:13px;line-height:1.15'
  if (opts.bg) {
    span.style.background = BG
    span.style.padding = '1px 3px'
    span.style.borderRadius = '3px'
  }
  span.style.left = (px / width * 100) + '%'
  span.style.top = (py / height * 100) + '%'
  span.style.transform = `translate(${ox}%,${oy}%)`
  span.style.color = opts.color ?? INK
  if (tex && globalThis.katex?.render) {
    try {
      globalThis.katex.render(String(text), span, {throwOnError: false, trust: false})
    } catch {
      span.textContent = String(text)
    }
  } else {
    span.textContent = String(text)
    if (tex) span.title = 'KaTeX unavailable'
  }
  frame.appendChild(span)
  return span
}

function renderWireWithHops(seg, toPx, grid) {
  const [x1, y1] = toPx(seg.x1, seg.y1)
  const [x2, y2] = toPx(seg.x2, seg.y2)
  const attrs = {
    stroke: seg.color ?? INK,
    'stroke-width': 1.8,
    'stroke-linecap': 'round',
    fill: 'none',
    'stroke-dasharray': seg.dashed ? '5 4' : null,
  }
  if (!seg.hops || seg.hops.length === 0) {
    return svgEl('line', {x1, y1, x2, y2, ...attrs})
  }
  const r = Math.min(7, grid * 0.16)
  const y = y1
  let d = `M${x1} ${y}`
  for (const hx of seg.hops) {
    const [cx] = toPx(hx, seg.y1)
    const left = Math.max(x1, cx - r)
    const right = Math.min(x2, cx + r)
    const rx = Math.max(2, (right - left) / 2)
    d += ` L${left} ${y} A${rx} ${rx} 0 0 1 ${right} ${y}`
  }
  d += ` L${x2} ${y}`
  return svgEl('path', {d, 'data-jump': '1', ...attrs})
}

function circuit(target, spec) {
  const host = el(target)
  const model = resolveCircuit(spec, SYMBOLS)
  const {width, height, toPx} = model
  const frame = document.createElement('div')
  frame.style.cssText = `position:relative;width:100%;max-width:${Math.max(width, 320)}px;margin:0 auto;color:${INK}`
  const svg = svgEl('svg', {
    viewBox: `0 0 ${width} ${height}`,
    style: 'display:block;width:100%;height:auto;max-width:100%;overflow:visible',
    'stroke-linejoin': 'round',
    'stroke-linecap': 'round',
  })

  const gWires = svgEl('g', {'data-layer': 'wires'})
  for (const seg of model.segments) gWires.appendChild(renderWireWithHops(seg, toPx, model.grid))
  svg.appendChild(gWires)

  const gParts = svgEl('g', {'data-layer': 'components'})
  for (const comp of model.components) {
    const grp = svgEl('g', {'data-id': comp.id, 'data-type': comp.canonicalType})
    for (const p of comp.paths) {
      const d = p.pts.map((pt, i) => {
        const [px, py] = toPx(pt[0], pt[1])
        return `${i === 0 ? 'M' : 'L'}${px} ${py}`
      }).join(' ')
      grp.appendChild(svgEl('path', {
        d: p.fill ? d + ' Z' : d,
        stroke: INK,
        'stroke-width': p.fill ? 1 : 1.8,
        fill: p.fill ? INK : 'none',
      }))
    }
    for (const c of comp.circles) {
      const [cx, cy] = toPx(c.cx, c.cy)
      grp.appendChild(svgEl('circle', {
        cx, cy, r: Math.round(c.r * model.grid * 100) / 100,
        stroke: INK,
        'stroke-width': 1.8,
        fill: c.fill ? INK : 'none',
      }))
    }
    for (const g of comp.glyphs) {
      const [gx, gy] = toPx(g.x, g.y)
      const txt = svgEl('text', {
        x: gx, y: gy, fill: INK,
        'font-size': g.size,
        'font-family': 'sans-serif',
        'font-weight': '600',
        'text-anchor': 'middle',
        'dominant-baseline': 'central',
      })
      txt.textContent = g.text
      grp.appendChild(txt)
    }
    gParts.appendChild(grp)
  }
  svg.appendChild(gParts)

  const gNodes = svgEl('g', {'data-layer': 'nodes'})
  for (const d of model.dots) {
    const [dx, dy] = toPx(d.x, d.y)
    gNodes.appendChild(svgEl('circle', {cx: dx, cy: dy, r: 3.3, fill: INK, 'data-dot': '1'}))
  }
  for (const t of model.terminals) {
    const [tx, ty] = toPx(t.x, t.y)
    gNodes.appendChild(svgEl('circle', {
      cx: tx, cy: ty, r: 3.6, fill: BG, stroke: INK, 'stroke-width': 1.8, 'data-terminal': '1',
    }))
  }
  svg.appendChild(gNodes)

  const gLabels = svgEl('g', {'data-layer': 'labels'})
  svg.appendChild(gLabels)
  frame.appendChild(svg)

  for (const l of model.labels) {
    const [lx, ly] = toPx(l.x, l.y)
    if (l.tex) {
      const overlayAnchor = model.anchorTextMap[l.anchor] ?? l.anchor
      addHtmlLabel(frame, lx, ly, width, height, l.text, true, overlayAnchor)
    } else {
      const [ta, bl] = SVG_ANCHOR[l.anchor] ?? SVG_ANCHOR.center
      const txt = svgEl('text', {
        x: lx, y: ly, fill: INK,
        'font-size': l.kind === 'value' ? 11.5 : 12.5,
        'font-family': 'sans-serif',
        'text-anchor': ta,
        'dominant-baseline': bl,
      })
      txt.textContent = l.text
      gLabels.appendChild(txt)
    }
  }

  quantumViews.delete(host)
  host.replaceChildren(frame)
  return svg
}

function quadPoint(p0, c, p2, t) {
  const u = 1 - t
  return [u * u * p0[0] + 2 * u * t * c[0] + t * t * p2[0], u * u * p0[1] + 2 * u * t * c[1] + t * t * p2[1]]
}

function offsetCurveD(a, offsetPx) {
  const dx = a.p2[0] - a.p0[0], dy = a.p2[1] - a.p0[1]
  const len = Math.hypot(dx, dy) || 1
  const nx = (dy / len) * offsetPx, ny = (-dx / len) * offsetPx
  const x0 = a.p0[0] + nx, y0 = a.p0[1] + ny
  const x2 = a.p2[0] + nx, y2 = a.p2[1] + ny
  if (!a.curved) return `M${x0} ${y0} L${x2} ${y2}`
  return `M${x0} ${y0} Q${a.ctrl[0] + nx} ${a.ctrl[1] + ny} ${x2} ${y2}`
}

function chevronD(tip, dir, size, wingSpread = 0.55, side = 'both') {
  const [ux, uy] = dir
  const nx = -uy, ny = ux
  const bx = tip[0] - ux * size, by = tip[1] - uy * size
  const w = size * wingSpread
  const top = `${bx + nx * w} ${by + ny * w}`
  const bot = `${bx - nx * w} ${by - ny * w}`
  if (side === 'left') return `M${tip[0]} ${tip[1]} L${bx + uy * w} ${by - ux * w}`
  return `M${top} L${tip[0]} ${tip[1]} L${bot}`
}

function cd(target, spec) {
  const host = el(target)
  const model = resolveCD(spec)
  const {width, height} = model
  const frame = document.createElement('div')
  frame.style.cssText = `position:relative;width:100%;max-width:${Math.max(width, 320)}px;margin:0 auto;color:${INK}`
  const svg = svgEl('svg', {
    viewBox: `0 0 ${width} ${height}`,
    style: 'display:block;width:100%;height:auto;max-width:100%;overflow:visible',
    'stroke-linecap': 'round',
    'stroke-linejoin': 'round',
  })

  for (const a of model.arrows) {
    const stroke = a.color ?? INK
    const dash = a.dashed ? '6 4' : (a.dotted ? '2 3.5' : null)
    const grp = svgEl('g', {'data-cd-arrow': '1'})

    if (a.shape === 'equal' || a.shape === 'two') {
      const gap = a.shape === 'two' ? 2.5 : 2.1
      const endStop = a.shape === 'two' ? 3 : 0
      const trimmed = endStop ? {
        ...a,
        p2: [a.p2[0] - a.endDir[0] * endStop, a.p2[1] - a.endDir[1] * endStop],
      } : a
      for (const s of [-gap, gap]) {
        grp.appendChild(svgEl('path', {
          d: offsetCurveD(trimmed, s),
          stroke, 'stroke-width': 1.4, fill: 'none', 'stroke-dasharray': dash,
        }))
      }
      if (a.shape === 'two' && a.head !== 'none') {
        grp.appendChild(svgEl('path', {
          d: chevronD(a.p2, a.endDir, 8.5, 0.72),
          stroke, 'stroke-width': 1.6, fill: 'none',
        }))
      }
    } else {
      const startPt = a.tail === 'hook'
        ? (a.curved ? quadPoint(a.p0, a.ctrl, a.p2, 0.04) : [a.p0[0] + a.startDir[0] * 4, a.p0[1] + a.startDir[1] * 4])
        : a.p0
      const d = a.curved
        ? `M${startPt[0]} ${startPt[1]} Q${a.ctrl[0]} ${a.ctrl[1]} ${a.p2[0]} ${a.p2[1]}`
        : `M${startPt[0]} ${startPt[1]} L${a.p2[0]} ${a.p2[1]}`
      grp.appendChild(svgEl('path', {
        d, stroke, 'stroke-width': 1.6, fill: 'none', 'stroke-dasharray': dash,
      }))
      if (a.head === 'normal') {
        grp.appendChild(svgEl('path', {
          d: chevronD(a.p2, a.endDir, 7.2, 0.62),
          stroke, 'stroke-width': 1.6, fill: 'none',
        }))
      } else if (a.head === 'epi') {
        grp.appendChild(svgEl('path', {
          d: chevronD(a.p2, a.endDir, 7, 0.62),
          stroke, 'stroke-width': 1.6, fill: 'none',
        }))
        const backTip = [a.p2[0] - a.endDir[0] * 5, a.p2[1] - a.endDir[1] * 5]
        grp.appendChild(svgEl('path', {
          d: chevronD(backTip, a.endDir, 7, 0.62),
          stroke, 'stroke-width': 1.6, fill: 'none',
        }))
      } else if (a.head === 'hook') {
        grp.appendChild(svgEl('path', {
          d: chevronD(a.p2, a.endDir, 7.5, 0.72, 'left'),
          stroke, 'stroke-width': 1.6, fill: 'none',
        }))
      }
    }

    if (a.tail === 'hook') {
      const [ux, uy] = a.startDir
      const nx = uy, ny = -ux
      const r = 3.4
      const sx = a.p0[0] + ux * r, sy = a.p0[1] + uy * r
      const ex = sx + nx * r * 2, ey = sy + ny * r * 2
      grp.appendChild(svgEl('path', {
        d: `M${sx} ${sy} A${r} ${r} 0 1 1 ${ex} ${ey}`,
        stroke, 'stroke-width': 1.5, fill: 'none',
      }))
    } else if (a.tail === 'maps') {
      const [ux, uy] = a.startDir
      const nx = -uy * 4.5, ny = ux * 4.5
      grp.appendChild(svgEl('line', {
        x1: a.p0[0] - nx, y1: a.p0[1] - ny, x2: a.p0[0] + nx, y2: a.p0[1] + ny,
        stroke, 'stroke-width': 1.6,
      }))
    } else if (a.tail === 'mono') {
      grp.appendChild(svgEl('path', {
        d: chevronD([a.p0[0] + a.startDir[0] * 5, a.p0[1] + a.startDir[1] * 5], a.startDir, 6, 0.65),
        stroke, 'stroke-width': 1.5, fill: 'none',
      }))
    }
    svg.appendChild(grp)
  }

  frame.appendChild(svg)
  for (const cell of model.cells) {
    addHtmlLabel(frame, cell.x, cell.y, width, height, cell.text, cell.isTex, 'center')
  }
  for (const a of model.arrows) {
    if (a.label) {
      addHtmlLabel(frame, a.label.x, a.label.y, width, height, a.label.text, a.label.tex, 'center', {
        bg: a.label.center, color: a.color ?? INK,
      })
    }
  }

  quantumViews.delete(host)
  host.replaceChildren(frame)
  return svg
}

function scopeQvizCss(rawCss, scopeSelector) {
  return rawCss.replace(/([^{}]+)\{([^{}]*)\}/g, (_, selectors, body) => {
    const scoped = selectors.split(',').map(s => {
      const t = s.trim()
      if (!t) return ''
      if (t.startsWith('.qviz')) return `${scopeSelector}${t.slice(5)}`
      return `${scopeSelector} ${t}`
    }).filter(Boolean).join(', ')
    return `${scoped} {${body}}`
  })
}

function readQuantumPalette(host) {
  const dark = document.documentElement.dataset.theme === 'dark'
  const cs = getComputedStyle(host)
  const rootCs = getComputedStyle(document.documentElement)
  const ink = cs.color || (dark ? '#EEEEEF' : '#1A1C1E')
  const bg = rootCs.getPropertyValue('--rikka-background').trim()
    || rootCs.getPropertyValue('--md-surface-container-low').trim()
    || (dark ? '#15171B' : '#FFFFFF')
  const key = `${dark ? 'dark' : 'light'}|${ink}|${bg}`
  return {
    key,
    config: {
      lineStroke: ink,
      lineWidth: 1.5,
      textColour: ink,
      unitary: dark ? '#1F3A52' : '#DCEEFB',
      oplus: bg,
      measure: dark ? '#4A3B16' : '#FDE8B0',
      classicalUnknown: dark ? '#2A2D33' : '#E5E5E5',
      classicalZero: dark ? '#FF8A80' : '#C40000',
      classicalOne: dark ? '#82B1FF' : '#4059BD',
      classicalZeroText: dark ? '#15171B' : '#FFFFFF',
      classicalOneText: dark ? '#15171B' : '#FFFFFF',
    },
  }
}

function processExplicitTimeOps(operations, registers, alignedCols) {
  const numCols = alignedCols[0]?.length ?? 0
  if (operations.length === 0 || numCols === 0) return {metadataList: [], svgWidth: startX}
  const columnsWidths = new Array(numCols).fill(minGateWidth)
  const classicalRegs = []
  for (let q = 0; q < alignedCols.length; q++) {
    for (let col = 0; col < numCols; col++) {
      const idx = alignedCols[q][col]
      if (idx != null && operations[idx].isMeasurement) {
        for (const reg of operations[idx].targets) {
          if (reg.type === RegisterType.Classical) classicalRegs.push([col, reg])
        }
      }
    }
  }
  const visited = new Set()
  const opsMetadata = alignedCols.map(regOps =>
    regOps.map((opIdx, col) => {
      let op = null
      if (opIdx != null && !visited.has(opIdx)) {
        op = operations[opIdx]
        visited.add(opIdx)
      }
      const meta = _opToMetadata(op, registers)
      if (op != null && (meta.type === GateType.Unitary || meta.type === GateType.ControlledUnitary)) {
        const clsY = classicalRegs
          .filter(([c]) => c <= col)
          .map(([, reg]) => registers[reg.qId].children[reg.cId].y)
        meta.targetsY = _splitTargetsY(op.targets, clsY, registers)
      }
      if (meta.width > columnsWidths[col]) columnsWidths[col] = meta.width
      return meta
    }),
  )
  const endX = _fillMetadataX(opsMetadata, columnsWidths)
  const metadataList = []
  for (let col = 0; col < numCols; col++) {
    for (let q = 0; q < opsMetadata.length; q++) {
      const m = opsMetadata[q][col]
      if (m && m.type !== GateType.Invalid) metadataList.push(m)
    }
  }
  return {metadataList, svgWidth: endX}
}

function quantum(target, spec) {
  const host = el(target)
  const compiled = compileQuantum(spec)
  const {qubits, qubitLabels, operations, hasExplicitTime, alignedCols} = compiled
  const {qubitWires, registers, svgHeight} = formatInputs(qubits)
  const {metadataList, svgWidth} = hasExplicitTime
    ? processExplicitTimeOps(operations, registers, alignedCols)
    : processOperations(operations, registers)
  const formattedGates = formatGates(metadataList)
  const measureGates = metadataList.filter(m => m.type === GateType.Measure)
  const formattedRegs = formatRegisters(registers, measureGates, svgWidth)

  // Replace default "|0⟩" labels with right-aligned user labels and adjust minX if wide.
  const maxChars = Math.max(...qubitLabels.map(s => s.length))
  const labelSpace = Math.max(48, maxChars * 10 + 18)
  const minX = Math.min(0, regLineStart - 10 - labelSpace)
  const textEls = [...qubitWires.querySelectorAll('text')]
  textEls.forEach((node, idx) => {
    node.textContent = qubitLabels[idx] ?? '|0⟩'
    node.setAttribute('x', String(regLineStart - 10))
    node.setAttribute('text-anchor', 'end')
    node.style.textAnchor = 'end'
  })
  for (const node of formattedRegs.querySelectorAll('text')) {
    node.setAttribute('x', String(regLineStart + 4))
    node.setAttribute('text-anchor', 'start')
    node.style.textAnchor = 'start'
  }

  const totalWidth = Math.max(120, Math.ceil(svgWidth - minX + leftPadding))
  const totalHeight = Math.max(72, Math.ceil(svgHeight))
  const scope = 'rikka-qviz-' + (++serial)
  const palette = readQuantumPalette(host)

  const svg = svgEl('svg', {
    id: scope,
    class: 'qviz',
    'data-qviz': scope,
    viewBox: `${minX} 0 ${totalWidth} ${totalHeight}`,
    role: 'img',
    'aria-label': `Quantum circuit (${qubits.length} qubits)`,
  })
  const minW = totalWidth > 560 ? `min-width:${Math.round(totalWidth * 0.65)}px;` : ''
  svg.style.cssText = `display:block;width:100%;height:auto;max-width:${Math.max(totalWidth, 320)}px;${minW}`

  const styleEl = document.createElementNS(NS, 'style')
  styleEl.textContent = scopeQvizCss(qvizStyle(palette.config), `[data-qviz="${scope}"]`)
  svg.appendChild(styleEl)
  svg.appendChild(qubitWires)
  svg.appendChild(formattedRegs)
  svg.appendChild(formattedGates)

  const wrap = document.createElement('div')
  wrap.style.cssText = 'width:100%;overflow-x:auto'
  wrap.appendChild(svg)

  host.replaceChildren(wrap)
  quantumViews.set(host, {svg, styleEl, scope, paletteKey: palette.key})
  return svg
}

window.addEventListener('rikka-theme-change', () => {
  for (const [host, entry] of quantumViews) {
    if (!host.isConnected || !host.contains(entry.svg)) {
      quantumViews.delete(host)
      continue
    }
    const next = readQuantumPalette(host)
    if (next.key === entry.paletteKey) continue
    entry.styleEl.textContent = scopeQvizCss(qvizStyle(next.config), `[data-qviz="${entry.scope}"]`)
    entry.paletteKey = next.key
  }
})

function destroy(target) {
  const host = el(target)
  quantumViews.delete(host)
  host.replaceChildren()
}

globalThis.RikkaDiag = {circuit, cd, quantum, destroy}
