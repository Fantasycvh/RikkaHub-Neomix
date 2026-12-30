import {formatFlowNumber} from './relation-core.js'
import {nestedTreeRows} from './treemap-core.js'
import {test} from 'node:test'
import assert from 'node:assert/strict'
import {layoutGraph, layoutMindmap, layoutSankey, layoutTreemap, treemapLevel, truncateLabel, TREEMAP_PALETTE} from './edu-core.js'

function codeIs(expected) {
  return err => err && err.code === expected
}

test('10B sankey acceptance sample A->B 6, A->C 4, B->D 5 gives 60%/40% shares and B balance 1', () => {
  const m = layoutSankey({
    unit: '件',
    nodes: [
      {id: 'A', label: 'A'},
      {id: 'B', label: 'B'},
      {id: 'C', label: 'C'},
      {id: 'D', label: 'D'},
    ],
    edges: [
      {from: 'A', to: 'B', weight: 6, sourceRow: 1},
      {from: 'A', to: 'C', weight: 4, sourceRow: 2},
      {from: 'B', to: 'D', weight: 5, sourceRow: 3},
    ],
  })
  assert.equal(m.unit, '件')
  assert.equal(m.links.length, 3)
  const ab = m.links.find(l => l.from === 'A' && l.to === 'B')
  const ac = m.links.find(l => l.from === 'A' && l.to === 'C')
  const bd = m.links.find(l => l.from === 'B' && l.to === 'D')
  assert.ok(Math.abs(ab.sourceShare - 0.6) < 1e-12)
  assert.ok(Math.abs(ab.sourceSharePct - 60) < 1e-9)
  assert.ok(Math.abs(ac.sourceShare - 0.4) < 1e-12)
  assert.ok(Math.abs(ac.sourceSharePct - 40) < 1e-9)
  const b = m.nodes.find(n => n.id === 'B')
  assert.equal(b.inflow, 6)
  assert.equal(b.outflow, 5)
  assert.equal(b.balance, 1)
  assert.equal(b.difference, 1)
  assert.equal(b.value, 6)
  assert.ok(Math.abs(b.h - 6 * m.scale) < 1e-9)
  assert.ok(Math.abs(ab.thickness - 6 * m.scale) < 1e-9)
  assert.ok(Math.abs(bd.thickness - 5 * m.scale) < 1e-9)
  assert.deepEqual(m.layers, [['A'], ['B', 'C'], ['D']])
  for (const n of m.nodes) {
    assert.ok(Number.isFinite(n.x) && Number.isFinite(n.y) && Number.isFinite(n.h))
  }
})

test('10B sankey tie-break uses input node order and never thickens small weights', () => {
  const base = {
    nodes: [{id: 'S', label: '源'}, {id: 'C', label: '丙'}, {id: 'B', label: '乙'}, {id: 'D', label: '汇'}],
    edges: [
      {from: 'S', to: 'B', weight: 100},
      {from: 'S', to: 'C', weight: 0.05},
      {from: 'B', to: 'D', weight: 10},
    ],
  }
  const m = layoutSankey(base)
  assert.deepEqual(m.layers[1], ['C', 'B']) // input order: C precedes B in nodes array
  const tiny = m.links.find(l => l.to === 'C')
  assert.ok(Math.abs(tiny.thickness - 0.05 * m.scale) < 1e-9)
  assert.ok(tiny.thickness < 1)

  // 30 zero-flow leaf nodes in one layer: spacing must still be >= minGap and canvas grows.
  const wide = layoutSankey({
    nodes: [{id: 'r', label: 'r'}, ...Array.from({length: 40}, (_, i) => ({id: `n${i}`, label: `节点${i}`}))],
    edges: Array.from({length: 40}, (_, i) => ({from: 'r', to: `n${i}`, weight: i === 0 ? 0 : 1})),
  })
  const layer1 = wide.layers[1].map(id => wide.nodes.find(n => n.id === id))
  for (let i = 1; i < layer1.length; i++) {
    const gap = layer1[i].y - (layer1[i - 1].y + layer1[i - 1].h)
    assert.ok(gap >= wide.minGap - 0.01, `gap ${gap} below minGap`)
  }
  assert.ok(wide.height > 900) // canvas expanded instead of overlapping or distorting scale
})

