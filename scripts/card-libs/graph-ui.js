// RikkaEdu.graph renderer (10D): legacy DOM contracts plus explicit direction, group filters and adjacency.

import { layoutGraph, truncateLabel } from './relation-core.js'

function groupKeyOf(n) {
  return n.group || ''
}

export function graphEdgeRows(spec, model) {
  if (Array.isArray(spec?.edges)) {
    return spec.edges.map((e, i) => {
      const mode = !(e?.directed ?? spec.directed ?? true) ? 'undirected' : e?.bidirectional ? 'bidirectional' : 'directed'
      return [
        Number.isInteger(e?.sourceRow) ? e.sourceRow : i + 1,
        e?.from != null ? String(e.from) : '',
        e?.to != null ? String(e.to) : '',
        e?.label != null ? String(e.label) : '',
        mode,
      ]
    })
  }
  return model.edges.map((e, i) => [e.sourceRow || i + 1, e.from, e.to, e.label, !e.directed ? 'undirected' : e.bidirectional ? 'bidirectional' : 'directed'])
}

function appendNodeTable(ctx, spec, tableSec) {
  if (!Array.isArray(spec?.nodes) || Array.isArray(spec.table?.rows)) return
  const table = document.createElement('table')
  table.className = 're-data-table re-node-table'
  ctx.fillTable(table, ['#', 'ID', 'Name', 'Group', 'Detail'], spec.nodes.map((n, i) =>
    [n?.sourceRow ?? i + 1, n?.id, n?.label, n?.group, n?.sub]))
  tableSec.tableWrap.appendChild(table)
}

