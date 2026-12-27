# Offline geometry and chemistry cards

This tooling builds checked-in browser scripts for Android and standalone HTML export. Gradle uses the generated files directly. Node and npm are needed only to regenerate or verify them.

Run from this directory with Node 24 and npm 11.

```sh
npm ci --ignore-scripts
npm run build
npm test
```

The lockfile pins package integrity. The build checks the original SmilesDrawer distribution hash, removes its source map reference, retains upstream notices and adds license texts. The geometry script bundles Flatten.js privately. Notices travel with the scripts into exported files. Use the app asset allowlist to expose only the generated scripts.

| Browser script | Components and sources |
| --- | --- |
| `rikka-geo.min.js` | [Flatten.js 1.7.1](https://github.com/alexbol99/flatten-js) and [interval-tree 2.1.1](https://github.com/alexbol99/flatten-interval-tree) (MIT), `geometry.js` and `geo.js` |
| `smiles-drawer.min.js` | [SmilesDrawer 2.4.2](https://github.com/reymond-group/smilesDrawer) (MIT), [chroma-js 2.4.2](https://github.com/gka/chroma.js) (BSD-3-Clause with Apache-2.0 color data). [Apache license text](https://www.apache.org/licenses/LICENSE-2.0.txt) |
| `rikka-chem.min.js` | `chem.js`, loaded after SmilesDrawer |

## Card API

Use the absolute prefix `https://cards.rikkahub.invalid/assets/` for each script in an `html-card`. Place drawing calls after the target elements and scripts. Each board owns its container. Coordinates are mathematical, with y increasing upwards. The box specifies minimum x, minimum y, maximum x and maximum y. SVG drawing lengths use viewBox pixels except the mathematical circle radius, angle radius and right-angle size. Label offsets use CSS pixels.

```js
const G = RikkaGeo
const b = G.board('#geometry', {viewBox: [-3,-2,3,2], grid: true})
const c = b.circle([0,0],1)
for (const p of G.tangentPoints([2,0],c)) {
  b.segment([2,0],p)
  b.segment([0,0],p)
  b.rightAngle([0,0],p,[2,0])
  b.point(p)
}
b.label([0,0],'O',{anchor:'ne'})
RikkaChem.draw('#molecule','c1ccccc1')
RikkaChem.draw('#reaction','CCO.CC(=O)O>>CCOC(=O)C.O')
```

Solvers accept lines as pairs of points or `{a,b}`, and circles as `{c,r}`. Pass points as pairs or `{x,y}`. Parallel or coincident lines return null. Coincident circles have no isolated solution and return an empty array. Invalid primitives throw. A chemistry parse failure returns null and shows the source in a text node. Call `RikkaChem.destroy(container)` when removing dynamic diagrams.

## Verification

From the repository root run `:app:testDebugUnitTest --tests '*ExportHtmlTest'` via Gradle, then `python -B scripts/verification/chart_c1/verify_card_parity.py` with Playwright Chromium installed. For Android, use the [isolated host](../verification/chart_c1/host.init.gradle) with `run_host.py --serial SERIAL --modes native` then `run_card_parity.py --serial SERIAL`. The latter checks ten synthetic examples through the card host plus light and dark offscreen snapshots.
