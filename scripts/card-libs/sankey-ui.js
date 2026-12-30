// RikkaEdu.sankey renderer (10B): exact band widths, node balance, original-row table and cycle exit.

import { formatFlowNumber, layoutSankey, truncateLabel } from './relation-core.js'
import { TREEMAP_PALETTE } from './treemap-core.js'
import { renderGraph } from './graph-ui.js'

function sankeyFallbackRows(spec) {
  const rawEdges = Array.isArray(spec?.edges) ? spec.edges : []
  const pairCount = new Map()
  for (const e of rawEdges) {
    const key = `${e?.from ?? ''}\u0000${e?.to ?? ''}`
    pairCount.set(key, (pairCount.get(key) || 0) + 1)
  }
  const specUnit = spec?.unit != null ? String(spec.unit) : ''
  return rawEdges.map((e, i) => {
    const w = Number(e?.weight)
    const notes = []
    if (w === 0) notes.push('Zero weight (kept in table)')
    if (pairCount.get(`${e?.from ?? ''}\u0000${e?.to ?? ''}`) > 1) notes.push('Parallel link (merged by endpoint id)')
    return [
      Number.isInteger(e?.sourceRow) && e.sourceRow >= 1 ? e.sourceRow : i + 1,
      e?.from != null ? String(e.from) : '',
      e?.to != null ? String(e.to) : '',
      e?.weight != null ? String(e.weight) : '',
      e?.unit != null ? String(e.unit) : specUnit,
      notes.join('; '),
    ]
  })
}

