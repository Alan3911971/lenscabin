// screens.js —— App 物理页导航壳（由 _tools/split_app_pages.py 生成，勿手改；
// 屏归属真源 _app_v2/_nav_map.json，改归属改 gen_nav_map.py 重跑两份）
(function () {
  var NAV_SCREENS = {"s-agenttask": {"page": "ai.html", "tab": "ai"}, "s-ai": {"page": "ai.html", "tab": "ai"}, "s-aiconf": {"page": "ai.html", "tab": "ai"}, "s-aierp": {"page": "goods.html", "tab": "goods"}, "s-aimember": {"page": "ai.html", "tab": "ai"}, "s-aipick": {"page": "ai.html", "tab": "ai"}, "s-airoster": {"page": "ai.html", "tab": "ai"}, "s-all": {"page": "biz.html", "tab": "biz"}, "s-bills": {"page": "biz.html", "tab": "biz"}, "s-biz": {"page": "biz.html", "tab": "biz"}, "s-bizana": {"page": "biz.html", "tab": "biz"}, "s-box": {"page": "biz.html", "tab": "biz"}, "s-boxdraw": {"page": "biz.html", "tab": "biz"}, "s-cact": {"page": "c-*.html", "tab": "c"}, "s-cash": {"page": "biz.html", "tab": "biz"}, "s-cgroup": {"page": "c-*.html", "tab": "c"}, "s-charge": {"page": "biz.html", "tab": "biz"}, "s-chat": {"page": "ai.html", "tab": "ai"}, "s-corder": {"page": "c-*.html", "tab": "c"}, "s-coupon": {"page": "biz.html", "tab": "biz"}, "s-cpaid": {"page": "c-*.html", "tab": "c"}, "s-deco": {"page": "biz.html", "tab": "biz"}, "s-detail": {"page": "orders.html", "tab": "orders"}, "s-discount": {"page": "biz.html", "tab": "biz"}, "s-erp": {"page": "goods.html", "tab": "goods"}, "s-erpnew": {"page": "goods.html", "tab": "goods"}, "s-fin": {"page": "biz.html", "tab": "biz"}, "s-gate": {"page": "orders.html", "tab": "orders"}, "s-goods": {"page": "goods.html", "tab": "goods"}, "s-groupbuy": {"page": "biz.html", "tab": "biz"}, "s-home": {"page": "home.html", "tab": "home"}, "s-me": {"page": "home.html", "tab": "home"}, "s-member": {"page": "home.html", "tab": "home"}, "s-members": {"page": "home.html", "tab": "home"}, "s-mkt": {"page": "biz.html", "tab": "biz"}, "s-mktaudit": {"page": "biz.html", "tab": "biz"}, "s-mktbuy": {"page": "biz.html", "tab": "biz"}, "s-mktc": {"page": "biz.html", "tab": "biz"}, "s-mktflow": {"page": "biz.html", "tab": "biz"}, "s-mktgap": {"page": "biz.html", "tab": "biz"}, "s-mktnew": {"page": "biz.html", "tab": "biz"}, "s-mktpub": {"page": "biz.html", "tab": "biz"}, "s-monitor": {"page": "ai.html", "tab": "ai"}, "s-order": {"page": "home.html", "tab": "home"}, "s-orders": {"page": "orders.html", "tab": "orders"}, "s-paylist": {"page": "biz.html", "tab": "biz"}, "s-pipe": {"page": "orders.html", "tab": "orders"}, "s-pipenew": {"page": "orders.html", "tab": "orders"}, "s-pipeone": {"page": "orders.html", "tab": "orders"}, "s-pricezone": {"page": "biz.html", "tab": "biz"}, "s-publish": {"page": "home.html", "tab": "home"}, "s-rec": {"page": "biz.html", "tab": "biz"}, "s-recdetail": {"page": "biz.html", "tab": "biz"}, "s-revcust": {"page": "biz.html", "tab": "biz"}, "s-revdetail": {"page": "biz.html", "tab": "biz"}, "s-scan": {"page": "goods.html", "tab": "goods"}, "s-scanx": {"page": "home.html", "tab": "home"}, "s-seckill": {"page": "biz.html", "tab": "biz"}, "s-staff": {"page": "home.html", "tab": "home"}, "s-sys": {"page": "home.html", "tab": "home"}, "s-techop": {"page": "ai.html", "tab": "ai"}, "s-tryon": {"page": "home.html", "tab": "home"}, "s-wxagent": {"page": "ai.html", "tab": "ai"}, "s-wxwork": {"page": "ai.html", "tab": "ai"}};
  var PAGE = (location.pathname.split('/').pop() || 'home.html').toLowerCase();
  var DEFAULT = window.__APP_DEFAULT__ || null;
  var EXTRA = ["data-seg", "data-ertab", "data-mktt", "data-zt", "data-sft", "data-syt", "data-bnat", "data-tab", "data-mid", "data-cust", "data-msg", "data-cid", "data-kind", "data-rid", "data-doc"];

  /* 跨页跳转出口：优先 AppGo（app-core.js 提供，自动加 ?v= 时间戳，
     避开 WebView 缓存旧版页面的坑）；页面没加载 app-core 时退回 location.href */
  function jump(url) {
    if (typeof AppGo === 'function') AppGo(url);
    else location.href = url;
  }

  function entry(id) { return NAV_SCREENS['s-' + id]; }
  function pageOf(id) {
    var e = entry(id);
    if (!e) return null;
    if (e.tab === 'c') return id + '.html';   // C 端承接：一屏一页
    return e.page;
  }
  function tabOf(id) { var e = entry(id); return e ? e.tab : null; }

  function paramsFrom(el) {
    var p = {};
    if (!el) return p;
    EXTRA.forEach(function (a) {
      var v = el.getAttribute(a);
      if (v) p[a.slice(5)] = v;
    });
    return p;
  }
  function hashFor(id, params) {
    var h = '#s-' + id, qs = [];
    Object.keys(params || {}).forEach(function (k) {
      qs.push(k + '=' + encodeURIComponent(params[k]));
    });
    return qs.length ? h + '&' + qs.join('&') : h;
  }

  function activate(id, params, push) {
    var target = document.getElementById('s-' + id);
    if (!target) return false;
    var screens = document.querySelectorAll('.screen');
    for (var i = 0; i < screens.length; i++) screens[i].classList.remove('on');
    target.classList.add('on');
    var t = tabOf(id);
    var btns = document.querySelectorAll('#tabbar button');
    for (var j = 0; j < btns.length; j++) {
      var go = btns[j].getAttribute('data-go');
      btns[j].classList.toggle('on', go === (t === 'ai' ? 'aipick' : t));
    }
    window.__screenParams = params || {};   // 供后续屏内脚本读段位/tab 参数
    window.__screenId = id;
    // 广播进屏事件：页内脚本靠这个在「切换到本屏」时渲染自己的内容
    // （历史做法是各脚本自己抓点击，深链/返回时抓不到 → 空白屏）
    try {
      if (typeof CustomEvent === 'function' && typeof document.dispatchEvent === 'function') {
        document.dispatchEvent(new CustomEvent('screen:enter', {
          detail: { id: id, params: params || {} }
        }));
      }
    } catch (e) { /* 老 WebView 没有 CustomEvent：忽略，不影响导航 */ }
    if (push) history.pushState({ s: id, p: params || {} }, '', hashFor(id, params));
    window.scrollTo(0, 0);
    return true;
  }

  function parseHash() {
    var h = location.hash;
    if (!h || h.indexOf('#s-') !== 0) return null;
    var parts = h.slice(3).split('&');
    var id = parts.shift();
    var params = {};
    parts.forEach(function (p) {
      var kv = p.split('=');
      if (kv[0]) params[kv[0]] = decodeURIComponent(kv[1] || '');
    });
    return { id: id, params: params };
  }

  document.addEventListener('click', function (e) {
    var back = e.target.closest ? e.target.closest('button[data-back]') : null;
    if (back) { e.preventDefault(); history.back(); return; }
    var el = e.target.closest ? e.target.closest('[data-go]') : null;
    if (!el) return;
    var id = el.getAttribute('data-go');
    if (!id) return;
    var page = pageOf(id);
    if (page === null) { console.warn('[screens] 未登记的屏:', id); return; }
    e.preventDefault();
    var params = paramsFrom(el);
    if (page === PAGE) {
      if (!activate(id, params, true)) {
        jump(page + hashFor(id, params));  // 同页但屏缺失，兜底带参刷新
      }
    } else {
      jump(page + hashFor(id, params));
    }
  });

  /* 未接入模块的死按钮兜底（2026-11-13）
     部分按钮（data-act / data-co 命中下方固定 WIP 集合）对应的功能尚未接入线上，
     点击时只提示「功能开发中」，绝不弹假数据 / 假刷新 / 假对账。
     兜底层放在 screens.js：它是全页通用壳（含 c-* 顾客端页，它们只引 screens.js、
     不引 app-core.js），所以这里必须能独立工作。AppToast 优先用 app-core 挂的全局，
     没有（c-* 页）就临时建一个同款 #toast。集合固定，新增占位按钮请同步维护这里。 */
  var WIP = {
    'mf-rule': 1,       // biz.html · s-mktflow 规则模式
    'co-share': 1,     // 分享（cgroup / cpaid / cact）
    'co-solo': 1,      // 单独买（cgroup / cpaid / cact）
    'co-shop': 1,      // 去小店 / 店铺（cact 等）
    'order|FLASH': 1,  // cact/cgroup/corder/cpaid 秒杀下单
    'order|GROUP': 1,  // cact/cgroup/corder/cpaid 拼团下单
    'pay': 1,          // 发起支付
    'again': 1         // 再来一单
  };
  function wipToast(m) {
    if (typeof AppToast === 'function') { AppToast(m); return; }
    var t = document.getElementById('toast');
    if (!t) { t = document.createElement('div'); t.id = 'toast'; t.className = 'toast'; document.body.appendChild(t); }
    t.textContent = m; t.style.display = 'block'; t.classList.add('on');
    if (t._tm) clearTimeout(t._tm);
    t._tm = setTimeout(function () { t.classList.remove('on'); t.style.display = 'none'; }, 2200);
  }
  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var el = t.closest('[data-act],[data-co],[data-mknew]');
    if (!el) return;
    if (el.hasAttribute('data-mknew')) {   // 秒杀/拼团「＋新建」等营销新建按钮：尚未接入线上
      e.preventDefault();
      wipToast('功能开发中，敬请期待');
      return;
    }
    var key = el.getAttribute('data-act') || el.getAttribute('data-co');
    if (key && WIP[key]) {
      e.preventDefault();
      wipToast('功能开发中，敬请期待');
    }
  });


  window.addEventListener('popstate', function () {
    var h = parseHash();
    if (h) activate(h.id, h.params, false);
  });

  var h0 = parseHash();
  var id0 = (h0 && document.getElementById('s-' + h0.id)) ? h0.id : DEFAULT;
  if (id0 && document.getElementById('s-' + id0)) activate(id0, h0 ? h0.params : {}, false);
})();
