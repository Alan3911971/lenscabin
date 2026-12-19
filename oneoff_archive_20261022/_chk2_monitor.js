
(function () {
  var KEY = 'lenscabinAiMode';
  var MODE = 'real';
  try { MODE = localStorage.getItem(KEY) || 'real'; } catch (e) {}
  function $(id) { return document.getElementById(id); }

  function build() {
    if ($('aiModeBox')) return $('aiModeBox');
    var host = document.querySelector('h1');
    var box = document.createElement('div');
    box.id = 'aiModeBox';
    if (host && host.parentNode) host.parentNode.appendChild(box);
    else document.body.insertBefore(box, document.body.firstChild);
    var f = document.createElement('span'); f.id = 'aiModeFlag'; f.className = 'tag';
    var b = document.createElement('span'); b.id = 'aiModeBtn'; b.className = 'link';
    box.appendChild(f); box.appendChild(b);
    b.onclick = function () {
      MODE = (MODE === 'real') ? 'demo' : 'real';
      try { localStorage.setItem(KEY, MODE); } catch (e) {}
      location.reload();
    };
    return box;
  }

  function render() {
    var box = build();
    if (!box) return;
    var f = $('aiModeFlag'), b = $('aiModeBtn');
    if (!f || !b) return;
    if (MODE === 'demo') {
      f.className = 'tag tag-gray';
      f.textContent = '演示数据';
      f.title = '当前显示的是写死的演示数据，仅用于演示';
      b.textContent = '切换到真实数据';
      if (!$('aiDemoWatermark')) {
        var wm = document.createElement('div');
        wm.id = 'aiDemoWatermark';
        wm.textContent = '演示数据（非真实业务数据）';
        document.body.appendChild(wm);
      }
    } else {
      f.className = 'tag tag-gray';
      f.textContent = '暂无真实数据来源 · 沿用演示数据';
      f.title = '本页后端暂无数据源：广告投放需对接巨量引擎/腾讯广告 API，GEO 监测需 AI 搜索提及数据（第三方）。'
        + '因此保留原版演示数据并明确标注，绝不拿占位数字冒充真实数据。';
      b.textContent = '切换到演示数据';
      var ts = document.querySelectorAll('.card-head .title, .stat-card, h3');
      for (var i = 0; i < ts.length; i++) {
        if (ts[i].getAttribute('data-ai-demo')) continue;
        ts[i].setAttribute('data-ai-demo', '1');
        ts[i].title = '暂无真实数据来源，显示的是原版演示数据';
      }
    }
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', render);
  else render();
})();
