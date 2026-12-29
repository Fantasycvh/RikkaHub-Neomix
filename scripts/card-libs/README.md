# Offline geometry, diagram and chemistry cards

This tooling builds checked-in browser scripts for Android and standalone HTML export. Gradle uses the generated files directly. Node and npm are needed only to regenerate or verify them.

Run from this directory with Node 24 and npm 11.

```sh
npm ci --ignore-scripts
npm run build
npm test
```

The lockfile pins package integrity. The build checks the original SmilesDrawer, schematic-symbols and quantum-viz.js distribution hashes, removes SmilesDrawer's source map reference, extracts and normalizes schematic symbols at build time, retains upstream notices and adds license texts. The geometry script bundles Flatten.js privately. Notices travel with the scripts into exported files. Use the app asset allowlist to expose only the generated scripts.

| Browser script | Components and sources |
| --- | --- |
| `rikka-geo.min.js` | [Flatten.js 1.7.1](https://github.com/alexbol99/flatten-js) and [interval-tree 2.1.1](https://github.com/alexbol99/flatten-interval-tree) (MIT), `geometry.js` and `geo.js` |
| `rikka-diag.min.js` | [schematic-symbols 0.0.252](https://github.com/tscircuit/schematic-symbols) (MIT), [@microsoft/quantum-viz.js 1.0.5](https://github.com/microsoft/quantum-viz.js) (MIT), `extract-symbols.mjs`, `circuit-core.js`, `cd-core.js`, `quantum-core.js` and `diag.js` |
| `smiles-drawer.min.js` | [SmilesDrawer 2.4.2](https://github.com/reymond-group/smilesDrawer) (MIT), [chroma-js 2.4.2](https://github.com/gka/chroma.js) (BSD-3-Clause with Apache-2.0 color data). [Apache license text](https://www.apache.org/licenses/LICENSE-2.0.txt) |
| `rikka-chem.min.js` | `chem.js`, loaded after SmilesDrawer |
| `rikka-edu.min.js` | Self-authored offline interactive learning & visualization widgets (`edu-core.js` + `edu.js`) |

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

`RikkaDiag` exposes `circuit(el, spec)`, `cd(el, spec)`, `quantum(el, spec)` and `destroy(el)`:
- `circuit`: y-up grid coordinates; `mirror` (`false | true | 'x' | 'y' | 'xy'`) applies before `rotate` (`0 | 90 | 180 | 270`); labels stay upright. Supports `resistor`/`potentiometer`/`capacitor`/`inductor`/`switch`/`switch_nc`/`voltmeter`/`ammeter`/`lamp` (`p1`, `p2`; pot `wiper`), `cap_pol`/`vdc`/`battery`/`battery_pack`/`idc`/`vdep`/`idep` (`pos`, `neg`), `vac` (`p1`, `p2`), `diode`/`led`/`zener` (`a`, `k`), `bridge` (`ac1`, `ac2`, `pos`, `neg`), `gnd`/`vcc` (`p1`), `npn`/`pnp` (`b`, `c`, `e`), `nmos`/`pmos` (`g`, `d`, `s`), and `opamp`/`opamp_pwr` (`in_p`, `in_n`, `out`, `vp`, `vn`). Explicit waypoints are preserved; orthogonal fallback routes unaligned pairs; T-junctions auto-dot and non-connecting crossings draw a hop arc.
- `cd`: `cells: [{c, r, tex?, text?}]`, `arrows: [{from, to, label?, tex?, pos?, side?, bend?, shift?, dashed?, dotted?, hook?, tail?, head?, shape?}]` (`shape: 'single' | 'equal' | 'two'`). Load KaTeX for `tex` labels.
- `quantum`: `qubits` (integer 1–32 or custom label array) and `ops` (`{gate, target|targets, ctrl|controls, arg|angle, adjoint, t}`, `{type: 'swap', targets: [a, b], t}`, `{type: 'measure', target|targets, classical, t}`). Scopes qviz CSS per instance and updates in-place on `rikka-theme-change`. Call `RikkaDiag.destroy(container)` when removing dynamic quantum diagrams.

Solvers accept lines as pairs of points or `{a,b}`, and circles as `{c,r}`. Pass points as pairs or `{x,y}`. Parallel or coincident lines return null. Coincident circles have no isolated solution and return an empty array. Invalid primitives throw. A chemistry parse failure returns null and shows the source in a text node. Call `RikkaChem.destroy(container)` when removing dynamic diagrams.

## Verification

From the repository root run `:app:testDebugUnitTest --rerun --tests '*ExportHtmlTest'` via Gradle, then `python -B scripts/verification/chart_c1/verify_card_parity.py` with Playwright Chromium installed. For Android, use the [isolated host](../verification/chart_c1/host.init.gradle) with `run_host.py --serial SERIAL --modes native` then `run_card_parity.py --serial SERIAL`. The latter checks sixteen synthetic examples (10 Batch 1 + 6 Batch 2) through the card host plus light and dark offscreen snapshots.