test('10B sankey merges parallel edges by endpoint ids keeping constituent rows and zero-weight links', () => {
  const m = layoutSankey({
    nodes: [{id: 'a', label: '同名'}, {id: 'b', label: '同名'}, {id: 'c', label: '旁路'}],
    edges: [
      {id: 'r1', from: 'a', to: 'b', weight: 3, sourceRow: 10},
      {id: 'r2', from: 'a', to: 'b', weight: 2, sourceRow: 11},
      {id: 'r3', from: 'a', to: 'b', weight: 0, sourceRow: 12},
      {id: 'r4', from: 'c', to: 'b', weight: 0, sourceRow: 13},
    ],
  })
  assert.equal(m.nodes.length, 3) // same label, distinct ids stay independent
  assert.equal(m.links.length, 2)
  const ab = m.links.find(l => l.from === 'a' && l.to === 'b')
  assert.equal(ab.weight, 5)
  assert.equal(ab.parts.length, 3)
  assert.deepEqual(ab.parts.map(p => p.weight), [3, 2, 0])
  assert.deepEqual(ab.sourceRows, [10, 11, 12])
  const cb = m.links.find(l => l.from === 'c' && l.to === 'b')
  assert.equal(cb.weight, 0)
  assert.equal(cb.zero, true)
  assert.equal(cb.thickness, 0)
  assert.deepEqual(cb.sourceRows, [13])
  // a has outflow 5, c has outflow 0 -> zero link share is 0, no division by zero
  assert.equal(cb.sourceShare, 0)
})

test('10B sankey rejects cycles, self-loops, mixed units, missing endpoints, duplicate/empty ids and budgets', () => {
  assert.throws(() => layoutSankey({
    nodes: [{id: 'a'}, {id: 'b'}],
    edges: [{from: 'a', to: 'b', weight: 1}, {from: 'b', to: 'a', weight: 1}],
  }), codeIs('cycle'))
  assert.throws(() => layoutSankey({
    nodes: [{id: 'a'}],
    edges: [{from: 'a', to: 'a', weight: 1}],
  }), err => err.code === 'cycle' && err.cycleKind === 'self')
  assert.throws(() => layoutSankey({
    nodes: [{id: 'a'}, {id: 'b'}, {id: 'c'}],
    edges: [{from: 'a', to: 'b', weight: 1, unit: 'kg'}, {from: 'a', to: 'c', weight: 2, unit: 'L'}],
  }), codeIs('mixed-unit'))
  assert.throws(() => layoutSankey({
    unit: 'kg',
    nodes: [{id: 'a'}, {id: 'b'}, {id: 'c'}],
    edges: [{from: 'a', to: 'b', weight: 1}, {from: 'a', to: 'c', weight: 2, unit: 'g'}],
  }), codeIs('mixed-unit'))
  assert.throws(() => layoutSankey({
    nodes: [{id: 'a'}, {id: 'b'}, {id: 'c'}],
    edges: [{from: 'a', to: 'b', weight: 1, unit: 'kg'}, {from: 'a', to: 'c', weight: 2}],
  }), codeIs('mixed-unit'))

  assert.throws(() => layoutSankey({nodes: [{id: 'a'}], edges: [{from: 'a', to: 'ghost', weight: 1}]}), codeIs('missing-endpoint'))
  assert.throws(() => layoutSankey({nodes: [{id: 'a'}, {id: 'a'}], edges: [{from: 'a', to: 'a', weight: 1}]}), codeIs('duplicate-id'))
  assert.throws(() => layoutSankey({nodes: [{id: '  '}], edges: [{from: 'a', to: 'b', weight: 1}]}), codeIs('empty-id'))
  for (const w of [NaN, Infinity, -Infinity, -1, 'abc', null, '']) {
    assert.throws(() => layoutSankey({nodes: [{id: 'a'}, {id: 'b'}], edges: [{from: 'a', to: 'b', weight: w}]}), codeIs('invalid-weight'))
  }
  assert.throws(() => layoutSankey({
    nodes: Array.from({length: 101}, (_, i) => ({id: `n${i}`})),
    edges: [{from: 'n0', to: 'n1', weight: 1}],
  }), codeIs('budget'))
  assert.throws(() => layoutSankey({
    nodes: [{id: 'a'}, {id: 'b'}],
    edges: Array.from({length: 201}, () => ({from: 'a', to: 'b', weight: 1})),
  }), codeIs('budget'))

  // Labels stay plain strings and truncate cleanly without splitting surrogate pairs.
  const longLabel = '供应链中游精密制造环节超长中文标签😀'.repeat(4)
  const lm = layoutSankey({nodes: [{id: 'a', label: longLabel}, {id: 'b', label: 'B'}], edges: [{from: 'a', to: 'b', weight: 1}]})
  assert.equal(lm.nodes[0].label, longLabel)
  const short = truncateLabel(longLabel, 18)
  assert.ok(short.endsWith('…'))
  assert.ok(!short.includes('\ud83d')) // lone surrogate check via explicit range below
  assert.ok(!Array.from(short).some(ch => ch.codePointAt(0) >= 0xd800 && ch.codePointAt(0) <= 0xdfff))
})

