"""Verify real JVM-inlined card assets. Run ExportHtmlTest first, then use Playwright Chromium."""
from pathlib import Path
from playwright.sync_api import sync_playwright


def check(browser, width, save_shots=True):
    report_dir = Path(__file__).resolve().parents[3] / "app/build/reports/card-parity"
    gallery = report_dir / "gallery.html"
    ctx = browser.new_context(offline=True, viewport={"width": width, "height": 1000})
    page = ctx.new_page()
    failures = []
    page.on("pageerror", lambda e: failures.append(str(e)))
    page.on("request", lambda req: failures.append(req.url) if req.url.startswith(("http:", "https:")) else None)
    page.goto(gallery.as_uri())
    frame = page.frames[1]
    frame.evaluate("() => document.fonts.ready.then(()=>true)")

    # Batch 1 checks
    assert frame.locator("#geo .katex").count() == 1
    assert frame.locator("#geo circle").count() == 3
    assert frame.locator("#geo polyline").count() == 2
    assert frame.locator("#geo svg").evaluate("s=>!s.querySelector('[transform]')")
    assert frame.evaluate("""() => {
        const b=RikkaGeo.board(document.createElement('div'),{axes:true,grid:true})
        b.line([-1,1],[1,-1]); b.ray([-2,1],[-1,1]); b.vector([1,0],[0,1])
        b.angleArc([0,0],[1,0],[0,1],{label:'angle'})
        b.tickMarks(b.segment([1,1],[-1,1]),2)
        b.circle3([1,0],[0,1],[-1,0])
        b.polygon([[0,0],[1,0],[0,1]],{fillOpacity:.2})
        return !/NaN|Infinity/.test(b.svg.outerHTML)
    }""")

    # Batch 2 structural & CSS isolation checks
    b2_stats = frame.evaluate("""() => {
        const ids = ['ce', 'bridge', 'opamp', 'cd', 'bell', 'qft'];
        const out = {};
        for (const id of ids) {
            const host = document.getElementById(id);
            const svg = host.querySelector('svg');
            if (!svg) return {error: 'missing svg for ' + id};
            const vb = svg.viewBox.baseVal;
            if (!(vb.width > 0 && vb.height > 0)) return {error: 'bad viewBox for ' + id};
            if (/NaN|Infinity/.test(svg.outerHTML)) return {error: 'non-finite in ' + id};
            out[id] = {w: vb.width, h: vb.height};
        }
        const circuitTextTransforms = [...document.querySelectorAll('#ce svg text, #bridge svg text, #opamp svg text')]
            .filter(t => t.hasAttribute('transform'));
        out.rotatedCircuitText = circuitTextTransforms.length;
        out.ceDots = document.querySelectorAll('#ce [data-dot]').length;
        out.bridgeDots = document.querySelectorAll('#bridge [data-dot]').length;
        out.bridgeJumps = document.querySelectorAll('#bridge [data-jump]').length;
        out.opampGlyphs = [...document.querySelectorAll('#opamp svg text')].map(t => t.textContent);

        out.cdKatex = document.querySelectorAll('#cd .katex').length;
        const cdPaths = [...document.querySelectorAll('#cd svg path')];
        out.cdCurved = cdPaths.some(p => /Q/.test(p.getAttribute('d') || ''));
        out.cdDashed = cdPaths.some(p => p.hasAttribute('stroke-dasharray'));
        out.cdArrows = document.querySelectorAll('#cd [data-cd-arrow]').length;

        const bellSvg = document.querySelector('#bell svg');
        const qftSvg = document.querySelector('#qft svg');
        out.bellScope = bellSvg.dataset.qviz;
        out.qftScope = qftSvg.dataset.qviz;
        out.bellScopedCss = bellSvg.querySelector('style').textContent.includes('[data-qviz="' + out.bellScope + '"]');
        out.qftScopedCss = qftSvg.querySelector('style').textContent.includes('[data-qviz="' + out.qftScope + '"]');
        const xOf = g => {
            const box = g.getBBox();
            return box.x + box.width / 2;
        };
        const bellXs = [...bellSvg.querySelectorAll('.gate')].map(xOf);
        const qftXs = [...qftSvg.querySelectorAll('.gate')].map(xOf);
        out.bellOrdered = bellXs.length === 4 && bellXs[0] < bellXs[1] && bellXs[1] < bellXs[2] && Math.abs(bellXs[2] - bellXs[3]) < 1;
        out.qftOrdered = qftXs.length === 6 && qftXs.every((x, i) => i === 0 || qftXs[i - 1] < x);
        out.bellMeasureArc = bellSvg.querySelectorAll('.arc-measure').length;
        out.qftLabels = [...qftSvg.querySelectorAll('svg > g:nth-of-type(1) text')].map(t => t.textContent);
        out.qftSwaps = qftSvg.querySelectorAll('rect.gate-swap').length;
        out.fits = document.documentElement.scrollWidth <= innerWidth + 1;
        return out;
    }""")
    assert "error" not in b2_stats, b2_stats
    assert b2_stats["rotatedCircuitText"] == 0, b2_stats
    assert b2_stats["ceDots"] >= 3 and b2_stats["bridgeDots"] >= 2 and b2_stats["bridgeJumps"] >= 1, b2_stats
    assert "+" in b2_stats["opampGlyphs"] and "−" in b2_stats["opampGlyphs"], b2_stats
    assert b2_stats["cdKatex"] >= 8 and b2_stats["cdCurved"] and b2_stats["cdDashed"] and b2_stats["cdArrows"] == 7, b2_stats
    assert b2_stats["bellScopedCss"] and b2_stats["qftScopedCss"] and b2_stats["bellScope"] != b2_stats["qftScope"], b2_stats
    assert b2_stats["bellOrdered"] and b2_stats["qftOrdered"], b2_stats
    assert b2_stats["bellMeasureArc"] == 2 and b2_stats["qftSwaps"] >= 1, b2_stats
    assert b2_stats["qftLabels"] == ["|x₀⟩", "|x₁⟩", "|x₂⟩"], b2_stats
    assert b2_stats["fits"], b2_stats

    # qviz draws only the first target of an uncontrolled X gate. Verify the
    # adapter emits both symbols in one column, including the non-adjacent wire.
    assert frame.evaluate("""() => {
        const host = document.createElement('div')
        document.body.append(host)
        try {
            const svg = RikkaDiag.quantum(host, {qubits:3, ops:[
                {gate:'X', targets:[0,2], t:0}, {gate:'Measure', target:2, t:1}
            ]})
            const xs = [...svg.querySelectorAll('circle')]
            return xs.length === 2 && xs[0].getAttribute('cx') === xs[1].getAttribute('cx')
                && xs[0].getAttribute('cy') !== xs[1].getAttribute('cy')
        } finally {
            RikkaDiag.destroy(host)
            host.remove()
        }
    }""")

    if save_shots:
        full_h = frame.evaluate("() => Math.max(document.documentElement.scrollHeight, document.body.scrollHeight) + 32")
        page.locator("iframe").evaluate("(el, h) => { el.style.height = h + 'px'; }", full_h)
        frame.evaluate("() => { document.body.style.background = '#ffffff'; }")
        for cid in ("ce", "bridge", "opamp", "cd", "bell", "qft"):
            frame.locator(f"#{cid}").screenshot(path=str(report_dir / f"{cid}-light-{width}.png"))

    for scheme, color, bg in [
        ('light', '#263750', '#ffffff'),
        ('light', '#592815', '#fff8f6'),
        ('dark', '#edf3fe', '#15171b'),
    ]:
        stats = frame.evaluate("""([scheme, color, bg]) => {
            const prev = document.querySelector('#a > svg');
            const qNodesBefore = document.querySelectorAll('#bell svg *, #qft svg *').length;
            const qCssBefore = document.querySelector('#bell svg style').textContent;
            window.__rikkaApplyTheme(scheme, {
                '--md-on-surface': color,
                '--md-surface-container-low': bg,
                '--rikka-background': bg,
            });
            document.body.style.background = bg;
            const roots = [...document.querySelectorAll('#a > svg,#b > svg')];
            const ids = [...document.querySelectorAll('[id]')].map(el=>el.id);
            const refs = roots.every(root=>[...root.querySelectorAll('*')].every(node=>
                [...node.attributes].every(attr=>[...attr.value.matchAll(/url\\(#([^)]+)\\)/g)]
                    .every(match=>root.contains(document.getElementById(match[1]))))));
            const paths = roots.every(s=>s.querySelectorAll('line,path').length >= 8);
            const strokes = roots.map(s=>s.querySelector('[marker-end]').getAttribute('stroke'));
            const qNodesAfter = document.querySelectorAll('#bell svg *, #qft svg *').length;
            const qCssAfter = document.querySelector('#bell svg style').textContent;
            window.__rikkaApplyTheme(scheme, {
                '--md-on-surface': color,
                '--md-surface-container-low': bg,
                '--rikka-background': bg,
            });
            const qCssSame = document.querySelector('#bell svg style').textContent === qCssAfter;
            return {
                count: roots.length, unique: new Set(ids).size === ids.length, refs, paths,
                updated: prev !== roots[0], fits: document.documentElement.scrollWidth <= innerWidth + 1,
                strokes, color: getComputedStyle(document.getElementById('a')).color,
                qNoGrowth: qNodesAfter === qNodesBefore, qUpdated: qCssAfter !== qCssBefore, qCssSame,
            };
        }""", [scheme, color, bg])
        assert stats["count"] == 2 and all(stats[k] for k in ("unique", "refs", "paths", "updated", "fits", "qNoGrowth", "qUpdated", "qCssSame")), stats
        assert stats["strokes"] == [stats["color"]] * 2, stats

    if save_shots:
        for cid in ("ce", "bridge", "opamp", "cd", "bell", "qft"):
            frame.locator(f"#{cid}").screenshot(path=str(report_dir / f"{cid}-dark-{width}.png"))

    assert frame.evaluate("""() => {
        const el=document.getElementById('a')
        RikkaChem.draw(el,'<img src=x>')
        const fallback=!!el.querySelector('code')&&!el.querySelector('img,svg')
        delete window.katex
        const b=RikkaGeo.board('#geo')
        const label=b.label([0,0],'<i>x</i>',{tex:true})
        RikkaDiag.cd('#cd',{
            cells:[{c:0,r:0,tex:'<b>A</b>'},{c:1,r:0,tex:'B'}],
            arrows:[{from:[0,0],to:[1,0],label:'<u>f</u>'}]
        })
        const cdSafe = document.querySelector('#cd').textContent.includes('<b>A</b>')
            && !document.querySelector('#cd b, #cd u')
        return fallback && label.textContent==='<i>x</i>' && !label.querySelector('i') && cdSafe
    }""")
    assert not failures, failures
    ctx.close()
    print(f"offline gallery width={width} PASS")


if __name__ == "__main__":
    with sync_playwright() as driver:
        chromium = driver.chromium.launch(headless=True)
        for size in (320, 800):
            check(chromium, size, save_shots=True)
        chromium.close()