export function renderGraph(target, spec, ctx) {
  const {el, svgNode, ensureStyles, resolveHost, registerInstance} = ctx
  const host = resolveHost(target)
  ensureStyles()
  const title = (spec && spec.title) || 'Architecture Graph'
  try {
    let model = layoutGraph(spec)
    const markerSeq = ctx.nextMarkerId ? ctx.nextMarkerId() : Math.floor(Math.random() * 1e9)
    const mid = `re_graph_arrow_${markerSeq}`
    let selectedId = null
    let query = ''
    let layoutChoice = String(spec.layout ?? 'auto').toLowerCase()
    const hiddenGroups = new Set(Array.isArray(spec.hiddenGroups) ? spec.hiddenGroups.map(String) : [])

    const card = el('div', 're-card')
    card.dataset.kind = 'graph'
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', title))
    const countPill = el('span', 're-pill')
    head.appendChild(countPill)

    const toolbar = el('div', 're-toolbar re-no-print')
    const searchInput = ctx.makeSearchInput('Filter nodes or ids…')
    toolbar.appendChild(searchInput)
    const layoutBar = el('span', 're-row')
    const layoutButtons = []
    for (const [mode, label] of [['auto', 'Auto'], ['tiered', 'Layered'], ['group', 'Groups'], ['circular', 'Circle']]) {
      const b = el('button', 're-btn re-layout-btn', label)
      b.type = 'button'
      b.dataset.layout = mode
      b.addEventListener('click', () => {
        try {
          const next = layoutGraph({...spec, layout: mode})
          model = next
          selectedId = null
          info.style.display = 'none'
          layoutChoice = mode
          layoutButtons.forEach(btn => {
            const active = btn.dataset.layout === mode
            btn.dataset.active = active ? '1' : '0'
          })
          refreshGroupBar()
          card.dataset.layout = model.layoutMode
          drawAll()
        } catch (err) {
          info.style.display = 'block'
          info.textContent = err?.message ? String(err.message) : String(err)
        }
      })
      layoutButtons.push(b)
      layoutBar.appendChild(b)
    }
    toolbar.appendChild(layoutBar)

    const groupBar = el('div', 're-group-filters re-no-print')
    const stage = el('div', 're-svg-wrap')
    const svg = ctx.makeSvg(model)
    stage.appendChild(svg)
    const info = el('div', 're-note')
    info.style.display = 'none'

    const adjDetails = document.createElement('details')
    adjDetails.className = 're-adj-details'
    const summary = document.createElement('summary')
    summary.textContent = String(spec.adjacencyLabel || 'Adjacency list')
    adjDetails.appendChild(summary)
    const adjWrap = el('div', 're-table-wrap')
    adjWrap.style.maxHeight = '240px'
    adjWrap.style.marginTop = '6px'
    const adjTable = document.createElement('table')
    adjTable.className = 're-data-table re-adj-table'
    adjWrap.appendChild(adjTable)
    adjDetails.appendChild(adjWrap)
    adjDetails.open = spec.adjacencyOpen === true || (spec.adjacencyOpen !== false && model.nodes.length <= 12)

    const fallbackHeaders = ['#', 'From', 'To', 'Label', 'Relation']
    const tableSec = ctx.buildTableSection(spec, fallbackHeaders, () => graphEdgeRows(spec, model))
    appendNodeTable(ctx, spec, tableSec)
    toolbar.appendChild(tableSec.tableBtn)
    tableSec.tableBtn.addEventListener('click', () => {
      const next = !tableSec.isVisible()
      tableSec.setVisible(next)
      stage.style.display = next ? 'none' : ''
    })

    function visibleData() {
      const vNodes = model.nodes.filter(n => !hiddenGroups.has(groupKeyOf(n)))
      const vIds = new Set(vNodes.map(n => n.id))
      const vEdges = model.edges.filter(e => vIds.has(e.from) && vIds.has(e.to))
      return {vNodes, vEdges, vIds}
    }

    function matchesNode(n) {
      if (!query) return true
      const q = query.toLowerCase()
      return n.label.toLowerCase().includes(q) || n.id.toLowerCase().includes(q) || (n.sub && n.sub.toLowerCase().includes(q))
    }

    function showNodeInfo(n, neighborsText) {
      info.style.display = 'block'
      info.textContent = `${n.label}${n.sub ? ` (${n.sub})` : ''}${neighborsText ? ` — ${neighborsText}` : ''}`
    }

    function selectNode(id) {
      selectedId = selectedId === id ? null : id
      refreshInfo()
      drawAll()
    }

    function refreshInfo() {
      const n = model.nodes.find(x => x.id === selectedId)
      if (n) {
        const {vEdges} = visibleData()
        const names = []
        for (const e of vEdges) {
          if (e.from === selectedId && e.to !== selectedId) names.push(e.to)
          if (e.to === selectedId && e.from !== selectedId) names.push(e.from)
        }
        const neighborLabels = [...new Set(names)].map(nid => model.nodes.find(x => x.id === nid)?.label || nid)
        const edgeLabelText = vEdges.filter(e => e.from === selectedId || e.to === selectedId).map(e => e.label).filter(Boolean)
        const extra = [...neighborLabels, ...edgeLabelText.filter(t => !neighborLabels.includes(t))].join(', ')
        showNodeInfo(n, extra)
      } else {
        info.style.display = 'none'
        info.textContent = ''
      }
    }

    function drawGraph() {
      svg.setAttribute('viewBox', model.bounds.join(' '))
      svg.setAttribute('data-rikka-bounds', model.bounds.join(' '))
      const {vNodes, vEdges} = visibleData()
      card.dataset.layout = model.layoutMode
      card.dataset.directed = String(model.directed)
      countPill.textContent = `${vNodes.length} nodes`
      for (const btn of layoutButtons) {
        btn.dataset.active = btn.dataset.layout === layoutChoice ? '1' : '0'
      }

      const activeNeighbors = new Set()
      if (selectedId) {
        activeNeighbors.add(selectedId)
        for (const e of vEdges) {
          if (e.from === selectedId) activeNeighbors.add(e.to)
          if (e.to === selectedId) activeNeighbors.add(e.from)
        }
      }
      const nodeById = new Map(vNodes.map(n => [n.id, n]))
      const hasFilter = Boolean(selectedId) || Boolean(query)
      const children = []

      const defs = svgNode('defs')
      const marker = svgNode('marker', {id: mid, viewBox: '0 0 10 10', refX: 9, refY: 5, markerWidth: 6, markerHeight: 6, orient: 'auto-start-reverse'})
      marker.appendChild(svgNode('path', {d: 'M 0 1 L 10 5 L 0 9 z', fill: 'var(--md-on-surface-variant, #64748b)'}))
      defs.appendChild(marker)
      children.push(defs)

      const visibleGroupCounts = new Map()
      for (const n of vNodes) {
        if (n.group) visibleGroupCounts.set(n.group, (visibleGroupCounts.get(n.group) || 0) + 1)
      }
      for (const gb of model.groupBoxes) {
        if (!visibleGroupCounts.get(gb.id)) continue
        children.push(svgNode('rect', {
          class: 're-group-box', x: gb.x, y: gb.y, width: gb.w, height: gb.h, rx: 10,
          fill: 'var(--md-surface-container, #f8fafc)', stroke: 'var(--md-outline-variant, #cbd5e1)', 'stroke-dasharray': '5 4',
        }))
        const gl = svgNode('text', {x: gb.x + 10, y: gb.y + 15, 'font-size': 11, 'font-weight': '600', fill: 'var(--md-on-surface-variant, #64748b)'})
        gl.textContent = truncateLabel(gb.label, 24)
        children.push(gl)
      }

      for (const e of vEdges) {
        const connectedToSelected = selectedId && (e.from === selectedId || e.to === selectedId)
        const touchesSearch = query && (matchesNode(nodeById.get(e.from)) || matchesNode(nodeById.get(e.to)))
        const active = (!selectedId || connectedToSelected) && (!query || touchesSearch)
        const attrs = {
          'data-rikka-from': e.from,
          'data-rikka-to': e.to,
          'data-edge-idx': String(e.index),
          d: `M${e.x1} ${e.y1} C${e.cx1} ${e.cy1} ${e.cx2} ${e.cy2} ${e.x2} ${e.y2}`,
          fill: 'none',
          stroke: active && (selectedId || touchesSearch) ? 'var(--md-primary, #3b82f6)' : 'var(--md-on-surface-variant, #64748b)',
          'stroke-width': active && (selectedId || touchesSearch) ? 2 : 1.4,
          'stroke-dasharray': e.dashed ? '5 4' : null,
          opacity: active ? '1' : (hasFilter ? '0.22' : '1'),
          tabindex: 0,
          role: 'button',
          style: 'cursor:pointer',
        }
        if (e.directed !== false) attrs['marker-end'] = `url(#${mid})`
        if (e.directed && e.bidirectional) attrs['marker-start'] = `url(#${mid})`
        const path = svgNode('path', attrs)
        const showEdgeInfo = () => {
          info.style.display = 'block'
          const arrow = !e.directed ? ' — ' : e.bidirectional ? ' ↔ ' : ' → '
          info.textContent = `${model.nodes.find(n => n.id === e.from)?.label || e.from}${arrow}${model.nodes.find(n => n.id === e.to)?.label || e.to}${e.label ? ` — ${e.label}` : ''}`
        }
        path.addEventListener('click', ev => { ev.stopPropagation(); showEdgeInfo() })
        path.addEventListener('keydown', ev => {
          if (ev.key === 'Enter' || ev.key === ' ') { ev.preventDefault(); ev.stopPropagation(); showEdgeInfo() }
        })
        children.push(path)
        if (e.label) {
          const elbl = svgNode('text', {
            x: e.labelX, y: e.labelY, 'text-anchor': 'middle', 'font-size': 10,
            fill: 'var(--md-on-surface-variant, #64748b)', opacity: active ? '1' : '0.25',
          })
          elbl.textContent = truncateLabel(e.label, 24)
          children.push(elbl)
        }
      }

      for (const n of vNodes) {
        const nodeMatch = matchesNode(n)
        const active = (!selectedId || activeNeighbors.has(n.id)) && nodeMatch
        const highlighted = selectedId === n.id || (!selectedId && Boolean(query) && nodeMatch)
        const g = svgNode('g', {
          'data-rikka-node': n.id,
          tabindex: 0,
          role: 'button',
          style: 'cursor:pointer',
          opacity: active ? '1' : '0.35',
        })
        g.appendChild(svgNode('rect', {
          x: n.x - n.w / 2, y: n.y - n.h / 2, width: n.w, height: n.h, rx: 10,
          fill: highlighted ? 'var(--md-primary-container, #dbeafe)' : 'var(--md-surface-container-low, #fff)',
          stroke: highlighted ? 'var(--md-primary, #3b82f6)' : 'var(--md-outline-variant, #94a3b8)',
          'stroke-width': highlighted ? 2 : 1.3,
        }))
        const t = svgNode('text', {x: n.x, y: n.sub ? n.y - 3 : n.y + 4, 'text-anchor': 'middle', 'font-size': 12.5, 'font-weight': '600', fill: 'var(--md-on-surface, #1f2328)'})
        t.textContent = truncateLabel(n.label, 28)
        g.appendChild(t)
        if (n.sub) {
          const s = svgNode('text', {x: n.x, y: n.y + 13, 'text-anchor': 'middle', 'font-size': 10.5, fill: 'var(--md-on-surface-variant, #64748b)'})
          s.textContent = truncateLabel(n.sub, 32)
          g.appendChild(s)
        }
        ctx.bindNodeActivation(g, () => selectNode(n.id))
        children.push(g)
      }
      svg.replaceChildren(...children)
    }

    function drawAdjacency() {
      const {vNodes, vEdges} = visibleData()
      const labels = new Map(model.nodes.map(n => [n.id, n.label]))
      ctx.fillTable(
        adjTable,
        ['Node', 'Label', vEdges.some(e => e.directed) ? 'Neighbors (→ out, ← in)' : 'Neighbors'],
        vNodes.map(n => {
          const items = []
          for (const e of vEdges) {
            if (e.from === n.id && e.to === n.id) items.push('self')
            else if (e.from === n.id || e.to === n.id) {
              const outgoing = e.from === n.id
              const other = outgoing ? e.to : e.from
              const arrow = !e.directed ? '' : e.bidirectional ? '↔ ' : outgoing ? '→ ' : '← '
              items.push(arrow + (labels.get(other) || other))
            }
          }
          return [n.id, n.label, items.length ? items.join(', ') : '—']
        }),
      )
    }

    function drawAll() {
      ctx.redrawKeepingFocus(svg, drawGraph)
      drawAdjacency()
    }

    function refreshGroupBar() {
      groupBar.replaceChildren()
      const groupLabels = new Map((Array.isArray(spec.groups) ? spec.groups : []).map(g => [String(g?.id ?? ''), String(g?.label ?? g?.id ?? '')]))
      const keys = []
      const seen = new Set()
      for (const k of groupLabels.keys()) {
        if (k && !seen.has(k)) { seen.add(k); keys.push(k) }
      }
      for (const n of model.nodes) {
        const k = groupKeyOf(n)
        if (!seen.has(k) && (n.group || keys.length > 0 || model.nodes.some(node => node.group))) { seen.add(k); keys.push(k) }
      }
      if (keys.length === 0) {
        groupBar.style.display = 'none'
        return
      }
      groupBar.style.display = ''
      for (const gid of keys) {
        const shown = !hiddenGroups.has(gid)
        const label = !gid ? (spec.ungroupedLabel || 'Ungrouped') : (groupLabels.get(gid) || gid)
        const b = el('button', 're-btn re-group-filter', label)
        b.type = 'button'
        b.dataset.group = gid
        b.dataset.active = shown ? '1' : '0'
        b.setAttribute('aria-pressed', shown ? 'true' : 'false')
        b.addEventListener('click', () => {
          if (hiddenGroups.has(gid)) hiddenGroups.delete(gid)
          else hiddenGroups.add(gid)
          b.dataset.active = !hiddenGroups.has(gid) ? '1' : '0'
          b.setAttribute('aria-pressed', !hiddenGroups.has(gid) ? 'true' : 'false')
          const {vIds} = visibleData()
          if (selectedId && !vIds.has(selectedId)) selectedId = null
          refreshInfo()
          drawAll()
        })
        groupBar.appendChild(b)
      }
    }

    searchInput.addEventListener('input', () => {
      query = searchInput.value || ''
      drawGraph()
    })
    svg.addEventListener('click', () => {
      if (selectedId) {
        selectedId = null
        info.style.display = 'none'
        info.textContent = ''
        drawGraph()
      }
    })

    card.append(head, toolbar, groupBar, stage, info, adjDetails, tableSec.tableWrap)
    refreshGroupBar()
    drawAll()
    host.replaceChildren(card)
    registerInstance(host, () => {})
    return card
  } catch (err) {
    const {card, tableSec} = ctx.renderErrorShell(host, title, err, spec, ['#', 'From', 'To', 'Label', 'Relation'], () => graphEdgeRows(spec, {edges: []}))
    card.dataset.kind = 'graph'
    appendNodeTable(ctx, spec, tableSec)
    return null
  }
}
