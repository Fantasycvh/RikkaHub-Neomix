"""Verify real JVM-inlined card assets. Run ExportHtmlTest first, then use Playwright Chromium."""
from pathlib import Path
from playwright.sync_api import sync_playwright


def check(browser, width):
    gallery = Path(__file__).resolve().parents[3] / "app/build/reports/card-parity/gallery.html"
    ctx = browser.new_context(offline=True, viewport={"width": width, "height": 1000})
    page = ctx.new_page()
    failures = []
    page.on("pageerror", lambda e: failures.append(str(e)))
    page.on("request", lambda req: failures.append(req.url) if req.url.startswith(("http:", "https:")) else None)
    page.goto(gallery.as_uri())
    frame = page.frames[1]
    frame.evaluate("() => document.fonts.ready.then(()=>true)")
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
    for scheme, color in [('light', '#263750'), ('light', '#592815'), ('dark', '#edf3fe')]:
        stats = frame.evaluate("""([scheme,color]) => {
            const prev = document.querySelector('#a > svg')
            window.__rikkaApplyTheme(scheme, {'--md-on-surface':color})
            const roots = [...document.querySelectorAll('#a > svg,#b > svg')]
            const ids = [...document.querySelectorAll('[id]')].map(el=>el.id)
            const refs = roots.every(root=>[...root.querySelectorAll('*')].every(node=>
                [...node.attributes].every(attr=>[...attr.value.matchAll(/url\\(#([^)]+)\\)/g)]
                    .every(match=>root.contains(document.getElementById(match[1]))))))
            const paths = roots.every(s=>s.querySelectorAll('line,path').length >= 8)
            const strokes = roots.map(s=>s.querySelector('[marker-end]').getAttribute('stroke'))
            return {count:roots.length, unique:new Set(ids).size===ids.length, refs, paths,
                    updated:prev!==roots[0], fits:document.documentElement.scrollWidth <= innerWidth+1,
                    strokes, color:getComputedStyle(document.getElementById('a')).color}
        }""", [scheme, color])
        assert stats["count"] == 2 and all(stats[k] for k in ("unique","refs","paths","updated","fits")), stats
        assert stats["strokes"] == [stats["color"]]*2, stats
    assert frame.evaluate("""() => {
        const el=document.getElementById('a')
        RikkaChem.draw(el,'<img src=x>')
        const fallback=!!el.querySelector('code')&&!el.querySelector('img,svg')
        delete window.katex
        const b=RikkaGeo.board('#geo')
        const label=b.label([0,0],'<i>x</i>',{tex:true})
        return fallback && label.textContent==='<i>x</i>' && !label.querySelector('i')
    }""")
    assert not failures, failures
    ctx.close()
    print(f"offline gallery width={width} PASS")


if __name__ == "__main__":
    with sync_playwright() as driver:
        chromium = driver.chromium.launch(headless=True)
        for size in (320, 800):
            check(chromium, size)
        chromium.close()
