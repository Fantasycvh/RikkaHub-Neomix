// Keep the renderer independent of the Android bridge, including in exported srcdoc.
const drawings = new Map()
let serial = 0

function scopeIds(svg) {
  const prefix = 'rikka-chem-' + (++serial) + '-'
  // SmilesDrawer writes document-wide .element/.sub rules inside each nested SVG.
  svg.setAttribute('data-chem', prefix)
  for (const style of svg.querySelectorAll('style')) {
    style.textContent = style.textContent.replace(/\.(element|sub)\s*\{/g,
      (_, name) => '[data-chem="' + prefix + '"] .' + name + ' {')
  }
  const refs = new Map()
  let n = 0
  for (const element of svg.querySelectorAll('[id]')) {
    const old = element.id
    element.id = prefix + (++n)
    // The reaction renderer repeats the decorative plus ID even within one diagram.
    if (!refs.has(old)) refs.set(old, element.id)
  }
  for (const element of svg.querySelectorAll('*')) {
    for (const attr of element.attributes) {
      if (attr.value.includes('url(#')) {
        attr.value = attr.value.replace(/url\(#([^)]+)\)/g, (match, id) =>
          refs.has(id) ? 'url(#' + refs.get(id) + ')' : match)
      }
    }
  }
}

function render(el, entry) {
  const {source} = entry
  const theme = document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light'
  const color = getComputedStyle(el).color
  const palette = theme + color
  if (entry.palette === palette && entry.svg?.parentNode === el) return entry.svg
  try {
    const S = globalThis.SmilesDrawer
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg')
    // Expanded structures keep functional groups legible at phone width.
    const dark = theme === 'dark'
    const options = {
      compactDrawing:false, bondThickness:1.65, fontSizeSmall:7, fontSizeLarge:13, padding:6,
      themes:{[theme]:{C:color, H:color, O:dark ? '#ff968d' : '#b52621',
        N:dark ? '#9bcaff' : '#1a5594', S:dark ? '#f6cf65' : '#896000'}},
    }
    svg.setAttribute('role','img')
    svg.setAttribute('aria-label',source)
    el.replaceChildren(svg)
    if (!source || source.length > 2048) throw new Error('Invalid SMILES length')
    if (source.includes('>')) {
      const parts = source.split('>')
      if (parts.length !== 3 || !parts[0] || !parts[2]) throw new Error('Incomplete reaction')
      new S.ReactionDrawer({spacing:4,arrow:{length:54}},options).draw(S.ReactionParser.parse(source),svg,theme)
    } else {
      new S.SvgDrawer(options).draw(S.Parser.parse(source),svg,theme)
    }
    const bounds = svg.viewBox.baseVal
    if (!(bounds.width > 0 && bounds.height > 0)) throw new Error('Invalid SVG')
    scopeIds(svg)
    svg.style.cssText = 'display:block;width:100%;height:auto;max-width:100%'
    entry.palette = palette
    entry.svg = svg
    return svg
  } catch {
    drawings.delete(el)
    const fallback = document.createElement('code')
    fallback.style.overflowWrap = 'anywhere'
    fallback.textContent = '⚠ SMILES: ' + source
    el.replaceChildren(fallback)
    return null
  }
}

function draw(target, smiles) {
  const el = typeof target === 'string' ? document.querySelector(target) : target
  if (!el) throw new Error('Missing chemistry container')
  const entry = {source: typeof smiles === 'string' ? smiles.trim() : ''}
  drawings.set(el,entry)
  return render(el,entry)
}

window.addEventListener('rikka-theme-change', () => {
  for (const [el, entry] of drawings) {
    if (el.isConnected && entry.svg?.parentNode === el) render(el,entry)
    else drawings.delete(el)
  }
})

globalThis.RikkaChem = {draw, destroy(el) {
  const target = typeof el === 'string' ? document.querySelector(el) : el
  if (drawings.delete(target)) target.replaceChildren()
}}