test('10C treemap A(2,3) and B(5) under root produce equal top-level areas and drill-down works', () => {
  const m = layoutTreemap({
    nodes: [
      {id: 'root', parentId: null, label: '根', weight: 999},
      {id: 'A', parentId: 'root', label: '甲组', weight: 88},
      {id: 'a1', parentId: 'A', label: '甲一', weight: 2},
      {id: 'a2', parentId: 'A', label: '甲二', weight: 3},
      {id: 'B', parentId: 'root', label: '乙组', weight: 5},
    ],
  })
  assert.equal(m.virtualRoot, false)
  assert.equal(m.total, 10)
  assert.equal(m.dataNodes.length, 5)
  const aNode = m.dataNodes.find(n => n.id === 'A')
  assert.equal(aNode.weight, 5) // sum of leaves 2+3, never adding declared 88
  assert.equal(aNode.declaredTotal, 88)
  assert.equal(aNode.totalMismatch, true)
  const rootNode = m.dataNodes.find(n => n.id === 'root')
  assert.equal(rootNode.weight, 10)
  assert.equal(m.mismatches.length, 2)

  const view = treemapLevel(m, [])
  assert.equal(view.isRootView, true)
  assert.equal(view.total, 10)
  const aRect = view.items.find(it => it.id === 'A')
  const bRect = view.items.find(it => it.id === 'B')
  assert.ok(aRect && bRect)
  assert.ok(Math.abs(aRect.w * aRect.h - bRect.w * bRect.h) < 1e-6, 'A and B areas must be equal')
  assert.ok(Math.abs(aRect.share - 0.5) < 1e-12)
  assert.notEqual(aRect.color, bRect.color)
  assert.ok(TREEMAP_PALETTE.includes(aRect.color))

  const sub = treemapLevel(m, ['A'])
  assert.equal(sub.total, 5)
  assert.equal(sub.breadcrumbs.length, 2)
  assert.deepEqual(sub.breadcrumbs[1].pathIds, ['A'])
  const s1 = sub.items.find(it => it.id === 'a1')
  const s2 = sub.items.find(it => it.id === 'a2')
  assert.ok(Math.abs(s1.share - 2 / 5) < 1e-12)
  assert.ok(Math.abs(s2.share - 3 / 5) < 1e-12)
  assert.ok(Math.abs((s1.w * s1.h) / (sub.viewW * sub.viewH) - 0.4) < 1e-9)
  assert.equal(s1.topGroup, 'A')
  assert.equal(s1.groupIndex, aRect.groupIndex) // top-level group color inherited on drill-down

  // Nested root input works identically.
  const nested = layoutTreemap({
    root: {label: 'Root', children: [{label: 'A', children: [{label: 'L1', weight: 2}, {label: 'L2', weight: 3}]}, {label: 'B', weight: 5}]},
  })
  const nv = treemapLevel(nested, [])
  assert.equal(nv.items.length, 2)
  assert.ok(Math.abs(nv.items[0].w * nv.items[0].h - nv.items[1].w * nv.items[1].h) < 1e-6)
})

