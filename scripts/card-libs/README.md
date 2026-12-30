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
| `rikka-edu.min.js` | Self-authored offline interactive learning & visualization widgets (`edu-core.js`, `relation-core.js`, `treemap-core.js`, `ui-shared.js`, `sankey-ui.js`, `treemap-ui.js`, `graph-ui.js` + `edu.js`) |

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

## RikkaEdu flow, hierarchy and relation contracts (Batch 10)

`rikka-edu.min.js` exposes `RikkaEdu.sankey(el, spec)`, `RikkaEdu.treemap(el, spec)`, `RikkaEdu.graph(el, spec)` and `RikkaEdu.exportSvg(target)` (with `el` a DOM node or selector). All rendering is local SVG; user strings only enter `textContent` and never script text, event attributes, inline CSS or external URLs. Every diagram marks nodes with `data-rikka-node`, edges with `data-rikka-from`/`data-rikka-to` and the root `<svg>` with `data-rikka-bounds`.

- **Budgets and strict validation (pre-layout, never a partial graph):** at most 100 nodes, 200 edges and tree depth 12. Node IDs must be non-empty unique strings (explicit IDs are never coerced by label; two nodes sharing a label stay distinct), every edge endpoint must exist, weights must be finite and non-negative, and Sankey and treemap weights must not mix units (an explicit `spec.unit` also rejects mismatched per-edge units or `%` suffixes). Failures throw `RelationValidationError` in the core modules and render an inline error card with `data-status="fallback"`, `data-reason` and the **full** scrollable data table (the toggle button is hidden so the table cannot be collapsed away). `data-reason` codes use hyphens: `empty`, `budget`, `empty-id`, `duplicate-id`, `missing-endpoint`, `invalid-weight`, `mixed-unit`, `cycle`, `orphan`, `depth`, `validation`.
- **`sankey`:** `nodes: [{id, label?}]` and `edges: [{from, to, weight, unit?, sourceRow?}]` plus optional `unit` and `title`. Parallel edges with the same `(from, to)` IDs merge into one band keeping `parts` and `sourceRows` for inspection (`Parts (n): ...`, `Source rows: ...`). Zero-weight links are kept in the table (`Zero weight`) and never drawn or thickened. Layout uses stable topological layering (input order breaks ties) and one uniform scale (`stroke-width = weight * scale`); node height is `max(inflow, outflow)` and the signed balance `inflow − outflow` is shown in text and a dashed overlay — no synthetic links are added. Labels sit above each bar with a compact width budget and a short signed balance suffix when unbalanced (`B (+1)`); the last column right-aligns labels to its bar's right edge so labels never overlap neighboring column labels or clip past the right canvas edge. Clicking a band shows source, target, weight, share of source output (`%`) and original row numbers; clicking a node shows `Inflow`, `Outflow` and `Difference (inflow − outflow)`. Cycles and self-loops render a fallback card with a `.re-open-relation` button that re-renders the same data as a `RikkaEdu.graph` network.
- **`treemap`:** flat `nodes: [{id, parentId, label?, weight?, sourceRow?}]` (`parentId` null/empty = root) or nested `{root: {label, children: [...]}}`. Leaf weights must be non-negative finite numbers; internal node weights are the sum of descendant leaves (a non-leaf `weight` is treated only as a declared total for `totalMismatch` cross-checking, never double-summed). Multiple roots get a virtual overview root (`virtualRoot = true`, not counted in data). Top-level areas are proportional to weight, colors follow top-level groups, equal weights keep input order, zero-weight/small items remain in the table and reachable via `.re-side-item[data-node-id]` outside the canvas. Click or press Enter/Space on a non-leaf block to drill down (`card.dataset.path`, `card.dataset.viewTotal`); `.re-crumb[data-crumb-index]` and `.re-treemap-reset` navigate back. The `<text class="re-path-caption">` inside the SVG always states the current path and `Total` so clean SVG/PNG exports carry both. `spec.initialPath` opens at a given path.
- **`graph` (extended, legacy-compatible):** keeps `direction: 'LR'|'TB'`, `tier`/`sub`, `dashed`, `bidirectional`, `groups: [{id, label}]`, node `group`, omitted-ID derivation (`n1`, `n2`, …) and defaults `directed` to `true` (`directed: false` renders arrowless undirected edges). `layout` accepts `auto | tiered | group | circular` (reflected in `card.dataset.layout`): `auto` keeps DAGs layered and switches cyclic/undirected inputs to deterministic `group` or `circular` layout — no continuous physics simulation. An edge can override the diagram default with `directed`. Undirected edges have no markers, and `bidirectional` adds a start marker on directed edges. Parallel and reciprocal edges keep separate curves. Self-loops are open arcs. The view box includes the routed edges and updates on layout changes. Includes `.re-layout-btn[data-layout]`, `.re-group-filter[data-group]` (toggles group visibility and updates the `.re-adj-table` adjacency table), `.re-search` highlighting and click/Enter/Space one-hop highlight scoped to the individual card instance.
- **Tables, exports and theme replay:** `spec.table = { headers, rows }` supplies the data table payload for the `.re-table-toggle` panel; without it a fallback derived from `spec` is used. Graphs include a separate node table so isolated nodes survive a validation failure. Android validates the static SVG subset after serialization and keeps its save callback attached to the card after menu dismissal. `RikkaEdu.exportSvg(target)` serializes the first diagram SVG in `target` with inline computed styles, background and local `url(#…)` markers only, stripping `.re-no-print` elements, `input`, `button`, `script`, `foreignObject` and hidden nodes. Interactive toolbars, search inputs, breadcrumb bars, side lists and table toggles carry `.re-no-print`, which host PNG capture also hides temporarily; both clean SVG and host clean PNG capture normalize transient search/selection dimming back to full opacity, and host clean capture forces layout plus a frame delay before drawing so single-viewport captures cannot reuse the pre-clean compositor frame. For no-JS readability, embed a complete static `<table>` inside the target container before calling `RikkaEdu.*` — a successful render (or fallback shell) replaces the container contents, while disabling JavaScript leaves the static table intact. Mindmap pre-layout enforces the 100-node / depth-12 budget only when IDs are explicit or limits exceeded, preserving omitted-ID legacy trees within budget.

## Verification

From the repository root run `:app:testDebugUnitTest --rerun --tests '*ExportHtmlTest'` via Gradle, then `python -B scripts/verification/chart_c1/verify_card_parity.py` with Playwright Chromium installed. For Android, use the [isolated host](../verification/chart_c1/host.init.gradle) with `run_host.py --serial SERIAL --modes native` then `run_card_parity.py --serial SERIAL`. The latter checks sixteen synthetic examples (10 Batch 1 + 6 Batch 2) through the card host plus light and dark offscreen snapshots.
