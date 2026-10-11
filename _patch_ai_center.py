# -*- coding: utf-8 -*-
"""把「AI 数字员工中心」的真实数据层写进 ai/config.html 与 ai/automation.html。

铁律 2：只在 </body> 前追加（幂等：已存在 START/END 哨兵时整体替换），
原版 DOM / 样式 / 脚本一行不改；按钮通过「按文字定位后覆盖 onclick」接管，原版 HTML 不动。

真实模式：
  · 有真实数据来源的模块 → 填真实值（品牌 / 商品 / 提示词模板 / 模型配置 / 自动化任务）
  · 暂无数据来源的模块 → 保留原版演示数据（用户定版 2026-10-11，见规矩 50），角标明示「部分为示例」
演示模式：完全不请求接口，原版渲染结果。
"""
import os

START = '<!-- AI_CENTER_TOGGLE_START -->'
END = '<!-- AI_CENTER_TOGGLE_END -->'

COMMON_CSS = r"""
<style>
#aiModeBox{position:fixed;right:20px;bottom:20px;z-index:99999;display:flex;align-items:center;gap:10px;
  background:#fff;border:1px solid #e4e4e7;border-radius:22px;padding:8px 14px;
  box-shadow:0 6px 24px rgba(0,0,0,.14);font-family:system-ui,"Microsoft YaHei",sans-serif}
#aiModeFlag{font-size:12px;font-weight:600;padding:3px 10px;border-radius:11px}
#aiModeFlag.real{background:#f0fdf4;color:#16a34a;border:1px solid #bbf7d0}
#aiModeFlag.demo{background:#fef2f2;color:#dc2626;border:1px solid #fecaca}
#aiModeBtn{font-size:12px;cursor:pointer;background:#7c3aed;color:#fff;border:none;
  border-radius:14px;padding:6px 14px;font-family:inherit}
#aiModeBtn:hover{opacity:.9}
#aiDemoWatermark{position:fixed;left:0;right:0;top:0;bottom:0;z-index:99990;pointer-events:none;
  display:none;align-items:center;justify-content:center}
#aiDemoWatermark.on{display:flex}
#aiDemoWatermark span{font-size:110px;font-weight:800;color:rgba(220,38,38,.07);
  transform:rotate(-22deg);letter-spacing:12px;font-family:system-ui,"Microsoft YaHei",sans-serif}
.ai-flag-demo{outline:1px dashed rgba(220,38,38,.35);outline-offset:2px}
</style>
"""

COMMON_TAIL = r"""
<div id="aiModeBox">
  <span id="aiModeFlag" class="real">真实数据</span>
  <button id="aiModeBtn">切到演示数据</button>
</div>
<div id="aiDemoWatermark"><span>演示数据</span></div>
"""

