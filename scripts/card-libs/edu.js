import {
  SAFE_SVG_TAGS,
  isAllowedMediaSrc,
  isAllowedSvgAttr,
  layoutGantt,
  layoutGraph,
  layoutMindmap,
  normalizeBoard,
  normalizeFlashcards,
  normalizeQuiz,
  normalizeStepper,
  safeColor,
} from './edu-core.js'

const NS = 'http://www.w3.org/2000/svg'
const instances = new Map()
let svgPrefixSeq = 0
let markerPrefixSeq = 0

const CANONICAL_SVG_TAGS = {
  clippath: 'clipPath',
  lineargradient: 'linearGradient',
  radialgradient: 'radialGradient',
}

const CANONICAL_SVG_ATTRS = {
  viewbox: 'viewBox',
  preserveaspectratio: 'preserveAspectRatio',
  markerwidth: 'markerWidth',
  markerheight: 'markerHeight',
  refx: 'refX',
  refy: 'refY',
  markerunits: 'markerUnits',
  gradientunits: 'gradientUnits',
  gradienttransform: 'gradientTransform',
  patternunits: 'patternUnits',
}

const EDU_CSS = `
.re-card{font-family:var(--rikka-font-family,system-ui,-apple-system,Roboto,sans-serif);color:var(--md-on-surface,#1f2328);background:var(--md-surface-container-low,#fff);border:1px solid var(--md-outline-variant,#d0d7de);border-radius:14px;padding:12px;box-sizing:border-box;width:100%}
.re-head{display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:10px;flex-wrap:wrap}
.re-title{font-weight:700;font-size:15px;line-height:1.3}
.re-sub{font-size:12px;color:var(--md-on-surface-variant,#57606a)}
.re-row{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.re-btn{appearance:none;border:1px solid var(--md-outline-variant,#d0d7de);background:var(--md-surface-container,#f6f8fa);color:var(--md-on-surface,#1f2328);border-radius:8px;padding:5px 10px;font-size:12px;font-weight:600;cursor:pointer;line-height:1.3}
.re-btn[data-active="1"],.re-btn-primary{background:var(--md-primary-container,#dbeafe);color:var(--md-on-primary-container,#1e3a8a);border-color:var(--md-primary,#3b82f6)}
.re-btn:disabled{opacity:.45;cursor:default}
.re-pill{display:inline-flex;align-items:center;padding:2px 8px;border-radius:999px;font-size:11px;font-weight:600;background:var(--md-secondary-container,#e2e8f0);color:var(--md-on-surface,#1f2328)}
.re-range{width:100%;height:28px;margin:0;accent-color:var(--md-primary,#3b82f6);cursor:pointer}
.re-controls{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:10px;margin-bottom:10px}
.re-ctrl{background:var(--md-surface-container,#f8fafc);border:1px solid var(--md-outline-variant,#e2e8f0);border-radius:10px;padding:8px 10px}
.re-ctrl-top{display:flex;justify-content:space-between;align-items:center;font-size:12px;margin-bottom:4px;gap:6px}
.re-metrics{display:flex;gap:8px;flex-wrap:wrap;margin-bottom:10px}
.re-metric{background:var(--md-surface-container,#f8fafc);border:1px solid var(--md-outline-variant,#e2e8f0);border-radius:8px;padding:5px 9px;font-size:12px}
.re-stage{width:100%;min-height:48px;overflow-x:auto}
.re-code{margin:8px 0;padding:8px 10px;border-radius:10px;background:var(--md-surface-container,#f6f8fa);border:1px solid var(--md-outline-variant,#e2e8f0);font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:12px;line-height:1.5;overflow-x:auto}
.re-code-line{display:flex;gap:10px;padding:1px 6px;border-radius:4px;white-space:pre}
.re-code-line[data-hl="1"]{background:var(--md-primary-container,#dbeafe);color:var(--md-on-primary-container,#1e3a8a);font-weight:600}
.re-code-num{opacity:.55;min-width:22px;text-align:right;user-select:none}
.re-array{display:flex;gap:6px;flex-wrap:wrap;align-items:flex-end;margin:8px 0}
.re-cell{min-width:34px;padding:6px 8px;text-align:center;border-radius:8px;border:1px solid var(--md-outline-variant,#cbd5e1);background:var(--md-surface-container,#fff);font-family:ui-monospace,monospace;font-size:13px;font-weight:600}
.re-cell[data-hl="1"]{background:var(--md-primary-container,#dbeafe);border-color:var(--md-primary,#3b82f6)}
.re-ptr{font-size:10px;color:var(--md-primary,#2563eb);font-weight:700;margin-top:2px}
.re-bars{display:flex;align-items:flex-end;gap:6px;height:110px;padding:8px;border-radius:10px;background:var(--md-surface-container,#f8fafc);border:1px solid var(--md-outline-variant,#e2e8f0)}
.re-bar-col{flex:1;min-width:18px;display:flex;flex-direction:column;align-items:center;justify-content:flex-end;height:100%}
.re-bar-fill{width:100%;max-width:34px;border-radius:6px 6px 2px 2px;background:var(--md-primary,#3b82f6);opacity:.65}
.re-bar-fill[data-hl="1"]{opacity:1}
.re-flash{border:1px solid var(--md-outline-variant,#cbd5e1);border-radius:12px;padding:18px 14px;min-height:110px;display:flex;flex-direction:column;justify-content:center;align-items:center;text-align:center;gap:8px;cursor:pointer;background:var(--md-surface-container,#f8fafc)}
.re-opts{display:flex;flex-direction:column;gap:8px;margin:10px 0}
.re-opt{text-align:left;width:100%;padding:9px 11px;border-radius:10px;border:1px solid var(--md-outline-variant,#cbd5e1);background:var(--md-surface-container,#fff);color:inherit;font-size:13px;cursor:pointer;display:flex;gap:8px;align-items:flex-start}
.re-opt[data-selected="1"]{border-color:var(--md-primary,#3b82f6);background:var(--md-primary-container,#dbeafe)}
.re-opt[data-state="correct"]{border-color:#16a34a;background:rgba(22,163,74,.14)}
.re-opt[data-state="wrong"]{border-color:var(--md-error,#dc2626);background:rgba(220,38,38,.12)}
.re-board{display:flex;gap:10px;overflow-x:auto;padding-bottom:4px;align-items:flex-start}
.re-col{flex:0 0 210px;background:var(--md-surface-container,#f8fafc);border:1px solid var(--md-outline-variant,#e2e8f0);border-radius:10px;padding:8px;display:flex;flex-direction:column;gap:8px}
.re-task{background:var(--md-surface-container-low,#fff);border:1px solid var(--md-outline-variant,#cbd5e1);border-radius:8px;padding:8px;display:flex;flex-direction:column;gap:4px}
.re-compare-wrap{position:relative;width:100%;overflow:hidden;border-radius:10px;border:1px solid var(--md-outline-variant,#cbd5e1);background:var(--md-surface-container,#f8fafc)}
.re-compare-layer{width:100%;display:block}
.re-compare-layer svg,.re-compare-layer img,.re-annot-stage svg,.re-annot-stage img,.re-gallery-stage svg,.re-gallery-stage img{display:block;width:100%;height:auto}
.re-compare-over{position:absolute;inset:0;overflow:hidden}
.re-compare-line{position:absolute;top:0;bottom:0;width:2px;background:var(--md-primary,#3b82f6);pointer-events:none}
.re-annot-stage{position:relative;width:100%;border-radius:10px;overflow:hidden;border:1px solid var(--md-outline-variant,#cbd5e1)}
.re-pin{position:absolute;transform:translate(-50%,-50%);width:24px;height:24px;border-radius:50%;border:2px solid #fff;background:var(--md-primary,#3b82f6);color:#fff;font-size:11px;font-weight:700;cursor:pointer;display:flex;align-items:center;justify-content:center;padding:0;box-shadow:0 1px 4px rgba(0,0,0,.3)}
.re-pin[data-active="1"]{background:var(--md-error,#dc2626);transform:translate(-50%,-50%) scale(1.15)}
.re-note{margin-top:8px;padding:8px 10px;border-radius:8px;background:var(--md-surface-container,#f8fafc);border:1px solid var(--md-outline-variant,#e2e8f0);font-size:13px;line-height:1.45}
.re-svg-wrap{width:100%;overflow-x:auto}
.re-fallback{padding:10px;border-radius:10px;border:1px solid var(--md-error,#dc2626);color:var(--md-on-surface,#1f2328);font-size:12px}
.re-print-only{display:none}
@media print{.re-no-print{display:none!important}.re-print-only{display:block!important}.re-board{flex-wrap:wrap}.re-col{flex:1 1 200px}}
`

