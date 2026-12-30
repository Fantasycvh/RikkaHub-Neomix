// RikkaEdu.treemap renderer (10C): area-proportional blocks, drill-down, breadcrumbs and outside list.

import { formatFlowNumber, truncateLabel } from './relation-core.js'
import { layoutTreemap, treemapLevel } from './treemap-core.js'

const TOP_CAPTION_H = 38

function rawTreemapRows(spec, model) {
  const computed = new Map((model?.dataNodes || []).map(n => [n.id, n]))
  if (Array.isArray(spec?.nodes) && spec.nodes.length > 0) {
    return spec.nodes.map((raw, i) => {
      const id = raw?.id != null ? String(raw.id) : ''
      const cn = computed.get(id)
      const notes = []
      if (cn?.zero || (cn && cn.weight === 0)) notes.push('Zero weight (kept in table)')
      if (cn?.totalMismatch) notes.push(`Declared total ${String(cn.declaredTotal ?? raw.weight ?? '')} differs from computed ${cn.weight}`)
      return [
        Number.isInteger(raw?.sourceRow) && raw.sourceRow >= 1 ? raw.sourceRow : i + 1,
        id,
        raw?.parentId != null ? String(raw.parentId) : '',
        raw?.label != null ? String(raw.label) : id,
        raw?.weight != null ? String(raw.weight) : (raw?.value != null ? String(raw.value) : ''),
        cn ? String(cn.weight) : '',
        notes.join('; '),
      ]
    })
  }
  const rows = []
  if (spec?.root && typeof spec.root === 'object') {
    const stack = [{node: spec.root, depth: 0}]
    while (stack.length) {
      const {node, depth} = stack.pop()
      const label = String(node?.label ?? '')
      rows.push([rows.length + 1, node?.id != null ? String(node.id) : '', label, node?.weight ?? node?.value ?? '', depth])
      const children = Array.isArray(node?.children) ? node.children : []
      for (let i = children.length - 1; i >= 0; i--) stack.push({node: children[i], depth: depth + 1})
    }
  }
  return rows
}