export function renderSankey(target, spec, ctx) {
  const {el, svgNode, ensureStyles, resolveHost, registerInstance} = ctx
  const host = resolveHost(target)
  ensureStyles()
  const title = (spec && spec.title) || 'Sankey Flow'
  let m
  try {
    m = layoutSankey(spec)
  } catch (err) {
    const {card, banner, tableSec} = ctx.renderErrorShell(
      host, title, err, spec,
      ['#', 'From', 'To', 'Weight', 'Unit', 'Note'],
      sankeyFallbackRows(spec),
    )
    card.dataset.kind = 'sankey'
    if (err && err.code === 'cycle') {
      const row = el('div', 're-row re-no-print')
      row.style.marginBottom = '4px'
      const openBtn = el('button', 're-btn re-open-relation', 'Open as relation graph')
      openBtn.type = 'button'
      openBtn.addEventListener('click', () => {
        const unit = String(spec.unit || spec.edges[0]?.unit || '').trim()
        renderGraph(host, {
          title: `${title} (relation view)`,
          directed: true,
          layout: 'auto',
          table: spec?.table,
          nodes: (Array.isArray(spec?.nodes) ? spec.nodes : []).map(n => ({id: String(n?.id ?? ''), label: String(n?.label ?? n?.id ?? '')})),
          edges: (Array.isArray(spec?.edges) ? spec.edges : []).map(e => ({
            from: String(e?.from ?? ''),
            to: String(e?.to ?? ''),
            label: `${String(e?.weight ?? '')}${unit ? ` ${unit}` : ''}`,
            sourceRow: e?.sourceRow,
            dashed: Number(e?.weight) === 0,
          })),
        }, ctx)
      })
      row.appendChild(openBtn)
      card.insertBefore(row, tableSec.tableWrap)
      void banner
    }
    return card
  }

  // Branch colors: source layer gets palette colors; downstream nodes inherit from first incoming band.
  const colorById = new Map()
  let sourceIdx = 0
  for (const layerIds of m.layers) {
    layerIds.forEach((id, idx) => {
      const n = m.nodes.find(x => x.id === id)
      const incoming = m.links.filter(l => l.to === id)
      if (n.depth === 0 || incoming.length === 0) {
        colorById.set(id, TREEMAP_PALETTE[(sourceIdx + idx) % TREEMAP_PALETTE.length])
        sourceIdx = 1
      } else {
        colorById.set(id, colorById.get(incoming[0].from) || TREEMAP_PALETTE[idx % TREEMAP_PALETTE.length])
      }
    })
    sourceIdx = 0
  }

  let selectedNodeId = null
  let selectedLinkId = null
  let query = ''

  const card = el('div', 're-card')
  card.dataset.kind = 'sankey'
  const head = el('div', 're-head')
  head.appendChild(el('div', 're-title', title))
  head.appendChild(el('span', 're-pill', m.unit ? `${m.nodes.length} nodes · ${m.unit}` : `${m.nodes.length} nodes`))

  const toolbar = el('div', 're-toolbar re-no-print')
  const searchInput = ctx.makeSearchInput('Filter nodes…')
  toolbar.appendChild(searchInput)

  const stage = el('div', 're-svg-wrap')
  const svg = ctx.makeSvg(m)
  svg.setAttribute('data-sankey-scale', String(m.scale))
  stage.appendChild(svg)
  const info = el('div', 're-note')
  info.style.display = 'none'

  const fallbackHeaders = ['#', 'From', 'To', 'Weight', 'Unit', 'Note']
  const tableSec = ctx.buildTableSection(spec, fallbackHeaders, () => sankeyFallbackRows(spec))
  toolbar.appendChild(tableSec.tableBtn)
  tableSec.tableBtn.addEventListener('click', () => {
    const next = !tableSec.isVisible()
    tableSec.setVisible(next)
    stage.style.display = next ? 'none' : ''
  })

  function showLinkDetail(l) {
    selectedLinkId = l.id
    selectedNodeId = null
    const u = m.nodes.find(n => n.id === l.from)
    const v = m.nodes.find(n => n.id === l.to)
    const unitText = m.unit ? ` ${m.unit}` : ''
    const pct = Number.isInteger(Math.round(l.sourceSharePct * 10) / 10) ? Math.round(l.sourceSharePct).toString() : l.sourceSharePct.toFixed(1)
    info.style.display = 'block'
    info.dataset.from = l.from
    info.dataset.to = l.to
    info.dataset.weight = String(l.weight)
    info.dataset.sourceShare = String(l.sourceShare)
    info.dataset.sourceRows = l.sourceRows.join(',')
    info.textContent =
      `${u?.label || l.from} → ${v?.label || l.to}: ${formatFlowNumber(l.weight)}${unitText} · ` +
      `Share of source output: ${pct}% · Source rows: ${l.sourceRows.join(', ')}` +
      (l.parts.length > 1 ? ` · Parts (${l.parts.length}): ${l.parts.map(p => formatFlowNumber(p.weight)).join(' + ')}` : '') +
      (l.zero ? ' · Zero weight (listed in table, not drawn as a band)' : '')
    ctx.redrawKeepingFocus(svg, drawSvg)
  }

  function showNodeDetail(n) {
    selectedNodeId = selectedNodeId === n.id ? null : n.id
    selectedLinkId = null
    if (!selectedNodeId) {
      info.style.display = 'none'
      info.textContent = ''
    } else {
      const unitText = m.unit ? ` ${m.unit}` : ''
      info.style.display = 'block'
      info.dataset.nodeId = n.id
      info.textContent =
        `${n.label} · Inflow: ${formatFlowNumber(n.inflow)}${unitText} · Outflow: ${formatFlowNumber(n.outflow)}${unitText} · ` +
        `Difference (inflow − outflow): ${formatFlowNumber(n.difference)}${unitText}`
    }
    ctx.redrawKeepingFocus(svg, drawSvg)
  }

  function drawSvg() {
    const children = []
    const nodeById = new Map(m.nodes.map(n => [n.id, n]))
    const q = query.trim().toLowerCase()
    const matchNode = n => !q || n.label.toLowerCase().includes(q) || n.id.toLowerCase().includes(q)

    const focusNode = selectedNodeId
    const focusLink = selectedLinkId
    const neighbors = new Set()
    if (focusNode) {
      neighbors.add(focusNode)
      for (const l of m.links) {
        if (l.from === focusNode) neighbors.add(l.to)
        if (l.to === focusNode) neighbors.add(l.from)
      }
    }

    // Non-zero bands only; zero-weight links live in the data table and node detail.
    for (const l of m.links) {
      if (l.zero || l.thickness <= 0) continue
      const linkActive =
        (!focusNode || l.from === focusNode || l.to === focusNode) &&
        (!focusLink || l.id === focusLink) &&
        (!q || matchNode(nodeById.get(l.from)) || matchNode(nodeById.get(l.to)))
      const attrs = {
        'data-rikka-from': l.from,
        'data-rikka-to': l.to,
        'data-edge-idx': String(l.index),
        'data-link-id': l.id,
        class: 're-sankey-link',
        d: `M${l.x1} ${l.y1} C${l.cx1} ${l.cy1} ${l.cx2} ${l.cy2} ${l.x2} ${l.y2}`,
        fill: 'none',
        stroke: colorById.get(l.from) || 'var(--md-primary, #3b82f6)',
        'stroke-width': l.thickness,
        'stroke-linecap': 'butt',
        opacity: linkActive ? '0.85' : '0.16',
      }
      const path = svgNode('path', attrs)
      path.addEventListener('click', ev => { ev.stopPropagation(); showLinkDetail(l) })
      children.push(path)

      const hit = svgNode('path', {
        class: 're-sankey-hit re-no-print',
        d: attrs.d,
        fill: 'none',
        stroke: 'rgba(0,0,0,0)',
        'stroke-width': Math.max(l.thickness, 14),
        'pointer-events': 'stroke',
        style: 'cursor:pointer',
        tabindex: -1,
      })
      hit.addEventListener('click', ev => { ev.stopPropagation(); showLinkDetail(l) })
      children.push(hit)
    }

    for (const n of m.nodes) {
      const nodeActive = (!focusNode || neighbors.has(n.id)) && matchNode(n) &&
        (!focusLink || m.links.some(l => l.id === focusLink && (l.from === n.id || l.to === n.id)))
      const g = svgNode('g', {
        'data-rikka-node': n.id,
        tabindex: 0,
        role: 'button',
        style: 'cursor:pointer',
        opacity: nodeActive ? '1' : '0.3',
      })
      g.appendChild(svgNode('rect', {
        class: 're-sankey-bar',
        x: n.x, y: n.y, width: n.w, height: n.h,
        fill: colorById.get(n.id) || 'var(--md-primary, #3b82f6)', rx: 1.5,
      }))
      // Dashed inner outline marks the unbalanced difference inside max(inflow, outflow) — never a fake band.
      if (n.difference !== 0 && Math.abs(n.difference) * m.scale > 0.5) {
        const diffH = Math.abs(n.difference) * m.scale
        const diffY = n.difference > 0 ? n.y + n.outflow * m.scale : n.y + n.inflow * m.scale
        g.appendChild(svgNode('rect', {
          class: 're-sankey-diff',
          x: n.x, y: Math.max(n.y, Math.round(diffY * 100) / 100), width: n.w, height: diffH,
          fill: 'rgba(245,158,11,0.22)', stroke: '#d97706', 'stroke-width': 1, 'stroke-dasharray': '3 2',
        }))
      }
      if (n.h < 1.5) {
        g.appendChild(svgNode('line', {
          x1: n.x - 2, x2: n.x + n.w + 2, y1: n.y, y2: n.y,
          stroke: colorById.get(n.id) || '#3b82f6', 'stroke-width': 2,
        }))
      }
      g.appendChild(svgNode('rect', {
        class: 're-no-print', x: n.x - 4, y: n.y - 2, width: n.w + 8, height: Math.max(n.h + 4, 16), fill: 'rgba(0,0,0,0)',
      }))
      // Compact label (<= ~66 SVG px wide) placed above bar; last column right-aligns to its right bar edge
      // so labels never collide horizontally with adjacent column labels or clip past the canvas edge.
      const diffSuffix = n.difference !== 0 ? ` (${n.difference > 0 ? '+' : '−'}${formatFlowNumber(Math.abs(n.difference))})` : ''
      const suffixUnits = Array.from(diffSuffix).reduce((s, ch) => s + (ch.codePointAt(0) > 0x2e00 ? 1.85 : 1), 0)
      const labelText = `${truncateLabel(n.label, Math.max(2.5, 11 - suffixUnits))}${diffSuffix}`
      const isLastColumn = n.depth === m.layers.length - 1
      const lbl = svgNode('text', {
        x: isLastColumn ? n.x + n.w : n.x,
        y: Math.max(14, n.y - 6),
        'text-anchor': isLastColumn ? 'end' : 'start',
        'font-size': 11, 'font-weight': selectedNodeId === n.id ? '700' : '500',
        fill: 'var(--md-on-surface, #1f2328)',
      })
      lbl.textContent = labelText
      g.appendChild(lbl)
      ctx.bindNodeActivation(g, () => showNodeDetail(n))
      children.push(g)
    }

    svg.replaceChildren(...children)
  }

  searchInput.addEventListener('input', () => {
    query = searchInput.value || ''
    ctx.redrawKeepingFocus(svg, drawSvg)
  })
  svg.addEventListener('click', () => {
    if (selectedNodeId || selectedLinkId) {
      selectedNodeId = null
      selectedLinkId = null
      info.style.display = 'none'
      info.textContent = ''
      ctx.redrawKeepingFocus(svg, drawSvg)
    }
  })

  card.append(head, toolbar, stage, info, tableSec.tableWrap)
  drawSvg()
  host.replaceChildren(card)
  registerInstance(host, () => {})
  return card
}