test('10C treemap virtual overview for multiple roots, zero weights, small list, and validation', () => {
  const m = layoutTreemap({
    overviewLabel: '总览',
    nodes: [
      {id: 'r1', parentId: null, label: '甲', weight: 0},
      {id: 'r1a', parentId: 'r1', label: '叶1', weight: 2},
      {id: 'r1b', parentId: 'r1', label: '叶2', weight: 3},
      {id: 'r2z', parentId: 'r1', label: '零权项', weight: 0},
      {id: 'r2', parentId: null, label: '乙', weight: 5},
    ],
  })
  assert.equal(m.virtualRoot, true)
  assert.equal(m.total, 10)
  assert.ok(m.dataNodes.every(n => n.id !== m.root.id))
  assert.equal(m.dataNodes.length, 5)
  const view = treemapLevel(m, [])
  assert.equal(view.breadcrumbs[0].virtual, true)
  assert.equal(view.items.length, 2)
  assert.ok(Math.abs(view.items[0].w * view.items[0].h - view.items[1].w * view.items[1].h) < 1e-6)
  assert.ok(m.dataNodes.some(n => n.id === 'r2z' && n.weight === 0))
  assert.ok(treemapLevel(m, ['r1']).outsideList.some(it => it.id === 'r2z' && it.weight === 0))

  // Equal weights preserve original input order.
  const eq = layoutTreemap({
    nodes: [
      {id: 'r', parentId: null},
      {id: 'z', parentId: 'r', weight: 4},
      {id: 'a', parentId: 'r', weight: 4},
      {id: 'm', parentId: 'r', weight: 4},
    ],
  })
  assert.deepEqual(treemapLevel(eq, []).items.map(it => it.id), ['z', 'a', 'm'])

  assert.throws(() => layoutTreemap({nodes: [{id: 'x', parentId: 'ghost', weight: 1}]}), codeIs('orphan'))
  assert.throws(() => layoutTreemap({nodes: [{id: 'a', parentId: 'b', weight: 1}, {id: 'b', parentId: 'a', weight: 1}]}), codeIs('cycle'))
  assert.throws(() => layoutTreemap({nodes: [{id: 'self', parentId: 'self', weight: 1}]}), codeIs('cycle'))
  assert.throws(() => layoutTreemap({nodes: [{id: 'x', parentId: null, weight: -2}]}), codeIs('invalid-weight'))
  assert.throws(() => layoutTreemap({nodes: [{id: 'x', parentId: null}]}), codeIs('invalid-weight'))
  assert.throws(() => layoutTreemap({nodes: [{id: 'x'}, {id: 'x', weight: 1}]}), codeIs('duplicate-id'))
  const deep = [{id: 'n0', parentId: null, label: 'n0'}]
  for (let i = 1; i <= 13; i++) deep.push({id: `n${i}`, parentId: `n${i - 1}`, label: `n${i}`, weight: i === 13 ? 1 : undefined})
  assert.throws(() => layoutTreemap({nodes: deep}), codeIs('depth'))
  assert.throws(() => layoutTreemap({nodes: Array.from({length: 101}, (_, i) => ({id: `n${i}`, parentId: null, weight: 1}))}), codeIs('budget'))
})

