/* split-src/page-pricezone.js —— 价格专区（s-pricezone）接真实 App 接口
 * 2026-11-09 第 2 批最后 3 屏之一。
 *
 * 数据源（全部由 app-core.js 登记）：
 *   GET  /merchant/api/app/price-zones
 *        → {success:true, rows:[{id,zoneName,sortOrder,description,status}],
 *           total, enabledCount, scopeNote, message}
 *   POST /merchant/api/app/price-zones            {id(可空),zoneName,sortOrder,description,status}
 *   POST /merchant/api/app/price-zones/{id}/toggle → {success:true, status, message}
 *
 * ★ 四条边界：
 *   1. **scopeNote 原样展示**：服务端固定文案「专区目前只存名称与排序，尚未与商品关联；
 *      小程序侧专区页未接入」必须整句上屏，不隐藏、不改写、不补「已接入」。
 *      （预览稿那三条「99 元专区 / 学生专区 / 清仓特价」与「给专区挂商品」的说辞全部清掉。）
 *   2. **限权由服务端裁决**：403 的 message 原样留在页面卡片里，前端不按 role 字符串
 *      预判能不能写、也不假装保存成功。成功/失败都只用服务端 message。
 *   3. 状态与排序只用服务端返回值：toggle 后不自己取反推断「刚点了应该是停用」，
 *      保存 / 启停后重新拉一次列表。
 *   4. 页面不写死任何业务数字：专区数、启用数、停用数、排序号全部来自接口或在本地
 *      按接口值算；取不到显示「—」，不补 0。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var S = {
    data: null,                 // GET 的整个返回体
    err: false,
    loading: false,
    form: null,                 // null=收起；否则 {id,zoneName,sortOrder,description,status}
    saving: false,
    toggling: {},               // id -> true，防连点
    result: null,               // {ok,text}：服务端 message 原文
    patched: false
  };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  /** 服务端原文优先；只有服务端完全没给文案时才用兜底 */
  function msgOf(r, dft) { return (r && (r.message || r.error)) || dft; }
  function num(v, dft) {
    var n = Number(v);
    return (isNaN(n) || !isFinite(n)) ? dft : n;
  }
  function numOrNull(v) {
    if (v === null || v === undefined || v === '') return null;
    var n = Number(v);
    return (isNaN(n) || !isFinite(n)) ? null : n;
  }
  function dash(v) { return (v === null || v === undefined || v === '') ? '—' : String(v); }
  function rows() { return (S.data && S.data.rows) || []; }
  function statusCn(s) {
    if (s === 'ACTIVE') return '启用';
    if (s === 'DISABLED') return '停用';
    return s || '—';          // 其它取值照实显示，不自己编枚举
  }
  function statusCls(s) { return s === 'ACTIVE' ? 'jade' : 'ghost'; }

  function sortedRows() {
    return rows().slice().sort(function (a, b) {
      var sa = numOrNull(a && a.sortOrder), sb = numOrNull(b && b.sortOrder);
      if (sa === null && sb === null) return 0;
      if (sa === null) return 1;
      if (sb === null) return -1;
      return sa - sb;
    });
  }

  /* ---------- 首屏静态件改造（幂等） ---------- */
  function patchShell() {
    if (S.patched) return;
    var scr = el('s-pricezone');
    if (!scr) return;

    var bar = scr.querySelector('.dgbar');
    if (bar && bar.parentNode) bar.parentNode.removeChild(bar);

    var note = el('pzNote');
    if (note) {
      note.innerHTML =
        '<div class="hh"><b>这一屏能改什么</b>' +
        '<span class="tag jade"><i></i>已接 App</span></div>' +
        '<p>列表读 <code>GET /merchant/api/app/price-zones</code>，新建 / 编辑写 ' +
        '<code>POST /merchant/api/app/price-zones</code>，启停写 ' +
        '<code>POST /merchant/api/app/price-zones/{id}/toggle</code>。<br>' +
        '<b>写权限由服务端裁决</b>：没有权限时服务端返回的 message 会原样留在页面的结果卡片里，' +
        '前端不按账号角色预判、也不假装保存成功。<br>' +
        '专区的状态与排序以服务端返回为准；保存 / 启停后会重新拉一次列表，不用本地推断结果。<br>' +
        '顶部那句范围说明是服务端原文，原样展示 —— 它讲的就是「专区现在只有名称与排序」这件事。</p>';
    }
    S.patched = true;
  }

  /* ---------- 拉取 ---------- */
  function load() {
    if (S.loading) return;
    S.loading = true;
    S.err = false;
    render();
    AppApi.priceZones().then(function (r) {
      S.loading = false;
      if (!r || r.success !== true) {
        S.err = true;
        S.data = null;
        // GET 失败也是服务端 message 原文，留在卡片里，不吞掉
        S.result = { ok: false, text: msgOf(r, '专区列表没拉到，服务端没有返回说明') };
        render();
        return;
      }
      S.data = r;
      render();
    }).catch(function (e) {
      S.loading = false;
      S.err = true;
      S.data = null;
      // 网络层失败没有服务端 message：明确标注来源，不冒充服务端原文
      S.result = { ok: false, text: '网络异常，请求没发出去：' + ((e && e.message) || '未知错误') };
      render();
    });
  }

  /* ---------- 渲染小件 ---------- */
  function statHtml() {
    var t = numOrNull(S.data && S.data.total);
    var on = numOrNull(S.data && S.data.enabledCount);
    var off = (t === null || on === null) ? null : (t - on);
    function cell(k, v, d) {
      return '<div><div class="k">' + esc(k) + '</div>' +
        '<div class="v">' + esc(v) + '</div>' +
        '<div class="d">' + esc(d) + '</div></div>';
    }
    return cell('专区', t === null ? '—' : t, '按排序号') +
      cell('启用', on === null ? '—' : on, 'ACTIVE') +
      cell('停用', off === null ? '—' : off, 'DISABLED');
  }

  /* scopeNote 原样上屏：只做 HTML 转义，不增一字、不减一字、不改写结论 */
  function scopeHtml() {
    var note = S.data && S.data.scopeNote;
    return '<div class="block" style="padding:12px 14px;border-color:#c9a35a;' +
      'background:var(--seal-soft)">' +
      '<div style="font-size:12.5px;line-height:1.85">' + esc(note || '—') + '</div></div>';
  }

  function resultHtml() {
    if (!S.result) return '';
    var r = S.result;
    return '<div class="block" style="padding:11px 13px;margin-bottom:9px;border-color:' +
      (r.ok ? 'var(--jade-soft)' : '#e6d6ac') + ';background:' +
      (r.ok ? 'var(--jade-soft)' : 'var(--amber-soft)') + '">' +
      '<div style="font-size:12px;line-height:1.7;color:' +
      (r.ok ? 'var(--ink)' : '#6b4d10') + '">' +
      (r.ok ? '<span class="tag jade"><i></i>服务端返回</span> '
            : '<span class="tag amber"><i></i>服务端返回</span> ') +
      esc(r.text) + '</div>' +
      '<div style="margin-top:8px"><button class="btn sm ghost" data-pzact="dismiss">知道了</button></div>' +
      '</div>';
  }

  function fieldHtml(label, key, val, ph, kind) {
    var input;
    if (kind === 'textarea') {
      input = '<textarea data-pzf="' + esc(key) + '" rows="2" placeholder="' + esc(ph) + '"' +
        ' style="width:100%;box-sizing:border-box;border:1px solid var(--line);border-radius:8px;' +
        'background:var(--card);color:var(--ink);padding:8px 10px;font:inherit;font-size:12.5px;' +
        'line-height:1.6;resize:vertical">' + esc(val) + '</textarea>';
    } else if (kind === 'select') {
      input = '<select data-pzf="' + esc(key) + '" style="width:100%;box-sizing:border-box;height:36px;' +
        'border:1px solid var(--line);border-radius:8px;background:var(--card);padding:0 10px;' +
        'font:inherit;font-size:12.5px;color:var(--ink)">' +
        '<option value="ACTIVE"' + (val === 'ACTIVE' ? ' selected' : '') + '>启用（ACTIVE）</option>' +
        '<option value="DISABLED"' + (val === 'DISABLED' ? ' selected' : '') + '>停用（DISABLED）</option>' +
        '</select>';
    } else {
      input = '<input data-pzf="' + esc(key) + '"' +
        (kind === 'number' ? ' type="number" inputmode="numeric"' : '') +
        ' value="' + esc(val) + '" placeholder="' + esc(ph) + '"' +
        ' style="width:100%;box-sizing:border-box;height:36px;border:1px solid var(--line);' +
        'border-radius:8px;background:var(--card);padding:0 10px;font:inherit;font-size:12.5px;color:var(--ink)">';
    }
    return '<div style="padding:9px 0;border-bottom:1px solid var(--line-2)">' +
      '<div style="font-size:11.5px;color:var(--sub);margin-bottom:5px">' + esc(label) + '</div>' +
      input + '</div>';
  }

  function formHtml() {
    if (!S.form) return '';
    var f = S.form;
    var h = '<div class="grp"><b>' + (f.id ? '编辑专区' : '新建专区') +
      '</b><em>保存结果以服务端返回为准</em></div>' +
      '<div class="block" style="padding:2px 14px">' +
      fieldHtml('专区名称', 'zoneName', f.zoneName, '填专区名称', 'text') +
      fieldHtml('排序号', 'sortOrder', f.sortOrder, '数字，小的在前', 'number') +
      fieldHtml('说明', 'description', f.description, '可留空', 'textarea') +
      fieldHtml('状态', 'status', f.status, '', 'select') +
      '</div>';
    // ⚠️ 不能用 class="btn block"：.block 是卡片类（白底 + border），
    //    同为单类选择器且定义在后面，会把深色底盖成白底 → 白字白底（坑 #253）。
    h += '<div style="margin:12px 0 6px">' +
      '<button class="btn" style="width:100%" data-pzact="save"' + (S.saving ? ' disabled' : '') + '>' +
      (S.saving ? '保存中…' : '保存专区') + '</button></div>' +
      '<div style="margin:0 0 6px">' +
      '<button class="btn sm ghost" data-pzact="cancel">取消</button></div>';
    return h;
  }

  function rowHtml(x) {
    var id = x && x.id;
    var name = (x && x.zoneName) || ('专区#' + dash(id));
    var sort = numOrNull(x && x.sortOrder);
    var desc = (x && x.description) || '无说明';
    var st = x && x.status;
    return '<div class="item-row" style="padding:10px 0;align-items:flex-start">' +
      '<span class="nm"><b>' + esc(name) + '</b> ' +
      '<span class="mono" style="font-size:10.5px;color:var(--sub)">sort ' +
      esc(sort === null ? '—' : sort) + '</span>' +
      '<small>' + esc(desc) + '</small></span>' +
      '<span style="flex:none;display:flex;align-items:center;gap:6px;flex-wrap:wrap;justify-content:flex-end">' +
      '<button class="tbtn" data-pzedit="' + esc(id) + '">编辑</button>' +
      '<button class="tbtn" data-pztoggle="' + esc(id) + '"' +
      (S.toggling[String(id)] ? ' disabled' : '') + '>' +
      (S.toggling[String(id)] ? '提交中…' : '切换状态') + '</button>' +
      '<span class="tag ' + statusCls(st) + '"><i></i>' + esc(statusCn(st)) + '</span>' +
      '</span></div>';
  }

  function listHtml() {
    if (S.err) {
      return '<div class="block" style="padding:20px 14px;text-align:center;font-size:12px;color:var(--sub)">' +
        '专区列表没拉到<br><span style="font-size:11px">这不等于「没有专区」，是请求失败了</span>' +
        '<div style="margin-top:12px"><button class="btn sm ghost" data-pzact="reload">重新加载</button></div></div>';
    }
    if (S.loading && !S.data) {
      return '<div class="block" style="padding:20px 14px;text-align:center;font-size:12px;color:var(--sub)">' +
        '正在读本店专区…</div>';
    }
    var list = sortedRows();
    if (!list.length) {
      return '<div class="block"><div class="mempty" style="padding:22px 12px">' +
        '本店还没有专区<span>点右上角「＋ 新建」建一个；名称、排序与说明由服务端保存</span></div></div>';
    }
    return '<div class="block" style="padding:4px 14px">' + list.map(rowHtml).join('') + '</div>';
  }

  function render() {
    patchShell();
    var stat = el('pzStat');
    if (stat) stat.innerHTML = statHtml();
    var cnt = el('pzCnt');
    if (cnt) {
      var t = numOrNull(S.data && S.data.total);
      cnt.textContent = (S.err || S.loading && !S.data || t === null) ? '—' : (t + ' 个');
    }
    var scope = el('pzScope');
    if (scope) scope.innerHTML = scopeHtml();
    var msg = el('pzMsg');
    if (msg) msg.innerHTML = resultHtml();
    var form = el('pzForm');
    if (form) form.innerHTML = formHtml();
    var list = el('pzList');
    if (list) list.innerHTML = listHtml();
  }

  /* ---------- 新建 / 编辑 / 启停 ---------- */
  function openForm(id) {
    if (id === null || id === undefined || id === '') {
      S.form = { id: null, zoneName: '', sortOrder: '', description: '', status: 'ACTIVE' };
      render();
      return;
    }
    var found = null;
    var list = rows();
    for (var i = 0; i < list.length; i++) {
      if (String(list[i].id) === String(id)) { found = list[i]; break; }
    }
    if (!found) { toast('这条专区不在列表里，请重新加载'); return; }
    S.form = {
      id: found.id, zoneName: found.zoneName || '',
      sortOrder: (found.sortOrder === null || found.sortOrder === undefined) ? '' : found.sortOrder,
      description: found.description || '', status: found.status || 'ACTIVE'
    };
    render();
  }

  function save() {
    if (S.saving || !S.form) return;
    var name = String(S.form.zoneName || '').trim();
    if (!name) { toast('请填专区名称'); return; }
    // 只做「名称非空」这一项本地校验；能不能写、状态合不合法全由服务端裁决，
    // 前端不按 role 字符串预判，也不在这里编权限结论。
    S.saving = true;
    render();
    AppApi.savePriceZone({
      id: S.form.id || null,
      zoneName: name,
      sortOrder: num(S.form.sortOrder, 0),
      description: S.form.description || '',
      status: S.form.status || 'ACTIVE'
    }).then(function (r) {
      S.saving = false;
      var text = msgOf(r, '保存完成，但服务端没有返回说明');
      if (!r || r.success !== true) {
        // 403 限权也在这一支：服务端 message 原样留在卡片里，表单保持打开
        S.result = { ok: false, text: text };
        render();
        toast(text);
        return;
      }
      S.result = { ok: true, text: text };
      S.form = null;
      render();
      toast(text);
      load();          // 用服务端数据重拉，不拿本地表单值冒充结果
    }).catch(function (e) {
      S.saving = false;
      S.result = { ok: false, text: '网络异常，请求没发出去：' + ((e && e.message) || '未知错误') };
      render();
      toast(S.result.text);
    });
  }

  function toggle(id) {
    var key = String(id);
    if (S.toggling[key]) return;
    if (id === null || id === undefined || id === '') { toast('这条专区没有 id，请重新加载'); return; }
    S.toggling[key] = true;
    render();
    AppApi.togglePriceZone(id).then(function (r) {
      delete S.toggling[key];
      var text = msgOf(r, '启停完成，但服务端没有返回说明');
      S.result = { ok: !!(r && r.success === true), text: text };
      render();
      toast(text);
      if (r && r.success === true) {
        // 新状态只用服务端返回的 status：这里不自己取反推断，直接重拉列表
        load();
      }
    }).catch(function (e) {
      delete S.toggling[key];
      S.result = { ok: false, text: '网络异常，请求没发出去：' + ((e && e.message) || '未知错误') };
      render();
      toast(S.result.text);
    });
  }

  /* ---------- 事件 ---------- */
  document.addEventListener('input', function (e) {
    var t = e.target;
    if (!t || !t.getAttribute || !S.form) return;
    var f = t.getAttribute('data-pzf');
    if (f !== null) S.form[f] = t.value;
  });

  document.addEventListener('change', function (e) {
    var t = e.target;
    if (!t || !t.getAttribute || !S.form) return;
    var f = t.getAttribute('data-pzf');
    if (f !== null) S.form[f] = t.value;
  });

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest || !t.closest('#s-pricezone')) return;

    var ed = t.closest('#s-pricezone [data-pzedit]');
    if (ed) { e.preventDefault(); openForm(ed.getAttribute('data-pzedit')); return; }

    var tg = t.closest('#s-pricezone [data-pztoggle]');
    if (tg) { e.preventDefault(); toggle(tg.getAttribute('data-pztoggle')); return; }

    var act = t.closest('#s-pricezone [data-pzact]');
    if (!act) return;
    e.preventDefault();
    var a = act.getAttribute('data-pzact');
    if (a === 'new') { openForm(null); return; }
    if (a === 'cancel') { S.form = null; render(); return; }
    if (a === 'save') { save(); return; }
    if (a === 'dismiss') { S.result = null; render(); return; }
    if (a === 'reload') { S.result = null; load(); return; }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'pricezone') return;
    S.result = null;
    S.form = null;
    load();                      // 进屏无条件重拉，不用缓存（状态可能已被别人改过）
  });

  /* 深链直接落在 #s-pricezone 时，screen:enter 已在脚本加载前广播过 → 补一次 */
  var scr = el('s-pricezone');
  if (scr && scr.classList && scr.classList.contains('on')) load();
})();