CONFIG_BLOCK = START + COMMON_CSS + COMMON_TAIL + r"""
<!-- ============================================================
     AI 数字员工中心 · 配置页 真实数据层（2026-10-11 新增）
     真实模式 = /merchant/api/ai/config（品牌 / 商品 / 提示词模板 / 模型配置）
     暂无数据来源的模块 → 保留原版演示数据（用户定版，见规矩 50）
     ★ 注意：HTML 元素必须排在 script 标签之前，否则脚本运行时取不到 #aiModeFlag 会直接抛错中断
     ============================================================ -->
<script>
(function () {
  var KEY = 'lenscabinAiMode';
  var mode = 'real';
  try { mode = localStorage.getItem(KEY) || 'real'; } catch (e) {}
  var API = '/merchant/api/ai/config';
  var FB = 0, EDIT_PROMPT_ID = null;

  function $(s, r) { return (r || document).querySelector(s); }
  function $$(s, r) { return Array.prototype.slice.call((r || document).querySelectorAll(s)); }
  function toast(m) { if (typeof window.showToast === 'function') window.showToast(m); else alert(m); }
  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"]/g, function (c) {
      return ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c];
    });
  }
  function fb() { FB++; }

  function cardByText(t) {
    var cs = $$('#cfg-brand .stat-card'), k = t.replace(/\s/g, '');
    for (var i = 0; i < cs.length; i++) if (cs[i].textContent.replace(/\s/g, '').indexOf(k) >= 0) return cs[i];
    return null;
  }
  function fieldByLabel(label, root) {
    var gs = $$('.form-group', root || document), k = label.replace(/\s/g, '');
    for (var i = 0; i < gs.length; i++) {
      var l = gs[i].querySelector('label');
      if (l && l.textContent.replace(/\s/g, '').indexOf(k) >= 0) {
        return gs[i].querySelector('input,textarea,select');
      }
    }
    return null;
  }
  function setVal(el, v) { if (el && v !== undefined && v !== null) el.value = v; }
  function setSelect(el, v) {
    if (!el || !v) return;
    for (var i = 0; i < el.options.length; i++) {
      if (el.options[i].text === v || el.options[i].value === v) { el.selectedIndex = i; return; }
    }
    var o = document.createElement('option'); o.text = v; o.value = v;
    el.appendChild(o); el.selectedIndex = el.options.length - 1;
  }
  function setCard(t, num, sub, cls) {
    var c = cardByText(t);
    if (!c) { fb(); return; }
    var n = c.querySelector('.num'), s = c.querySelector('.trend');
    if (n) n.textContent = num;
    if (s) { s.textContent = sub || ''; s.className = 'trend ' + (cls || 'up'); }
  }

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
      toast(j && j.success ? (okMsg || '已保存') : ('操作失败：' + ((j && j.error) || '未知错误')));
      if (j && j.success) setTimeout(function () { location.reload(); }, 800);
      return j;
    }).catch(function (e) { toast('网络异常：' + e); });
  }

  /* ---------- 真实数据填充 ---------- */
  function apply(D) {
    FB = 0;
    /* 顶部 4 张卡（#cfg-brand 内） */
    setCard('品牌名称', D.brand.name || '—', D.brand.industry || '—');
    var st = D.productStat || {};
    setCard('商品数量', st.total == null ? 0 : st.total,
      '已参与 AI 生成 ' + (st.enabled == null ? 0 : st.enabled) + ' 款'
      + (st.lowStock ? ' · ' + st.lowStock + ' 款低库存' : ''));
    setCard('官网状态', D.brand.site ? '已关联' : '未设置',
      D.brand.site || '—', D.brand.site ? 'up' : 'down');
    setCard('品牌初始化', D.brand.inited ? '已完成 ✓' : '未完成',
      D.brand.savedAt ? ('上次保存 ' + D.brand.savedAt) : '尚未保存', D.brand.inited ? 'up' : 'down');

    /* 品牌信息表单 */
    var box = $('#cfg-brand');
    setVal(fieldByLabel('品牌名称', box), D.brand.name);
    setVal(fieldByLabel('所属行业', box), D.brand.industry);
    setVal(fieldByLabel('品牌定位', box), D.brand.positioning);
    setVal(fieldByLabel('目标人群', box), D.brand.audience);
    setVal(fieldByLabel('品牌描述', box), D.brand.description);
    setVal(fieldByLabel('官网地址', box), D.brand.site);

    /* 商品表 */
    var pb = $('#cfg-brand table tbody');
    if (pb) {
      if (!D.products || !D.products.length) { fb(); pb.title = '暂无真实商品数据，显示原版演示数据'; }
      else {
        pb.innerHTML = D.products.map(function (p) {
          return '<tr><td>' + esc(p.name) + '</td><td>' + esc(p.cat) + '</td><td>' + esc(p.price) + '</td>'
            + '<td>' + esc(p.spec) + '</td>'
            + '<td><span class="tag ' + (p.enabled ? 'tag-green' : 'tag-gray') + '" style="cursor:pointer" '
            + 'data-pid="' + p.id + '" data-on="' + p.enabled + '" onclick="aiToggleProduct(this)" '
            + 'title="点击切换是否参与 AI 生成">' + (p.enabled ? '已启用' : '未启用') + '</span></td></tr>';
        }).join('');
      }
    }

    /* 提示词模板表 */
    var pt = $('#cfg-prompt table tbody');
    if (pt) {
      if (!D.prompts || !D.prompts.length) { fb(); pt.title = '尚未创建提示词模板，显示原版演示数据'; }
      else {
        pt.innerHTML = D.prompts.map(function (x) {
          var cls = { '选题大纲': 'tag-orange', '文章': 'tag-purple', '图文': 'tag-blue', '视频逐字稿': 'tag-green' }[x.type] || 'tag-gray';
          return '<tr><td><span class="tag ' + cls + '">' + esc(x.type) + '</span></td>'
            + '<td><b>' + esc(x.name) + '</b></td><td>' + esc(x.contentType) + '</td><td>' + esc(x.createdAt) + '</td>'
            + '<td><span class="link" onclick="aiEditPrompt(' + x.id + ')">编辑</span> · '
            + '<span class="link danger" onclick="aiDeletePrompt(' + x.id + ')">删除</span></td></tr>';
        }).join('');
      }
    }

    /* AI 模型配置 */
    var mb = $('#cfg-ai');
    setSelect(fieldByLabel('默认内容生成模型', mb), D.model.textModel);
    setSelect(fieldByLabel('视频生成模型', mb), D.model.videoModel);
    var kEl = fieldByLabel('API Key', mb);
    if (kEl) { kEl.value = D.model.apiKeyMasked || ''; kEl.title = D.model.hasKey ? '已配置（显示为脱敏值，留空或保持脱敏不会覆盖真实 Key）' : '尚未配置'; }
    setSelect(fieldByLabel('温度', mb), D.model.temperature);
    setVal(fieldByLabel('最大输出 Token', mb), D.model.maxToken);
    setVal(fieldByLabel('超时时间', mb), D.model.timeout);

    /* 按钮接管 */
    bind('保存品牌信息', function () {
      post('/merchant/api/ai/config/brand', {
        name: valOf(fieldByLabel('品牌名称', box)), industry: valOf(fieldByLabel('所属行业', box)),
        positioning: valOf(fieldByLabel('品牌定位', box)), audience: valOf(fieldByLabel('目标人群', box)),
        description: valOf(fieldByLabel('品牌描述', box)), site: valOf(fieldByLabel('官网地址', box))
      }, '品牌信息已保存到系统配置');
    });
    bind('保存配置', function () {
      post('/merchant/api/ai/config/model', {
        textModel: valOf(fieldByLabel('默认内容生成模型', mb)), videoModel: valOf(fieldByLabel('视频生成模型', mb)),
        apiKey: valOf(fieldByLabel('API Key', mb)), temperature: valOf(fieldByLabel('温度', mb)),
        maxToken: valOf(fieldByLabel('最大输出 Token', mb)), timeout: valOf(fieldByLabel('超时时间', mb))
      }, 'AI 模型配置已保存');
    });
    bind('同步商品', function () { toast('正在重新读取商品数据…'); setTimeout(function () { location.reload(); }, 600); });
    bind('测试连接', function () {
      toast('模型：' + (D.model.textModel || '—') + ' ｜ 端点：' + (D.model.apiUrl || '未配置')
        + ' ｜ 密钥：' + (D.model.hasKey ? '已配置' : '未配置'));
    });
  }

  function valOf(el) { return el ? (el.value || '') : ''; }
  function bind(text, fn) {
    var k = text.replace(/\s/g, ''), bs = $$('button');
    for (var i = 0; i < bs.length; i++) {
      if (bs[i].textContent.replace(/\s/g, '').indexOf(k) >= 0) { bs[i].onclick = fn; bs[i].title = '真实模式：写入系统配置'; return; }
    }
  }

  /* 弹窗「创建模板」接管：真实写入提示词模板表 */
  function bindPromptModal() {
    var bs = $$('#promptModal button');
    for (var i = 0; i < bs.length; i++) {
      if (bs[i].textContent.replace(/\s/g, '').indexOf('创建模板') >= 0) {
        bs[i].onclick = function () {
          var m = $('#promptModal');
          post('/merchant/api/ai/config/prompt/save', {
            id: EDIT_PROMPT_ID || '', type: valOf(fieldByLabel('提示词类型', m)),
            name: valOf(fieldByLabel('模板名称', m)), content: valOf(fieldByLabel('提示词内容', m)),
            refs: valOf(fieldByLabel('参考资料', m)), contentType: '文章 / 图文 / 视频'
          }, EDIT_PROMPT_ID ? '模板已更新' : '提示词模板已创建');
        };
        return;
      }
    }
  }

  /* 提示词模板的编辑 / 删除（真实接口） */
  window.aiDeletePrompt = function (id) {
    if (!confirm('确认删除该提示词模板？')) return;
    post('/merchant/api/ai/config/prompt/delete', { id: id }, '模板已删除');
  };
  window.aiEditPrompt = function (id) {
    var list = (window.__aiCfg && window.__aiCfg.prompts) || [];
    var p = null;
    for (var i = 0; i < list.length; i++) if (String(list[i].id) === String(id)) p = list[i];
    if (!p) return;
    EDIT_PROMPT_ID = p.id;
    var m = $('#promptModal');
    openModal('promptModal');
    setSelect(fieldByLabel('提示词类型', m), p.type);
    setSelect(fieldByLabel('模板名称', m), p.name);
    var c = fieldByLabel('提示词内容', m); if (c) c.value = p.content || '';
    if (p.refs) setSelect(fieldByLabel('参考资料', m), p.refs);
    toast('已载入模板「' + p.name + '」，修改后点「创建模板」即可保存');
  };
  window.aiToggleProduct = function (el) {
    var id = el.getAttribute('data-pid'), on = el.getAttribute('data-on') === 'true';
    post('/merchant/api/ai/config/product/toggle', { id: id, enabled: (!on) },
      (!on ? '已加入 AI 生成' : '已移出 AI 生成'));
  };

  /* ---------- 模式与角标 ---------- */
  function flag() {
    var f = $('#aiModeFlag'); if (!f) return;
    f.className = 'real';
    f.textContent = FB > 0 ? '真实数据（部分为示例）' : '真实数据';
    f.title = FB > 0
      ? ('本页 ' + FB + ' 个模块暂无真实数据来源，沿用原版演示数据；其余为后端实时数据')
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
  bindPromptModal();

  if (mode === 'real') {
    fetch(API, { credentials: 'same-origin', headers: { 'Accept': 'application/json' } })
      .then(function (r) { return r.json(); })
      .then(function (j) {
        if (!j || j.success === false) {
          var fe = $('#aiModeFlag'), we = $('#aiDemoWatermark');
          if (fe) { fe.className = 'demo'; fe.textContent = '真实数据加载失败（当前显示演示数据）'; }
          if (we) we.className = 'on';
          console.warn('[ai-config] 取数失败:', j && j.error);
          return;
        }
        window.__aiCfg = j;
        apply(j);
        flag();
        console.log('[ai] 配置页真实数据已加载 @', j.generatedAt);
      })
      .catch(function (e) {
        var fc = $('#aiModeFlag'), wc = $('#aiDemoWatermark');
        if (fc) { fc.className = 'demo'; fc.textContent = '真实数据加载失败（当前显示演示数据）'; }
        if (wc) wc.className = 'on';
        console.warn('[ai-config] 接口异常:', e);
      });
  } else {
    console.log('[ai] 演示模式（原版示例数据）');
  }
})();
</script>
""" + END