export function renderTreemap(target, spec, ctx) {
  const {el, svgNode, ensureStyles, resolveHost, registerInstance} = ctx
  const host = resolveHost(target)
  ensureStyles()
  const title = (spec && spec.title) || 'Treemap'
  const unit = spec?.unit != null ? String(spec.unit) : ''
  let model
  try {
    model = layoutTreemap(spec)
  } catch (err) {
    const {card} = ctx.renderErrorShell(
      host, title, err, spec,
      ['#', 'ID', 'Parent ID', 'Name', 'Weight', 'Computed', 'Note'],
      rawTreemapRows(spec, null),
    )
    card.dataset.kind = 'treemap'
    return card
  }

  let pathIds = Array.isArray(spec.initialPath) ? spec.initialPath.map(String) : []
  try {
    treemapLevel(model, pathIds)
  } catch {
    pathIds = []
  }
  let selectedItemId = null
  let query = ''

  const card = el('div', 're-card')
  card.dataset.kind = 'treemap'
  const head = el('div', 're-head')
  head.appendChild(el('div', 're-title', title))
  const totalPill = el('span', 're-pill')
  head.appendChild(totalPill)

  const breadcrumbBar = el('div', 're-breadcrumb re-no-print')
  const toolbar = el('div', 're-toolbar re-no-print')
  const searchInput = ctx.makeSearchInput('Filter blocks…')
  const resetBtn = el('button', 're-btn re-treemap-reset', 'Reset')
  resetBtn.type = 'button'

  const stage = el('div', 're-svg-wrap')
  const initialView = treemapLevel(model, pathIds)
  const svgW = initialView.viewW
  const svgH = initialView.viewH + TOP_CAPTION_H + 6
  const svg = svgNode('svg', {
    'data-rikka-bounds': `0 0 ${svgW} ${svgH}`,
    viewBox: `0 0 ${svgW} ${svgH}`,
    style: 'display:block;width:100%;height:auto;max-width:100%',
  })
  stage.appendChild(svg)
  const info = el('div', 're-note')
  info.style.display = 'none'
  const outsideWrap = el('div', 're-side-list re-no-print')
  const outsideLabel = el('div', 're-sub', 'Small or zero-weight items in current view:')
  outsideWrap.appendChild(outsideLabel)

  const tableSec = ctx.buildTableSection(spec, ['#', 'ID', 'Parent ID', 'Name', 'Weight', 'Computed', 'Note'], () => rawTreemapRows(spec, model))
  toolbar.append(searchInput, resetBtn, tableSec.tableBtn)
  tableSec.tableBtn.addEventListener('click', () => {
    const next = !tableSec.isVisible()
    tableSec.setVisible(next)
    stage.style.display = next ? 'none' : ''
  })

  function activateItem(it) {
    if (!it) return
    if (!it.isLeaf && it.childCount > 0) {
      pathIds = [...pathIds, it.id]
      selectedItemId = null
      info.style.display = 'none'
      info.textContent = ''
      drawAll()
      return
    }
    selectedItemId = selectedItemId === it.id ? null : it.id
    if (!selectedItemId) {
      info.style.display = 'none'
      info.textContent = ''
    } else {
      info.style.display = 'block'
      info.dataset.nodeId = it.id
      info.dataset.weight = String(it.weight)
      const unitText = unit ? ` ${unit}` : ''
      const mismatchText = it.totalMismatch ? ` · Note: declared total ${it.declaredTotal ?? 'n/a'} differs from summed ${formatFlowNumber(it.weight)}` : ''
      info.textContent =
        `${it.fullLabel} · ${formatFlowNumber(it.weight)}${unitText} · ${(it.share * 100).toFixed(2)}% of current view` +
        `${it.sourceRow ? ` · Source row: ${it.sourceRow}` : ''}${mismatchText}` +
        (it.weight === 0 ? ' · Zero weight (kept in table)' : '')
    }
    drawAll()
  }

  function drawAll() {
    let view
    try {
      view = treemapLevel(model, pathIds)
    } catch {
      pathIds = []
      view = treemapLevel(model, pathIds)
    }
    totalPill.textContent = unit ? `Total ${formatFlowNumber(view.total)} ${unit}` : `Total ${formatFlowNumber(view.total)}`
    card.dataset.path = view.pathIds.join(',')
    card.dataset.viewTotal = String(view.total)
    svg.dataset.pathLabel = view.pathLabel
    svg.dataset.total = String(view.total)
    resetBtn.disabled = view.isRootView

    // Breadcrumb buttons.
    const crumbNodes = []
    view.breadcrumbs.forEach((c, i) => {
      if (i > 0) crumbNodes.push(el('span', 're-sub', '/'))
      const b = el('button', 're-btn re-crumb', truncateLabel(c.label, 14))
      b.type = 'button'
      b.dataset.crumbIndex = String(i)
      b.addEventListener('click', () => {
        pathIds = c.pathIds.slice()
        selectedItemId = null
        info.style.display = 'none'
        drawAll()
      })
      crumbNodes.push(b)
    })
    breadcrumbBar.replaceChildren(...crumbNodes)

    const q = query.trim().toLowerCase()
    const children = []
    const caption = svgNode('text', {
      class: 're-path-caption', x: 8, y: 24, 'font-size': 14, 'font-weight': '700', fill: 'var(--md-on-surface, #1f2328)',
    })
    caption.textContent = truncateLabel(`${view.pathLabel} · Total: ${formatFlowNumber(view.total)}${unit ? ` ${unit}` : ''}`, 96)
    children.push(caption)

    for (const it of view.items) {
      const match = !q || it.fullLabel.toLowerCase().includes(q) || it.id.toLowerCase().includes(q)
      const g = svgNode('g', {
        'data-rikka-node': it.id,
        tabindex: 0,
        role: 'button',
        style: 'cursor:pointer',
        opacity: match ? '1' : '0.3',
        'data-share': String(it.share),
        'data-weight': String(it.weight),
      })
      g.appendChild(svgNode('rect', {
        class: 're-treemap-rect',
        x: it.x, y: it.y + TOP_CAPTION_H, width: it.w, height: it.h, rx: 4,
        fill: it.color, 'fill-opacity': it.isLeaf ? '0.86' : '0.92',
        stroke: selectedItemId === it.id ? 'var(--md-primary, #1d4ed8)' : 'var(--md-surface-container-low, #ffffff)',
        'stroke-width': selectedItemId === it.id ? 3 : 1.5,
      }))
      const pctText = it.share * 100 >= 10 ? `${Math.round(it.share * 100)}%` : `${(it.share * 100).toFixed(1)}%`
      const line = it.h >= 30 ? `${it.displayLabel} ${pctText}` : it.displayLabel
      if (line && it.displayLabel && it.h >= 18 && it.w >= 32) {
        const lbl = svgNode('text', {
          x: it.x + 8, y: it.y + TOP_CAPTION_H + (it.h >= 26 ? 19 : 14), 'font-size': 13, 'font-weight': '600',
          fill: it.groupIndex === 3 ? '#1f2937' : '#ffffff',
        })
        lbl.textContent = truncateLabel(line, Math.max(3, Math.floor((it.w - 14) / 7)))
        g.appendChild(lbl)
      }
      ctx.bindNodeActivation(g, () => activateItem(it))
      children.push(g)
    }
    ctx.redrawKeepingFocus(svg, () => svg.replaceChildren(...children))

    // Small and zero-weight items remain reachable outside the canvas via buttons (excluded from exports).
    outsideWrap.replaceChildren(outsideLabel)
    outsideWrap.style.display = view.outsideList.length > 0 ? '' : 'none'
    for (const it of view.outsideList) {
      const b = el('button', 're-side-item', `${truncateLabel(it.label, 24)} · ${formatFlowNumber(it.weight)}${unit ? ` ${unit}` : ''} (${(it.share * 100).toFixed(2)}%)`)
      b.type = 'button'
      b.dataset.nodeId = it.id
      b.addEventListener('click', () => {
        const fullItem = view.allItems.find(x => x.id === it.id) || it
        activateItem(fullItem)
      })
      outsideWrap.appendChild(b)
    }
  }

  resetBtn.addEventListener('click', () => {
    pathIds = []
    selectedItemId = null
    info.style.display = 'none'
    info.textContent = ''
    drawAll()
  })
  searchInput.addEventListener('input', () => {
    query = searchInput.value || ''
    drawAll()
  })

  card.append(head, breadcrumbBar, toolbar, stage, info, outsideWrap, tableSec.tableWrap)
  drawAll()
  host.replaceChildren(card)
  registerInstance(host, () => {})
  return card
}
