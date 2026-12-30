import {test} from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {runInNewContext} from 'node:vm'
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
} from './edu-core.js'

test('isAllowedMediaSrc and isAllowedSvgAttr reject active scripts and unsafe URLs', () => {
  assert.equal(isAllowedMediaSrc('https://example.com/a.png'), true)
  assert.equal(isAllowedMediaSrc('data:image/png;base64,AAAA'), true)
  assert.equal(isAllowedMediaSrc('blob:https://cards.rikkahub.invalid/123'), true)
  assert.equal(isAllowedMediaSrc('http://example.com/a.png'), false)
  assert.equal(isAllowedMediaSrc('javascript:alert(1)'), false)
  assert.equal(isAllowedMediaSrc('data:image/svg+xml;base64,AAAA'), false)
  assert.equal(isAllowedMediaSrc('file:///etc/passwd'), false)

  assert.equal(SAFE_SVG_TAGS.has('svg'), true)
  assert.equal(SAFE_SVG_TAGS.has('script'), false)
  assert.equal(SAFE_SVG_TAGS.has('foreignobject'), false)
  assert.equal(isAllowedSvgAttr('viewBox', '0 0 100 100'), true)
  assert.equal(isAllowedSvgAttr('href', '#grad1'), true)
  assert.equal(isAllowedSvgAttr('href', 'https://evil.invalid/x.svg'), false)
  assert.equal(isAllowedSvgAttr('fill', 'url(#grad1)'), true)
  assert.equal(isAllowedSvgAttr('fill', 'url(https://evil.invalid/x)'), false)
  assert.equal(isAllowedSvgAttr('onclick', 'alert(1)'), false)
  assert.equal(isAllowedSvgAttr('style', 'background:url(http://x)'), false)
})

test('layoutGantt supports numeric and ISO date timelines, milestones, and filters bad deps', () => {
  const num = layoutGantt({
    unit: 'w',
    tasks: [
      {id: 'a', label: 'Design', start: 0, end: 2, progress: 120},
      {id: 'b', label: 'Build', start: 2, end: 5, progress: 40, dependsOn: ['a', 'b', 'missing']},
      {id: 'm', label: 'Ship', start: 5, milestone: true, dependsOn: ['b']},
    ],
  })
  assert.equal(num.isDateMode, false)
  assert.equal(num.rows[0].progress, 100)
  assert.deepEqual(num.rows[1].dependsOn, ['a'])
  assert.equal(num.edges.length, 2)
  assert.ok(num.ticks.some(t => t.label.endsWith('w')))

  const cal = layoutGantt({
    tasks: [
      {id: 'p1', label: 'Spec', start: '2026-01-01', end: '2026-01-05'},
      {id: 'p2', label: 'QA', start: '2026-01-05', end: '2026-01-10', dependsOn: ['p1']},
    ],
  })
  assert.equal(cal.isDateMode, true)
  assert.equal(cal.ticks[0].label, '01-01')

  assert.throws(() => layoutGantt({tasks: []}))
  assert.throws(() => layoutGantt({tasks: [{id: 'bad', start: 5, end: 2}]}))
})

test('layoutMindmap handles right and balanced layouts and collapses subtrees', () => {
  const spec = {
    layout: 'balanced',
    root: {
      id: 'root',
      label: 'Core',
      children: [
        {id: 'c1', label: 'Branch A', children: [{id: 'c1a', label: 'Leaf 1'}, {id: 'c1b', label: 'Leaf 2'}]},
        {id: 'c2', label: 'Branch B', children: [{id: 'c2a', label: 'Leaf 3'}]},
        {id: 'c3', label: 'Branch C'},
      ],
    },
  }
  const full = layoutMindmap(spec)
  assert.equal(full.nodes.length, 7)
  assert.equal(full.edges.length, 6)
  for (const n of full.nodes) assert.ok(Number.isFinite(n.x) && Number.isFinite(n.y))

  const collapsed = layoutMindmap(spec, new Set(['c1']))
  assert.equal(collapsed.nodes.length, 5)
  const c1 = collapsed.nodes.find(n => n.id === 'c1')
  assert.equal(c1.collapsed, true)
  assert.equal(c1.totalChildren, 2)
})