AUTOMATION_BLOCK = START + COMMON_CSS + COMMON_TAIL + r"""
<!-- ============================================================
     AI 数字员工中心 · 自动化页 真实数据层（2026-10-11 新增）
     真实模式 = /merchant/api/ai/automation（任务定义 + 执行历史，读写 lc_agent_task）
     暂无数据来源的模块 → 保留原版演示数据（用户定版，见规矩 50）
     ★ 注意：HTML 元素必须排在 script 标签之前，否则脚本运行时取不到 #aiModeFlag 会直接抛错中断
     ============================================================ -->
<script>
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
</script>
""" + END


def inject(path, block, name):
    if not os.path.exists(path):
        print('SKIP (不存在): %s' % path)
        return
    txt = open(path, 'r', encoding='utf-8', newline='').read()
    print('--- %s (%s): %d 字符' % (name, path, len(txt)))
    if START in txt and END in txt:
        a = txt.index(START)
        b = txt.index(END) + len(END)
        out = txt[:a] + block + txt[b:]
        print('    已替换既有数据层（%d -> %d 字符）' % (b - a, len(block)))
    else:
        low = txt.rfind('</body>')
        if low < 0:
            print('    ABORT: no </body>')
            return
        out = txt[:low] + block + '\n' + txt[low:]
        print('    已追加数据层')
    open(path, 'w', encoding='utf-8', newline='').write(out)
    print('    写回 %d 字符' % len(out))


