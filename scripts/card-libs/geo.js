import {geometry, xy, add, delta, normal, unit, finite, positive, mapping} from './geometry.js'

const ink = 'var(--md-on-surface,currentColor)'
const accent = 'var(--md-primary,currentColor)'
const ns = 'http://www.w3.org/2000/svg'
const offsets = {n: [-50,-100], ne: [0,-100], e: [0,-50], se: [0,0],
  s: [-50,0], sw: [-100,0], w: [-100,-50], nw: [-100,-100], center: [-50,-50]}

function node(parent, tag, attrs) {
  const el = document.createElementNS(ns, tag)
  for (const [key, value] of Object.entries(attrs)) {
    if (value != null) el.setAttribute(key, typeof value === 'number' ? finite(value) : value)
  }
  parent.appendChild(el)
  return el
}

// Clip a line or ray in math space before serializing a path.
function clip(a, b, bounds, ray) {
  let lo = ray ? 0 : -Infinity, hi = Infinity
  a = xy(a)
  const d = unit(delta(a, b))
  for (const [axis, min, max] of [['x', bounds[0], bounds[2]], ['y', bounds[1], bounds[3]]]) {
    if (!d[axis]) {
      if (a[axis] < min || a[axis] > max) return null
      continue
    }
    const u = (min - a[axis]) / d[axis], v = (max - a[axis]) / d[axis]
    lo = Math.max(lo, Math.min(u, v))
    hi = Math.min(hi, Math.max(u, v))
  }
  return lo < hi ? [add(a,d,lo), add(a,d,hi)] : null
}

