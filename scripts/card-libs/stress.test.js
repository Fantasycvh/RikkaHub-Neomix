import test from 'node:test'
import assert from 'node:assert/strict'
import {geometry as g} from './geometry.js'

test('rotations and translations preserve tangent incidence and orthogonality', () => {
  for (const scale of [0.001,1,1000]) {
    for (let k=0;k<36;k++) {
      const theta = Math.PI*k/18
      const c = [scale*7,-scale*2]
      const p = [c[0]+scale*5*Math.cos(theta), c[1]+scale*5*Math.sin(theta)]
      const results = g.tangentPoints(p,{c,r:scale*3})
      assert.equal(results.length,2)
      for (const v of results) {
        const x = v.x-c[0], y = v.y-c[1]
        assert.ok(Math.abs(Math.hypot(x,y)/scale - 3) < 1e-9)
        assert.ok(Math.abs(x*(v.x-p[0])+y*(v.y-p[1])) / scale**2 < 1e-9)
      }
    }
  }
})

test('translated, non-square boards preserve distance, aspect ratio and orientation', () => {
  for(const width of [280,412,1100]) {
    for(const bounds of [[14,-60,20,9],[-3,80,.25,82],[-450,-20,100,300]]) {
      const view=g.mapping(bounds,width)
      const [x,y]=bounds
      const a=view.toPx(x,y), b=view.toPx(x+1,y+1)
      assert.ok(b.y<a.y && b.x>a.x)
      assert.ok(Math.abs((b.x-a.x)-(a.y-b.y)) < 1e-9)
      const v=view.fromPx(b.x,b.y)
      assert.ok(Math.abs(v.x-x-1)<1e-9 && Math.abs(v.y-y-1)<1e-9)
    }
  }
})