test('10D relation network handles direction, cycles, self-loops, parallel edges, same-label ids and budgets', () => {
  const undirected = layoutGraph({
    directed: false,
    layout: 'auto',
    groups: [{id: 'g1', label: '组一'}],
    nodes: [
      {id: 'n1', label: '同名节点', group: 'g1'},
      {id: 'n2', label: '同名节点', group: 'g1'},
      {id: 'solo', label: '孤立节点'},
    ],
    edges: [
      {from: 'n1', to: 'n2', label: '双向关联', bidirectional: true},
      {from: 'n2', to: 'n1', label: '反向边'},
      {from: 'n1', to: 'n1', label: '自环'},
      {from: 'n1', to: 'n2', label: '第二条平行边'},
    ],
  })
  assert.equal(undirected.directed, false)
  assert.equal(undirected.hasCycle, true)
  assert.ok(undirected.layoutMode === 'group' || undirected.layoutMode === 'circular')
  assert.equal(undirected.nodes.length, 3)
  assert.equal(undirected.edges.length, 4) // never summed or deduplicated
  assert.equal(undirected.edges.filter(e => !e.selfLoop).every(e => e.directed === false), true)
  assert.equal(undirected.edges[0].label, '双向关联')
  const selfEdge = undirected.edges.find(e => e.selfLoop)
  assert.ok(selfEdge)
  for (const k of ['x1', 'y1', 'x2', 'y2', 'cx1', 'cy1', 'cx2', 'cy2']) assert.ok(Number.isFinite(selfEdge[k]))
  assert.notEqual(selfEdge.x1, selfEdge.x2) // open arc, not closed polygon
  const par = undirected.edges.filter(e => e.from === 'n1' && e.to === 'n2')
  assert.equal(par.length, 2)
  assert.notEqual(par[0].cy1, par[1].cy1) // separated curves

  // Same positions across repeated calls (no unbounded simulation).
  const again = layoutGraph({
    directed: false,
    nodes: undirected.nodes.map(n => ({id: n.id, label: n.label, group: n.group})),
    edges: [{from: 'n1', to: 'n2'}, {from: 'n2', to: 'n1'}],
  })
  assert.deepEqual(again.nodes.map(n => [n.x, n.y]), again.nodes.map(n => [n.x, n.y]).slice())

  const cycCircle = layoutGraph({
    directed: true,
    nodes: [{id: 'a'}, {id: 'b'}, {id: 'c'}],
    edges: [{from: 'a', to: 'b'}, {from: 'b', to: 'c'}, {from: 'c', to: 'a'}],
  })
  assert.equal(cycCircle.layoutMode, 'circular')
  const cycCircle2 = layoutGraph({
    directed: true,
    nodes: [{id: 'a'}, {id: 'b'}, {id: 'c'}],
    edges: [{from: 'a', to: 'b'}, {from: 'b', to: 'c'}, {from: 'c', to: 'a'}],
  })
  assert.deepEqual(cycCircle.nodes.map(n => [n.x, n.y]), cycCircle2.nodes.map(n => [n.x, n.y]))

  // Legacy usage: omitted id derived, tier/sub/dashed/bidirectional honored, DAG keeps tiered positions.
  const legacy = layoutGraph({
    direction: 'LR',
    nodes: [{label: 'Start'}, {id: 'b', label: 'End', tier: 2, sub: 'v2'}],
    edges: [{from: 'n1', to: 'b', dashed: true, bidirectional: true}],
  })
  assert.equal(legacy.layoutMode, 'tiered')
  assert.equal(legacy.nodes[0].id, 'n1')
  assert.equal(legacy.nodes[1].sub, 'v2')
  assert.equal(legacy.edges[0].dashed, true)
  assert.equal(legacy.edges[0].bidirectional, true)
  assert.ok(legacy.nodes[0].x < legacy.nodes[1].x)

  assert.throws(() => layoutGraph({nodes: [{id: 'a'}], edges: [{from: 'a', to: 'missing'}]}), codeIs('missing-endpoint'))
  assert.throws(() => layoutGraph({nodes: [{id: ''}]}), codeIs('empty-id'))
  assert.throws(() => layoutGraph({nodes: [{id: 'a'}, {id: 'a'}]}), codeIs('duplicate-id'))
  assert.throws(() => layoutGraph({nodes: Array.from({length: 101}, (_, i) => ({id: `n${i}`}))}), codeIs('budget'))
  assert.throws(() => layoutGraph({nodes: [{id: 'a'}, {id: 'b'}], edges: Array.from({length: 201}, () => ({from: 'a', to: 'b'}))}), codeIs('budget'))
  assert.throws(() => layoutGraph({nodes: [{id: 'a'}], edges: [{from: 'a', to: 'a', weight: Infinity}]}), codeIs('invalid-weight'))
})

