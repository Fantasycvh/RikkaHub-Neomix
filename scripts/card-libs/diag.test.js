import {test} from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {runInNewContext} from 'node:vm'
import {extractSymbols} from './extract-symbols.mjs'
import {resolveCircuit, transformPoint} from './circuit-core.js'
import {resolveCD} from './cd-core.js'
import {compileQuantum} from './quantum-core.js'
import {symbols as upstreamSymbols} from './node_modules/schematic-symbols/dist/index.js'

const symbolTable = extractSymbols(upstreamSymbols)

test('extractSymbols normalizes polarity, strips artifacts, and simplifies coils', () => {
  const {symbols} = symbolTable
  for (const name of [
    'resistor', 'resistor_ansi', 'potentiometer', 'potentiometer_ansi',
    'capacitor', 'cap_pol', 'inductor', 'diode', 'led', 'zener', 'bridge',
    'battery', 'battery_pack', 'vdc', 'vac', 'idc', 'vdep', 'idep',
    'gnd', 'vcc', 'switch', 'switch_nc', 'npn', 'pnp', 'nmos', 'pmos',
    'opamp', 'opamp_pwr', 'voltmeter', 'ammeter', 'lamp',
  ]) {
    assert.ok(symbols[name], `Missing canonical symbol ${name}`)
  }

  // Zero dummy circles in polarized cap; straight plate closer to pos (-1), curved closer to neg (+1).
  assert.equal(symbols.cap_pol.circles.length, 0)
  assert.ok(symbols.cap_pol.pins.pos.x < symbols.cap_pol.pins.neg.x)

  // Inductor coils simplified well below upstream 240+ samples.
  const totalIndPts = symbols.inductor.paths.reduce((n, p) => n + p.pts.length, 0)
  assert.ok(totalIndPts > 20 && totalIndPts < 60, `Unexpected inductor point count ${totalIndPts}`)

  // Battery long plate on pos (y > 0), short plate on neg (y < 0).
  const batHoriz = symbols.battery.paths.filter(p => p.pts.length === 2 && Math.abs(p.pts[0][1] - p.pts[1][1]) < 1e-6)
  assert.equal(batHoriz.length, 2)
  batHoriz.sort((a, b) => b.pts[0][1] - a.pts[0][1])
  assert.ok(Math.abs(batHoriz[0].pts[1][0] - batHoriz[0].pts[0][0]) > Math.abs(batHoriz[1].pts[1][0] - batHoriz[1].pts[0][0]))

  // Bridge rectifier 4 diodes conduct neg -> ac1/ac2 -> pos.
  assert.deepEqual(Object.keys(symbols.bridge.pins).sort(), ['ac1', 'ac2', 'neg', 'pos'])
  assert.equal(symbols.bridge.glyphs.length, 4)

  // Potentiometer has 3 real pins (never misnamed 2-pin upstream bridge).
  assert.deepEqual(Object.keys(symbols.potentiometer.pins).sort(), ['p1', 'p2', 'wiper'])
})

test('circuit-core enforces mirror-before-rotate across all 4 rotations and mirrors', () => {
  const asym = ['opamp', 'npn', 'pnp', 'nmos', 'pmos', 'diode', 'potentiometer', 'cap_pol']
  for (const type of asym) {
    for (const rotate of [0, 90, 180, 270]) {
      for (const mirror of [false, true, 'y']) {
        const res = resolveCircuit({
          components: [{id: 'U1', type, at: [2, -1], rotate, mirror, label: 'U1', value: 'VAL'}],
        }, symbolTable)
        const c = res.components[0]
        assert.equal(c.labels.length, 2)
        for (const p of Object.values(c.pins)) {
          assert.ok(Number.isFinite(p.x) && Number.isFinite(p.y))
        }
        for (const l of c.labels) {
          assert.ok(Number.isFinite(l.x) && Number.isFinite(l.y))
        }
      }
    }
  }

  // Verify mirror-before-rotate != rotate-before-mirror on opamp in_p at (-1, 0.5):
  // Mirror x first: (-1, 0.5) -> (1, 0.5); rotate +90 CCW: (-0.5, 1).
  // (Rotate +90 first would give (-0.5, -1), then mirror x -> (0.5, -1).)
  const p = transformPoint([-1, 0.5], {at: [0, 0], rotate: 90, mirror: true})
  assert.deepEqual(p, [-0.5, 1])

  // Check opamp pins after mirror: 'y' flips + and - vertically.
  const oaMir = resolveCircuit({
    components: [{id: 'U1', type: 'opamp', at: [0, 0], mirror: 'y'}],
  }, symbolTable).components[0]
  assert.deepEqual([oaMir.pins.in_p.x, oaMir.pins.in_p.y], [-1, -0.5])
  assert.deepEqual([oaMir.pins.in_n.x, oaMir.pins.in_n.y], [-1, 0.5])
})