function ensureStyles() {
  if (typeof document === 'undefined' || !document.head) return
  if (document.head.querySelector('style[data-rikka-edu-style="1"]')) return
  const style = document.createElement('style')
  style.setAttribute('data-rikka-edu-style', '1')
  style.textContent = EDU_CSS
  document.head.appendChild(style)
}

function resolveHost(target) {
  const node = typeof target === 'string' ? document.querySelector(target) : target
  if (!node) throw new Error('Missing RikkaEdu container')
  return node
}

function el(tag, className, text) {
  const node = document.createElement(tag)
  if (className) node.className = className
  if (text != null) node.textContent = String(text)
  return node
}

function svgNode(tag, attrs = {}) {
  const node = document.createElementNS(NS, CANONICAL_SVG_TAGS[tag.toLowerCase()] ?? tag)
  for (const [k, v] of Object.entries(attrs)) {
    if (v != null) node.setAttribute(k, String(v))
  }
  return node
}

function renderRichText(target, text, tex = false) {
  const raw = String(text ?? '')
  if (tex && globalThis.katex?.render) {
    try {
      globalThis.katex.render(raw, target, {throwOnError: false, trust: false})
      return
    } catch {
      // Fall through to plain text.
    }
  }
  target.textContent = raw
}

function readThemeInfo() {
  const root = document.documentElement
  const dark = root?.dataset?.theme === 'dark' || root?.classList?.contains('dark')
  const theme = dark ? 'dark' : 'light'
  const colors = globalThis.RikkaCardTheme?.colors ?? {}
  return {theme, dark, colors}
}

function registerInstance(host, cleanup, onThemeChange = null) {
  const prev = instances.get(host)
  if (prev) prev.cleanup()
  instances.set(host, {cleanup, onThemeChange})
}

function renderFallback(host, title, err) {
  const box = el('div', 're-card re-fallback')
  box.appendChild(el('div', 're-title', title))
  box.appendChild(el('div', 're-sub', err?.message ? String(err.message) : String(err)))
  host.replaceChildren(box)
}

