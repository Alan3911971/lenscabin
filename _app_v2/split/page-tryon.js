/* split-src/page-tryon.js —— 试戴顾客屏接真数据（P0 第 6 屏）
 *
 * 数据源（生产现成接口，全部 token 鉴权）：
 *   - 列表  GET  /merchant/api/app/tryon-records?unassignedOnly=&page=&size=
 *           → {success,total,page,size,list[],stats{today,week7,unassigned,members}}
 *   - 认领  POST /merchant/api/app/tryon/claim  {tryonRecordId}（不传 guideId = 归自己；
 *           服务端拦「已归属别的导购」和「不是店长却指定别人」）
 *
 * ★ 接口实况（读源码 MerchantAppReadController#tryonRecords + TryonRecord 实体确认）：
 *   1. 一条记录 = 一次试戴一副镜架。接口按「次」返回，**没有按顾客聚合**，
 *      所以不能写「王女士 · 试过 3 副」——她试了三副就是三条记录、三张卡。
 *   2. lc_tryon_record **没有 converted 列**，也没有回写订单号。
 *      预览稿的「本次已开单」列表、「成单 3 人」「converted 自动回写」全部是编的，
 *      本文件一律不显示转化/成单数（要有就得后端先加字段并做订单回写）。
 *   3. stats.members 在服务端是 memberRepo.count()，**没按门店过滤**（跨店混算），
 *      口径不可用 → 前端不显示这一格。today/week7/unassigned 带 storeId，可用。
 *   4. 排序只有 createdAt desc（服务端固定）。预览稿「按停留时长排序」无接口 → 静态说明。
 *   5. resultImage 在生产是**文件 URL**（`/uploads/tryon/yyyyMMdd/xxx.jpg`），不是 base64，
 *      但单张原图实测约 740KB —— 一页 20 张就是十几 MB。所以列表图一律 `loading="lazy"`，
 *      只在滚到视口时才下载。真要再省，得后端出缩略图端点（当前没有）。
 *   6. 屏保媒体 / 脸型推荐两个 tab：数据表存在（lc_tryon_media / lc_face_recommend），
 *      但只有 Session 鉴权的后台入口（/merchant/tryon-media、admin /face-recommend），
 *      App token 调不通。没有 App 接口就不做假界面 → 两个 tab 隐藏，等后端出 App 端点。
 *
 * 顾客姓名：记录表只有 customerId，服务端已回查会员表拼好 customerName（查不到为 null）。
 * 来源枚举（生产实测）：DEVICE 门店舱 / ONLINE 线上 / PC 电脑端 / MOBILE 手机端 / KIOSK 试镜舱。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var ACTION_CN = { TRYON: '试戴', FAVORITE: '收藏', SHARE: '分享', COMPARE: '对比' };
  var SIZE = 20;

  var state = {
    tab: 'cust',        // cust | stat
    unassigned: false,  // 只看未归属（接口唯一筛选维度）
    page: 0,
    total: 0,
    list: [],
    stats: null,
    seq: 0,
    loading: false,
    loaded: false      // 首次进屏才拉，避免 home 页一打开就打试戴接口
  };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }

  /* ---------- 图片安全 ----------
   * resultImage 可能是 data:image/...;base64,xxx 或 URL，snapshotUrl 是 URL。
   * 这两个值来自数据库，直接塞进 src 属性等于把注入面交给数据 —— 只放行三类：
   * ① data:image/(png|jpeg|webp|gif);base64 ② http(s):// ③ 站内相对路径 /xxx
   * ★ 协议相对地址（//evil.com/x.jpg）必须挡掉：它以 / 开头，但浏览器会当跨域协议地址解析。
   */
  function safeImg(v) {
    if (!v) return '';
    var s = String(v).trim();
    if (/^data:image\/(png|jpe?g|webp|gif);base64,[A-Za-z0-9+/=\s]+$/i.test(s)) return s;
    if (/^https?:\/\/[^\s"'<>]+$/i.test(s)) return s;
    if (/^\/(?!\/)[^\s"'<>]*$/.test(s)) return s;
    return '';
  }
  function imgOf(r) { return safeImg(r.resultImage) || safeImg(r.snapshotUrl); }

  function nameOf(r) {
    if (r.customerName) return r.customerName;
    // 有 customerId 但会员表查不到（档案已删）——ID 是真实值，如实显示
    if (r.customerId != null) return '会员 #' + r.customerId;
    return '匿名顾客';
  }

  function kindOf(r) {
    // 生产实测来源枚举：DEVICE(61) / PC(27) / ONLINE(19) / MOBILE(14) / KIOSK(1)
    if (r.source === 'DEVICE') return r.deviceSn ? '门店舱 ' + r.deviceSn : '门店舱';
    if (r.source === 'KIOSK') return r.deviceSn ? '试镜舱 ' + r.deviceSn : '试镜舱';
    if (r.source === 'ONLINE') return '线上试戴';
    if (r.source === 'PC') return '电脑端试戴';
    if (r.source === 'MOBILE') return '手机端试戴';
    return r.source || '来源未记录';
  }

  /* ---------- 列表 ---------- */

  var NO_IMG_SVG = '<svg viewBox="0 0 40 16" fill="none" stroke="#8b8478" stroke-width="1.6">' +
    '<circle cx="11" cy="8" r="6"/><circle cx="29" cy="8" r="6"/>' +
    '<path d="M17 8h6"/><path d="M5 8H2M35 8h3"/></svg><em>NO IMG</em>';

  function cardHtml(r) {
    var img = imgOf(r);
    // loading=lazy：生产单张原图 ~740KB，20 张全下就是十几 MB，滚到视口再取
    var shot = img
      ? '<div class="shot hasimg" data-shot="' + r.id + '"><img src="' + esc(img) +
        '" loading="lazy" decoding="async" alt=""></div>'
      : '<div class="shot">' + NO_IMG_SVG + '</div>';

    // 一行信息：镜架 + 动作 + 时长（都是单条记录自带的真字段）
    var bits = [];
    if (r.frameName) bits.push(esc(r.frameName));
    if (r.action) bits.push(esc(ACTION_CN[r.action] || r.action));
    if (r.durationSec != null && Number(r.durationSec) > 0) bits.push(esc(F.dur(r.durationSec)));
    var fr = bits.length ? bits.join(' · ') : '未记录镜架';

    var src = kindOf(r);
    if (r.guideName) src += ' · 导购 ' + r.guideName;
    // 没有会员档案 = 开不了单，在副行直接讲清楚（否则店员点「开单」是无处可去）
    if (r.customerId == null) src += ' · 未建档';

    var ops;
    if (r.unassigned) {
      ops = '<span class="tag seal"><i></i>未归属</span>' +
        '<button class="btn ghost" data-claim="' + r.id + '">认领</button>' +
        (r.customerId != null
          ? '<button class="btn" data-go="order" data-mid="' + r.customerId +
            '" data-cust="' + esc(nameOf(r)) + '">开单</button>'
          : '');
    } else {
      ops = '<span class="tag jade"><i></i>' + (r.guideName ? esc(r.guideName) + ' 名下' : '已归属') + '</span>' +
        (r.customerId != null
          ? '<button class="btn" data-go="order" data-mid="' + r.customerId +
            '" data-cust="' + esc(nameOf(r)) + '">开单</button>'
          : '<span class="tag ghost"><i></i>未建档</span>');
    }

    return '<div class="tcard">' + shot +
      '<div class="info">' +
        '<div class="h"><b>' + esc(nameOf(r)) + '</b>' +
          '<span class="ago">' + esc(F.ago(r.createdAt)) + '</span></div>' +
        '<div class="fr">' + fr + '</div>' +
        '<div class="mt">' + esc(src) + '</div>' +
        '<div class="ops">' + ops + '</div>' +
      '</div></div>';
  }

  function moreBtnHtml() {
    return '<div class="t-acts" style="margin-top:10px">' +
      '<button class="btn ghost block" data-tymore>加载更多（已显示 ' +
      state.list.length + ' / ' + state.total + ' 条）</button></div>';
  }

  function emptyHtml() {
    return '<div class="mempty">' +
      (state.unassigned ? '没有未归属的试戴记录' : '本店还没有试戴记录') +
      '<br><span>' + (state.unassigned ? '点右上「看全部」回到全部记录' : '顾客在试戴舱试戴后会自动落记录') +
      '</span></div>';
  }

  /* 列表永远整块重绘（state.list 是唯一真相）。
     不做 insertAdjacentHTML 追加：整个列表也就几十条，重绘成本可忽略，
     换来的是「渲染结果 = 状态」这一条可测的不变式，不用在 DOM 上做增删。 */
  function renderList() {
    var box = el('tyList');
    if (!box) return;
    if (!state.list.length) { box.innerHTML = emptyHtml(); return; }
    var hasMore = state.list.length < state.total;
    box.innerHTML = state.list.map(cardHtml).join('') + (hasMore ? moreBtnHtml() : '');
  }

  function paintTop() {
    var st = state.stats || {};
    var t = el('tyToday');
    if (t) t.innerHTML = (st.today == null ? '—' : st.today) + '<small>次</small>';
    var sub = el('tySub');
    if (sub) {
      sub.textContent = '近 7 日 ' + (st.week7 == null ? '—' : st.week7) + ' 次 · 未归属 ' +
        (st.unassigned == null ? '—' : st.unassigned) + ' 条';
    }
    var un = el('tyUnN');
    if (un) un.textContent = st.unassigned == null ? '—' : String(st.unassigned);
    var fa = el('tyFilterAct');
    if (fa) fa.textContent = state.unassigned ? '看全部' : '只看未归属';
  }

  function renderNote() {
    var n = el('tyNote');
    if (!n) return;
    n.innerHTML = '「未归属」= 记录还没挂到任何导购，认领后归入你的业绩。' +
      '没有导购档案也不拦你：认领时会自动建档（默认无改价/设备权限，调权限到电脑端）。' +
      '试戴记录表<b>没有「是否已开单」字段</b>，所以这里不显示「已转化」——' +
      '成交与否请看单据页。面部数据不上手机屏。';
  }

  function load(append) {
    if (state.loading) return;
    var seq = ++state.seq;
    state.loading = true;
    if (!append) {
      state.page = 0;
      state.list = [];
      var box = el('tyList');
      if (box) box.innerHTML = '<div class="mempty">加载中…</div>';
    }
    AppApi.tryonRecords({
      unassignedOnly: state.unassigned ? 'true' : '',
      page: state.page,
      size: SIZE
    }).then(function (r) {
      if (seq !== state.seq) return;       // 快速切筛选：丢弃过期响应
      state.loading = false;
      if (!r || !r.success) {
        var b = el('tyList');
        if (b) b.innerHTML = '<div class="mempty">' + esc((r && r.message) || '加载失败') +
          '<br><span>稍后重试</span></div>';
        return;
      }
      state.stats = r.stats || null;
      state.total = r.total == null ? 0 : Number(r.total);
      var page = r.list || [];
      state.list = append ? state.list.concat(page) : page;
      // 用服务端回传的实际页码推进（size 可能被夹紧到 500，本地自增会漏页）
      state.page = (r.page == null ? state.page : Number(r.page)) + 1;
      renderList();
      paintTop();
      renderNote();
      state.loaded = true;
    }).catch(function () {
      if (seq !== state.seq) return;
      state.loading = false;
      var b = el('tyList');
      if (b) b.innerHTML = '<div class="mempty">网络异常<br><span>稍后重试</span></div>';
    });
  }

  /* ---------- 记录统计 tab ----------
   * 只放接口真能给的数：今日 / 近 7 日 / 未归属 / 记录总数。
   * 不做按天柱状图、不做框型分布、不做成单转化 —— 前者要后端聚合接口，
   * 后两者连字段都没有（见文件头）。
   */
  function renderStat() {
    var pane = el('tyPane');
    if (!pane) return;
    var st = state.stats || {};
    function cell(v, label) {
      return '<div class="cell"><b>' + (v == null ? '—' : v) + '</b><span>' + label + '</span></div>';
    }
    pane.innerHTML =
      '<div class="grp"><b>试戴记录</b><em>服务端按门店统计</em></div>' +
      '<div class="tygrid">' +
        cell(st.today, '今日') +
        cell(st.week7, '近 7 日') +
        cell(st.unassigned, '未归属') +
      '</div>' +
      '<div class="block"><div class="kv"><span class="k">本店记录总数</span>' +
        '<span class="v mono">' + (state.total || 0) + ' 条</span></div>' +
        '<div class="kv"><span class="k">当前筛选</span><span class="v">' +
        (state.unassigned ? '只看未归属' : '全部记录') + '</span></div></div>' +
      '<div class="gap"><div class="hh"><b>哪些数没给，为什么</b>' +
        '<span class="tag ghost"><i></i>照实</span></div>' +
        '<p><b>成单 / 转化率</b>：<code>lc_tryon_record</code> 没有 converted 列，也没有回写订单号。' +
        '试了有没有买，只能拿顾客和时间去订单表另对，属推算不是字段，App 端不给。<br>' +
        '<b>按天趋势、框型分布</b>：要后端出聚合接口。前端自己一页页翻着算，' +
        '门店记录攒到几百上千条后只能覆盖前面那些，图越看越像真的、数却悄悄偏 —— ' +
        '这种「看起来真」的失真比直接不给更糟。<br>' +
        '<b>屏保媒体、脸型推荐</b>：数据表有（<code>lc_tryon_media</code> / ' +
        '<code>lc_face_recommend</code>），但只有 PC 后台的 Session 接口，App token 调不通，' +
        '所以这两个 tab 先不出现。</p></div>';
  }

  /* ---------- tab 切换 ---------- */

  function renderTab() {
    var main = el('tyPaneMain');
    var pane = el('tyPane');
    if (!main || !pane) return;
    var isMain = state.tab === 'cust';
    main.hidden = !isMain;
    pane.hidden = isMain;
    var bs = document.querySelectorAll('#tyTab button');
    for (var i = 0; i < bs.length; i++) {
      bs[i].classList.toggle('on', bs[i].getAttribute('data-tyt') === state.tab);
    }
    var ttl = el('tyTitle');
    if (ttl) ttl.textContent = isMain ? '试戴顾客' : '试戴记录统计';
    var fa = el('tyFilterAct');
    if (fa) fa.style.display = isMain ? '' : 'none';
    if (isMain) {
      pane.innerHTML = '';
    } else {
      if (!state.loaded) load(false);   // 直接进统计 tab 也要先把数拉回来
      renderStat();
    }
  }

  /* ---------- 拍照弹层 ---------- */

  function openShot(id) {
    var r = null;
    for (var i = 0; i < state.list.length; i++) {
      if (String(state.list[i].id) === String(id)) { r = state.list[i]; break; }
    }
    if (!r) return;
    var ov = el('shotOv');
    if (!ov) return;
    var img = el('shotImg');
    var src = imgOf(r);
    if (img && src) img.setAttribute('src', src);
    var n = el('shotName'); if (n) n.textContent = nameOf(r);
    var c = el('shotCap');
    if (c) {
      var parts = [kindOf(r), F.ago(r.createdAt)];
      if (r.frameName) parts.push(r.frameName);
      c.textContent = parts.join(' · ');
    }
    var ord = el('shotOrder');
    if (ord) {
      if (r.customerId != null) {
        ord.setAttribute('data-go', 'order');
        ord.setAttribute('data-mid', String(r.customerId));
        ord.setAttribute('data-cust', nameOf(r));
        ord.textContent = '去开单';
      } else {
        // 没会员档案就没法开单：不挂 data-go，避免点了跳空页
        ord.removeAttribute('data-go');
        ord.removeAttribute('data-mid');
        ord.setAttribute('data-noorder', '1');
        ord.textContent = '未建档，无法开单';
      }
    }
    ov.style.display = '';
  }

  function closeShot() {
    var ov = el('shotOv');
    if (ov) ov.style.display = 'none';
  }

  /* ---------- 认领 ---------- */

  /* 2026-11-16（P1-4）：认领失败原因是「没有导购档案」时，一键建档后自动重试。
   *
   * 原来 125 条未归属记录的业绩链路断在这：/tryon/claim 按 lc_guide_profile.staff_id 校验，
   * 店长/店员没建过档案，点「认领」只得到一句「你还没有导购档案，无法认领业绩」，
   * 而 App 里没有任何能建档的入口。
   *
   * 不弹中间确认：用户点「认领」的意图已经明确（业绩归自己名下），
   * 再弹一层「要不要建档」是打断。建档是幂等的（已有档案不重复建），
   * toast 里说明发生了什么。档案默认无改价/设备权限，权限调整仍在电脑端。 */
  function claim(id, btn) {
    if (!id || btn.getAttribute('data-busy')) return;
    btn.setAttribute('data-busy', '1');
    btn.textContent = '认领中…';
    AppApi.claimTryon(id).then(function (r) {
      if (r && r.success) {
        btn.removeAttribute('data-busy');
        if (typeof AppToast === 'function') AppToast(r.message || '已认领');
        load(false);       // 重新拉：认领后该条会从「只看未归属」里消失
        return;
      }
      var msg = (r && r.message) || '认领失败';
      if (msg.indexOf('导购档案') >= 0) {
        AppApi.createGuideProfile().then(function (g) {
          if (!g || !g.success) {
            btn.removeAttribute('data-busy');
            btn.textContent = '认领';
            if (typeof AppToast === 'function') AppToast((g && g.message) || '建档失败，请在电脑端建立导购档案');
            return;
          }
          if (typeof AppToast === 'function') AppToast(g.message || '已建立导购档案');
          AppApi.claimTryon(id).then(function (r2) {
            btn.removeAttribute('data-busy');
            if (r2 && r2.success) {
              if (typeof AppToast === 'function') AppToast(r2.message || '已认领');
              load(false);
            } else {
              btn.textContent = '认领';
              if (typeof AppToast === 'function') AppToast((r2 && r2.message) || '认领失败');
            }
          }).catch(function () {
            btn.removeAttribute('data-busy');
            btn.textContent = '认领';
            if (typeof AppToast === 'function') AppToast('网络异常，认领失败，稍后再试');
          });
        }).catch(function () {
          btn.removeAttribute('data-busy');
          btn.textContent = '认领';
          if (typeof AppToast === 'function') AppToast('网络异常，建档失败，稍后再试');
        });
        return;
      }
      btn.removeAttribute('data-busy');
      btn.textContent = '认领';
      if (typeof AppToast === 'function') AppToast(msg);
    }).catch(function () {
      btn.removeAttribute('data-busy');
      btn.textContent = '认领';
      if (typeof AppToast === 'function') AppToast('网络异常，认领失败');
    });
  }

  /* ---------- 事件 ---------- */

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;

    var tabBtn = t.closest('button[data-tyt]');
    if (tabBtn) {
      var k = tabBtn.getAttribute('data-tyt');
      if (k !== 'cust' && k !== 'stat') return;   // media/face 已隐藏，防御性忽略
      state.tab = k;
      renderTab();
      return;
    }

    if (t.closest('[data-shot]')) {
      openShot(t.closest('[data-shot]').getAttribute('data-shot'));
      return;
    }
    if (t.closest('[data-shotclose]')) { closeShot(); return; }

    var cl = t.closest('[data-claim]');
    if (cl) { claim(cl.getAttribute('data-claim'), cl); return; }

    if (t.closest('[data-tymore]')) { load(true); return; }

    if (t.closest('#tyFilterAct')) {
      state.unassigned = !state.unassigned;
      load(false);
      return;
    }
  });

  // 进屏才拉数据：home 页是默认落地页，一打开就打试戴接口没必要
  document.addEventListener('screen:enter', function (e) {
    if (e && e.detail && e.detail.id === 'tryon' && !state.loaded) load(false);
  });

  /* ---------- 启动 ---------- */

  // 无 App 接口的两个 tab 隐藏（恢复条件：后端出 App 端 tryon-media / face-recommend 端点）
  var tabBtns = document.querySelectorAll('#tyTab button');
  for (var ti = 0; ti < tabBtns.length; ti++) {
    var k = tabBtns[ti].getAttribute('data-tyt');
    if (k === 'media' || k === 'face') tabBtns[ti].style.display = 'none';
  }

  // 首屏就是试戴（深链 #s-tryon 落地）时，screen:enter 已在脚本加载前广播过，这里补一次
  var scr = el('s-tryon');
  if (scr && scr.classList && scr.classList.contains('on')) load(false);
})();