# ---------------------------------------------------------------------------
# 演示页标注块（用于 launch.html / monitor.html：后端暂无数据源的两页）
# 规矩 50/51：不置空、不取消、不伪造；保留原版演示数据，但必须让用户一眼看出是演示数据。
# ---------------------------------------------------------------------------
DEMO_ONLY_BLOCK = START + """
<style>
#aiModeBox { display: flex; align-items: center; gap: 10px; margin: 10px 0 0; }
#aiModeFlag { font-size: 12px; }
#aiModeBtn { font-size: 12px; }
#aiDemoWatermark { position: fixed; right: 18px; bottom: 14px; font-size: 12px; color: #dc2626;
  background: #fff5f5; border: 1px solid #fecaca; border-radius: 8px; padding: 6px 12px;
  z-index: 999; pointer-events: none; }
</style>
<script>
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
      f.textContent = '暂无真实数据来源 \u00b7 沿用演示数据';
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
</script>
""" + END


if __name__ == '__main__':
    base = os.path.join('mod-merchant', 'src', 'main', 'resources', 'templates', 'merchant', 'ai')
    inject(os.path.join(base, 'config.html'), CONFIG_BLOCK, '配置页')
    inject(os.path.join(base, 'automation.html'), AUTOMATION_BLOCK, '自动化页')
    inject(os.path.join(base, 'launch.html'), DEMO_ONLY_BLOCK, '广告投放页')
    inject(os.path.join(base, 'monitor.html'), DEMO_ONLY_BLOCK, 'GEO监测页')