test('layoutGraph layers acyclic DAGs, routes cycles deterministically, and enforces strict budgets', () => {
  const dag = layoutGraph({
    direction: 'LR',
    groups: [{id: 'core', label: 'Core Layer'}],
    nodes: [
      {id: 'ui', label: 'Compose UI'},
      {id: 'vm', label: 'ViewModel', group: 'core'},
      {id: 'repo', label: 'Repository', group: 'core'},
    ],
    edges: [
      {from: 'ui', to: 'vm', label: 'events'},
      {from: 'vm', to: 'repo', label: 'state'},
    ],
  })
  assert.equal(dag.layoutMode, 'tiered')
  assert.equal(dag.nodes.length, 3)
  assert.equal(dag.edges.length, 2)
  assert.equal(dag.groupBoxes.length, 1)
  const ui = dag.nodes.find(n => n.id === 'ui')
  const vm = dag.nodes.find(n => n.id === 'vm')
  const repo = dag.nodes.find(n => n.id === 'repo')
  assert.ok(ui.x < vm.x && vm.x < repo.x)

  const cyclic = layoutGraph({
    direction: 'LR',
    nodes: [
      {id: 'ui', label: 'Compose UI'},
      {id: 'vm', label: 'ViewModel', group: 'core'},
      {id: 'repo', label: 'Repository', group: 'core'},
    ],
    edges: [
      {from: 'ui', to: 'vm', label: 'events'},
      {from: 'vm', to: 'repo', label: 'state'},
      {from: 'repo', to: 'ui', dashed: true},
    ],
  })
  assert.equal(cyclic.hasCycle, true)
  assert.equal(cyclic.layoutMode, 'group')
  assert.equal(cyclic.edges.length, 3)
  assert.throws(() => layoutGraph({nodes: []}))
  assert.throws(() => layoutGraph({nodes: [{id: 'dup'}, {id: 'dup'}]}))
  assert.throws(() => layoutGraph({nodes: [{id: 'a'}], edges: [{from: 'a', to: 'missing'}]}), err => err.code === 'missing-endpoint')
})

test('normalizers validate stepper, flashcards, quiz, and board specs', () => {
  const st = normalizeStepper({code: 'let a = 1;\nreturn a;', steps: [{title: 'Init', line: 1, vars: {a: 1}, array: [3, 1]}]})
  assert.equal(st.code.length, 2)
  assert.deepEqual(st.steps[0].lines, [1])

  const fc = normalizeFlashcards({cards: [{front: 'Q1', back: 'A1', hint: 'H'}]})
  assert.equal(fc.cards.length, 1)
  assert.throws(() => normalizeFlashcards({cards: [{front: 'Only front'}]}))

  const qz = normalizeQuiz({questions: [{prompt: '2+2?', options: ['3', '4'], answer: 1}]})
  assert.deepEqual(qz.questions[0].answers, [1])
  assert.throws(() => normalizeQuiz({questions: [{prompt: 'bad', options: ['a'], answer: 0}]}))

  const bd = normalizeBoard({columns: [{id: 'todo', title: 'Todo', items: [{title: 'T1', tags: ['p0']}]}]})
  assert.deepEqual(bd.tags, ['p0'])
})

test('built rikka-edu.min.js exposes only RikkaEdu and avoids unsafe APIs', () => {
  const bundle = readFileSync('../../app/src/main/assets/cards/rikka-edu.min.js', 'utf8')
  assert.ok(!/<\/script|\b(?:fetch|XMLHttpRequest|Worker)\s*\(|\beval\s*\(|\bnew\s+Function\b/i.test(bundle))
  assert.ok(!/min-width:\s*(?:280|340)px/i.test(bundle))
  const env = {window: {addEventListener() {}}, document: {documentElement: {dataset: {}}}}
  runInNewContext(bundle, env)
  assert.deepEqual(Object.keys(env).sort(), ['RikkaEdu', 'document', 'window'])
  assert.deepEqual(
    Object.keys(env.RikkaEdu).sort(),
    [
      'annotate', 'board', 'compare', 'destroy', 'exportSvg', 'flashcards', 'gallery', 'gantt',
      'graph', 'lab', 'mindmap', 'quiz', 'sankey', 'stepper', 'treemap',
    ],
  )
})
