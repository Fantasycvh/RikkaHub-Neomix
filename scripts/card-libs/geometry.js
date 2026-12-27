import F from '@flatten-js/core'

// Private to this bundle. The default 1e-6 collapses small constructions.
const EPS = 1e-10
F.DP_TOL = EPS

export function finite(x) {
  if (!Number.isFinite(x)) throw new RangeError('Expected a finite coordinate')
  return x
}

export function positive(x) {
  if (finite(x) <= 0) throw new RangeError('Expected a positive length')
  return x
}

export function xy(p) {
  return Array.isArray(p) ? {x: finite(p[0]), y: finite(p[1])} : {x: finite(p.x), y: finite(p.y)}
}

export function add(p, v, factor = 1) {
  return xy([p.x + v.x * factor, p.y + v.y * factor])
}

export function delta(a, b) {
  a = xy(a)
  b = xy(b)
  return xy([b.x - a.x, b.y - a.y])
}

export function unit(v) {
  const length = Math.hypot(v.x, v.y)
  if (length < EPS) throw new RangeError('Undefined direction')
  return {x: v.x / length, y: v.y / length}
}

export const normal = v => ({x: -v.y, y: v.x})
const point = p => F.point(xy(p).x, xy(p).y)
const line = l => {
  const a = xy(l.a ?? l[0])
  const d = unit(delta(a, l.b ?? l[1]))
  return F.line(point(a), F.vector(-d.y, d.x))
}
const circle = s => F.circle(point(s.c), positive(s.r))
const midpoint = (a, b) => add(xy(a), delta(a, b), .5)
const foot = (p, l) => xy(point(p).projectionOn(line(l)))
const through = (p, d) => ({a: xy(p), b: add(xy(p), unit(d))})
const direction = l => delta(l.a ?? l[0], l.b ?? l[1])
const parallelLine = (p, l) => through(p, direction(l))
const perpendicularLine = (p, l) => through(p, normal(direction(l)))
const bisector = (o, a, b) => through(o, add(unit(delta(o, a)), unit(delta(o, b))))
const intersectLL = (a, b) => line(a).intersect(line(b)).map(xy)[0] ?? null
const intersectLC = (l, s) => line(l).intersect(circle(s)).map(xy)
function intersectCC(a, b) {
  const left = circle(a)
  const right = circle(b)
  // Coincident circles have no isolated intersection. Flatten returns a representative.
  if (left.pc.equalTo(right.pc)) return []
  return left.intersect(right).map(xy)
}

function tangentPoints(p, s) {
  const d = delta(p, s.c)
  const length = Math.hypot(d.x, d.y)
  if (length < positive(s.r) - EPS) return []
  if (Math.abs(length - s.r) < EPS) return [xy(p)]
  return intersectCC(s, {c: midpoint(p, s.c), r: length / 2})
}

function circle3(a, b, c) {
  const center = intersectLL(perpendicularLine(midpoint(a, b), [a, b]),
    perpendicularLine(midpoint(a, c), [a, c]))
  if (!center) throw new RangeError('Collinear points')
  const v = delta(center, a)
  return {c: center, r: Math.hypot(v.x, v.y)}
}

export function mapping(bounds, width) {
  if (bounds.length !== 4) throw new RangeError('Expected [xmin,ymin,xmax,ymax]')
  const [xmin, ymin, xmax, ymax] = bounds.map(finite)
  const scale = positive(width) / positive(xmax - xmin)
  const height = positive(scale * positive(ymax - ymin))
  return {
    width, height, scale,
    toPx(p, y) {
      const v = xy(y === undefined ? p : [p, y])
      return xy([(v.x - xmin) * scale, (ymax - v.y) * scale])
    },
    fromPx(p, y) {
      const v = xy(y === undefined ? p : [p, y])
      return xy([xmin + v.x / scale, ymax - v.y / scale])
    },
  }
}

export const geometry = {midpoint, foot, parallelLine, perpendicularLine, bisector,
  intersectLL, intersectLC, intersectCC, tangentPoints, circle3, mapping}
