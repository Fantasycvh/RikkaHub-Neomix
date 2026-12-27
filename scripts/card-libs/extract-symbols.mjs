import {strict as assert} from 'node:assert'

const round = n => Math.round(n * 1000) / 1000
const pt = (x, y) => [round(x), round(y)]

function transformPts(points, fn) {
  return points.map(p => {
    const [x, y] = fn(p.x, p.y)
    return pt(x, y)
  })
}

function decimate(points, maxPts = 11) {
  if (points.length <= maxPts) return points
  const out = [points[0]]
  const step = (points.length - 1) / (maxPts - 1)
  for (let i = 1; i < maxPts - 1; i++) out.push(points[Math.round(i * step)])
  out.push(points[points.length - 1])
  return out
}

function extractPrims(sym, fn, opts = {}) {
  const paths = []
  const circles = []
  for (const p of sym.primitives) {
    if (p.type === 'text') continue
    if (p.color === 'transparent') continue
    if (p.type === 'circle') {
      if (!(p.radius > 0)) continue
      const [cx, cy] = fn(p.x, p.y)
      circles.push({cx: round(cx), cy: round(cy), r: round(p.radius * (opts.rScale ?? 1)), fill: !!p.fill})
    } else if (p.type === 'path') {
      if (opts.filter && !opts.filter(p)) continue
      let pts = transformPts(p.points, fn)
      if (opts.decimate && pts.length > opts.decimate) pts = decimate(pts, opts.decimate)
      paths.push({pts, fill: !!p.fill})
    }
  }
  return {paths, circles}
}

function portOf(sym, label) {
  const port = sym.ports.find(p => p.labels.includes(label))
  assert(port, `Missing port ${label}`)
  return port
}

function arrowProjectionAlongLeg(triPts, legStart, legEnd) {
  // Identify the base edge as the triangle edge most perpendicular to the leg axis.
  const pts = triPts.slice(0, 3)
  const vx = legEnd.x - legStart.x, vy = legEnd.y - legStart.y
  const vLen = Math.hypot(vx, vy) || 1
  const ux = vx / vLen, uy = vy / vLen
  const edges = [
    [0, 1, 2],
    [1, 2, 0],
    [2, 0, 1],
  ]
  let best = edges[0], bestCos = Infinity
  for (const e of edges) {
    const a = pts[e[0]], b = pts[e[1]]
    const elen = Math.hypot(b.x - a.x, b.y - a.y) || 1
    const cos = Math.abs(((b.x - a.x) * ux + (b.y - a.y) * uy) / elen)
    if (cos < bestCos) {
      bestCos = cos
      best = e
    }
  }
  const a = pts[best[0]], b = pts[best[1]], tip = pts[best[2]]
  const baseMid = {x: (a.x + b.x) / 2, y: (a.y + b.y) / 2}
  return (tip.x - baseMid.x) * ux + (tip.y - baseMid.y) * uy
}

function verifyDiodeUpstream(sym, name) {
  const anode = portOf(sym, 'anode')
  const cathode = portOf(sym, 'cathode')
  assert(anode.x < cathode.x, `${name}: expected anode left of cathode`)
  const verts = sym.primitives.filter(p => p.type === 'path').flatMap(p => p.points)
  const minX = Math.min(...verts.map(v => v.x)), maxX = Math.max(...verts.map(v => v.x))
  assert(minX <= anode.x + 0.01 && maxX >= cathode.x - 0.01, `${name}: port span mismatch`)
}

