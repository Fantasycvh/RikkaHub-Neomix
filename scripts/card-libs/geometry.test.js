import {test} from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {runInNewContext} from 'node:vm'
import {geometry} from './geometry.js'

const env = {}
runInNewContext(readFileSync('../../app/src/main/assets/cards/rikka-geo.min.js','utf8'),env)
assert.deepEqual(Object.keys(env), ['RikkaGeo'])

function near(p,x,y) {
  assert.ok(Math.hypot(p.x-x,p.y-y)<1e-9,JSON.stringify({p,x,y}))
}

for (const [name,g] of Object.entries({source:geometry,bundle:env.RikkaGeo})) {
  const l = [[-3,0],[3,0]]
  const c = {c:[0,0],r:3}

  test(name+' projections, bisectors and parallel lines',()=>{
    near(g.midpoint({x:1,y:2},[3,4]),2,3)
    near(g.foot([2,3],l),2,0)
    const p=g.parallelLine([0,2],l)
    assert.equal(g.intersectLL(p,l),null)
    near(g.intersectLL(p,g.perpendicularLine([1,1],l)),1,2)
    near(g.intersectLL(p,g.bisector([0,0],[4,0],[0,5])),2,2)
    const outer=g.circle3([3,0],[0,3],[-3,0])
    near(outer.c,0,0)
    assert.equal(outer.r,3)
  })

  test(name+' exterior and interior tangencies, including reversed radii',()=>{
    for (const distance of [4,2]) {
      const other={c:[distance,0],r:1}
      for (const [a,b] of [[c,other],[other,c]]) {
        const pts=g.intersectCC(a,b)
        assert.equal(pts.length,1)
        near(pts[0],3,0)
      }
    }
    assert.equal(g.intersectCC(c,c).length,0)
    assert.equal(g.intersectCC(c,{c:[6,0],r:2}).length,0)
    assert.equal(g.intersectCC(c,{c:[2,0],r:2}).length,2)
    assert.equal(g.intersectLC(l,c).length,2)
    assert.equal(g.intersectLC([[0,4],[1,4]],c).length,0)
    near(g.intersectLC([[0,3],[1,3]],c)[0],0,3)
    const pts=g.tangentPoints([5,0],c)
    assert.equal(pts.length,2)
    for(const p of pts){
      assert.ok(Math.abs(p.x*(p.x-5)+p.y*p.y)<1e-9)
      assert.ok(Math.abs(Math.hypot(p.x,p.y)-3)<1e-9)
    }
    assert.equal(g.tangentPoints([0,0],c).length,0)
    assert.equal(g.tangentPoints([3,0],c).length,1)
  })

  test(name+' equal scale and invertible y-up coordinates',()=>{
    for(const width of [320,781,1200]) {
      const m=g.mapping([-5,-1,3,3],width)
      near(m.toPx(-5,3),0,0)
      near(m.toPx(3,-1),width,width/2)
      for(let i=-40;i<24;i++) near(m.fromPx(m.toPx(i/8,1.25)),i/8,1.25)
    }
  })

  test(name+' degenerate input does not create invalid SVG coordinates',()=>{
    assert.throws(()=>g.mapping([1,1,-1,2],600))
    assert.throws(()=>g.midpoint([NaN,1],[0,2]))
    assert.throws(()=>g.intersectLL(l,[[0,0],[0,0]]))
    assert.throws(()=>g.intersectLC(l,{c:[1,2],r:-1}))
    assert.throws(()=>g.circle3([1,2],[2,4],[3,6]))
    assert.throws(()=>g.bisector([0,0],[1,0],[-1,0]))
  })
}