function board(target, options = {}) {
  const host = typeof target === 'string' ? document.querySelector(target) : target
  const bounds = options.viewBox ?? [-5,-4,5,4]
  const map = mapping(bounds, options.width ?? 600)
  const {width, height, scale, toPx} = map
  const frame = document.createElement('div')
  frame.style.cssText = 'position:relative;width:100%;color:var(--md-on-surface,inherit)'
  const svg = node(frame, 'svg', {viewBox: `0 0 ${width} ${height}`,
    style: 'display:block;width:100%;height:auto;overflow:hidden', 'stroke-linejoin': 'round'})
  host.replaceChildren(frame)
  const layers = new Map()
  function layer(name = 'default') {
    if (!layers.has(name)) layers.set(name, node(svg, 'g', {'data-layer': name}))
    return layers.get(name)
  }
  function draw(tag, attrs, o) {
    return node(layer(o.layer), tag, {stroke: o.color ?? ink, 'stroke-width': o.width ?? 1.8,
      'stroke-dasharray': o.dashed ? '6 4' : null, fill: o.fill ?? 'none',
      'fill-opacity': o.fillOpacity, ...attrs})
  }
  function label(anchor, text, o = {}) {
    const p = toPx(anchor)
    const [x,y] = offsets[o.anchor ?? o.align ?? 'center'] ?? offsets.center
    const span = document.createElement('span')
    span.style.cssText = 'position:absolute;pointer-events:none;white-space:nowrap'
    span.style.left = p.x / width * 100 + '%'
    span.style.top = p.y / height * 100 + '%'
    span.style.transform = `translate(${x}%,${y}%) translate(${finite(o.dx ?? 0)}px,${finite(o.dy ?? 0)}px)`
    span.style.color = o.color ?? ink
    span.textContent = String(text)
    if (o.tex && globalThis.katex?.render) {
      try {
        globalThis.katex.render(String(text), span, {throwOnError:false, trust:false})
      } catch {
        span.textContent = String(text)
      }
    } else if (o.tex) {
      span.title = 'KaTeX unavailable'
    }
    frame.appendChild(span)
    return span
  }
  function point(p, o = {}) {
    const v = toPx(p)
    const el = draw('circle', {cx:v.x, cy:v.y, r:positive(o.size ?? 4),
      fill:o.color ?? accent, stroke:'none'}, o)
    if (o.label != null) label(p, o.label, {anchor:'ne', dx:4, dy:-3, ...o})
    return el
  }
  function segment(a, b, o = {}) {
    const p = toPx(a), q = toPx(b)
    const el = draw('line', {x1:p.x,y1:p.y,x2:q.x,y2:q.y}, o)
    if (o.label != null) label(geometry.midpoint(a,b), o.label, {anchor:'n',dy:-4,...o})
    return {a:xy(a), b:xy(b), el}
  }
  function extended(a,b,o,ray) {
    const ends = clip(a,b,bounds,ray)
    if (ends) segment(...ends,o)
    return {a:xy(a),b:xy(b)}
  }
  function path(points, o, closed = true) {
    return draw(closed ? 'polygon' : 'polyline', {points:points.map(p => `${p.x},${p.y}`).join(' ')}, o)
  }
  function arrow(a,b,o={}) {
    const p = toPx(a), q = toPx(b), d = unit(delta(p,q))
    const head = Math.min(positive(o.head ?? 12), Math.hypot(q.x-p.x,q.y-p.y) / 2)
    const base = add(q,d,-head)
    const result = segment(a,b,o)
    path([q,add(base,normal(d),head*.4),add(base,normal(d),-head*.4)],
      {layer:o.layer, color:'none', fill:o.color ?? ink})
    return result
  }
  function circle(c,r,o={}) {
    const p = toPx(c)
    const el = draw('circle', {cx:p.x,cy:p.y,r:positive(r)*scale},o)
    return {c:xy(c),r,el}
  }
  function angleArc(o,a,b,opts={}) {
    const r = positive(opts.r ?? 28/scale)
    const u = unit(delta(o,a)), v = unit(delta(o,b))
    const p = toPx(add(xy(o),u,r)), q = toPx(add(xy(o),v,r))
    const cross = u.x*v.y-u.y*v.x
    const el = draw('path', {d:`M${p.x} ${p.y} A${r*scale} ${r*scale} 0 0 ${cross < 0 ? 1 : 0} ${q.x} ${q.y}`},opts)
    if (opts.label != null) {
      const dir = Math.abs(cross) < 1e-10 && u.x*v.x + u.y*v.y < 0 ? normal(u) : unit(add(u,v))
      label(add(xy(o),dir,r+16/scale),opts.label,opts)
    }
    return el
  }
  function rightAngle(a,o,b,opts={}) {
    const size = positive(opts.size ?? 16/scale)
    const p = add(xy(o),unit(delta(o,a)),size)
    const q = add(xy(o),unit(delta(o,b)),size)
    return path([p,add(p,delta(o,q)),q].map(v=>toPx(v)),opts,false)
  }
  function tickMarks(seg,count=1,opts={}) {
    if (!Number.isInteger(count) || count < 1 || count > 16) throw new RangeError('Invalid tick count')
    const p = toPx(seg.a ?? seg[0]), q = toPx(seg.b ?? seg[1])
    const d = unit(delta(p,q)), n = normal(d)
    for (let i=0;i<count;i++) {
      const m = add(geometry.midpoint(p,q),d,6*(i-(count-1)/2))
      path([add(m,n,-6),add(m,n,6)],opts,false)
    }
  }

  const [xmin,ymin,xmax,ymax] = bounds
  if (options.grid) {
    const step = positive(options.unit ?? 1)
    const grid = {layer:'grid',color:'var(--md-outline-variant,#999)',width:1}
    const lines = (start,end,fn) => {
      const first = Math.ceil(start/step), last = Math.floor(end/step)
      if (!Number.isSafeInteger(first) || !Number.isSafeInteger(last) || last-first>500)
        throw new RangeError('Grid too dense')
      for (let i=first;i<=last;i++) fn(i*step)
    }
    lines(xmin,xmax,x=>segment([x,ymin],[x,ymax],grid))
    lines(ymin,ymax,y=>segment([xmin,y],[xmax,y],grid))
  }
  if (options.axes) {
    segment([xmin,0],[xmax,0],{layer:'axes'})
    segment([0,ymin],[0,ymax],{layer:'axes'})
  }
  return {...map, svg, layer, label, addLabel:label, point, points:(ps,o)=>ps.map(p=>point(p,o)),
    segment, line:(a,b,o)=>extended(a,b,o,false), ray:(a,b,o)=>extended(a,b,o,true),
    circle, circle3(a,b,c,o) {
      const s = geometry.circle3(a,b,c)
      return circle(s.c,s.r,o)
    },
    polygon:(ps,o={})=>path(ps.map(p=>toPx(p)),{fill:o.fillOpacity ? accent : 'none', ...o}),
    arrow, vector:(a,v,o)=>arrow(a,add(xy(a),xy(v)),o), angleArc, rightAngle, tickMarks}
}

globalThis.RikkaGeo = {...geometry, board}