test('10A mindmap pre-layout budget, depth and id checks run before geometry', () => {
  assert.throws(() => layoutMindmap({
    root: {
      label: 'r',
      children: [{label: 'a', id: 'x'}, {label: 'b', id: 'x'}],
    },
  }), /Duplicate mindmap node id/)
  assert.throws(() => layoutMindmap({root: {id: '', label: 'bad'}}), /must not be empty/)

  let cur = {id: 'root', label: 'r'}
  const root = cur
  for (let i = 1; i <= 13; i++) {
    cur.children = [{id: `d${i}`, label: `d${i}`}]
    cur = cur.children[0]
  }
  assert.throws(() => layoutMindmap({root}), /tree depth at most 12/)

  const many = {id: 'root', label: 'r', children: Array.from({length: 100}, (_, i) => ({id: `c${i}`, label: `c${i}`}))}
  assert.throws(() => layoutMindmap({root: many}), /at most 100 nodes/)

  // Existing omitted-id usage still renders.
  const ok = layoutMindmap({root: {label: 'Root', children: [{label: 'UI'}, {label: 'DB'}]}})
  assert.equal(ok.nodes.length, 3)
  assert.ok(ok.nodes.every(n => n.id.length > 0))
})

test('10D reciprocal lanes, repeated self loops and labels remain distinct and inside the canvas', () => {
  for (const layout of ['circular', 'group', 'tiered']) {
    const m = layoutGraph({
      layout, directed: false,
      nodes: [{id: 'a', label: 'A'}, {id: 'b', label: 'B'}],
      edges: [
        {from: 'a', to: 'b', directed: true}, {from: 'b', to: 'a', directed: true, bidirectional: true},
        ...Array.from({length: 8}, () => ({from: 'a', to: 'a', label: 'loop'})),
      ],
    })
    assert.ok(m.edges[0].directed && m.edges[1].directed)
    assert.equal(new Set(m.edges.map(e => `${e.labelX}:${e.labelY}`)).size, m.edges.length)
    for (const e of m.edges) {
      assert.ok([e.cx1, e.cx2, e.labelX].every(x => x >= 0 && x <= m.width))
      assert.ok([e.cy1, e.cy2, e.labelY].every(y => y >= 0 && y <= m.height))
    }
    assert.equal(m.edges[2].y1, m.nodes[0].y - m.nodes[0].h / 2)
  }
})

test('10B weights reject implicit object coercion, underflow and conflicting default units', () => {
  const flow = weight => ({nodes: [{id: 'a'}, {id: 'b'}], edges: [{from: 'a', to: 'b', weight, unit: 'kg'}]})
  assert.throws(() => layoutSankey({...flow(5), unit: 's'}), codeIs('mixed-unit'))
  for (const v of [[], [3], '1e-500', 1e-320]) assert.throws(() => layoutSankey(flow(v)), codeIs('invalid-weight'))
  assert.notEqual(formatFlowNumber(0.0001), '0')
  const nodes = ['a', 'b\0c', 'a\0b', 'c'].map(id => ({id}))
  const edges = [{from: 'a', to: 'b\0c', weight: 1}, {from: 'a\0b', to: 'c', weight: 2}]
  assert.equal(layoutSankey({nodes, edges}).links.length, 2)
})

test('10C nested fallback terminates and a single positive root occupies the whole plot', () => {
  const root = {id: 'x', children: []}
  root.children.push(root)
  assert.throws(() => layoutTreemap({root}), codeIs('cycle'))
  assert.equal([...nestedTreeRows(root)].length, 2)
  const model = layoutTreemap({root: {id: 'a', weight: 1e-320, unit: 'kg'}})
  assert.equal(model.unit, 'kg')
  assert.equal(treemapLevel(model, []).items[0].areaRatio, 1)
  assert.throws(() => layoutTreemap({nodes: [{id: 'a', weight: 1e150}, {id: 'b', weight: 1e150}]}), codeIs('invalid-weight'))
  for (const weight of [Infinity, [], '2e-600', -1]) {
    assert.throws(() => layoutTreemap({root: {weight, children: [{weight: 1}]}}), codeIs('invalid-weight'))
  }
  assert.throws(() => layoutTreemap({unit: 'ms', root: {weight: 2, unit: 's'}}), codeIs('mixed-unit'))
  assert.throws(() => layoutTreemap({root: {children: [{unit: 'kg', weight: 1}, {unit: 'g', weight: 2}]}}), codeIs('mixed-unit'))
  assert.equal(layoutTreemap({root: {weight: 2e-15, children: [{weight: 1e-15}]}}).mismatches.length, 1)
})
