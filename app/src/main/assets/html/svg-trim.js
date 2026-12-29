// A snapshot inspector, evaluated on demand. It never rewrites the document or its viewBox.
(() => {
  const labels = [], edges = []
  const width = innerWidth, height = Math.max(innerHeight, document.documentElement.scrollHeight)
  const box = (r, pad = 0) => [
    (r.left + scrollX - pad) / width, (r.top + scrollY - pad) / height,
    (r.right + scrollX + pad) / width, (r.bottom + scrollY + pad) / height
  ]
  const svgs = document.querySelectorAll('body > svg, pre.mermaid > svg, .re-card svg')
  const safeBounds = svg => {
    if (!svg.hasAttribute('viewBox') || svg.querySelector(
      'filter,marker,foreignObject,clipPath,mask,use,image,animate,animateTransform,svg,script,style'
    )) return null
    const elements = svg.querySelectorAll('*')
    if (elements.length > 2048) return null
    let pad = 6
    for (const el of [svg, ...elements]) {
      const style = getComputedStyle(el)
      if ([style.filter,style.clipPath,style.maskImage,style.markerStart,style.markerMid,style.markerEnd,
           style.textShadow,style.boxShadow].some(v => v && v !== 'none') ||
          style.animationName !== 'none' || el.getAnimations().length) return null
      if (style.stroke !== 'none') {
        const m = el.getScreenCTM()
        if (!m) return null
        const scale = Math.max(1, Math.hypot(m.a,m.b,m.c,m.d))
        pad = Math.max(pad, parseFloat(style.strokeWidth) * scale * Math.max(1, +style.strokeMiterlimit))
      }
    }
    const b = svg.getBBox(), matrix = svg.getScreenCTM()
    if (!matrix || matrix.b || matrix.c || matrix.a <= 0 || matrix.d <= 0 || b.width <= 0 || b.height <= 0) return null
    const left = b.x * matrix.a + matrix.e, top = b.y * matrix.d + matrix.f
    const bounds = box({left, top, right:left+b.width*matrix.a, bottom:top+b.height*matrix.d}, pad)
    return bounds.every(n => Number.isFinite(n) && n >= 0 && n <= 1) ? bounds : null
  }
  for (const [index,svg] of Array.from(svgs).slice(0, 16).entries()) {
    const key = id => id ? index + ':' + id : ''
    const ids = new Set(), duplicate = new Set()
    for (const el of svg.querySelectorAll('g.node,g.edgeLabel,[data-rikka-node],text,.nodeLabel')) {
      if (labels.length >= 512) break
      if (el.parentElement.closest('g.node,g.edgeLabel,[data-rikka-node],defs')) continue
      const r = el.getBoundingClientRect()
      const text = (el.textContent || '').trim().slice(0,180)
      if (!text || !r.width || !r.height) continue
      // Mermaid prefixes DOM ids with the generated diagram id, but its edges refer to logical node ids.
      const node = /^(?:mermaid-\d+-)?flowchart-(.+)-\d+$/
      const id = el.classList?.contains('edgeLabel') ? '' : el.dataset.rikkaNode || (el.dataset.id || el.id || '').replace(node, '$1')
      if (id && ids.has(id)) duplicate.add(id)
      if (id) ids.add(id)
      labels.push({text, id:key(id), box:box(r)})
    }
    for (const el of svg.querySelectorAll('[data-rikka-from],path.flowchart-link,path[data-edge]')) {
      if (edges.length >= 1024) break
      const edge = /^(?:mermaid-\d+-)?L_([^_]+)_([^_]+)_\d+$/
      const match = edge.exec(el.dataset.id) || edge.exec(el.id)
      const from = el.dataset.rikkaFrom || match?.[1], to = el.dataset.rikkaTo || match?.[2]
      if (!ids.has(from) || !ids.has(to) || duplicate.has(from) || duplicate.has(to)) continue
      // Trace only existing paths. Do not infer connections from label positions.
      const points = []
      if (edges.length < 128) {
        try {
          const m = el.getScreenCTM(), length = el.getTotalLength()
          if (m && length > 0 && Number.isFinite(length)) for (let i = 0; i <= 12; i++) {
            const p = el.getPointAtLength(length * i / 12).matrixTransform(m)
            points.push(+((p.x + scrollX) / width).toFixed(5), +((p.y + scrollY) / height).toFixed(5))
          }
        } catch (_) { points.length = 0 }
      }
      edges.push([key(from),key(to),points])
    }
  }
  const root = svgs.length === 1 ? svgs[0] : null
  let trim = null
  if (root && (root.parentElement === document.body || root.parentElement.matches('pre.mermaid')) && document.documentElement.scrollWidth <= innerWidth + 1) {
    try { trim = safeBounds(root) } catch (_) {}
  }
  return {labels, edges, trim}
})()
