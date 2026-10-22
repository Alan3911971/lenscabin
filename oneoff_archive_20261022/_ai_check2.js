
(function () {
  var KEY = 'lenscabinAiMode';
  var mode = 'real';
  try { mode = localStorage.getItem(KEY) || 'real'; } catch (e) {}
  var API = '/merchant/api/ai/automation';
  var FB = 0;

  function $(s, r) { return (r || document).querySelector(s); }
  function $$(s, r) { return Array.prototype.slice.call((r || document).querySelectorAll(s)); }
  function toast(m) { if (typeof window.showToast === 'function') window.showToast(m); else alert(m); }
  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"]/g, function (c) {
      return ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c];
    });
  }
  function fb() { FB++; }
  function fieldByLabel(label, root) {
    var gs = $$('.form-group', root || document), k = label.replace(/\s/g, '');
    for (var i = 0; i < gs.length; i++) {
      var l = gs[i].querySelector('label');
      if (l && l.textContent.replace(/\s/g, '').indexOf(k) >= 0) return gs[i].querySelector('input,textarea,select');
    }
    return null;
  }
  function valOf(el) { return el ? (el.value || '') : ''; }
  function post(url, obj, okMsg) {
    var body = [];
    Object.keys(obj).forEach(function (k) {
      body.push(encodeURIComponent(k) + '=' + encodeURIComponent(obj[k] == null ? '' : obj[k]));
    });
    return fetch(url, {
      method: 'POST', credentials: 'same-origin',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8' },
      body: body.join('&')
    }).then(function (r) { return r.json(); }).then(function (j) {
      toast(j && j.success ? (okMsg || '操作成功') : ('操作失败：' + ((j && j.error) || '未知错误')));
      if (j && j.success) setTimeout(function () { location.reload(); }, 800);
      return j;
    }).catch(function (e) { toast('网络异常：' + e); });
  }

  /* 定时调度状态条：显示闹钟是否启用 + 今日已执行次数，可一键关闭（关闭后不再无人值守调用 AI） */
  function renderSched(S) {
    var box = document.getElementById('aiSchedBar');
    if (!box) {
      var flag = document.getElementById('aiModeFlag');
      var host = (flag && flag.parentNode) ? flag.parentNode : document.body;
      box = document.createElement('span');
      box.id = 'aiSchedBar';
      box.style.cssText = 'margin-left:10px;font-size:12px;color:#8a94a6';
      host.appendChild(box);
    }
    if (!S || S.error) {
      box.textContent = '定时调度：不可用' + ((S && S.error) ? '（' + S.error + '）' : '');
      return;
    }
    var on = !!S.enabled;
    box.innerHTML = '定时调度：<b style="color:' + (on ? '#2f9e44' : '#b0b7c3') + '">' + (on ? '已启用' : '已关闭') + '</b>'
      + '（今日已执行 ' + (S.todayUsed || 0) + '/' + (S.dailyLimit || 0) + ' 次，补跑窗口 ' + (S.windowMinutes || 0) + ' 分钟）'
      + ' <span class="link" id="aiSchedToggle" style="margin-left:6px" title="关闭后只保留手动「立即执行」，不会再有无人值守的 AI 调用">'
      + (on ? '关闭' : '启用') + '</span>';
    var tg = document.getElementById('aiSchedToggle');
    if (tg) tg.onclick = function () {
      if (!confirm((on ? '关闭' : '启用') + '定时调度？\n\n'
        + (on ? '关闭后不再自动调用 AI，只保留手动「立即执行」。'
              : '启用后，状态为「运行中」的任务会在设定时间自动调用 AI（受每日上限保护）。'))) return;
      post('/merchant/api/ai/automation/sched/toggle', { enabled: on ? 'false' : 'true' },
        on ? '定时调度已关闭' : '定时调度已启用');
    };
  }

  var TASK_TBODY = null, HIST_TBODY = null;
  function findTables() {
    var cards = $$('.card');
    for (var i = 0; i < cards.length; i++) {
      var t = cards[i].querySelector('.title');
      var tb = cards[i].querySelector('table tbody');
      if (!t || !tb) continue;
      if (t.textContent.indexOf('任务列表') >= 0) TASK_TBODY = tb;
      else if (t.textContent.indexOf('执行历史') >= 0) HIST_TBODY = tb;
    }
  }

  function apply(D) {
    FB = 0;
    window.__aiAuto = D;
    findTables();
    renderSched(D.sched);
    if (TASK_TBODY) {
      if (!D.tasks || !D.tasks.length) { fb(); TASK_TBODY.title = '暂无真实自动化任务，显示原版演示数据'; }
      else {
        TASK_TBODY.innerHTML = D.tasks.map(function (t) {
          var run = t.status === 'RUNNING';
          var tcls = t.type === '自动发布' ? 'tag-blue' : 'tag-purple';
          return '<tr><td><b>' + esc(t.name) + '</b></td>'
            + '<td><span class="tag ' + tcls + '">' + esc(t.type) + '</span></td>'
            + '<td>' + esc(t.freq) + '</td><td>' + esc(t.keywords) + '</td><td>' + esc(t.contentType) + '</td>'
            + '<td><span class="tag ' + (run ? 'tag-green' : 'tag-gray') + '">' + (run ? '运行中' : '已暂停') + '</span></td>'
            + '<td>' + esc(t.lastRun) + '</td>'
            + '<td><span class="link" onclick="aiTaskRun(' + t.id + ')" '
            + 'title="真实调用 AI 跑一次：只生成第 1 步选题，不出视频、不发布，后续需到内容生产流水线页人工审核">立即执行</span> · '
            + '<span class="link" onclick="aiTaskStatus(' + t.id + ',\'' + (run ? 'pause' : 'resume') + '\')">'
            + (run ? '暂停' : '启用') + '</span> · '
            + '<span class="link danger" onclick="aiTaskDelete(' + t.id + ')">删除</span></td></tr>';
        }).join('');
      }
    }
    if (HIST_TBODY) {
      if (!D.history || !D.history.length) { fb(); HIST_TBODY.title = '暂无真实执行记录，显示原版演示数据'; }
      else {
        HIST_TBODY.innerHTML = D.history.map(function (h) {
          return '<tr><td>' + esc(h.time) + '</td><td>' + esc(h.task) + '</td>'
            + '<td><span class="tag ' + (h.ok ? 'tag-green' : 'tag-red') + '">' + (h.ok ? '成功' : '失败') + '</span></td>'
            + '<td>' + esc(h.ok ? ((h.duration && h.duration > 0) ? ('耗时 ' + h.duration + 's') : (h.count || '—')) : h.result) + '</td></tr>';
        }).join('');
      }
    }
    /* 弹窗「创建任务」接管 → 真实写入 */
    var bs = $$('#autoModal button');
    for (var i = 0; i < bs.length; i++) {
      if (bs[i].textContent.replace(/\s/g, '').indexOf('创建任务') >= 0) {
        bs[i].onclick = function () {
          var m = $('#autoModal');
          var name = valOf(fieldByLabel('任务名称', m));
          post('/merchant/api/ai/automation/save', {
            type: valOf(fieldByLabel('任务类型', m)), name: name,
            freq: valOf(fieldByLabel('触发频率', m)), time: valOf(fieldByLabel('触发时间', m)),
            keywords: valOf(fieldByLabel('关联关键词组', m)), contentType: valOf(fieldByLabel('内容类型', m)),
            platform: valOf(fieldByLabel('目标平台', m)), status: valOf(fieldByLabel('状态', m))
          }, '自动化任务「' + name + '」已创建');
        };
        break;
      }
    }
  }

  /* 「立即执行一次」：真实调用 AI 生成第 1 步选题（产生少量 token 费用，不出视频、不发布） */
  window.aiTaskRun = function (id) {
    var name = '', list = (window.__aiAuto && window.__aiAuto.tasks) || [];
    for (var i = 0; i < list.length; i++) if (String(list[i].id) === String(id)) name = list[i].name;
    if (!confirm('立即执行一次「' + name + '」？\n\n'
      + '· 会真实调用 AI 生成第 1 步选题，产生少量 token 费用\n'
      + '· 不会自动生成视频、不会自动发布\n'
      + '· 生成后请到「内容生产流水线」页人工审核再继续')) return;
    toast('正在真实执行，约 10~60 秒，请稍候…');
    fetch('/merchant/api/ai/automation/run', {
      method: 'POST', credentials: 'same-origin',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8' },
      body: 'id=' + encodeURIComponent(id)
    }).then(function (r) { return r.json(); }).then(function (j) {
      if (j && j.success) {
        toast((j.message || '执行完成') + (j.preview ? '\n选题预览：' + j.preview : ''));
        setTimeout(function () { location.reload(); }, 2500);
      } else {
        toast('执行失败：' + ((j && j.error) || '未知错误'));
      }
    }).catch(function (e) { toast('网络异常：' + e); });
  };
  window.aiTaskStatus = function (id, action) {
    post('/merchant/api/ai/automation/status', { id: id, action: action },
      action === 'pause' ? '任务已暂停' : '任务已启用');
  };
  window.aiTaskDelete = function (id) {
    if (!confirm('确认删除该任务？')) return;
    post('/merchant/api/ai/automation/delete', { id: id }, '任务已删除');
  };

  function flag() {
    var f = $('#aiModeFlag');
    if (!f) return;
    f.className = 'real';
    f.textContent = FB > 0 ? '真实数据（部分为示例）' : '真实数据';
    f.title = FB > 0 ? ('本页 ' + FB + ' 个模块暂无真实数据来源，沿用原版演示数据')
      : '全部模块均为后端实时数据';
  }
  function syncUI() {
    var b = $('#aiModeBtn');
    if (b) b.textContent = mode === 'real' ? '切到演示数据' : '切回真实数据';
    if (mode === 'demo') {
      var f0 = $('#aiModeFlag'), w0 = $('#aiDemoWatermark');
      if (f0) { f0.className = 'demo'; f0.textContent = '演示数据（非真实）'; }
      if (w0) w0.className = 'on';
    } else { flag(); var w1 = $('#aiDemoWatermark'); if (w1) w1.className = ''; }
  }
  var btn = $('#aiModeBtn');
  if (btn) btn.addEventListener('click', function () {
    mode = mode === 'real' ? 'demo' : 'real';
    try { localStorage.setItem(KEY, mode); } catch (e) {}
    location.reload();
  });
  syncUI();

  if (mode === 'real') {
    fetch(API, { credentials: 'same-origin', headers: { 'Accept': 'application/json' } })
      .then(function (r) { return r.json(); })
      .then(function (j) {
        if (!j || j.success === false) {
          var fe = $('#aiModeFlag'), we = $('#aiDemoWatermark');
          if (fe) { fe.className = 'demo'; fe.textContent = '真实数据加载失败（当前显示演示数据）'; }
          if (we) we.className = 'on';
          return;
        }
        apply(j); flag();
        console.log('[ai] 自动化页真实数据已加载 @', j.generatedAt);
      })
      .catch(function (e) {
        var fc = $('#aiModeFlag'), wc = $('#aiDemoWatermark');
        if (fc) { fc.className = 'demo'; fc.textContent = '真实数据加载失败（当前显示演示数据）'; }
        if (wc) wc.className = 'on';
        console.warn('[ai-automation] 接口异常:', e);
      });
  } else {
    console.log('[ai] 演示模式（原版示例数据）');
  }
})();