function namespaceIdsInSvg(svgRoot, prefix) {
  const idMap = new Map()
  for (const node of [svgRoot, ...svgRoot.querySelectorAll('[id]')]) {
    const id = node.getAttribute('id')
    if (id) {
      const next = prefix + id
      idMap.set(id, next)
      node.setAttribute('id', next)
    }
  }
  if (idMap.size === 0) return
  for (const node of [svgRoot, ...svgRoot.querySelectorAll('*')]) {
    for (const attr of Array.from(node.attributes)) {
      const k = attr.name.toLowerCase()
      const v = attr.value
      if ((k === 'href' || k === 'xlink:href') && v.startsWith('#')) {
        const mapped = idMap.get(v.slice(1))
        if (mapped) node.setAttribute(attr.name, `#${mapped}`)
      } else if (/url\s*\(/i.test(v)) {
        const rewritten = v.replace(/url\(\s*['"]?#([A-Za-z0-9_.:-]+)['"]?\s*\)/gi, (m, ref) =>
          idMap.has(ref) ? `url(#${idMap.get(ref)})` : m,
        )
        node.setAttribute(attr.name, rewritten)
      }
    }
  }
}

function parseSafeSvg(rawSvg) {
  if (typeof rawSvg !== 'string' || !rawSvg.trim().toLowerCase().includes('<svg')) return null
  const parsed = new DOMParser().parseFromString(rawSvg.trim(), 'image/svg+xml')
  if (parsed.querySelector('parsererror')) return null
  const srcRoot = parsed.documentElement
  if (!srcRoot || srcRoot.tagName.toLowerCase() !== 'svg') return null

  function cloneClean(src) {
    const lower = src.tagName.toLowerCase()
    if (!SAFE_SVG_TAGS.has(lower)) return null
    const clean = document.createElementNS(NS, CANONICAL_SVG_TAGS[lower] ?? lower)
    for (const attr of Array.from(src.attributes)) {
      if (!isAllowedSvgAttr(attr.name, attr.value)) continue
      const kLower = attr.name.toLowerCase()
      const outName = CANONICAL_SVG_ATTRS[kLower] ?? (kLower === 'xlink:href' ? 'href' : attr.name)
      clean.setAttribute(outName, attr.value)
    }
    for (const child of Array.from(src.childNodes)) {
      if (child.nodeType === 1) {
        const clonedChild = cloneClean(child)
        if (clonedChild) clean.appendChild(clonedChild)
      } else if (child.nodeType === 3 && (lower === 'text' || lower === 'tspan' || lower === 'title' || lower === 'desc')) {
        clean.appendChild(document.createTextNode(child.textContent ?? ''))
      }
    }
    return clean
  }

  const out = cloneClean(srcRoot)
  if (!out) return null
  namespaceIdsInSvg(out, `edu${++svgPrefixSeq}_`)
  if (!out.getAttribute('viewBox')) {
    const w = Number.parseFloat(out.getAttribute('width') ?? '')
    const h = Number.parseFloat(out.getAttribute('height') ?? '')
    if (Number.isFinite(w) && Number.isFinite(h) && w > 0 && h > 0) {
      out.setAttribute('viewBox', `0 0 ${w} ${h}`)
    }
  }
  return out
}

function buildMediaElement(item, fallbackLabel) {
  if (typeof item === 'string') {
    if (item.trim().startsWith('<')) return buildMediaElement({svg: item}, fallbackLabel)
    return buildMediaElement({src: item}, fallbackLabel)
  }
  if (item && typeof item.svg === 'string') {
    const safe = parseSafeSvg(item.svg)
    if (safe) return safe
  }
  if (item && typeof item.src === 'string' && isAllowedMediaSrc(item.src)) {
    const img = el('img')
    img.src = item.src.trim()
    img.alt = String(item.label ?? item.title ?? fallbackLabel ?? '')
    return img
  }
  return el('div', 're-note', fallbackLabel || 'Unavailable media')
}

function lab(target, spec) {
  const host = resolveHost(target)
  ensureStyles()
  try {
    if (!spec || typeof spec.render !== 'function') throw new Error('RikkaEdu.lab requires spec.render function')
    const params = Array.isArray(spec.params) ? spec.params : []
    const values = {}
    const defaults = {}
    for (const p of params) {
      if (!p?.id) continue
      const def = p.value ?? (p.type === 'toggle' ? false : p.type === 'select' ? p.options?.[0]?.value ?? '' : p.min ?? 0)
      defaults[p.id] = def
      values[p.id] = def
    }

    const card = el('div', 're-card')
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', spec.title || 'Interactive Lab'))
    const actions = el('div', 're-row re-no-print')

    let playing = Boolean(spec.animate?.autoplay)
    let rafId = 0
    let lastTs = 0
    const playBtn = spec.animate?.param ? el('button', 're-btn', playing ? 'Pause' : 'Play') : null
    if (playBtn) {
      playBtn.type = 'button'
      playBtn.dataset.active = playing ? '1' : '0'
      actions.appendChild(playBtn)
    }
    const resetBtn = el('button', 're-btn', 'Reset')
    resetBtn.type = 'button'
    actions.appendChild(resetBtn)
    head.appendChild(actions)
    card.appendChild(head)

    const metricsRow = el('div', 're-metrics')
    metricsRow.style.display = 'none'
    card.appendChild(metricsRow)

    const controlsGrid = el('div', 're-controls re-no-print')
    const syncControlFns = []
    for (const p of params) {
      if (!p?.id) continue
      const box = el('div', 're-ctrl')
      const top = el('div', 're-ctrl-top')
      top.appendChild(el('span', null, p.label ?? p.id))
      const valBadge = el('span', 're-pill')
      top.appendChild(valBadge)
      box.appendChild(top)

      if (p.type === 'toggle') {
        const input = el('input')
        input.type = 'checkbox'
        input.checked = Boolean(values[p.id])
        valBadge.textContent = input.checked ? 'ON' : 'OFF'
        input.addEventListener('change', () => {
          values[p.id] = input.checked
          valBadge.textContent = input.checked ? 'ON' : 'OFF'
          draw()
        })
        syncControlFns.push(() => {
          input.checked = Boolean(values[p.id])
          valBadge.textContent = input.checked ? 'ON' : 'OFF'
        })
        box.appendChild(input)
      } else if (p.type === 'select') {
        const opts = Array.isArray(p.options) ? p.options : []
        const wrap = el('div', 're-row')
        const btns = opts.map(opt => {
          const v = typeof opt === 'object' ? opt.value : opt
          const lbl = typeof opt === 'object' ? opt.label ?? v : opt
          const b = el('button', 're-btn', String(lbl))
          b.type = 'button'
          b.addEventListener('click', () => {
            values[p.id] = v
            syncControlFns.forEach(fn => fn())
            draw()
          })
          wrap.appendChild(b)
          return {v, b}
        })
        const syncSelect = () => {
          valBadge.textContent = String(values[p.id])
          btns.forEach(({v, b}) => { b.dataset.active = values[p.id] === v ? '1' : '0' })
        }
        syncSelect()
        syncControlFns.push(syncSelect)
        box.appendChild(wrap)
      } else {
        const min = Number(p.min ?? 0)
        const max = Number(p.max ?? 100)
        const step = Number(p.step ?? 1)
        const unit = p.unit ? String(p.unit) : ''
        const input = el('input', 're-range')
        input.type = 'range'
        input.min = String(min)
        input.max = String(max)
        input.step = String(step)
        input.value = String(values[p.id])
        const fmt = val => `${Number(val)}${unit}`
        valBadge.textContent = fmt(values[p.id])
        input.addEventListener('input', () => {
          values[p.id] = Number(input.value)
          valBadge.textContent = fmt(values[p.id])
          draw()
        })
        syncControlFns.push(() => {
          input.value = String(values[p.id])
          valBadge.textContent = fmt(values[p.id])
        })
        box.appendChild(input)
      }
      controlsGrid.appendChild(box)
    }
    if (params.length > 0) card.appendChild(controlsGrid)

    const stage = el('div', 're-stage')
    card.appendChild(stage)
    host.replaceChildren(card)

    const metricNodes = new Map()
    function setMetric(label, val) {
      metricsRow.style.display = 'flex'
      let pill = metricNodes.get(label)
      if (!pill) {
        pill = el('div', 're-metric')
        metricNodes.set(label, pill)
        metricsRow.appendChild(pill)
      }
      pill.textContent = `${label}: ${val}`
    }

    function draw() {
      const themeInfo = readThemeInfo()
      spec.render(stage, {...values}, {...themeInfo, setMetric})
    }

    function tick(ts) {
      if (!playing || !host.isConnected) return
      const dt = lastTs ? Math.min(0.1, (ts - lastTs) / 1000) : 0.016
      lastTs = ts
      const animParam = params.find(p => p.id === spec.animate.param)
      if (animParam) {
        const min = Number(animParam.min ?? 0)
        const max = Number(animParam.max ?? 100)
        const speed = Number(spec.animate.speed ?? (max - min) * 0.25)
        let next = Number(values[animParam.id]) + speed * dt
        if (next > max) {
          if (spec.animate.loop === false) {
            next = max
            playing = false
            if (playBtn) {
              playBtn.textContent = 'Play'
              playBtn.dataset.active = '0'
            }
          } else {
            next = min + ((next - min) % Math.max(1e-6, max - min))
          }
        }
        values[animParam.id] = Number(next.toFixed(4))
        syncControlFns.forEach(fn => fn())
        draw()
      }
      if (playing) rafId = requestAnimationFrame(tick)
    }

    if (playBtn) {
      playBtn.addEventListener('click', () => {
        playing = !playing
        playBtn.textContent = playing ? 'Pause' : 'Play'
        playBtn.dataset.active = playing ? '1' : '0'
        lastTs = 0
        if (playing) rafId = requestAnimationFrame(tick)
        else if (rafId) cancelAnimationFrame(rafId)
      })
    }

    resetBtn.addEventListener('click', () => {
      playing = false
      if (rafId) cancelAnimationFrame(rafId)
      if (playBtn) {
        playBtn.textContent = 'Play'
        playBtn.dataset.active = '0'
      }
      Object.assign(values, defaults)
      syncControlFns.forEach(fn => fn())
      draw()
    })

    // Synchronous initial paint for snapshot capture & static HTML export.
    draw()
    if (playing && typeof requestAnimationFrame === 'function') rafId = requestAnimationFrame(tick)

    registerInstance(host, () => {
      playing = false
      if (rafId && typeof cancelAnimationFrame === 'function') cancelAnimationFrame(rafId)
    }, () => draw())
    return card
  } catch (err) {
    renderFallback(host, 'RikkaEdu.lab', err)
    return null
  }
}

function stepper(target, spec) {
  const host = resolveHost(target)
  ensureStyles()
  try {
    const model = normalizeStepper(spec)
    let active = 0
    let playing = false
    let timerId = 0

    const card = el('div', 're-card')
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', model.title || 'Step-by-Step'))
    const badge = el('span', 're-pill')
    head.appendChild(badge)
    card.appendChild(head)

    const bar = el('div', 're-row re-no-print')
    const prevBtn = el('button', 're-btn', 'Prev')
    const playBtn = el('button', 're-btn', 'Play')
    const nextBtn = el('button', 're-btn', 'Next')
    const resetBtn = el('button', 're-btn', 'Reset')
    ;[prevBtn, playBtn, nextBtn, resetBtn].forEach(b => { b.type = 'button'; bar.appendChild(b) })
    const scrubber = el('input', 're-range')
    scrubber.type = 'range'
    scrubber.min = '0'
    scrubber.max = String(model.steps.length - 1)
    scrubber.step = '1'
    card.appendChild(bar)
    if (model.steps.length > 1) card.appendChild(scrubber)

    const stepHeader = el('div', 're-note')
    const stepTitle = el('div', 're-title')
    const stepNote = el('div', 're-sub')
    stepHeader.append(stepTitle, stepNote)
    card.appendChild(stepHeader)

    const codeBox = model.code.length > 0 ? el('div', 're-code') : null
    const codeRows = model.code.map((line, idx) => {
      const row = el('div', 're-code-line')
      row.appendChild(el('span', 're-code-num', String(idx + 1)))
      row.appendChild(el('span', null, line))
      codeBox.appendChild(row)
      return row
    })
    if (codeBox) card.appendChild(codeBox)

    const stateArea = el('div')
    card.appendChild(stateArea)

    const printList = el('div', 're-print-only')
    model.steps.forEach((s, i) => {
      printList.appendChild(el('div', 're-note', `${i + 1}. ${s.title}${s.note ? ` — ${s.note}` : ''}`))
    })
    card.appendChild(printList)

    function renderStep() {
      const s = model.steps[active]
      badge.textContent = `${active + 1} / ${model.steps.length}`
      scrubber.value = String(active)
      prevBtn.disabled = active <= 0
      nextBtn.disabled = active >= model.steps.length - 1
      stepTitle.textContent = s.title
      stepNote.textContent = s.note
      stepNote.style.display = s.note ? 'block' : 'none'

      codeRows.forEach((row, i) => {
        row.dataset.hl = s.lines.includes(i + 1) ? '1' : '0'
      })

      const children = []
      if (s.bars && s.bars.length > 0) {
        const maxBar = Math.max(...s.bars.map(v => Math.abs(v)), 1)
        const barsBox = el('div', 're-bars')
        s.bars.forEach((val, idx) => {
          const col = el('div', 're-bar-col')
          const fill = el('div', 're-bar-fill')
          fill.style.height = `${Math.max(8, Math.round((Math.abs(val) / maxBar) * 76))}px`
          fill.dataset.hl = s.highlight.includes(idx) ? '1' : '0'
          col.appendChild(el('div', 're-sub', String(val)))
          col.appendChild(fill)
          barsBox.appendChild(col)
        })
        children.push(barsBox)
      }
      if (s.array && s.array.length > 0) {
        const arrBox = el('div', 're-array')
        s.array.forEach((val, idx) => {
          const cell = el('div', 're-cell')
          cell.dataset.hl = s.highlight.includes(idx) ? '1' : '0'
          cell.appendChild(el('div', null, String(val)))
          const ptrNames = Object.entries(s.pointers).filter(([, pIdx]) => Number(pIdx) === idx).map(([k]) => k)
          if (ptrNames.length > 0) cell.appendChild(el('div', 're-ptr', ptrNames.join(',')))
          arrBox.appendChild(cell)
        })
        children.push(arrBox)
      }
      const varEntries = Object.entries(s.vars)
      if (varEntries.length > 0) {
        const varsBox = el('div', 're-row')
        varEntries.forEach(([k, v]) => varsBox.appendChild(el('span', 're-pill', `${k} = ${v}`)))
        children.push(varsBox)
      }
      stateArea.replaceChildren(...children)
    }

    function stopPlay() {
      playing = false
      playBtn.textContent = 'Play'
      playBtn.dataset.active = '0'
      if (timerId) clearInterval(timerId)
      timerId = 0
    }

    prevBtn.addEventListener('click', () => { stopPlay(); if (active > 0) { active--; renderStep() } })
    nextBtn.addEventListener('click', () => { stopPlay(); if (active < model.steps.length - 1) { active++; renderStep() } })
    resetBtn.addEventListener('click', () => { stopPlay(); active = 0; renderStep() })
    scrubber.addEventListener('input', () => { stopPlay(); active = Number(scrubber.value); renderStep() })
    playBtn.addEventListener('click', () => {
      if (playing) { stopPlay(); return }
      playing = true
      playBtn.textContent = 'Pause'
      playBtn.dataset.active = '1'
      timerId = setInterval(() => {
        if (!host.isConnected || active >= model.steps.length - 1) { stopPlay(); return }
        active++
        renderStep()
      }, 950)
    })

    renderStep()
    host.replaceChildren(card)
    registerInstance(host, stopPlay)
    return card
  } catch (err) {
    renderFallback(host, 'RikkaEdu.stepper', err)
    return null
  }
}

function flashcards(target, spec) {
  const host = resolveHost(target)
  ensureStyles()
  try {
    const model = normalizeFlashcards(spec)
    const order = model.cards.map((_, i) => i)
    let cursor = 0
    let flipped = false
    let showHint = false
    const mastered = new Set()

    const card = el('div', 're-card')
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', model.title || 'Flashcards'))
    const progress = el('span', 're-pill')
    head.appendChild(progress)
    card.appendChild(head)

    const face = el('div', 're-flash')
    face.tabIndex = 0
    const sideBadge = el('span', 're-pill')
    const faceBody = el('div', 're-title')
    const hintBox = el('div', 're-sub')
    face.append(sideBadge, faceBody, hintBox)
    card.appendChild(face)

    const nav = el('div', 're-row re-no-print')
    nav.style.marginTop = '10px'
    const prevBtn = el('button', 're-btn', 'Prev')
    const flipBtn = el('button', 're-btn re-btn-primary', 'Flip')
    const hintBtn = el('button', 're-btn', 'Hint')
    const masterBtn = el('button', 're-btn', 'Mastered')
    const shuffleBtn = el('button', 're-btn', 'Shuffle')
    const nextBtn = el('button', 're-btn', 'Next')
    ;[prevBtn, flipBtn, hintBtn, masterBtn, shuffleBtn, nextBtn].forEach(b => { b.type = 'button'; nav.appendChild(b) })
    card.appendChild(nav)

    const printList = el('div', 're-print-only')
    model.cards.forEach((c, i) => {
      printList.appendChild(el('div', 're-note', `${i + 1}. Q: ${c.front} | A: ${c.back}`))
    })
    card.appendChild(printList)

    function renderDeck() {
      const c = model.cards[order[cursor]]
      progress.textContent = `${cursor + 1}/${order.length} · ${mastered.size} mastered`
      sideBadge.textContent = flipped ? (c.tag ? `Answer · ${c.tag}` : 'Answer') : (c.tag ? `Question · ${c.tag}` : 'Question')
      renderRichText(faceBody, flipped ? c.back : c.front, c.tex)
      hintBtn.style.display = c.hint ? 'inline-block' : 'none'
      hintBox.style.display = showHint && c.hint ? 'block' : 'none'
      if (showHint && c.hint) hintBox.textContent = `Hint: ${c.hint}`
      masterBtn.dataset.active = mastered.has(c.index) ? '1' : '0'
      prevBtn.disabled = cursor <= 0
      nextBtn.disabled = cursor >= order.length - 1
    }

    const toggleFlip = () => { flipped = !flipped; renderDeck() }
    face.addEventListener('click', toggleFlip)
    face.addEventListener('keydown', e => {
      if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); toggleFlip() }
    })
    flipBtn.addEventListener('click', toggleFlip)
    hintBtn.addEventListener('click', () => { showHint = !showHint; renderDeck() })
    masterBtn.addEventListener('click', () => {
      const id = order[cursor]
      if (mastered.has(id)) mastered.delete(id)
      else mastered.add(id)
      renderDeck()
    })
    prevBtn.addEventListener('click', () => { if (cursor > 0) { cursor--; flipped = false; showHint = false; renderDeck() } })
    nextBtn.addEventListener('click', () => { if (cursor < order.length - 1) { cursor++; flipped = false; showHint = false; renderDeck() } })
    shuffleBtn.addEventListener('click', () => {
      for (let i = order.length - 1; i > 0; i--) {
        const j = Math.floor(Math.random() * (i + 1))
        ;[order[i], order[j]] = [order[j], order[i]]
      }
      cursor = 0; flipped = false; showHint = false; renderDeck()
    })

    renderDeck()
    host.replaceChildren(card)
    registerInstance(host, () => {})
    return card
  } catch (err) {
    renderFallback(host, 'RikkaEdu.flashcards', err)
    return null
  }
}

function quiz(target, spec) {
  const host = resolveHost(target)
  ensureStyles()
  try {
    const model = normalizeQuiz(spec)
    let qIdx = 0
    const selections = model.questions.map(() => new Set())
    const checked = model.questions.map(() => false)

    const card = el('div', 're-card')
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', model.title || 'Quiz'))
    const scorePill = el('span', 're-pill')
    head.appendChild(scorePill)
    card.appendChild(head)

    const promptBox = el('div', 're-title')
    const optsBox = el('div', 're-opts')
    const feedback = el('div', 're-note')
    const controls = el('div', 're-row re-no-print')
    const prevBtn = el('button', 're-btn', 'Prev')
    const checkBtn = el('button', 're-btn re-btn-primary', 'Check')
    const nextBtn = el('button', 're-btn', 'Next')
    const retryBtn = el('button', 're-btn', 'Retry')
    ;[prevBtn, checkBtn, nextBtn, retryBtn].forEach(b => { b.type = 'button'; controls.appendChild(b) })
    card.append(promptBox, optsBox, feedback, controls)

    const printKey = el('div', 're-print-only')
    model.questions.forEach((q, idx) => {
      const ansText = q.answers.map(i => q.options[i]).join(', ')
      printKey.appendChild(el('div', 're-note', `${idx + 1}. ${q.prompt} => ${ansText}${q.explanation ? ` (${q.explanation})` : ''}`))
    })
    card.appendChild(printKey)

    function isCorrect(idx) {
      const q = model.questions[idx]
      const sel = selections[idx]
      return sel.size === q.answers.length && q.answers.every(a => sel.has(a))
    }

    function renderQuiz() {
      const q = model.questions[qIdx]
      const sel = selections[qIdx]
      const isDone = checked[qIdx]
      const score = model.questions.filter((_, i) => checked[i] && isCorrect(i)).length
      const answeredCount = checked.filter(Boolean).length
      scorePill.textContent = `Q ${qIdx + 1}/${model.questions.length} · Score ${score}/${answeredCount}`
      renderRichText(promptBox, q.prompt, q.tex)

      optsBox.replaceChildren(...q.options.map((opt, idx) => {
        const btn = el('button', 're-opt')
        btn.type = 'button'
        const prefix = q.multi ? (sel.has(idx) ? '[x]' : '[ ]') : `${String.fromCharCode(65 + idx)}.`
        btn.appendChild(el('span', 're-pill', prefix))
        const body = el('span')
        renderRichText(body, opt, q.tex)
        btn.appendChild(body)
        btn.dataset.selected = sel.has(idx) ? '1' : '0'
        if (isDone) {
          if (q.answers.includes(idx)) btn.dataset.state = 'correct'
          else if (sel.has(idx)) btn.dataset.state = 'wrong'
        }
        btn.addEventListener('click', () => {
          if (checked[qIdx]) return
          if (!q.multi) sel.clear()
          if (sel.has(idx) && q.multi) sel.delete(idx)
          else sel.add(idx)
          renderQuiz()
        })
        return btn
      }))

      feedback.style.display = isDone ? 'block' : 'none'
      if (isDone) {
        const ok = isCorrect(qIdx)
        const expl = q.explanation ? ` — ${q.explanation}` : ''
        feedback.textContent = `${ok ? 'Correct' : 'Incorrect'}${expl}`
      }
      prevBtn.disabled = qIdx <= 0
      nextBtn.disabled = qIdx >= model.questions.length - 1
      checkBtn.disabled = sel.size === 0 || isDone
    }

    prevBtn.addEventListener('click', () => { if (qIdx > 0) { qIdx--; renderQuiz() } })
    nextBtn.addEventListener('click', () => { if (qIdx < model.questions.length - 1) { qIdx++; renderQuiz() } })
    checkBtn.addEventListener('click', () => { if (selections[qIdx].size > 0) { checked[qIdx] = true; renderQuiz() } })
    retryBtn.addEventListener('click', () => {
      selections.forEach(s => s.clear())
      checked.fill(false)
      qIdx = 0
      renderQuiz()
    })

    renderQuiz()
    host.replaceChildren(card)
    registerInstance(host, () => {})
    return card
  } catch (err) {
    renderFallback(host, 'RikkaEdu.quiz', err)
    return null
  }
}

function gantt(target, spec) {
  const host = resolveHost(target)
  ensureStyles()
  try {
    const model = layoutGantt(spec)
    const mid = `re_gantt_arrow_${++markerPrefixSeq}`
    const card = el('div', 're-card')
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', spec.title || 'Project Schedule'))
    head.appendChild(el('span', 're-pill', `${model.rows.length} tasks`))
    card.appendChild(head)

    const wrap = el('div', 're-svg-wrap')
    const svg = svgNode('svg', {'data-rikka-bounds': model.bounds.join(' '), viewBox: `0 0 ${model.width} ${model.height}`, style: 'display:block;width:100%;height:auto;max-width:100%'})
    const defs = svgNode('defs')
    const marker = svgNode('marker', {id: mid, viewBox: '0 0 10 10', refX: 8, refY: 5, markerWidth: 6, markerHeight: 6, orient: 'auto-start-reverse'})
    marker.appendChild(svgNode('path', {d: 'M 0 1 L 10 5 L 0 9 z', fill: 'var(--md-on-surface-variant, #64748b)'}))
    defs.appendChild(marker)
    svg.appendChild(defs)

    for (const tick of model.ticks) {
      svg.appendChild(svgNode('line', {x1: tick.x, y1: model.headerH - 4, x2: tick.x, y2: model.height - 12, stroke: 'var(--md-outline-variant, #e2e8f0)', 'stroke-width': 1}))
      const txt = svgNode('text', {x: tick.x, y: 18, 'text-anchor': 'middle', 'font-size': 11, fill: 'var(--md-on-surface-variant, #64748b)'})
      txt.textContent = tick.label
      svg.appendChild(txt)
    }

    const detail = el('div', 're-note')
    detail.style.display = 'none'

    model.rows.forEach((r, idx) => {
      if (idx % 2 === 1) {
        svg.appendChild(svgNode('rect', {x: 0, y: r.rowY, width: model.width, height: model.rowH, fill: 'var(--md-surface-container, #f8fafc)'}))
      }
      const lbl = svgNode('text', {'data-rikka-node': r.id, x: 8, y: r.cy + 4, 'font-size': 12, fill: 'var(--md-on-surface, #1f2328)', 'font-weight': '600'})
      lbl.textContent = r.label
      svg.appendChild(lbl)

      const fillCol = r.color || safeColor(spec.color, 'var(--md-primary, #3b82f6)')
      const group = svgNode('g', {style: 'cursor:pointer'})
      if (r.milestone) {
        group.appendChild(svgNode('polygon', {
          points: `${r.x1},${r.cy - 7} ${r.x1 + 7},${r.cy} ${r.x1},${r.cy + 7} ${r.x1 - 7},${r.cy}`,
          fill: fillCol,
        }))
      } else {
        group.appendChild(svgNode('rect', {x: r.x1, y: r.cy - 9, width: r.barW, height: 18, rx: 5, fill: 'var(--md-primary-container, #dbeafe)', stroke: fillCol, 'stroke-width': 1.2}))
        if (r.fillW > 0) {
          group.appendChild(svgNode('rect', {x: r.x1, y: r.cy - 9, width: r.fillW, height: 18, rx: 5, fill: fillCol, opacity: '0.88'}))
        }
      }
      group.addEventListener('click', () => {
        detail.style.display = 'block'
        detail.textContent = `${r.label}${r.group ? ` [${r.group}]` : ''} · ${r.milestone ? 'Milestone' : `${r.progress}%`}${r.note ? ` — ${r.note}` : ''}`
      })
      svg.appendChild(group)
    })

    for (const e of model.edges) {
      const mx = Math.min(e.x1, e.x2) + Math.abs(e.x2 - e.x1) * 0.5
      svg.appendChild(svgNode('path', {
        'data-rikka-from': e.fromId, 'data-rikka-to': e.toId,
          d: `M${e.x1} ${e.y1} C${mx} ${e.y1} ${mx} ${e.y2} ${e.x2} ${e.y2}`,
        fill: 'none', stroke: 'var(--md-on-surface-variant, #64748b)', 'stroke-width': 1.3, 'marker-end': `url(#${mid})`,
      }))
    }

    wrap.appendChild(svg)
    card.append(wrap, detail)
    host.replaceChildren(card)
    registerInstance(host, () => {})
    return card
  } catch (err) {
    renderFallback(host, 'RikkaEdu.gantt', err)
    return null
  }
}

function board(target, spec) {
  const host = resolveHost(target)
  ensureStyles()
  try {
    const model = normalizeBoard(spec)
    const columns = model.columns.map(c => ({...c, items: [...c.items]}))
    let activeTag = null

    const card = el('div', 're-card')
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', model.title || 'Task Board'))
    card.appendChild(head)

    const tagRow = el('div', 're-row re-no-print')
    tagRow.style.marginBottom = '10px'
    const boardRow = el('div', 're-board')
    card.append(tagRow, boardRow)

    function renderBoard() {
      if (model.tags.length > 0) {
        tagRow.style.display = 'flex'
        const allBtn = el('button', 're-btn', 'All')
        allBtn.type = 'button'
        allBtn.dataset.active = activeTag === null ? '1' : '0'
        allBtn.addEventListener('click', () => { activeTag = null; renderBoard() })
        tagRow.replaceChildren(allBtn, ...model.tags.map(tag => {
          const b = el('button', 're-btn', tag)
          b.type = 'button'
          b.dataset.active = activeTag === tag ? '1' : '0'
          b.addEventListener('click', () => { activeTag = activeTag === tag ? null : tag; renderBoard() })
          return b
        }))
      } else {
        tagRow.style.display = 'none'
      }

      boardRow.replaceChildren(...columns.map((col, colIdx) => {
        const colEl = el('div', 're-col')
        const cHead = el('div', 're-row')
        cHead.style.justifyContent = 'space-between'
        const title = el('div', 're-title', col.title)
        title.style.borderLeft = `3px solid ${col.color}`
        title.style.paddingLeft = '6px'
        const visibleItems = activeTag ? col.items.filter(it => it.tags.includes(activeTag)) : col.items
        cHead.append(title, el('span', 're-pill', String(visibleItems.length)))
        colEl.appendChild(cHead)

        visibleItems.forEach(item => {
          const tCard = el('div', 're-task')
          tCard.appendChild(el('div', null, item.title))
          if (item.desc) tCard.appendChild(el('div', 're-sub', item.desc))
          const metaRow = el('div', 're-row')
          if (item.priority) metaRow.appendChild(el('span', 're-pill', item.priority))
          item.tags.forEach(tg => metaRow.appendChild(el('span', 're-pill', tg)))
          if (metaRow.childElementCount > 0) tCard.appendChild(metaRow)
          if (columns.length > 1) {
            const moveRow = el('div', 're-row re-no-print')
            const moveBtn = el('button', 're-btn', colIdx < columns.length - 1 ? 'Move ->' : '<- Move')
            moveBtn.type = 'button'
            moveBtn.addEventListener('click', () => {
              const idx = col.items.findIndex(x => x.id === item.id)
              if (idx >= 0) {
                col.items.splice(idx, 1)
                const nextIdx = colIdx < columns.length - 1 ? colIdx + 1 : 0
                columns[nextIdx].items.push(item)
                renderBoard()
              }
            })
            moveRow.appendChild(moveBtn)
            tCard.appendChild(moveRow)
          }
          colEl.appendChild(tCard)
        })
        return colEl
      }))
    }

    renderBoard()
    host.replaceChildren(card)
    registerInstance(host, () => {})
    return card
  } catch (err) {
    renderFallback(host, 'RikkaEdu.board', err)
    return null
  }
}

function mindmap(target, spec) {
  const host = resolveHost(target)
  ensureStyles()
  try {
    const collapsed = new Set()
    const card = el('div', 're-card')
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', spec.title || 'Mind Map'))
    const expandBtn = el('button', 're-btn re-no-print', 'Expand All')
    expandBtn.type = 'button'
    head.appendChild(expandBtn)
    const stage = el('div', 're-svg-wrap')
    const note = el('div', 're-note')
    note.style.display = 'none'
    card.append(head, stage, note)

    function drawMap() {
      const m = layoutMindmap(spec, collapsed)
      const svg = svgNode('svg', {'data-rikka-bounds': m.bounds.join(' '), viewBox: `0 0 ${m.width} ${m.height}`, style: 'display:block;width:100%;height:auto;max-width:100%'})
      for (const e of m.edges) {
        svg.appendChild(svgNode('path', {
          'data-rikka-from': e.fromId, 'data-rikka-to': e.toId,
          d: `M${e.x1} ${e.y1} C${e.cx1} ${e.cy1} ${e.cx2} ${e.cy2} ${e.x2} ${e.y2}`,
          fill: 'none', stroke: e.color, 'stroke-width': 2, opacity: '0.75',
        }))
      }
      for (const n of m.nodes) {
        const g = svgNode('g', {'data-rikka-node': n.id, style: n.totalChildren > 0 && n.depth > 0 ? 'cursor:pointer' : 'cursor:default'})
        g.appendChild(svgNode('rect', {
          x: n.x - n.w / 2, y: n.y - n.h / 2, width: n.w, height: n.h, rx: n.depth === 0 ? 12 : 9,
          fill: n.depth === 0 ? 'var(--md-primary-container, #dbeafe)' : 'var(--md-surface-container, #fff)',
          stroke: n.color, 'stroke-width': n.depth === 0 ? 2 : 1.5,
        }))
        const lbl = svgNode('text', {x: n.x, y: n.y + 4, 'text-anchor': 'middle', 'font-size': n.depth === 0 ? 13 : 12, 'font-weight': n.depth === 0 ? '700' : '600', fill: 'var(--md-on-surface, #1f2328)'})
        lbl.textContent = n.collapsed ? `${n.label} (+${n.totalChildren})` : n.label
        g.appendChild(lbl)
        g.addEventListener('click', () => {
          if (n.note) {
            note.style.display = 'block'
            note.textContent = `${n.label}: ${n.note}`
          }
          if (n.depth > 0 && n.totalChildren > 0) {
            if (collapsed.has(n.id)) collapsed.delete(n.id)
            else collapsed.add(n.id)
            drawMap()
          }
        })
        svg.appendChild(g)
      }
      stage.replaceChildren(svg)
    }

    expandBtn.addEventListener('click', () => { collapsed.clear(); drawMap() })
    drawMap()
    host.replaceChildren(card)
    registerInstance(host, () => {})
    return card
  } catch (err) {
    renderFallback(host, 'RikkaEdu.mindmap', err)
    return null
  }
}

function graph(target, spec) {
  const host = resolveHost(target)
  ensureStyles()
  try {
    const model = layoutGraph(spec)
    const mid = `re_graph_arrow_${++markerPrefixSeq}`
    let selectedId = null

    const card = el('div', 're-card')
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', spec.title || 'Architecture Graph'))
    head.appendChild(el('span', 're-pill', `${model.nodes.length} nodes`))
    card.appendChild(head)

    const wrap = el('div', 're-svg-wrap')
    const svg = svgNode('svg', {'data-rikka-bounds': model.bounds.join(' '), viewBox: `0 0 ${model.width} ${model.height}`, style: 'display:block;width:100%;height:auto;max-width:100%'})
    const defs = svgNode('defs')
    const marker = svgNode('marker', {id: mid, viewBox: '0 0 10 10', refX: 9, refY: 5, markerWidth: 6, markerHeight: 6, orient: 'auto-start-reverse'})
    marker.appendChild(svgNode('path', {d: 'M 0 1 L 10 5 L 0 9 z', fill: 'var(--md-on-surface-variant, #64748b)'}))
    defs.appendChild(marker)
    svg.appendChild(defs)

    const info = el('div', 're-note')
    info.style.display = 'none'

    function renderGraphSvg() {
      const children = [defs]
      for (const gb of model.groupBoxes) {
        children.push(svgNode('rect', {x: gb.x, y: gb.y, width: gb.w, height: gb.h, rx: 10, fill: 'var(--md-surface-container, #f8fafc)', stroke: 'var(--md-outline-variant, #cbd5e1)', 'stroke-dasharray': '5 4'}))
        const gl = svgNode('text', {x: gb.x + 10, y: gb.y + 15, 'font-size': 11, 'font-weight': '600', fill: 'var(--md-on-surface-variant, #64748b)'})
        gl.textContent = gb.label
        children.push(gl)
      }

      const activeNeighbors = new Set()
      if (selectedId) {
        activeNeighbors.add(selectedId)
        for (const e of model.edges) {
          if (e.from === selectedId) activeNeighbors.add(e.to)
          if (e.to === selectedId) activeNeighbors.add(e.from)
        }
      }

      for (const e of model.edges) {
        const active = !selectedId || e.from === selectedId || e.to === selectedId
        const attrs = {
          'data-rikka-from': e.from, 'data-rikka-to': e.to,
          d: `M${e.x1} ${e.y1} C${e.cx1} ${e.cy1} ${e.cx2} ${e.cy2} ${e.x2} ${e.y2}`,
          fill: 'none',
          stroke: active && selectedId ? 'var(--md-primary, #3b82f6)' : 'var(--md-on-surface-variant, #64748b)',
          'stroke-width': active && selectedId ? 2 : 1.4,
          'stroke-dasharray': e.dashed ? '5 4' : null,
          opacity: active ? '1' : '0.22',
          'marker-end': `url(#${mid})`,
        }
        if (e.bidirectional) attrs['marker-start'] = `url(#${mid})`
        children.push(svgNode('path', attrs))
        if (e.label) {
          const elbl = svgNode('text', {x: e.labelX, y: e.labelY, 'text-anchor': 'middle', 'font-size': 10, fill: 'var(--md-on-surface-variant, #64748b)', opacity: active ? '1' : '0.25'})
          elbl.textContent = e.label
          children.push(elbl)
        }
      }

      for (const n of model.nodes) {
        const active = !selectedId || activeNeighbors.has(n.id)
        const g = svgNode('g', {'data-rikka-node': n.id, style: 'cursor:pointer', opacity: active ? '1' : '0.35'})
        g.appendChild(svgNode('rect', {
          x: n.x - n.w / 2, y: n.y - n.h / 2, width: n.w, height: n.h, rx: 10,
          fill: selectedId === n.id ? 'var(--md-primary-container, #dbeafe)' : 'var(--md-surface-container-low, #fff)',
          stroke: selectedId === n.id ? 'var(--md-primary, #3b82f6)' : 'var(--md-outline-variant, #94a3b8)',
          'stroke-width': selectedId === n.id ? 2 : 1.3,
        }))
        const t = svgNode('text', {x: n.x, y: n.sub ? n.y - 3 : n.y + 4, 'text-anchor': 'middle', 'font-size': 12.5, 'font-weight': '600', fill: 'var(--md-on-surface, #1f2328)'})
        t.textContent = n.label
        g.appendChild(t)
        if (n.sub) {
          const s = svgNode('text', {x: n.x, y: n.y + 13, 'text-anchor': 'middle', 'font-size': 10.5, fill: 'var(--md-on-surface-variant, #64748b)'})
          s.textContent = n.sub
          g.appendChild(s)
        }
        g.addEventListener('click', ev => {
          ev.stopPropagation()
          selectedId = selectedId === n.id ? null : n.id
          if (selectedId) {
            info.style.display = 'block'
            info.textContent = `${n.label}${n.sub ? ` (${n.sub})` : ''}`
          } else {
            info.style.display = 'none'
          }
          renderGraphSvg()
        })
        children.push(g)
      }
      svg.replaceChildren(...children)
    }

    svg.addEventListener('click', () => {
      if (selectedId) { selectedId = null; info.style.display = 'none'; renderGraphSvg() }
    })
    renderGraphSvg()
    wrap.appendChild(svg)
    card.append(wrap, info)
    host.replaceChildren(card)
    registerInstance(host, () => {})
    return card
  } catch (err) {
    renderFallback(host, 'RikkaEdu.graph', err)
    return null
  }
}

function compare(target, spec) {
  const host = resolveHost(target)
  ensureStyles()
  try {
    if (!spec || spec.before == null || spec.after == null) {
      throw new Error('RikkaEdu.compare requires before and after media')
    }
    let split = Math.max(0, Math.min(100, Number(spec.initial ?? 50)))
    const card = el('div', 're-card')
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', spec.title || 'Before / After'))
    const pctBadge = el('span', 're-pill', `${Math.round(split)}%`)
    head.appendChild(pctBadge)
    card.appendChild(head)

    const wrap = el('div', 're-compare-wrap')
    const afterLayer = el('div', 're-compare-layer')
    afterLayer.appendChild(buildMediaElement(spec.after, spec.after?.label || 'After'))
    const beforeOverlay = el('div', 're-compare-over')
    const beforeLayer = el('div', 're-compare-layer')
    beforeLayer.appendChild(buildMediaElement(spec.before, spec.before?.label || 'Before'))
    beforeOverlay.appendChild(beforeLayer)
    const line = el('div', 're-compare-line')
    wrap.append(afterLayer, beforeOverlay, line)

    const sliderBar = el('div', 're-row re-no-print')
    sliderBar.style.marginTop = '8px'
    const leftLbl = el('span', 're-sub', spec.before?.label || 'Before')
    const slider = el('input', 're-range')
    slider.type = 'range'
    slider.min = '0'
    slider.max = '100'
    slider.value = String(split)
    slider.style.flex = '1'
    const rightLbl = el('span', 're-sub', spec.after?.label || 'After')
    sliderBar.append(leftLbl, slider, rightLbl)

    function applySplit() {
      beforeOverlay.style.clipPath = `inset(0 ${100 - split}% 0 0)`
      line.style.left = `${split}%`
      pctBadge.textContent = `${Math.round(split)}%`
    }
    slider.addEventListener('input', () => { split = Number(slider.value); applySplit() })

    applySplit()
    card.append(wrap, sliderBar)
    host.replaceChildren(card)
    registerInstance(host, () => {})
    return card
  } catch (err) {
    renderFallback(host, 'RikkaEdu.compare', err)
    return null
  }
}

function annotate(target, spec) {
  const host = resolveHost(target)
  ensureStyles()
  try {
    const spots = Array.isArray(spec?.hotspots) ? spec.hotspots : []
    if (!spec || (!spec.svg && !spec.src) || spots.length === 0) {
      throw new Error('RikkaEdu.annotate requires svg/src media and non-empty hotspots')
    }
    let activeIdx = 0
    const card = el('div', 're-card')
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', spec.title || 'Hotspot Diagram'))
    head.appendChild(el('span', 're-pill', `${spots.length} pins`))
    card.appendChild(head)

    const stage = el('div', 're-annot-stage')
    stage.appendChild(buildMediaElement({svg: spec.svg, src: spec.src}, spec.title))
    const detail = el('div', 're-note')
    const legend = el('div', 're-row')
    legend.style.marginTop = '8px'

    const pins = spots.map((h, i) => {
      const x = Math.max(4, Math.min(96, Number(h.x ?? 50)))
      const y = Math.max(4, Math.min(96, Number(h.y ?? 50)))
      const btn = el('button', 're-pin', String(i + 1))
      btn.type = 'button'
      btn.style.left = `${x}%`
      btn.style.top = `${y}%`
      btn.addEventListener('click', () => { activeIdx = i; syncPins() })
      stage.appendChild(btn)
      return btn
    })

    const chips = spots.map((h, i) => {
      const chip = el('button', 're-btn', `${i + 1}. ${h.label ?? ''}`)
      chip.type = 'button'
      chip.addEventListener('click', () => { activeIdx = i; syncPins() })
      legend.appendChild(chip)
      return chip
    })

    function syncPins() {
      pins.forEach((p, i) => { p.dataset.active = i === activeIdx ? '1' : '0' })
      chips.forEach((c, i) => { c.dataset.active = i === activeIdx ? '1' : '0' })
      const h = spots[activeIdx]
      detail.textContent = `${activeIdx + 1}. ${h.label ?? ''}${h.detail ? ` — ${h.detail}` : ''}`
    }

    syncPins()
    card.append(stage, detail, legend)
    host.replaceChildren(card)
    registerInstance(host, () => {})
    return card
  } catch (err) {
    renderFallback(host, 'RikkaEdu.annotate', err)
    return null
  }
}

function gallery(target, spec) {
  const host = resolveHost(target)
  ensureStyles()
  try {
    const items = Array.isArray(spec?.items) ? spec.items : []
    if (items.length === 0) throw new Error('RikkaEdu.gallery requires non-empty items array')
    let active = 0

    const card = el('div', 're-card')
    const head = el('div', 're-head')
    head.appendChild(el('div', 're-title', spec.title || 'Gallery'))
    const badge = el('span', 're-pill')
    head.appendChild(badge)
    const stage = el('div', 're-gallery-stage')
    const caption = el('div', 're-note')
    const bar = el('div', 're-row re-no-print')
    bar.style.marginTop = '8px'
    const prevBtn = el('button', 're-btn', 'Prev')
    const nextBtn = el('button', 're-btn', 'Next')
    prevBtn.type = 'button'
    nextBtn.type = 'button'
    const dots = items.map((it, i) => {
      const b = el('button', 're-btn', it.title ? String(it.title) : String(i + 1))
      b.type = 'button'
      b.addEventListener('click', () => { active = i; renderSlide() })
      return b
    })
    bar.append(prevBtn, ...dots, nextBtn)

    function renderSlide() {
      const item = items[active]
      badge.textContent = `${active + 1} / ${items.length}`
      stage.replaceChildren(buildMediaElement(item, item.title || `Item ${active + 1}`))
      const text = [item.title, item.caption].filter(Boolean).join(' — ')
      caption.style.display = text ? 'block' : 'none'
      caption.textContent = text
      prevBtn.disabled = active <= 0
      nextBtn.disabled = active >= items.length - 1
      dots.forEach((d, i) => { d.dataset.active = i === active ? '1' : '0' })
    }

    prevBtn.addEventListener('click', () => { if (active > 0) { active--; renderSlide() } })
    nextBtn.addEventListener('click', () => { if (active < items.length - 1) { active++; renderSlide() } })

    renderSlide()
    card.append(head, stage, caption, bar)
    host.replaceChildren(card)
    registerInstance(host, () => {})
    return card
  } catch (err) {
    renderFallback(host, 'RikkaEdu.gallery', err)
    return null
  }
}

function destroy(target) {
  const host = typeof target === 'string' ? document.querySelector(target) : target
  if (!host) return
  const entry = instances.get(host)
  if (entry) entry.cleanup()
  instances.delete(host)
  host.replaceChildren()
}

if (typeof window !== 'undefined' && typeof window.addEventListener === 'function') {
  window.addEventListener('rikka-theme-change', () => {
    for (const [host, entry] of instances) {
      if (!host.isConnected) {
        entry.cleanup()
        instances.delete(host)
      } else if (entry.onThemeChange) {
        try { entry.onThemeChange() } catch {}
      }
    }
  })
}

globalThis.RikkaEdu = {
  lab,
  stepper,
  flashcards,
  quiz,
  gantt,
  board,
  mindmap,
  graph,
  compare,
  annotate,
  gallery,
  destroy,
}
