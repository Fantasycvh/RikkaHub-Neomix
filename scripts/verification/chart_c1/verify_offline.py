"""Check the JVM-generated standalone C1 gallery offline. Requires Playwright and Edge or Chromium."""
from argparse import ArgumentParser
from pathlib import Path

from playwright.sync_api import sync_playwright


def check(browser, gallery, width, scripted):
    context = browser.new_context(
        viewport={"width": width, "height": 980}, offline=True, java_script_enabled=scripted
    )
    external, errors = [], []
    page = context.new_page()
    page.on("request", lambda r: external.append(r.url) if r.url.startswith(("http:", "https:")) else None)
    page.on("pageerror", lambda error: errors.append(str(error)))
    page.goto(gallery.as_uri())
    assert len(page.frames) == 9
    assert page.locator("section > div > table").count() == 2
    for index, frame in enumerate(page.frames[1:]):
        # Chromium defers ResizeObserver in offscreen sandboxed frames until they enter the viewport.
        frame.frame_element().scroll_into_view_if_needed()
        assert frame.locator("table").count() == 1
        if not scripted or index == 7:
            assert frame.locator("table").is_visible()
            assert frame.locator("canvas").is_hidden()
            assert frame.locator("[role=status]").is_visible()
            continue
        frame.wait_for_selector("body[data-chart=ready]", state="attached", timeout=5000)
        facts = frame.evaluate("""() => {
          const canvas = document.querySelector('canvas');
          const chart = Chart.getChart(canvas);
          const data = JSON.parse(document.getElementById('data').textContent);
          const pixels = chart.ctx.getImageData(0,0,canvas.width,canvas.height).data;
          const series = chart.data.datasets;
          const scales = chart.scales;
          return {
            painted: pixels.some((v,i) => i % 4 === 3 && v > 0),
            isolated: !window.RikkaCard && !window.TavernHelper && !window.injected && !document.querySelector('img'),
            theme: document.documentElement.dataset.theme,
            fits: document.documentElement.scrollWidth <= innerWidth + 1,
            series: series.map(s => [s.label,s.backgroundColor,s.data]),
            axes: ['x','y'].every(k => {
              const axis = data[k], scale = scales[k];
              return scale.type === axis.type && scale.options.title.text === axis.title &&
                (axis.type === 'category' || (scale.min === axis.min && scale.max === axis.max));
            }),
            legend: document.querySelectorAll('li').length,
            version: Chart.version, kind: chart.config.type
          };
        }""")
        assert all(facts[k] for k in ("painted", "isolated", "fits", "axes")), (index, facts)
        assert facts["theme"] == ("dark" if 3 <= index <= 5 else "light")
        assert facts["version"] == "4.4.8"
        frame.locator("#table").click()
        assert frame.locator("table").is_visible() and frame.locator("canvas").is_hidden()
        rows = frame.locator("tbody tr").evaluate_all("rows => rows.map(r => [...r.cells].map(c => c.textContent))")
        if index in (0, 3):
            assert facts["kind"] == "line" and facts["legend"] == 0
            assert facts["series"] == [["Series 1", "#ff8800", [0.125, 0.5, 0.8]]]
            assert rows == [["Jan", "12.5%"], ["Feb", "50.0%"], ["Feb", "80.0%"]], rows
        elif index in (1, 4):
            assert facts["kind"] == "bar" and facts["legend"] == 2
            assert rows == [["1", "-3", "2"], ["2", "4", "6"], ["3", "8", "1"]]
        elif index in (2, 5):
            assert facts["kind"] == "scatter" and facts["legend"] == 1
            assert rows == [["Size", "1", "0.1"], ["Size", "100", "100"]]
        else:
            assert "</script>" in frame.locator("h2").text_content()
        frame.locator("#chart").click()
        assert frame.locator("canvas").is_visible() and frame.locator("table").is_hidden()
    assert not external and not errors, (external, errors)
    context.close()
    print(f"OK width={width}, scripts={scripted}, 10 slots, 0 remote requests")


if __name__ == "__main__":
    parser = ArgumentParser()
    parser.add_argument("--channel", default="msedge")
    args = parser.parse_args()
    gallery = Path(__file__).resolve().parents[3] / "app/build/reports/chart-c1/gallery.html"
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch(channel=args.channel, headless=True)
        for viewport in (280, 800):
            for enabled in (True, False):
                check(browser, gallery, viewport, enabled)
        browser.close()
