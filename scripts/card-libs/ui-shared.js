// Shared DOM/SVG helpers for RikkaEdu relation diagrams. All user text goes through textContent.

export const RELATION_CSS = `
.re-toolbar{display:flex;align-items:center;gap:8px;flex-wrap:wrap;margin-bottom:8px}
.re-search{appearance:none;border:1px solid var(--md-outline-variant,#cbd5e1);background:var(--md-surface-container,#fff);color:var(--md-on-surface,#1f2328);border-radius:8px;padding:4px 8px;font-size:12px;min-width:120px;max-width:100%;box-sizing:border-box}
.re-group-filters{display:flex;align-items:center;gap:6px;flex-wrap:wrap;margin-bottom:8px}
.re-table-wrap{width:100%;overflow:auto;max-height:360px;border:1px solid var(--md-outline-variant,#cbd5e1);border-radius:10px;margin-top:8px;background:var(--md-surface-container-lowest,#fff)}
.re-data-table{border-collapse:collapse;width:100%;font-size:12px;line-height:1.4;color:var(--md-on-surface,#1f2328)}
.re-data-table th,.re-data-table td{border-bottom:1px solid var(--md-outline-variant,#e2e8f0);padding:5px 8px;text-align:left;vertical-align:top;white-space:nowrap;max-width:260px;overflow:hidden;text-overflow:ellipsis}
.re-data-table th{position:sticky;top:0;background:var(--md-surface-container,#f1f5f9);font-weight:700;z-index:1}
.re-adj-details{margin-top:8px;border:1px solid var(--md-outline-variant,#cbd5e1);border-radius:10px;padding:6px 8px;background:var(--md-surface-container,#f8fafc)}
.re-adj-details summary{font-size:12px;font-weight:700;cursor:pointer}
.re-breadcrumb{display:flex;align-items:center;gap:4px;flex-wrap:wrap;margin-bottom:8px}
.re-side-list{display:flex;flex-direction:column;gap:4px;margin-top:8px;font-size:12px}
.re-side-item{display:flex;justify-content:space-between;gap:8px;padding:4px 8px;border-radius:6px;background:var(--md-surface-container,#f8fafc);border:1px solid var(--md-outline-variant,#e2e8f0);text-align:left;cursor:pointer;width:100%;box-sizing:border-box}
.re-error-banner{border-color:var(--md-error,#dc2626);margin-bottom:8px}
[data-rikka-node]:focus{outline:none}
[data-rikka-node]:focus > rect{stroke-width:2.5}
`