test('circuit-core routes wires, separates T-junction dots from crossings, and rejects bad inputs', () => {
  const res = resolveCircuit({
    components: [
      {id: 'R1', type: 'resistor', at: [0, 2], label: 'R1', value: '10k'},
      {id: 'Q1', type: 'npn', at: [4, 0], label: 'Q1'},
      {id: 'D1', type: 'diode', at: [0, -2], rotate: 90},
    ],
    wires: [
      ['R1.p2', 'Q1.b'],                    // auto-orthogonalizes R1.p2=[1,2] -> [3,2] -> Q1.b=[3,0]
      ['R1.p1', 'D1.a'],                    // auto-orthogonalizes R1.p1=[-1,2] -> D1.a=[0,-3]
      [[3, 2], [3, -2]],                    // vertical wire passing inline through Q1.b=[3,0]
      [[0, 0], [4, 0]],                     // horizontal wire crossing [2,2]->[2,-2] at (2,0)
      [[2, 2], [2, -2]],                    // T-junction at (2,2) on [1,2]->[3,2], and crossing at (2,0)
    ],
    terminals: [{at: [-2, 2], label: 'Vin', anchor: 'w'}],
  }, symbolTable)

  // Explicit waypoint [2, 2] preserved; T-junction dot at (2, 2) and pin dot/split at Q1.b=(3, 0).
  assert.ok(res.dots.some(d => d.x === 2 && d.y === 2), 'Missing T-junction dot at (2,2)')
  assert.ok(res.dots.some(d => d.x === 3 && d.y === 0), 'Missing inline pin T-junction dot at Q1.b (3,0)')

  // Crossing at (2, 0) between horizontal [-2,0]->[3,0] and vertical [2,2]->[2,-2] must hop, NOT dot!
  assert.ok(!res.dots.some(d => d.x === 2 && d.y === 0), 'Crossing (2,0) must not emit junction dot')
  assert.ok(res.crossings.some(c => c.x === 2 && c.y === 0), 'Missing crossing hop at (2,0)')

  // Reject bad inputs cleanly.
  assert.throws(() => resolveCircuit({components: [{id: 'X', type: 'unknown_part'}]}, symbolTable))
  assert.throws(() => resolveCircuit({components: [{id: 'R1', type: 'resistor', rotate: 45}]}, symbolTable))
  assert.throws(() => resolveCircuit({components: [{id: 'R1', type: 'resistor', mirror: 'z'}]}, symbolTable))
  assert.throws(() => resolveCircuit({components: [{id: 'R1', type: 'resistor', at: [NaN, 0]}]}, symbolTable))
  assert.throws(() => resolveCircuit({
    components: [{id: 'R1', type: 'resistor'}],
    wires: [['R1.nope', [2, 0]]],
  }, symbolTable))
  assert.throws(() => resolveCircuit({
    components: [{id: 'R1', type: 'resistor'}],
    wires: [['MISSING.p1', [2, 0]]],
  }, symbolTable))
})

test('cd-core lays out 2x3 diagrams with bends, hooks, shapes, and trimmed endpoints', () => {
  const cd = resolveCD({
    cells: [
      {c: 0, r: 0, tex: 'A'}, {c: 1, r: 0, tex: 'B'}, {c: 2, r: 0, tex: 'C'},
      {c: 0, r: 1, tex: "A'"}, {c: 1, r: 1, tex: "B'"}, {c: 2, r: 1, tex: "C'"},
    ],
    arrows: [
      {from: [0, 0], to: [1, 0], label: 'f', hook: 'tail'},
      {from: [1, 0], to: [2, 0], label: 'g'},
      {from: [0, 0], to: [2, 0], label: 'g\\circ f', bend: 0.32},
      {from: [0, 1], to: [2, 1], label: 'h', bend: -0.25},
      {from: [0, 0], to: [0, 1], label: 'u', dashed: true},
      {from: [1, 0], to: [1, 1], shape: 'equal'},
      {from: [2, 0], to: [2, 1], label: '\\alpha', shape: 'two'},
    ],
  })
  assert.equal(cd.cells.length, 6)
  assert.equal(cd.arrows.length, 7)
  // Bend > 0 curves upward (smaller screen y than straight midpoint), bend < 0 curves downward (larger y).
  const topMidY = (cd.arrows[2].p0[1] + cd.arrows[2].p2[1]) / 2
  assert.ok(cd.arrows[2].ctrl[1] < topMidY, 'Positive bend on rightward arrow should curve up')
  const botMidY = (cd.arrows[3].p0[1] + cd.arrows[3].p2[1]) / 2
  assert.ok(cd.arrows[3].ctrl[1] > botMidY, 'Negative bend on rightward arrow should curve down')
  // Endpoints trimmed strictly outside cell centers.
  for (const a of cd.arrows) {
    assert.ok(Math.hypot(a.p2[0] - a.p0[0], a.p2[1] - a.p0[1]) > 10)
    assert.ok(Number.isFinite(a.ctrl[0]) && Number.isFinite(a.ctrl[1]))
  }
  assert.throws(() => resolveCD({cells: [{c: 0, r: 0, tex: 'A'}], arrows: [{from: [0, 0], to: [1, 0]}]}))
  assert.throws(() => resolveCD({cells: [{c: 0, r: 0, tex: 'A'}], arrows: [{from: [0, 0], to: [0, 0]}]}))
})

