/* split-src/page-me.js —— 我的（s-me）接真数据（P0 第 7 屏，2026-11-09）
 *
 * 数据源（全部现成接口，token 鉴权，零后端新增）：
 *   GET  /merchant/api/app/my       → profile{staffId,realName,role,storeId,guideProfileId}
 *                                     permissions{canChangePrice,canOperateDevice,canViewInventory}
 *                                     performance{monthOrders,monthSales,totalOrders,avgTicket,
 *                                                 tryonCount,tryonConversion}
 *   GET  /merchant/api/app/staff    → list[]{id,realName,role,status,...}（本店全量，无分页、
 *                                     无 storeId 参数 —— 服务端按当前登录门店取）
 *   POST /merchant/api/app/password → {oldPassword,newPassword,confirmPassword}
 *
 * ★ 接口实况与「不能直出」的四处（读 MerchantAppWriteController#my + 生产数据核实）：
 *   1. 接口 /my 没有店名字段（profile 只有 storeId）。预览稿的「南京西路店」是写死的 →
 *      本页不显示店名，等后端补 storeName 再加。
 *   2. **performance.monthSales 不是本月销售额**：服务端把本人全部订单
 *      （findByGuideIdOrderByCreatedAtDesc）的 actualPayAmount 全累加，只有 monthOrders
 *      才按「本月」过滤。生产实测 guide_id=1：本月 0 单，monthSales 却返回 2375.00。
 *      → 本页按「累计销售额」显示；本月档位只给单数，等后端修字段再上本月额。
 *   3. **tryonConversion 不是「试戴后开单率」**：后端算法是「本人全部订单数 ÷ 本人试戴
 *      记录数」，可能 >100%，且分母 0 时为 null。口径不成立 → 不上屏。
 *   4. **guideProfileId 为 null 的账号**（生产实测：店长 / 门店管理员都是 NULL）个人业绩
 *      恒为 0/null —— 这是「没有档案所以不计」，不是「本月没开单」。这类账号不给 0，
 *      改为说明原因，避免把「无档案」看成「零业绩」。
 *
 * 没有 App 接口、因此不放入口的（预览稿有，点进去是空屏）：
 *   门店切换 / 设备管理 / 模型充值 / 字典配置 / 系统参数 / 监控日志 —— 都只在 PC 后台。
 *   底部说明块写清「去哪操作」，不给死按钮。
 *
 * 修改密码：用弹层而不是新开页面。生产 change-password.html 用的是旧版 app.css 类名
 * （.app/.ocard/.fld/.note-bar），与预览稿皮肤不兼容；弹层只依赖 app-split.css 里的
 * .memask/.mecard，样式不会串。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  /* 角色枚举 → 中文。取值来自生产 lc_store_staff.role 的 GROUP BY
     （GUIDE / MANAGER / OPTICIAN / STAFF / STORE_ADMIN），
     再对齐 AiCenterBaseController#zhRole 的口径。★ STAFF 后端 switch 没这个分支，
     会落到 default 返回英文码，所以前端必须自己补。 */
  var ROLE_CN = {
    MANAGER: '店长', STORE_ADMIN: '门店管理员', GUIDE: '导购', STAFF: '店员',
    OPTICIAN: '验光师', OPTOMETRIST: '验光师', FACTORY_ADMIN: '工厂管理员',
    OWNER: '创建人', ADMIN: '管理员'
  };

  var state = {
    loaded: false,
    loading: false,
    lastAt: 0,
    my: null
  };
  var TTL = 60 * 1000;   // 进屏刷新节流：1 分钟内重复进屏不重复打接口

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function roleText(r) { return r ? (ROLE_CN[r] || r) : '未设置角色'; }

  /* ---------- 身份卡 ---------- */

  function paintProfile(my) {
    var p = (my && my.profile) || {};
    var n = el('meName');
    if (n) n.textContent = F.dash(p.realName);
    var r = el('meRole');
    if (r) r.textContent = p.role ? roleText(p.role) : '角色未设置';
    // 店名：/my 不返回 storeName，profile 只有 storeId。不拿 storeId 冒充店名，
    // 也不写死「南京西路店」—— 整格留空由 /staff 填员工数。
  }

  /* ---------- 员工数（/staff） ---------- */

  function paintStaff(r) {
    var list = (r && r.list) || [];
    if (!r || !r.success) {
      var m0 = el('meMeta');
      if (m0) m0.innerHTML = '<span><b>—</b>在册员工</span><span><b>—</b>种角色</span>';
      return;
    }
    var active = 0;
    var roles = {};
    for (var i = 0; i < list.length; i++) {
      if (list[i].status === 'ACTIVE') active++;
      var rl = list[i].role;
      if (rl) roles[rl] = 1;
    }
    var nRole = Object.keys(roles).length;
    var meta = el('meMeta');
    if (meta) {
      meta.innerHTML = '<span><b>' + active + '</b>在册员工</span>' +
        '<span><b>' + nRole + '</b>种角色</span>';
    }
    var top = el('meTop');
    if (top) top.textContent = active + ' 人';
  }

  /* ---------- 业绩 ---------- */

  function numCell(label, v, unit) {
    var t = (v === null || v === undefined || v === '') ? '—' : String(v);
    return '<div class="cell"><b>' + esc(t) + (unit ? ' <i>' + esc(unit) + '</i>' : '') +
      '</b><span>' + esc(label) + '</span></div>';
  }
  function moneyCell(label, v) {
    var m = F.money(v);
    return '<div class="cell"><b>' + esc(m === null ? '—' : m) + '</b>' +
      '<span>' + esc(label) + '</span></div>';
  }

  function paintPerf(my) {
    var box = el('mePerf');
    var tag = el('mePerfTag');
    if (!box) return;
    var p = (my && my.profile) || {};
    var perf = (my && my.performance) || {};

    if (p.guideProfileId === null || p.guideProfileId === undefined) {
      if (tag) tag.textContent = '不计个人';
      box.innerHTML = '<div class="menote" style="margin:0 2px">' +
        '当前账号（' + esc(roleText(p.role)) + '）<b>没有绑定导购档案</b>，' +
        '而个人业绩是按导购档案统计的，所以这里不给数字 —— ' +
        '不是「本月 0 单」。需要个人业绩就在电脑端「门店与员工」里绑定导购档案。</div>';
      return;
    }

    if (tag) tag.textContent = '导购档案 #' + esc(p.guideProfileId);
    box.innerHTML = '<div class="megrid">' +
      numCell('本月单数', perf.monthOrders, '单') +
      numCell('累计单数', perf.totalOrders, '单') +
      moneyCell('累计销售额', perf.monthSales) +
      moneyCell('累计客单价', perf.avgTicket) +
      '</div>';
  }

  /* ---------- 权限 ---------- */

  /* 权限三行（改价 / 操作设备 / 查看库存）原来渲染成 .entry 卡片但只写 cursor:default、
     没有任何点击处理 —— 手机上 cursor 无意义，用户看到入口样式就会点，点了完全没反应
     （2026-11-12 用户报障）。改为可点并给出明确反馈：这是店长在电脑端分配的只读权限位。 */
  function permRow(ic, title, sub, text, colorVar) {
    return '<div class="entry" data-me="perm" data-perm="' + esc(title) +
      '" data-perm-val="' + esc(text) + '" style="cursor:pointer">' +
      '<span class="ic">' + esc(ic) + '</span>' +
      '<span class="tx"><b>' + esc(title) + '</b><small>' + esc(sub) + '</small></span>' +
      '<span class="rt"><b' + (colorVar ? ' style="color:var(--' + colorVar + ')"' : '') + '>' +
      esc(text) + '</b></span></div>';
  }

  function paintPerm(my) {
    var box = el('mePerm');
    var tag = el('mePermTag');
    if (!box) return;
    var p = (my && my.profile) || {};
    var pm = (my && my.permissions) || {};
    var noProfile = (p.guideProfileId === null || p.guideProfileId === undefined);

    if (tag) tag.textContent = noProfile ? '未绑定档案' : '来自导购档案';

    function st(flag) {
      if (noProfile) return ['—', 'sub-2'];
      return flag ? ['可', 'jade'] : ['不可', 'seal'];
    }
    var a = st(pm.canChangePrice);
    var b = st(pm.canOperateDevice);
    var c = st(pm.canViewInventory);
    // 蓝牙打印机入口（v1.0.7）：只有壳里注入了打印桥才显示，普通浏览器不放
    var printerRow = (window.LcPrint && window.LcPrint.available())
      ? '<div class="entry" style="cursor:pointer" data-me="printer">' +
        '<span class="ic">打</span>' +
        '<span class="tx"><b>蓝牙打印机</b><small>选设备 / 纸宽 58 或 80mm</small></span>' +
        '<span class="rt"><b style="color:var(--sub)">选</b></span></div>'
      : '';
    box.innerHTML =
      permRow('价', '改价', '订单里改实际成交价', a[0], a[1]) +
      permRow('设', '操作设备', '试戴舱等门店设备', b[0], b[1]) +
      permRow('库', '查看库存', '商品可售数量', c[0], c[1]) +
      printerRow;
  }

  /* ---------- 口径说明 ---------- */

  function paintNote(my) {
    var box = el('meNote');
    if (!box) return;
    var perf = (my && my.performance) || {};
    var html =
      '<b>业绩口径</b>：只算导购档案名下的订单（<code>lc_spectacle_order.guide_id</code>）。' +
      '「累计销售额」对应的后端字段叫 <code>monthSales</code>，但它把本人全部历史订单的实付额都加了，' +
      '只有单数按本月过滤（生产实测：本月 0 单却返回 ¥2375.00）—— ' +
      '所以本月维度只给单数，等后端修好再上本月额。<br>' +
      '<b>试戴转化率不上屏</b>：后端算法是「本人全部订单数 ÷ 试戴记录数」，不是「试戴后开单率」，' +
      '可能超过 100%。<br>';
    if (perf.tryonCount !== null && perf.tryonCount !== undefined) {
      html += '<b>本人名下试戴记录</b>：' + esc(perf.tryonCount) + ' 条' +
        (perf.tryonCount ? '' : '（试戴记录要认领后才归属到人）') + '。<br>';
    }
    html += '<b>没有入口的东西</b>：门店切换、设备管理、模型充值 / 字典配置 / 系统参数 / 监控日志，' +
      'App 端都没有接口（只在电脑端后台），这里不放按钮，避免点进空屏。<br>' +
      '<b>刚改的档案要重新登录</b>：角色和导购档案是签发 token 时写进去的（' +
      '<code>sid/storeId/role/gp</code>），后台改完不会推给已登录的手机 —— 退出重进才生效。';
    box.innerHTML = html;
  }

  /* ---------- 加载 ---------- */

  function load() {
    if (state.loading) return;
    state.loading = true;
    AppApi.my().then(function (r) {
      state.loading = false;
      if (!r || !r.success) {
        toast((r && r.message) || '身份加载失败，下拉重试');
        return;
      }
      state.my = r;
      state.loaded = true;
      state.lastAt = Date.now();
      paintProfile(r);
      paintPerf(r);
      paintPerm(r);
      paintNote(r);
    }).catch(function () {
      state.loading = false;
      toast('网络异常，我的信息没拉到');
    });

    // 员工数单独拉：一个请求失败不影响身份/业绩
    AppApi.staff().then(paintStaff).catch(function () { paintStaff(null); });
  }

  function enter() {
    if (!state.loaded) { load(); return; }
    if (Date.now() - state.lastAt > TTL) load();   // 超过 1 分钟再刷新
  }

  /* ---------- 修改密码（弹层） ---------- */

  function val(id) {
    var e = el(id);
    return e && e.value ? String(e.value).trim() : '';
  }

  function closePwd() {
    var m = el('meMask');
    if (m && m.parentNode) m.parentNode.removeChild(m);
  }

  function openPwd() {
    if (el('meMask')) return;
    var d = document.createElement('div');
    d.className = 'memask';
    d.id = 'meMask';
    d.innerHTML =
      '<div class="mecard">' +
      '<h3>修改密码</h3>' +
      '<p>改完要用新密码重新登录，其它设备上的登录也会失效。</p>' +
      '<label>当前密码</label>' +
      '<input type="password" id="meOld" autocomplete="current-password" placeholder="请输入现在的密码">' +
      '<label>新密码</label>' +
      '<input type="password" id="meNew" autocomplete="new-password" placeholder="至少 6 位">' +
      '<label>确认新密码</label>' +
      '<input type="password" id="meNew2" autocomplete="new-password" placeholder="再输一次新密码">' +
      '<div class="mebtn">' +
      '<button class="btn ghost" data-me="pwd-cancel">取消</button>' +
      '<button class="btn" data-me="pwd-save">保存</button>' +
      '</div></div>';
    document.body.appendChild(d);
    // 点遮罩关闭（点卡片内不关）
    d.addEventListener('click', function (e) { if (e.target === d) closePwd(); });
    var f = el('meOld');
    if (f && f.focus) f.focus();
  }

  function savePwd() {
    var oldPwd = val('meOld'), nw = val('meNew'), nw2 = val('meNew2');
    if (!oldPwd) { toast('请输入当前密码'); return; }
    if (!nw) { toast('请输入新密码'); return; }
    if (nw.length < 6) { toast('新密码至少 6 位'); return; }   // 与后端规则一致
    if (nw !== nw2) { toast('两次输入的新密码不一致'); return; }
    if (nw === oldPwd) { toast('新密码不能与当前密码相同'); return; }

    var btn = document.querySelector('[data-me="pwd-save"]');
    if (btn) {
      if (btn.getAttribute('data-busy')) return;
      btn.setAttribute('data-busy', '1');
      btn.textContent = '保存中…';
    }
    AppApi.changePassword({ oldPassword: oldPwd, newPassword: nw, confirmPassword: nw2 })
      .then(function (r) {
        if (btn) { btn.removeAttribute('data-busy'); btn.textContent = '保存'; }
        if (r && r.success) {
          closePwd();
          AppToken.clear();          // 无状态 token 不会因改密失效，主动清掉更安全
          toast('密码已修改，请用新密码重新登录');
          setTimeout(function () { AppGo('login.html'); }, 900);
        } else {
          toast((r && r.message) || '修改失败');
        }
      })
      .catch(function () {
        if (btn) { btn.removeAttribute('data-busy'); btn.textContent = '保存'; }
        toast('网络异常，密码没改成');
      });
  }

  /* ---------- 退出登录 ---------- */

  /* 2026-11-12 修复「点退出没反应」：原来用原生 confirm()。
     App 跑在 Android WebView 壳里，壳没实现 WebChromeClient.onJsConfirm 时
     confirm() 不弹窗、直接返回 false，于是 `!confirm(...)` 为 true 直接 return，
     用户点「退出登录」什么都不发生（生产实测：点击后 URL 不动、token 还在、零报错）。
     app-core.js:889 的 AppConfirm 就是 2026-10-21 为这类场景加的站内弹层，这里改用它；
     只有 AppConfirm 不可用（旧壳 / 缓存了老 app-core.js）才直接退出，
     不让这个入口再退化成死按钮。 */
  function logout() {
    function doOut() {
      AppToken.clear();
      AppGo('login.html');
    }
    if (typeof window.AppConfirm !== 'function') { doOut(); return; }
    window.AppConfirm({
      title: '退出登录',
      message: '下次要用账号密码重新登录。',
      okText: '退出',
      cancelText: '取消',
      danger: true
    }).then(function (ok) { if (ok) doOut(); });
  }

  /* ---------- 事件 ---------- */

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;

    var me = t.closest('[data-me]');
    if (me) {
      var act = me.getAttribute('data-me');
      if (act === 'pwd-cancel') { closePwd(); return; }
      if (act === 'pwd-save') { savePwd(); return; }
      if (act === 'printer') { if (window.LcPrint) window.LcPrint.chooseDevice(); return; }
      if (act === 'perm') {
        var what = me.getAttribute('data-perm') || '该项';
        var val = me.getAttribute('data-perm-val') || '';
        if (val === '—') {
          toast('「' + what + '」看不到状态：这个账号没绑导购档案，档案由店长在电脑端分配');
        } else if (val === '可') {
          toast('「' + what + '」已开启。权限由店长在电脑端「角色权限」统一分配，App 内只能查看');
        } else {
          toast('「' + what + '」当前未开启，需要店长在电脑端「角色权限」里分配');
        }
        return;
      }
      return;
    }

    // 只处理「我的」屏内的 data-act，别抢别的屏的
    var a = t.closest('[data-act]');
    if (!a || !a.closest('#s-me')) return;
    var k = a.getAttribute('data-act');
    if (k === 'pwd') { e.preventDefault(); openPwd(); return; }
    if (k === 'logout') { e.preventDefault(); logout(); return; }
    // me-set 已在生成期去掉；store-switch 等入口也已在生成期移除
  });

  document.addEventListener('screen:enter', function (e) {
    var id = e && e.detail && e.detail.id;
    if (id === 'me') { enter(); return; }
    // 切走时把弹层收掉，免得 fixed 遮罩盖住别的屏
    if (el('meMask')) closePwd();
  });

  /* ---------- 启动 ---------- */
  // 深链直接落在 #s-me 时，screen:enter 已在脚本加载前广播过 → 补一次
  var scr = el('s-me');
  if (scr && scr.classList && scr.classList.contains('on')) enter();
})();
