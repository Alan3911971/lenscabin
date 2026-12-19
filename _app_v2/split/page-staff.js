/* split-src/page-staff.js —— 门店与员工（s-staff）接真数据（第 2 批第 1 屏，2026-11-09）
 *
 * 数据源只有一个：GET /merchant/api/app/staff
 *   返回 {success, list[]{id, username, realName, role, phone, status, guideProfileId}}
 *
 * ★ 接口实况（读 MerchantAppReadController#staff 源码 + 生产 store 1 实数据核实）：
 *   1. **无分页、无 keyword 参数**：staffRepo.findByStoreIdOrderByIdAsc(storeId) 一次全量。
 *      门店员工量级是几个人到几十人，够用；本页的搜索框是**前端过滤**（与商品屏同款做法），
 *      不假装后端支持关键词。
 *   2. **只读**。新增 / 编辑 / 停用 / 重置密码在电脑端 MerchantStaffController，
 *      角色权限在 MerchantRoleController。App 端这两个写接口都没有 ——
 *      所以本页**不出现「新增员工」「改权限」按钮**，点了也只能报错。
 *   3. **不返回 must_change_password**（lc_store_staff 表里有这一列，PC 端表单会置 1）。
 *      所以「待改密 N 人」在 App 端算不出来，本页不给这一格 —— 不拿 0 冒充。
 *      同理不返回 created_at：列表按 id 升序（= 入职先后），不显示「入职时间」。
 *   4. status 生产实测只有 ACTIVE；PC 停用写 DISABLED（MerchantStaffController 停用分支）。
 *      null / 空值当**未知**处理，不当在职（宁可少算，不美化）。
 *   5. role 生产实测 5 种：MANAGER / STORE_ADMIN / GUIDE / STAFF / OPTICIAN。
 *      中文口径沿用 page-me.js 的 ROLE_CN（后端 AiCenterBaseController#zhRole 的 switch
 *      漏了 STAFF 会落英文码，前端必须自己补全），两处映射必须一致。
 *   6. guideProfileId 为空且角色是 GUIDE/STAFF 时要提示「未绑导购档案」：个人业绩按导购档案统计，
 *      没绑就永远不计业绩。这不是 bug，是门店没绑定（生产 store 1 的 li 已绑、店铺管理员没绑属正常）。
 *   7. **设备 / 运维授权两个 tab 已在生成期删掉**：
 *      · 设备：lc_tryon_device 有真数据（store 1 十二台，ONLINE/MAINTENANCE），但接口只在
 *        总后台 mod-admin 的 TryonDeviceController，门店 App 无接口 ⇒ 不放列表也不放空 tab。
 *      · 运维授权：设计稿引用的 lc_store_op_auth 表在生产**不存在**（SHOW TABLES 为空），
 *        整块能力没落地。留一个点进去是空的 tab，比没有更糟。
 *      本文件对这两个 tab 不做任何渲染；若它们又出现在 DOM 里，说明生成期补丁失效，测例会红。
 *
 * 手机号：列表只显示前 3 后 4 位。本屏对所有已登录员工可见，整号外露没有必要；
 * 需要完整联系方式回电脑端「门店与员工」看。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  /* 角色码 → 中文。与 page-me.js 的 ROLE_CN 保持一致（改一处必须改两处，测例会比对） */
  var ROLE_CN = {
    MANAGER: '店长', STORE_ADMIN: '门店管理员', GUIDE: '导购', STAFF: '店员',
    OPTICIAN: '验光师', OPTOMETRIST: '验光师', FACTORY_ADMIN: '工厂管理员',
    OWNER: '创建人', ADMIN: '管理员'
  };

  var TTL = 60 * 1000;   // 进屏刷新节流：1 分钟内重复进屏不重复打接口

  var state = {
    tab: 'staff',        // staff | role
    list: [],
    loaded: false,
    loading: false,
    lastAt: 0,
    err: false,
    kw: ''
  };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }

  function roleCn(role) {
    var k = role ? String(role).toUpperCase() : '';
    return ROLE_CN[k] || (k || '角色未设置');
  }

  /* 角色标签底色：管理岗用印章红，导购用灰，其它用钢色 —— 只是分组，不代表权限等级 */
  function roleCls(role) {
    var k = role ? String(role).toUpperCase() : '';
    if (k === 'MANAGER' || k === 'STORE_ADMIN' || k === 'ADMIN' || k === 'OWNER') return 'seal';
    if (k === 'GUIDE') return 'ghost';
    return 'steel';
  }

  /* 手机号打码：前 3 后 4。短号（<7 位，门店内部短号）原样显示 */
  function maskPhone(v) {
    var s = String(v == null ? '' : v).trim();
    if (!s) return '';
    if (s.length < 7) return s;
    return s.slice(0, 3) + '****' + s.slice(-4);
  }

  function isActive(s) { return String(s.status || '').toUpperCase() === 'ACTIVE'; }

  /* ---------- 员工 tab ---------- */

  function staffRow(s) {
    var name = s.realName || s.username || '未命名员工';
    var bits = [];
    var ph = maskPhone(s.phone);
    bits.push(ph || '未填手机');
    if (s.username) bits.push('登录名 ' + s.username);
    /* 导购/店员没绑导购档案 ⇒ 挂单不计业绩。这是门店侧真事，不是接口异常 */
    var rk = s.role ? String(s.role).toUpperCase() : '';
    if ((rk === 'GUIDE' || rk === 'STAFF') &&
        (s.guideProfileId === null || s.guideProfileId === undefined)) {
      bits.push('未绑导购档案');
    }
    return '<div class="item-row" data-sf="' + esc(s.id) + '">' +
      '<span class="nm">' + esc(name) + '<small>' + esc(bits.join(' · ')) + '</small></span>' +
      (isActive(s) ? '' : '<span class="tag ghost"><i></i>停用</span>') +
      '<span class="tag ' + roleCls(s.role) + '"><i></i>' + esc(roleCn(s.role)) + '</span>' +
      '</div>';
  }

  function filtered() {
    if (!state.kw) return state.list;
    var kw = state.kw.toLowerCase();
    return state.list.filter(function (s) {
      return [s.realName, s.username, s.phone, roleCn(s.role)]
        .some(function (v) { return v && String(v).toLowerCase().indexOf(kw) >= 0; });
    });
  }

  function staffHtml() {
    if (!state.loaded && !state.err) {
      return '<div class="mempty">正在拉员工名单…</div>';
    }
    if (state.err) {
      return '<div class="mempty">员工名单没拉到<br><span>' +
        '这表示网络或登录态有问题，<b>不是「本店 0 人」</b></span>' +
        '<div style="margin-top:12px"><button class="btn sm" data-act="sf-reload">重新拉取</button></div></div>';
    }
    var rows = filtered();
    if (!state.list.length) {
      return '<div class="mempty">这家店还没有员工<br>' +
        '<span>员工由电脑端「门店与员工」新增，App 只能看</span></div>';
    }
    if (!rows.length) {
      return '<div class="mempty">没搜到匹配「' + esc(state.kw) + '」的员工<br>' +
        '<span>试试姓名、登录名或手机号后四位</span></div>';
    }
    return '<div class="block" style="padding:4px 14px">' + rows.map(staffRow).join('') + '</div>' +
      '<div style="font-size:11.5px;color:var(--sub-2);line-height:1.7;margin:10px 2px 4px">' +
      '手机号只显示前 3 后 4 位 —— 本屏对所有已登录员工可见，不整号外露；要完整联系方式回电脑端看。<br>' +
      '新增 / 停用 / 重置密码在电脑端「门店与员工」操作，App 端只读。</div>';
  }

  /* ---------- 角色 tab ---------- */

  function roleAgg() {
    var map = {};
    state.list.forEach(function (s) {
      var rk = s.role ? String(s.role).toUpperCase() : '';
      var key = rk || '__none__';
      if (!map[key]) map[key] = { role: rk, total: 0, active: 0 };
      map[key].total++;
      if (isActive(s)) map[key].active++;
    });
    return Object.keys(map).map(function (k) { return map[k]; }).sort(function (a, b) {
      if (b.total !== a.total) return b.total - a.total;
      return String(a.role).localeCompare(String(b.role));
    });
  }

  function roleHtml() {
    if (!state.loaded && !state.err) return '<div class="mempty">正在拉员工名单…</div>';
    if (state.err) {
      return '<div class="mempty">人数汇总需要员工名单，名单没拉到<br>' +
        '<span>这表示网络或登录态有问题</span>' +
        '<div style="margin-top:12px"><button class="btn sm" data-act="sf-reload">重新拉取</button></div></div>';
    }
    var agg = roleAgg();
    if (!agg.length) {
      return '<div class="mempty">这家店还没有员工<br><span>角色人数由员工名单汇总，名单为空就无从统计</span></div>';
    }
    var rows = agg.map(function (g) {
      var sub = (g.role || '未设角色') + ' · 在职 ' + g.active +
        (g.total > g.active ? ' / 停用 ' + (g.total - g.active) : '');
      return '<div class="item-row"><span class="nm">' + esc(roleCn(g.role)) +
        '<small>' + esc(sub) + '</small></span>' +
        '<span class="tag ' + roleCls(g.role) + '"><i></i>' + g.total + ' 人</span></div>';
    }).join('');
    return '<div class="block" style="padding:4px 14px">' + rows + '</div>' +
      '<div style="font-size:11.5px;color:var(--sub-2);line-height:1.7;margin:10px 2px 4px">' +
      '这里只给「有哪些角色、各几个人」，由员工名单汇总，是实数。<br>' +
      '<b>权限细则不在这屏</b>：谁能进哪个菜单、能不能改价退款，都在电脑端「角色权限」' +
      '（MerchantRoleController）配置，App 端没有权限接口，所以不列权限项 —— ' +
      '列出来也只能是抄设计稿。</div>';
  }

  /* ---------- 渲染 ---------- */

  function tabButtons() {
    if (!document.querySelectorAll) return [];
    return Array.prototype.slice.call(document.querySelectorAll('#sfTab button[data-sft]'));
  }

  function render() {
    var box = el('sfPane');
    if (!box) return;
    tabButtons().forEach(function (b) {
      var on = b.getAttribute('data-sft') === state.tab;
      if (b.classList) b.classList.toggle('on', on);
    });
    /* 搜索框只服务员工 tab：角色 tab 是汇总，没有可搜的行 */
    var bar = el('sfBar');
    if (bar) bar.hidden = state.tab !== 'staff';

    var cnt = el('sfCnt');
    if (cnt) {
      if (state.err) cnt.textContent = '—';
      else if (!state.loaded) cnt.textContent = '';
      else if (state.tab === 'role') cnt.textContent = roleAgg().length + ' 种角色';
      else cnt.textContent = state.list.filter(isActive).length + '/' + state.list.length;
    }

    box.innerHTML = state.tab === 'role' ? roleHtml() : staffHtml();
  }

  /* ---------- 加载 ---------- */

  function load() {
    if (state.loading) return;
    state.loading = true;
    render();   // 首次进屏先把「正在拉」显出来，避免空白
    AppApi.staff().then(function (r) {
      state.loading = false;
      state.loaded = true;
      state.lastAt = Date.now();
      if (!r || !r.success) {
        state.err = true;
        state.list = [];
        render();
        toast((r && r.message) || '员工名单没拉到');
        return;
      }
      state.err = false;
      var list = (r.list || []).filter(function (s) { return s && typeof s === 'object'; });
      state.list = list;
      render();
    }).catch(function () {
      state.loading = false;
      state.err = true;
      state.lastAt = 0;         // 失败不留节流窗口，下次进屏立刻重试
      state.list = [];
      render();
      toast('网络异常，员工名单没拉到');
    });
  }

  function enter(params) {
    if (params && params.sft) state.tab = params.sft === 'role' ? 'role' : 'staff';
    if (!state.loaded || state.err) { load(); return; }
    if (Date.now() - state.lastAt > TTL) load();
    else render();              // 名单没变也要重画：从别的屏回来时 sfPane 可能被清过
  }

  /* ---------- 交互 ---------- */

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var tab = t.closest('#sfTab button[data-sft]');
    if (tab) {
      e.preventDefault();
      state.tab = tab.getAttribute('data-sft') === 'role' ? 'role' : 'staff';
      render();
      return;
    }
    var a = t.closest('#s-staff [data-act]');
    if (!a) return;
    if (a.getAttribute('data-act') === 'sf-reload') {
      e.preventDefault();
      state.err = false;
      state.loaded = false;
      load();
    }
  });

  /* 前端过滤：接口没有 keyword 参数，本页自己做（输入框是静态 DOM，不随渲染重建） */
  document.addEventListener('input', function (e) {
    var t = e.target;
    if (!t || !t.id || t.id !== 'sfQ') return;
    state.kw = String(t.value || '').trim();
    if (state.tab === 'staff') {
      var box = el('sfPane');
      if (box) box.innerHTML = staffHtml();
    }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'staff') return;
    enter(e.detail.params);
  });

  /* 深链直接落在 #s-staff 时，screen:enter 已在脚本加载前广播过 → 补一次 */
  var scr = el('s-staff');
  if (scr && scr.classList && scr.classList.contains('on')) enter(window.__screenParams || null);
})();