test('quantum-core retains all X targets and recognizes Measure in qviz spelling', () => {
  for (const t of [undefined, 3]) {
    const result = compileQuantum({qubits: 3, ops: [
      {gate: 'X', targets: [0, 2], t},
      {gate: 'H', target: 1, t},
      {gate: 'Measure', target: 2},
    ]})
    assert.deepEqual(result.operations.slice(0, 2).map(op => op.targets), [[{qId: 0}], [{qId: 2}]])
    assert.deepEqual(result.opColumns, [0, 0, 0, 1])
    assert.equal(result.operations[3].isMeasurement, true)
  }
})

test('quantum-core validates Bell, QFT, explicit t alignment, and invalid gates', () => {
  const bell = compileQuantum({
    qubits: 2,
    ops: [
      {gate: 'H', target: 0, t: 0},
      {gate: 'CNOT', ctrl: 0, target: 1, t: 1},
      {type: 'measure', targets: [0, 1], t: 2},
    ],
  })
  assert.equal(bell.operations.length, 4)
  assert.equal(bell.operations[1].gate, 'X')
  assert.equal(bell.operations[1].isControlled, true)
  // Measurement puts measured qubit in controls per qviz contract.
  assert.deepEqual(bell.operations[2].controls, [{qId: 0}])
  assert.deepEqual(bell.operations[3].controls, [{qId: 1}])
  assert.deepEqual(bell.opColumns, [0, 1, 2, 2])

  const qft = compileQuantum({
    qubits: ['|x₀⟩', '|x₁⟩', '|x₂⟩'],
    ops: [
      {gate: 'H', target: 0, t: 0},
      {gate: 'R2', ctrl: 1, target: 0, t: 1},
      {gate: 'R3', ctrl: 2, target: 0, t: 2},
      {gate: 'H', target: 1, t: 3},
      {gate: 'R2', ctrl: 2, target: 1, t: 4},
      {type: 'swap', targets: [0, 2], t: 5},
    ],
  })
  assert.equal(qft.qubitLabels[2], '|x₂⟩')
  assert.deepEqual(qft.opColumns, [0, 1, 2, 3, 4, 5])

  // Auto-packed mode without explicit t.
  const auto = compileQuantum({
    qubits: 2,
    ops: [{gate: 'H', target: 0}, {gate: 'X', target: 1}, {gate: 'CNOT', ctrl: 0, target: 1}],
  })
  assert.equal(auto.hasExplicitTime, false)
  assert.deepEqual(auto.opColumns, [0, 0, 1])

  // Rejects overlap in same t, self-control, out-of-range, bad SWAP.
  assert.throws(() => compileQuantum({
    qubits: 2,
    ops: [{gate: 'H', target: 0, t: 0}, {gate: 'X', target: 0, t: 0}],
  }))
  assert.throws(() => compileQuantum({qubits: 2, ops: [{gate: 'CNOT', ctrl: 1, target: 1}]}))
  assert.throws(() => compileQuantum({qubits: 2, ops: [{gate: 'H', target: 2}]}))
  assert.throws(() => compileQuantum({qubits: 3, ops: [{type: 'swap', targets: [0]}]}))
})

test('built rikka-diag.min.js exposes only RikkaDiag and embeds MIT notices', () => {
  const bundle = readFileSync('../../app/src/main/assets/cards/rikka-diag.min.js', 'utf8')
  const env = {window: {addEventListener() {}}, document: {documentElement: {dataset: {}}}}
  runInNewContext(bundle, env)
  assert.deepEqual(Object.keys(env).sort(), ['RikkaDiag', 'document', 'window'])
  assert.deepEqual(Object.keys(env.RikkaDiag).sort(), ['cd', 'circuit', 'destroy', 'quantum'])
  assert.ok(bundle.includes('tscircuit'))
  assert.ok(bundle.includes('Microsoft Corporation'))
})