export function extractSymbols(upstream) {
  assert(upstream && typeof upstream === 'object', 'Expected upstream symbols map')

  // 1. Resistors (IEC box & ANSI zigzag)
  const boxRes = upstream.boxresistor_right
  assert(boxRes, 'boxresistor_right missing')
  const rScale = 2.4
  const rIec = extractPrims(boxRes, (x, y) => [x * rScale, y * rScale], {
    filter: p => Math.abs(p.points[0].x - p.points[1].x) < 0.35 || p.points.length > 2,
  })
  // Normalize leads cleanly to [-1, 0]..[-0.48, 0] and [0.48, 0]..[1, 0]
  const resistor = {
    pins: {p1: {x: -1, y: 0, dir: [-1, 0]}, p2: {x: 1, y: 0, dir: [1, 0]}},
    aliases: {'1': 'p1', '2': 'p2', a: 'p1', b: 'p2'},
    paths: [
      {pts: [[-1, 0], [-0.48, 0]], fill: false},
      {pts: [[0.48, 0], [1, 0]], fill: false},
      ...rIec.paths.filter(p => p.pts.length > 2),
    ],
    circles: [],
    glyphs: [],
  }

  const ansiRes = upstream.resistor_right
  assert(ansiRes, 'resistor_right missing')
  const rAnsi = extractPrims(ansiRes, (x, y) => [x * 2.1, (y - 0.04) * 2.1])
  const resistor_ansi = {
    pins: {p1: {x: -1, y: 0, dir: [-1, 0]}, p2: {x: 1, y: 0, dir: [1, 0]}},
    aliases: {'1': 'p1', '2': 'p2', a: 'p1', b: 'p2'},
    paths: [
      {pts: [[-1, 0], [-0.44, 0]], fill: false},
      {pts: [[0.44, 0], [1, 0]], fill: false},
      ...rAnsi.paths.filter(p => p.pts.every(pt => Math.abs(pt[0]) <= 0.46)),
    ],
    circles: [],
    glyphs: [],
  }

  // 2. Potentiometer (IEC box + wiper arrow; ANSI zigzag from potentiometer3_right)
  const potUp = upstream.potentiometer3_right
  assert(potUp && potUp.ports.length === 3, 'potentiometer3_right must have 3 ports')
  const potAnsiPrims = extractPrims(potUp, (x, y) => [x * 2.1, y * 2.1])
  // Verify wiper arrow points up toward body (tip y > base y)
  const potArrow = potUp.primitives.find(p => p.type === 'path' && p.fill)
  assert(potArrow && arrowProjectionAlongLeg(potArrow.points, {x: 0, y: -0.4}, {x: 0, y: 0}) > 0, 'pot wiper arrow must point into resistor')
  const potentiometer_ansi = {
    pins: {p1: {x: -1, y: 0, dir: [-1, 0]}, p2: {x: 1, y: 0, dir: [1, 0]}, wiper: {x: 0, y: -1, dir: [0, -1]}},
    aliases: {'1': 'p1', '2': 'p2', '3': 'wiper', w: 'wiper'},
    paths: [
      {pts: [[-1, 0], [-0.63, 0]], fill: false},
      {pts: [[0.63, 0], [1, 0]], fill: false},
      {pts: [[0, -1], [0, -0.35]], fill: false},
      ...potAnsiPrims.paths.filter(p => p.pts.length > 2),
    ],
    circles: [],
    glyphs: [],
  }
  const potentiometer = {
    pins: {p1: {x: -1, y: 0, dir: [-1, 0]}, p2: {x: 1, y: 0, dir: [1, 0]}, wiper: {x: 0, y: -1, dir: [0, -1]}},
    aliases: {'1': 'p1', '2': 'p2', '3': 'wiper', w: 'wiper'},
    paths: [
      ...resistor.paths,
      {pts: [[0, -1], [0, -0.25]], fill: false},
      {pts: [[0, -0.2], [0.09, -0.36], [-0.09, -0.36], [0, -0.2]], fill: true},
    ],
    circles: [],
    glyphs: [],
  }

  // 3. Capacitors (non-polarized & polarized)
  const capUp = upstream.capacitor_right
  assert(capUp, 'capacitor_right missing')
  const capScale = 2.2
  const capPrims = extractPrims(capUp, (x, y) => [x * capScale, y * capScale], {
    filter: p => Math.abs(p.points[0].x - p.points[1].x) < 0.05,
  })
  const capacitor = {
    pins: {p1: {x: -1, y: 0, dir: [-1, 0]}, p2: {x: 1, y: 0, dir: [1, 0]}},
    aliases: {'1': 'p1', '2': 'p2', a: 'p1', b: 'p2'},
    paths: [
      {pts: [[-1, 0], [-0.132, 0]], fill: false},
      {pts: [[0.132, 0], [1, 0]], fill: false},
      ...capPrims.paths,
    ],
    circles: [],
    glyphs: [],
  }

  const cpolUp = upstream.capacitor_polarized_right
  assert(cpolUp, 'capacitor_polarized_right missing')
  const cpolPos = portOf(cpolUp, 'pos'), cpolNeg = portOf(cpolUp, 'neg')
  assert(cpolPos.x < cpolNeg.x, 'cap_pol pos must be left')
  // Verify straight plate is on pos (left) side and curved plate on neg (right) side
  const cpolPlates = cpolUp.primitives.filter(p => p.type === 'path' && p.points.length >= 2 && Math.abs(p.points[0].y - p.points[p.points.length - 1].y) > 0.25)
  assert.equal(cpolPlates.length, 2, 'cap_pol expected 2 plates')
  const curved = cpolPlates.find(p => p.points.length > 4)
  const straight = cpolPlates.find(p => p.points.length === 2)
  assert(curved && straight && straight.points[0].x < curved.points[0].x, 'cap_pol straight plate must be on + side')
  const cpolPrims = extractPrims(cpolUp, (x, y) => [(x - 0.018) * 2.2, y * 2.2], {
    filter: p => p.points.length === 2 && Math.abs(p.points[0].y - p.points[1].y) > 0.25 || p.points.length > 4,
    decimate: 9,
  })
  assert.equal(cpolPrims.circles.length, 0, 'cap_pol dummy r=0 circles must be stripped')
  const cap_pol = {
    pins: {pos: {x: -1, y: 0, dir: [-1, 0]}, neg: {x: 1, y: 0, dir: [1, 0]}},
    aliases: {p1: 'pos', p2: 'neg', '+': 'pos', '-': 'neg', '1': 'pos', '2': 'neg'},
    paths: [
      {pts: [[-1, 0], [-0.04, 0]], fill: false},
      {pts: [[0.04, 0], [1, 0]], fill: false},
      ...cpolPrims.paths,
    ],
    circles: [],
    glyphs: [{text: '+', x: -0.34, y: 0.36, size: 13}],
  }

  // 4. Inductor (decimated coil polylines)
  const indUp = upstream.inductor_right
  assert(indUp, 'inductor_right missing')
  const indPrims = extractPrims(indUp, (x, y) => [x * 1.5, (y + 0.024) * 2.2], {
    filter: p => p.points.length > 4,
    decimate: 11,
  })
  assert(indPrims.paths.length === 4, 'inductor must have 4 coils')
  const indLeft = indPrims.paths[0].pts[indPrims.paths[0].pts.length - 1][0]
  const indRight = indPrims.paths[indPrims.paths.length - 1].pts[0][0]
  const inductor = {
    pins: {p1: {x: -1, y: 0, dir: [-1, 0]}, p2: {x: 1, y: 0, dir: [1, 0]}},
    aliases: {'1': 'p1', '2': 'p2', a: 'p1', b: 'p2'},
    paths: [
      {pts: [[-1, 0], [Math.min(-0.59, indLeft), 0]], fill: false},
      {pts: [[Math.max(0.59, indRight), 0], [1, 0]], fill: false},
      ...indPrims.paths,
    ],
    circles: [],
    glyphs: [],
  }

  // 5. Diodes: standard, LED, Zener
  const diodeScale = 1.8
  function makeDiode(name, extraFilter = () => true) {
    const sym = upstream[name]
    assert(sym, `${name} missing`)
    verifyDiodeUpstream(sym, name)
    const yOff = name === 'led_right' ? 0 : (name === 'zener_diode_right' ? 0.044 : 0.04)
    const body = extractPrims(sym, (x, y) => [x * diodeScale, (y - yOff) * diodeScale], {
      filter: p => {
        const xs = p.points.map(v => v.x)
        const span = Math.max(...xs) - Math.min(...xs)
        const isLead = p.points.length === 2 && Math.abs(p.points[0].y - p.points[1].y) < 0.02 && span > 0.3
        return !isLead && extraFilter(p)
      },
    })
    return {
      pins: {a: {x: -1, y: 0, dir: [-1, 0]}, k: {x: 1, y: 0, dir: [1, 0]}},
      aliases: {anode: 'a', cathode: 'k', pos: 'a', neg: 'k', p1: 'a', p2: 'k', '1': 'a', '2': 'k'},
      paths: [
        {pts: [[-1, 0], [-0.22, 0]], fill: false},
        {pts: [[0.255, 0], [1, 0]], fill: false},
        ...body.paths,
      ],
      circles: [],
      glyphs: [],
    }
  }
  const diode = makeDiode('diode_right')
  const led = makeDiode('led_right')
  const zener = makeDiode('zener_diode_right')

  // 6. Bridge rectifier (4-diode diamond, pins: ac1=[0,1], ac2=[0,-1], pos=[1,0], neg=[-1,0])
  // Electrical verification:
  //   neg (-1,0) -> ac1 (0,1): cathode at ac1, anode at neg
  //   neg (-1,0) -> ac2 (0,-1): cathode at ac2, anode at neg
  //   ac1 (0,1)  -> pos (1,0): cathode at pos, anode at ac1
  //   ac2 (0,-1) -> pos (1,0): cathode at pos, anode at ac2
  function diamondDiode(from, to) {
    const mx = (from[0] + to[0]) / 2, my = (from[1] + to[1]) / 2
    const dx = to[0] - from[0], dy = to[1] - from[1]
    const len = Math.hypot(dx, dy)
    const ux = dx / len, uy = dy / len
    const nx = -uy, ny = ux
    const h = 0.13, w = 0.12
    const ax = mx - ux * h, ay = my - uy * h
    const kx = mx + ux * h, ky = my + uy * h
    return [
      {pts: [pt(from[0], from[1]), pt(ax, ay)], fill: false},
      {pts: [pt(kx, ky), pt(to[0], to[1])], fill: false},
      {pts: [pt(ax + nx * w, ay + ny * w), pt(ax - nx * w, ay - ny * w), pt(kx, ky), pt(ax + nx * w, ay + ny * w)], fill: false},
      {pts: [pt(kx + nx * w, ky + ny * w), pt(kx - nx * w, ky - ny * w)], fill: false},
    ]
  }
  const bridge = {
    pins: {
      ac1: {x: 0, y: 1, dir: [0, 1]},
      ac2: {x: 0, y: -1, dir: [0, -1]},
      pos: {x: 1, y: 0, dir: [1, 0]},
      neg: {x: -1, y: 0, dir: [-1, 0]},
    },
    aliases: {top: 'ac1', bottom: 'ac2', '+': 'pos', '-': 'neg', right: 'pos', left: 'neg'},
    paths: [
      {pts: [[0, 1], [0, 0.78]], fill: false},
      {pts: [[0, -1], [0, -0.78]], fill: false},
      {pts: [[1, 0], [0.78, 0]], fill: false},
      {pts: [[-1, 0], [-0.78, 0]], fill: false},
      ...diamondDiode([-0.78, 0], [0, 0.78]),
      ...diamondDiode([-0.78, 0], [0, -0.78]),
      ...diamondDiode([0, 0.78], [0.78, 0]),
      ...diamondDiode([0, -0.78], [0.78, 0]),
    ],
    circles: [],
    glyphs: [
      {text: '+', x: 0.37, y: 0.0, size: 10},
      {text: '−', x: -0.37, y: 0.0, size: 10},
      {text: '~', x: 0, y: 0.4, size: 10},
      {text: '~', x: 0, y: -0.4, size: 10},
    ],
  }

  // 7. Battery (rotated from battery_right so long plate is at pos=[0,1], short plate at neg=[0,-1])
  const batUp = upstream.battery_right
  assert(batUp, 'battery_right missing')
  const batVerticals = batUp.primitives.filter(p => p.type === 'path' && Math.abs(p.points[0].x - p.points[1].x) < 0.01)
  assert.equal(batVerticals.length, 2, 'battery_right expected 2 plates')
  const longPlate = batVerticals.find(p => p.points[0].x < 0)
  const shortPlate = batVerticals.find(p => p.points[0].x > 0)
  assert(Math.abs(longPlate.points[0].y - longPlate.points[1].y) > Math.abs(shortPlate.points[0].y - shortPlate.points[1].y), 'battery long plate must be on left (+) in battery_right')
  // Rotate battery_right -90 deg (left -> top, right -> bottom): (x, y) -> (y - 0.03, -x)
  const batPrims = extractPrims(batUp, (x, y) => [(y - 0.03) * 2.2, -(x + 0.02) * 2.2], {
    filter: p => Math.abs(p.points[0].x - p.points[1].x) < 0.01,
  })
  const batTopY = Math.max(...batPrims.paths.flatMap(p => p.pts.map(q => q[1])))
  const batBotY = Math.min(...batPrims.paths.flatMap(p => p.pts.map(q => q[1])))
  assert(batTopY > 0 && batBotY < 0, 'battery plates must straddle origin')
  const battery = {
    pins: {pos: {x: 0, y: 1, dir: [0, 1]}, neg: {x: 0, y: -1, dir: [0, -1]}},
    aliases: {'+': 'pos', '-': 'neg', p1: 'pos', p2: 'neg', '1': 'pos', '2': 'neg'},
    paths: [
      {pts: [[0, 1], [0, round(batTopY)]], fill: false},
      {pts: [[0, round(batBotY)], [0, -1]], fill: false},
      ...batPrims.paths,
    ],
    circles: [],
    glyphs: [{text: '+', x: 0.34, y: 0.34, size: 12}],
  }

  const battery_pack = {
    pins: {pos: {x: 0, y: 1, dir: [0, 1]}, neg: {x: 0, y: -1, dir: [0, -1]}},
    aliases: {'+': 'pos', '-': 'neg', p1: 'pos', p2: 'neg', '1': 'pos', '2': 'neg'},
    paths: [
      {pts: [[0, 1], [0, 0.24]], fill: false},
      {pts: [[0, -0.24], [0, -1]], fill: false},
      {pts: [[-0.36, 0.24], [0.36, 0.24]], fill: false},
      {pts: [[-0.2, 0.08], [0.2, 0.08]], fill: false},
      {pts: [[-0.36, -0.08], [0.36, -0.08]], fill: false},
      {pts: [[-0.2, -0.24], [0.2, -0.24]], fill: false},
    ],
    circles: [],
    glyphs: [{text: '+', x: 0.36, y: 0.44, size: 12}],
  }

  // 8. Independent & Dependent Sources
  const vdc = {
    pins: {pos: {x: 0, y: 1, dir: [0, 1]}, neg: {x: 0, y: -1, dir: [0, -1]}},
    aliases: {'+': 'pos', '-': 'neg', p1: 'pos', p2: 'neg', '1': 'pos', '2': 'neg'},
    paths: [{pts: [[0, 1], [0, 0.46]], fill: false}, {pts: [[0, -0.46], [0, -1]], fill: false}],
    circles: [{cx: 0, cy: 0, r: 0.46, fill: false}],
    glyphs: [{text: '+', x: 0, y: 0.2, size: 12}, {text: '−', x: 0, y: -0.2, size: 12}],
  }
  const vac = {
    pins: {p1: {x: 0, y: 1, dir: [0, 1]}, p2: {x: 0, y: -1, dir: [0, -1]}},
    aliases: {pos: 'p1', neg: 'p2', '1': 'p1', '2': 'p2'},
    paths: [
      {pts: [[0, 1], [0, 0.46]], fill: false},
      {pts: [[0, -0.46], [0, -1]], fill: false},
      {pts: [[-0.26, 0], [-0.18, 0.14], [-0.08, 0.14], [0, 0], [0.08, -0.14], [0.18, -0.14], [0.26, 0]], fill: false},
    ],
    circles: [{cx: 0, cy: 0, r: 0.46, fill: false}],
    glyphs: [],
  }
  const idcUp = upstream.current_source_up
  assert(idcUp, 'current_source_up missing')
  const idcPrims = extractPrims(idcUp, (x, y) => [x * 1.55, y * 1.55], {
    rScale: 1.55,
    filter: p => Math.abs(p.points[0].y) < 0.28 || Math.abs(p.points[1].y) < 0.28,
  })
  // Assert current source arrow points upward toward pos=[0,1]
  assert(idcPrims.paths.some(p => p.pts.some(v => v[1] > 0.2)), 'idc arrow must point toward pos')
  const idc = {
    pins: {pos: {x: 0, y: 1, dir: [0, 1]}, neg: {x: 0, y: -1, dir: [0, -1]}},
    aliases: {in: 'neg', out: 'pos', p1: 'neg', p2: 'pos', '-': 'neg', '+': 'pos', '1': 'neg', '2': 'pos'},
    paths: [{pts: [[0, 1], [0, 0.465]], fill: false}, {pts: [[0, -0.465], [0, -1]], fill: false}, ...idcPrims.paths],
    circles: idcPrims.circles,
    glyphs: [],
  }
  const vdep = {
    pins: {pos: {x: 0, y: 1, dir: [0, 1]}, neg: {x: 0, y: -1, dir: [0, -1]}},
    aliases: {'+': 'pos', '-': 'neg', p1: 'pos', p2: 'neg', '1': 'pos', '2': 'neg'},
    paths: [
      {pts: [[0, 1], [0, 0.52]], fill: false},
      {pts: [[0, -0.52], [0, -1]], fill: false},
      {pts: [[0, 0.52], [0.52, 0], [0, -0.52], [-0.52, 0], [0, 0.52]], fill: false},
    ],
    circles: [],
    glyphs: [{text: '+', x: 0, y: 0.2, size: 11}, {text: '−', x: 0, y: -0.2, size: 11}],
  }
  const idep = {
    pins: {pos: {x: 0, y: 1, dir: [0, 1]}, neg: {x: 0, y: -1, dir: [0, -1]}},
    aliases: {in: 'neg', out: 'pos', '-': 'neg', '+': 'pos', p1: 'neg', p2: 'pos'},
    paths: [
      {pts: [[0, 1], [0, 0.52]], fill: false},
      {pts: [[0, -0.52], [0, -1]], fill: false},
      {pts: [[0, 0.52], [0.52, 0], [0, -0.52], [-0.52, 0], [0, 0.52]], fill: false},
      {pts: [[0, -0.24], [0, 0.26]], fill: false},
      {pts: [[0, 0.26], [-0.12, 0.1], [0.12, 0.1], [0, 0.26]], fill: true},
    ],
    circles: [],
    glyphs: [],
  }

  // 9. Ground & VCC supply rail
  const gndUp = upstream.ground_down
  assert(gndUp, 'ground_down missing')
  const gndPrims = extractPrims(gndUp, (x, y) => [x * 1.65, (y - 0.29) * 1.65])
  const gnd = {
    pins: {p1: {x: 0, y: 0, dir: [0, 1]}},
    aliases: {'1': 'p1', gnd: 'p1', in: 'p1'},
    paths: [{pts: [[0, 0], [0, -0.54]], fill: false}, ...gndPrims.paths.slice(1).map(p => ({pts: p.pts, fill: false}))],
    circles: [],
    glyphs: [],
  }

  const vccUp = upstream.vcc_up
  assert(vccUp, 'vcc_up missing')
  const vccPrims = extractPrims(vccUp, (x, y) => [x * 2.2, (y + 0.11) * 2.2])
  const vcc = {
    pins: {p1: {x: 0, y: 0, dir: [0, -1]}},
    aliases: {'1': 'p1', out: 'p1'},
    paths: [{pts: [[0, 0], [0, 0.44]], fill: false}, ...vccPrims.paths.filter(p => Math.abs(p.pts[0][0] - p.pts[1][0]) > 0.05)],
    circles: [],
    glyphs: [],
  }

  // 10. Switches
  function makeSwitch(name) {
    const sym = upstream[name]
    assert(sym, `${name} missing`)
    const body = extractPrims(sym, (x, y) => [x * 2.5, y * 2.5], {
      rScale: 2.5,
      filter: p => Math.max(...p.points.map(v => Math.abs(v.x))) < 0.35,
    })
    return {
      pins: {p1: {x: -1, y: 0, dir: [-1, 0]}, p2: {x: 1, y: 0, dir: [1, 0]}},
      aliases: {'1': 'p1', '2': 'p2', a: 'p1', b: 'p2'},
      paths: [
        {pts: [[-1, 0], [-0.3, 0]], fill: false},
        {pts: [[0.3, 0], [1, 0]], fill: false},
        ...body.paths,
      ],
      circles: body.circles,
      glyphs: [],
    }
  }
  const sw = makeSwitch('spst_switch_right')
  const sw_nc = makeSwitch('spst_normally_closed_switch_right')

  // 11. BJTs (NPN & PNP)
  function buildBjt(name, flipY, expectOutward) {
    const sym = upstream[name]
    assert(sym, `${name} missing`)
    const tri = sym.primitives.find(p => p.type === 'path' && p.fill)
    assert(tri, `${name} missing emitter arrow`)
    const proj = arrowProjectionAlongLeg(tri.points, {x: 0.09, y: -0.11}, {x: 0.29, y: -0.24})
    assert(expectOutward ? proj > 0 : proj < 0, `${name} emitter arrow polarity check failed`)

    const scale = 1.65
    const ySign = flipY ? -1 : 1
    const map = (x, y) => {
      const nx = (x - 0.29) * scale
      const ny = y * ySign * scale
      return [Math.abs(nx) < 0.03 ? 0 : nx, ny]
    }
    const body = extractPrims(sym, map, {
      rScale: scale,
      filter: p => {
        // Replace outer collector/emitter/base leads cleanly so pins land at exact (-1,0), (0,1), (0,-1).
        const xs = p.points.map(v => v.x), ys = p.points.map(v => v.y)
        const isBaseLead = p.points.length === 2 && Math.min(...xs) <= -0.35
        const isCeStub = p.points.length === 2 && Math.min(...xs) > 0.25 && Math.max(...ys.map(Math.abs)) > 0.5
        return !isBaseLead && !isCeStub
      },
    })
    const cStubY = 0.25 * scale * ySign
    const eStubY = -0.25 * scale * ySign
    const basePlateX = (0.07 - 0.29) * scale
    return {
      pins: flipY
        ? {b: {x: -1, y: 0, dir: [-1, 0]}, e: {x: 0, y: 1, dir: [0, 1]}, c: {x: 0, y: -1, dir: [0, -1]}}
        : {b: {x: -1, y: 0, dir: [-1, 0]}, c: {x: 0, y: 1, dir: [0, 1]}, e: {x: 0, y: -1, dir: [0, -1]}},
      aliases: {base: 'b', collector: 'c', emitter: 'e', '1': 'c', '2': 'b', '3': 'e'},
      paths: [
        {pts: [[-1, 0], [round(basePlateX), 0]], fill: false},
        {pts: [[0, flipY ? -1 : 1], [0, round(cStubY)]], fill: false},
        {pts: [[0, flipY ? 1 : -1], [0, round(eStubY)]], fill: false},
        ...body.paths,
      ],
      circles: body.circles,
      glyphs: [],
    }
  }
  const npn = buildBjt('npn_bipolar_transistor_down', false, true)
  const pnp = buildBjt('pnp_bipolar_transistor_down', true, false)

  // 12. MOSFETs (NMOS & PMOS)
  function buildMosfet(name, flipY, expectInward) {
    const sym = upstream[name]
    assert(sym, `${name} missing`)
    const tri = sym.primitives.find(p => p.type === 'path' && p.fill)
    assert(tri, `${name} missing channel arrow`)
    const proj = arrowProjectionAlongLeg(tri.points, {x: 0.31, y: 0}, {x: 0.09, y: 0})
    assert(expectInward ? proj > 0 : proj < 0, `${name} channel arrow polarity check failed`)

    const scale = 1.65
    const ySign = flipY ? -1 : 1
    const body = extractPrims(sym, (x, y) => [(x - 0.305) * scale, y * ySign * scale], {
      rScale: scale,
      filter: p => {
        const xs = p.points.map(v => v.x), ys = p.points.map(v => v.y)
        const isGateLead = p.points.length === 2 && Math.min(...xs) <= -0.35
        const isDrainStub = p.points.length === 2 && Math.min(...xs) > 0.25 && Math.max(...ys) > 0.5
        const isSourceStub = p.points.length === 2 && Math.min(...xs) > 0.25 && Math.min(...ys) < -0.5
        return !isGateLead && !isDrainStub && !isSourceStub
      },
    })
    const dInnerY = 0.11 * scale * ySign
    const sInnerY = 0
    const gateX = (0.05 - 0.305) * scale
    const gateY = -0.105 * scale * ySign
    return {
      pins: flipY
        ? {g: {x: -1, y: 0, dir: [-1, 0]}, s: {x: 0, y: 1, dir: [0, 1]}, d: {x: 0, y: -1, dir: [0, -1]}}
        : {g: {x: -1, y: 0, dir: [-1, 0]}, d: {x: 0, y: 1, dir: [0, 1]}, s: {x: 0, y: -1, dir: [0, -1]}},
      aliases: {gate: 'g', drain: 'd', source: 's', '1': 'd', '2': 's', '3': 'g'},
      paths: [
        {pts: [[-1, 0], [-0.76, 0], [-0.76, round(gateY)], [round(gateX), round(gateY)]], fill: false},
        {pts: [[0, flipY ? -1 : 1], [0, round(dInnerY)]], fill: false},
        {pts: [[0, flipY ? 1 : -1], [0, sInnerY]], fill: false},
        ...body.paths,
      ],
      circles: body.circles,
      glyphs: [],
    }
  }
  const nmos = buildMosfet('n_channel_e_mosfet_transistor_gate_left_drain_top', false, true)
  const pmos = buildMosfet('p_channel_e_mosfet_transistor_gate_left_drain_top', true, false)

  // 13. Op-amps (validated against upstream opamp_no_power_right / opamp_with_power_right)
  const oaUp = upstream.opamp_no_power_right
  const oaPwrUp = upstream.opamp_with_power_right
  assert(oaUp && oaPwrUp, 'opamp symbols missing')
  assert(portOf(oaUp, 'inp1').y > portOf(oaUp, 'inp2').y, 'opamp inp1 (+) must be above inp2 (-)')
  assert(portOf(oaPwrUp, 'V+').y > portOf(oaPwrUp, 'V-').y, 'opamp V+ must be above V-')
  // Clean symmetrical triangle spanning x in [-0.60, 0.60], y in [-0.72, 0.72]
  const oaBasePaths = [
    {pts: [[-0.6, 0.72], [0.6, 0], [-0.6, -0.72], [-0.6, 0.72]], fill: false},
    {pts: [[-1, 0.5], [-0.6, 0.5]], fill: false},
    {pts: [[-1, -0.5], [-0.6, -0.5]], fill: false},
    {pts: [[0.6, 0], [1, 0]], fill: false},
  ]
  const oaAliases = {
    plus: 'in_p', '+': 'in_p', inp: 'in_p', p: 'in_p', inp1: 'in_p', '1': 'in_p',
    minus: 'in_n', '-': 'in_n', inn: 'in_n', n: 'in_n', inp2: 'in_n', '2': 'in_n',
    o: 'out', '3': 'out', vcc: 'vp', 'v+': 'vp', vee: 'vn', 'v-': 'vn',
  }
  const opamp = {
    pins: {in_p: {x: -1, y: 0.5, dir: [-1, 0]}, in_n: {x: -1, y: -0.5, dir: [-1, 0]}, out: {x: 1, y: 0, dir: [1, 0]}},
    aliases: oaAliases,
    paths: oaBasePaths,
    circles: [],
    glyphs: [{text: '+', x: -0.43, y: 0.44, size: 12}, {text: '−', x: -0.43, y: -0.44, size: 12}],
  }
  const opamp_pwr = {
    pins: {
      in_p: {x: -1, y: 0.5, dir: [-1, 0]},
      in_n: {x: -1, y: -0.5, dir: [-1, 0]},
      out: {x: 1, y: 0, dir: [1, 0]},
      vp: {x: 0, y: 1, dir: [0, 1]},
      vn: {x: 0, y: -1, dir: [0, -1]},
    },
    aliases: oaAliases,
    paths: [
      ...oaBasePaths,
      {pts: [[0, 1], [0, 0.36]], fill: false},
      {pts: [[0, -1], [0, -0.36]], fill: false},
    ],
    circles: [],
    glyphs: [
      {text: '+', x: -0.43, y: 0.44, size: 12},
      {text: '−', x: -0.43, y: -0.44, size: 12},
      {text: 'V+', x: 0.24, y: 0.62, size: 9},
      {text: 'V−', x: 0.24, y: -0.62, size: 9},
    ],
  }

  // 14. Meters & Lamp (circle+leads extracted from volt_meter_horz)
  const vmUp = upstream.volt_meter_horz
  assert(vmUp, 'volt_meter_horz missing')
  const vmCircle = vmUp.primitives.find(p => p.type === 'circle')
  assert(vmCircle && vmCircle.radius > 0, 'volt_meter_horz circle missing')
  const meterScale = 1.6
  const mRadius = round(vmCircle.radius * meterScale)
  function makeCircleMeter(glyph, extraPaths = []) {
    return {
      pins: {p1: {x: -1, y: 0, dir: [-1, 0]}, p2: {x: 1, y: 0, dir: [1, 0]}},
      aliases: {pos: 'p1', neg: 'p2', '1': 'p1', '2': 'p2', a: 'p1', b: 'p2'},
      paths: [
        {pts: [[-1, 0], [-mRadius, 0]], fill: false},
        {pts: [[mRadius, 0], [1, 0]], fill: false},
        ...extraPaths,
      ],
      circles: [{cx: 0, cy: 0, r: mRadius, fill: false}],
      glyphs: glyph ? [{text: glyph, x: 0, y: 0, size: 13}] : [],
    }
  }
  const voltmeter = makeCircleMeter('V')
  const ammeter = makeCircleMeter('A')
  const s = round(mRadius * 0.707)
  const lamp = makeCircleMeter(null, [
    {pts: [[-s, -s], [s, s]], fill: false},
    {pts: [[-s, s], [s, -s]], fill: false},
  ])

  const symbols = {
    resistor, resistor_ansi, potentiometer, potentiometer_ansi,
    capacitor, cap_pol, inductor,
    diode, led, zener, bridge,
    battery, battery_pack, vdc, vac, idc, vdep, idep,
    gnd, vcc, switch: sw, switch_nc: sw_nc,
    npn, pnp, nmos, pmos,
    opamp, opamp_pwr,
    voltmeter, ammeter, lamp,
  }
  const typeAliases = {
    r: 'resistor',
    pot: 'potentiometer',
    c: 'capacitor', cap: 'capacitor',
    capacitor_polarized: 'cap_pol', cpol: 'cap_pol',
    l: 'inductor', ind: 'inductor',
    d: 'diode',
    zener_diode: 'zener',
    bridge_rectifier: 'bridge',
    bat: 'battery',
    cells: 'battery_pack',
    vs: 'vdc', voltage_source: 'vdc',
    ac_source: 'vac',
    is: 'idc', current_source: 'idc',
    vcvs: 'vdep', ccvs: 'vdep',
    vccs: 'idep', cccs: 'idep',
    ground: 'gnd',
    vdd: 'vcc', rail: 'vcc',
    sw: 'switch', spst: 'switch',
    sw_nc: 'switch_nc',
    bjt_npn: 'npn',
    bjt_pnp: 'pnp',
    mosfet_n: 'nmos',
    mosfet_p: 'pmos',
    oa: 'opamp',
    vm: 'voltmeter',
    am: 'ammeter',
    bulb: 'lamp',
  }
  return {symbols, typeAliases}
}
