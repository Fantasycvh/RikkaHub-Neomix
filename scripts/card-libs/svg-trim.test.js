import test from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {runInNewContext} from 'node:vm'

const script = readFileSync(new URL('../../app/src/main/assets/html/svg-trim.js', import.meta.url), 'utf8')
function inspect({danger, style, bounds, matrix, parent, label, nodes, paths, missing, overflow} = {}) {
  const body = {}
  const svg = {
    parentElement: parent || body,
    hasAttribute: () => !missing,
    querySelector: selector => danger && selector.split(',').includes(danger),
    querySelectorAll: selector => selector.startsWith('g.node') ? nodes || (label ? [label] : []) :
      selector.startsWith('[data-rikka-from]') ? paths || [] : [],
    getAnimations: () => [],
    getBBox: () => bounds || {x: 30, y: 30, width: 40, height: 40},
    getScreenCTM: () => matrix || {a: 1, b: 0, c: 0, d: 1, e: 0, f: 0}
  }
  return runInNewContext(script, {
    document: {querySelectorAll: () => [svg], body, documentElement: {scrollHeight: 100, scrollWidth: overflow || 100}},
    innerWidth: 100, innerHeight: 100, scrollX: 0, scrollY: 0,
    getComputedStyle: () => ({stroke: 'none', animationName: 'none', ...style})
  })
}

test('bounds use screen coordinates and reserve room for strokes', () => {
  assert.deepEqual([...inspect().trim], [.24,.24,.76,.76])
  const style = {stroke: 'black', strokeWidth: '3px', strokeMiterlimit: '4'}
  assert.ok(inspect({style}).trim[0] < .2)
  assert.equal(inspect({style: {...style, strokeWidth: '20px'}}).trim, null)
})

test('unsafe geometry and visual effects always retain the full frame', () => {
  for (const danger of ['filter','foreignObject','mask','marker','clipPath','image','use','animate']) {
    assert.equal(inspect({danger}).trim, null, danger)
  }
  for (const options of [
    {style:{filter:'blur(8px)'}}, {style:{markerEnd:'url(#end)'}}, {missing:true}, {overflow:200},
    {matrix:{a:1,b:1,c:0,d:1}}, {bounds:{x:NaN,y:1,width:40,height:40}},
    {bounds:{x:10,y:10,width:0,height:20}}, {parent:{matches:()=>false}}
  ]) assert.equal(inspect(options).trim, null)
})

test('label text is bounded and observed without modifying SVG', () => {
  const label = Object.freeze({
    textContent:'a'.repeat(500), id:'flowchart-A-12', dataset:{}, parentElement:{closest:()=>null},
    getBoundingClientRect:()=>({left:10,right:20,top:20,bottom:30,width:10,height:10})
  })
  const {labels} = inspect({label})
  assert.equal(labels[0].id, '0:A')
  assert.equal(labels[0].text.length, 180)
})

test('Mermaid diagram prefixes bind only unambiguous logical endpoints', () => {
  const nodes = ['A','B'].map(id => ({
    textContent:id, id:`mermaid-1798581016931-flowchart-${id}-0`,
    dataset:{}, parentElement:{closest:()=>null},
    getBoundingClientRect:()=>({left:10,right:20,top:20,bottom:30,width:10,height:10})
  }))
  const paths = [{
    dataset:{id:'L_A_B_0'}, getScreenCTM:()=>({}), getTotalLength:()=>100,
    getPointAtLength: x => ({matrixTransform:()=>({x,y:50})})
  }]
  const {edges} = inspect({nodes,paths})
  assert.deepEqual([...edges[0]].slice(0,2), ['0:A','0:B'])
  assert.equal(edges[0][2].length, 26)
  assert.equal(inspect({nodes:[...nodes,nodes[0]],paths}).edges.length, 0)
})
