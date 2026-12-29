package app.androidrik.rikkahub.ui.components.charts

// Leave the actual HTML table in normal flow until a chart has been drawn, even without scripting.
internal const val CHART_STYLE = """
body { color:var(--md-on-surface); background:var(--md-surface-container-low); }
main { position:relative; overflow-wrap:anywhere; }
h2 { margin:0 0 .5em; font-size:1.08em; }
#modes { text-align:end; margin-bottom:.4em; }
button { font:inherit; border:0; padding:.45em .9em; border-radius:2em; background:transparent;
  color:inherit; cursor:pointer; }
button[aria-pressed=true] { color:var(--md-primary); background:var(--md-surface-container-high); font-weight:600; }
#plot:not(.ready) { position:absolute; inset-inline:0; visibility:hidden; }
#frame { position:relative; height:clamp(210px,48vw,290px); }
ul { display:flex; justify-content:center; flex-wrap:wrap; gap:.4em 1em; padding:0; margin:.6em 0; list-style:none; }
i { display:inline-block; width:.75em; height:.75em; margin-inline-end:.4em; border-radius:3px; }
#values { overflow:auto; max-height:340px; }
table { border-collapse:separate; border-spacing:0; width:100%; font-variant-numeric:tabular-nums; }
caption { text-align:start; padding:.3em; }
td,th { text-align:end; padding:.5em; border-bottom:1px solid var(--md-outline-variant); white-space:nowrap; }
th:first-child { text-align:start; }
thead th { position:sticky; top:0; background:var(--md-surface-container-high); }
@media print { #modes { display:none; } #values { display:block; max-height:none; overflow:visible; } }
"""

internal const val CHART_SCRIPT = """
(() => {
  'use strict';
  const find = id => document.getElementById(id);
  const plot = find('plot'), table = find('values'), modes = find('modes');
  const status = document.querySelector('[role=status]');
  const canvas = document.querySelector('canvas');
  let chart;
  function show(asTable) {
    table.hidden = !asTable;
    plot.hidden = asTable;
    find('chart').setAttribute('aria-pressed', String(!asTable));
    find('table').setAttribute('aria-pressed', String(asTable));
    if (!asTable && chart) chart.resize();
  }
  function failed() {
    document.body.dataset.chart = 'failed';
    modes.hidden = true;
    status.hidden = false;
    show(true);
  }
  function draw() {
    try {
      if (chart) chart.destroy();
      const model = JSON.parse(find('data').textContent);
      const style = getComputedStyle(document.body);
      const ink = style.color, grid = style.getPropertyValue('--md-outline-variant').trim() || ink;
      function axis(a) {
        const category = a.type === 'category';
        const config = {
          type:a.type, offset:category, grid:{ color:grid, display:!category },
          ticks:{ color:ink, maxRotation:0, autoSkip:true, sampleSize:24 },
          title:{ display:!!a.title, text:a.title, color:ink }
        };
        if (!category) {
          if (!(a.min < a.max) || (a.type === 'logarithmic' && a.min <= 0)) throw Error();
          config.min = a.min;
          config.max = a.max;
          config.afterBuildTicks = scale => { scale.ticks = a.ticks.map(t => ({value:t.value, text:t.text})); };
          config.ticks.callback = (value, i, ticks) => ticks[i].text;
        }
        return config;
      }
      let painted = false;
      const area = model.type === 'area', step = model.type === 'step', stacked = model.type === 'stacked_bar';
      const type = area || step ? 'line' : stacked ? 'bar' : model.type;
      const x = axis(model.x), y = axis(model.y);
      if (stacked) x.stacked = y.stacked = true;
      const datasets = model.series.map(s => ({
        label:s.label, data:s.data, borderColor:s.color, backgroundColor:area ? s.color + '33' : s.color,
        fill:area ? 'origin' : false, stepped:step ? 'before' : false,
        borderWidth:type === 'line' ? 2 : 0,
        pointRadius:s.data.length > 500 ? 2 : 3
      }));
      chart = new Chart(canvas, {
        type, data:{labels:model.labels, datasets},
        options:{
          responsive:true, maintainAspectRatio:false, animation:false,
          locale:document.body.lang, color:ink, font:{size:parseFloat(style.fontSize)},
          plugins:{legend:{display:false}},
          scales:{x, y}
        },
        plugins:[{id:'paint', afterDatasetsDraw:() => { painted = true; }}]
      });
      if (!painted || !chart.ctx || chart.chartArea.width <= 0 || chart.chartArea.height <= 0 ||
          !datasets.every((s,i) => chart.getDatasetMeta(i).data.length === s.data.length &&
            chart.getDatasetMeta(i).data.every(p => Number.isFinite(p.x) && Number.isFinite(p.y)))) {
        throw Error();
      }
      plot.classList.add('ready');
      status.hidden = true;
      modes.hidden = false;
      show(false);
      document.body.dataset.chart = 'ready';
    } catch (_) { failed(); }
  }
  find('chart').onclick = () => show(false);
  find('table').onclick = () => show(true);
  window.addEventListener('rikka-theme-change', () => {
    if (document.body.dataset.chart !== 'ready') return;
    const asTable = plot.hidden;
    plot.hidden = false;
    draw();
    if (asTable) show(true);
  });
  // A srcdoc frame can execute before its parent has computed its first layout.
  // Keep the table readable while waiting, and construct the chart exactly once.
  const frame = find('frame');
  if (frame.clientWidth && frame.clientHeight) draw();
  else if (window.ResizeObserver) {
    const observer = new ResizeObserver(() => {
      if (!frame.clientWidth || !frame.clientHeight) return;
      observer.disconnect();
      draw();
    });
    observer.observe(frame);
  } else window.addEventListener('load', draw, {once:true});
})();
"""