export function createShared(ui) {
  const {el, svgNode, resolveHost, registerInstance} = ui

  function makeSvg(model) {
    return svgNode('svg', {
      'data-rikka-bounds': model.bounds.join(' '),
      viewBox: `0 0 ${model.width ?? model.viewW} ${model.height ?? model.viewH}`,
      style: 'display:block;width:100%;height:auto;max-width:100%',
    })
  }

  function fillTable(table, headers, rows) {
    table.replaceChildren()
    const thead = document.createElement('thead')
    const hr = document.createElement('tr')
    for (const h of headers) {
      const th = document.createElement('th')
      th.setAttribute('scope', 'col')
      th.textContent = String(h ?? '')
      hr.appendChild(th)
    }
    thead.appendChild(hr)
    const tbody = document.createElement('tbody')
    for (const row of rows) {
      const tr = document.createElement('tr')
      for (const cell of row) {
        const td = document.createElement('td')
        td.textContent = cell == null ? '' : String(cell)
        tr.appendChild(td)
      }
      tbody.appendChild(tr)
    }
    table.append(thead, tbody)
  }

  function buildTableSection(spec, fallbackHeaders, fallbackRows) {
    const tableBtn = el('button', 're-btn re-no-print re-table-toggle', 'Data table')
    tableBtn.type = 'button'
    tableBtn.setAttribute('aria-pressed', 'false')
    tableBtn.dataset.active = '0'
    const tableWrap = el('div', 're-table-wrap')
    tableWrap.style.display = 'none'
    const table = document.createElement('table')
    table.className = 're-data-table'
    tableWrap.appendChild(table)
    let visible = false

    function currentPayload() {
      const t = spec && spec.table
      if (t && Array.isArray(t.headers) && Array.isArray(t.rows)) return { headers: t.headers, rows: t.rows }
      const rows = typeof fallbackRows === 'function' ? fallbackRows() : fallbackRows
      return { headers: fallbackHeaders, rows }
    }
    function refreshRows() {
      const p = currentPayload()
      fillTable(table, p.headers, p.rows)
    }
    refreshRows()
    return {
      tableBtn,
      tableWrap,
      table,
      refreshRows,
      isVisible: () => visible,
      setVisible(v) {
        visible = Boolean(v)
        tableWrap.style.display = visible ? 'block' : 'none'
        tableBtn.setAttribute('aria-pressed', visible ? 'true' : 'false')
        tableBtn.dataset.active = visible ? '1' : '0'
      },
    }
  }

  function bindNodeActivation(node, handler) {
    node.setAttribute('tabindex', '0')
    node.setAttribute('role', 'button')
    node.addEventListener('click', ev => {
      ev.stopPropagation()
      handler(ev)
    })
    node.addEventListener('keydown', ev => {
      if (ev.key === 'Enter' || ev.key === ' ') {
        ev.preventDefault()
        ev.stopPropagation()
        handler(ev)
      }
    })
  }

  function redrawKeepingFocus(svg, draw) {
    const active = typeof document !== 'undefined' ? document.activeElement : null
    const inside = active && svg.contains(active)
    const focusNode = inside ? active.getAttribute('data-rikka-node') : null
    const focusEdge = inside ? active.getAttribute('data-edge-idx') : null
    draw()
    if (inside) {
      let target = null
      if (focusNode != null) {
        for (const n of svg.querySelectorAll('[data-rikka-node]')) {
          if (n.getAttribute('data-rikka-node') === focusNode) { target = n; break }
        }
      } else if (focusEdge != null) {
        for (const e of svg.querySelectorAll('[data-edge-idx]')) {
          if (e.getAttribute('data-edge-idx') === focusEdge) { target = e; break }
        }
      }
      if (target) {
        try { target.focus({preventScroll: true}) } catch { target.focus() }
      }
    }
  }

  function makeSearchInput(placeholder = 'Filter nodes…') {
    const input = el('input', 're-search re-no-print')
    input.type = 'search'
    input.placeholder = placeholder
    input.setAttribute('aria-label', placeholder)
    return input
  }

  function renderErrorShell(host, title, err, spec, fallbackHeaders, fallbackRows) {
    const card = el('div', 're-card')
    card.dataset.status = 'fallback'
    card.dataset.reason = err && err.code ? String(err.code) : 'error'
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', title))
    head.appendChild(el('span', 're-pill', card.dataset.reason))
    const banner = el('div', 're-note re-error-banner')
    banner.textContent = err && err.message ? String(err.message) : String(err)
    const tableSec = buildTableSection(spec, fallbackHeaders, fallbackRows)
    tableSec.setVisible(true)
    tableSec.tableBtn.style.display = 'none'
    card.append(head, banner, tableSec.tableWrap)
    host.replaceChildren(card)
    registerInstance(host, () => {})
    return {card, head, banner, tableSec}
  }

  const PRESENTATION = [
    'fill', 'fill-opacity', 'fill-rule', 'stroke', 'stroke-opacity', 'stroke-width',
    'stroke-dasharray', 'stroke-linecap', 'stroke-linejoin', 'opacity', 'font-size',
    'font-family', 'font-weight', 'text-anchor', 'dominant-baseline',
  ]
  const GEOM_ATTRS = [
    'viewBox', 'x', 'y', 'width', 'height', 'x1', 'x2', 'y1', 'y2', 'cx', 'cy', 'r', 'rx', 'ry',
    'd', 'points', 'transform', 'dx', 'dy', 'refX', 'refY', 'markerWidth', 'markerHeight', 'orient',
    'markerUnits', 'offset', 'gradientUnits', 'gradientTransform', 'patternUnits', 'preserveAspectRatio',
  ]
  const LOCAL_REF_ATTRS = ['marker-end', 'marker-start', 'clip-path', 'mask', 'href']

  function cloneCleanNode(orig) {
    if (orig.nodeType === 3) return document.createTextNode(orig.nodeValue)
    if (orig.nodeType !== 1) return null
    const tag = orig.tagName.toLowerCase()
    if (tag === 'script' || tag === 'foreignobject' || tag === 'style' || tag === 'input' || tag === 'button') return null
    if (orig.classList.contains('re-no-print')) return null
    const cs = getComputedStyle(orig)
    if (cs.display === 'none' || cs.visibility === 'hidden') return null
    if (tag === 'g' && /pointer-events\s*:\s*none/i.test(orig.getAttribute('style') || '') && tag !== 'defs') return null

    const copy = document.createElementNS('http://www.w3.org/2000/svg', orig.tagName)
    for (const a of GEOM_ATTRS) {
      if (orig.hasAttribute(a)) copy.setAttribute(a, orig.getAttribute(a))
    }
    for (const a of LOCAL_REF_ATTRS) {
      if (orig.hasAttribute(a)) {
        const v = orig.getAttribute(a)
        if (!v || !/url\(\s*['"]?https?:/i.test(v)) copy.setAttribute(a, v)
      }
    }
    for (const p of PRESENTATION) {
      const v = cs.getPropertyValue(p)
      if (v && !/url\(\s*['"]?https?:/i.test(v)) copy.setAttribute(p, v)
    }
    // Exported files omit filter/search UI, so transient search/selection dimming is normalized away.
    if (orig.hasAttribute('data-rikka-node')) copy.setAttribute('opacity', '1')
    if (orig.hasAttribute('data-rikka-from')) copy.setAttribute('opacity', orig.classList.contains('re-sankey-link') ? '0.85' : '1')
    for (const child of Array.from(orig.childNodes)) {
      const c = cloneCleanNode(child)
      if (c) copy.appendChild(c)
    }
    return copy
  }

  function exportCleanSvg(target) {
    let host
    try { host = resolveHost(target) } catch { return null }
    const svg = host.querySelector('.re-card svg[data-rikka-bounds]') || host.querySelector('svg[data-rikka-bounds]') || host.querySelector('svg')
    if (!svg || typeof getComputedStyle !== 'function') return null
    const copy = cloneCleanNode(svg)
    if (!copy) return null
    const vb = (svg.getAttribute('viewBox') || '0 0 800 450').trim().split(/[\s,]+/).map(Number)
    const w = Number.isFinite(vb[2]) && vb[2] > 0 ? vb[2] : 800
    const h = Number.isFinite(vb[3]) && vb[3] > 0 ? vb[3] : 450
    copy.setAttribute('xmlns', 'http://www.w3.org/2000/svg')
    copy.setAttribute('viewBox', `0 0 ${w} ${h}`)
    copy.setAttribute('width', String(w))
    copy.setAttribute('height', String(h))
    copy.removeAttribute('style')
    copy.removeAttribute('data-rikka-bounds')
    const cardEl = host.querySelector('.re-card')
    let bg = cardEl ? getComputedStyle(cardEl).backgroundColor : ''
    if (!bg || bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)') {
      bg = document.documentElement?.dataset?.theme === 'dark' ? '#1e293b' : '#ffffff'
    }
    const bgRect = svgNode('rect', {x: 0, y: 0, width: w, height: h, fill: bg})
    copy.insertBefore(bgRect, copy.firstChild)
    const serialized = new XMLSerializer().serializeToString(copy)
    return `<?xml version="1.0" encoding="UTF-8"?>\n${serialized}`
  }

  return {
    makeSvg,
    fillTable,
    buildTableSection,
    bindNodeActivation,
    redrawKeepingFocus,
    makeSearchInput,
    renderErrorShell,
    exportCleanSvg,
  }
}
