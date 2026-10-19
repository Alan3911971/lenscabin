/* =====================================================================
   店员端 App v2 · 公共 JS
   2026-10-17  API 封装 + 格式化 + 空值处理
   ===================================================================== */
(function (global) {
  'use strict';

  // ---------- 配置 ----------
  // 接口基址：同域部署时用空串（相对路径）；套壳后改成 API 域名
  var API_BASE = global.APP_API_BASE || '';
  var TOKEN_KEY = 'lc_app_token';

  // ---------- token ----------
  var Token = {
    get: function () {
      try { return localStorage.getItem(TOKEN_KEY) || ''; } catch (e) { return ''; }
    },
    set: function (t) {
      try { localStorage.setItem(TOKEN_KEY, t); } catch (e) { /* 隐私模式忽略 */ }
    },
    clear: function () {
      try { localStorage.removeItem(TOKEN_KEY); } catch (e) { /* ignore */ }
    }
  };

  // ---------- 请求 ----------
  /**
   * 调接口。统一处理 401（token 失效 → 清 token + 跳登录）。
   * @param {string} path  以 /merchant/api/app 开头的路径
   * @param {object} opts {method, body, query}
   * @returns {Promise<object>} 永远是 JSON；失败时 {success:false, message}
   */
  function request(path, opts) {
    opts = opts || {};
    var url = API_BASE + path;
    if (opts.query) {
      var qs = [];
      Object.keys(opts.query).forEach(function (k) {
        var v = opts.query[k];
        if (v !== undefined && v !== null && v !== '') qs.push(encodeURIComponent(k) + '=' + encodeURIComponent(v));
      });
      if (qs.length) url += (url.indexOf('?') >= 0 ? '&' : '?') + qs.join('&');
    }
    var headers = { 'Accept': 'application/json' };
    var token = Token.get();
    if (token) headers['Authorization'] = 'Bearer ' + token;
    var init = { method: opts.method || 'GET', headers: headers };
    if (opts.body !== undefined) {
      headers['Content-Type'] = 'application/json';
      init.body = JSON.stringify(opts.body);
    }
    return fetch(url, init).then(function (res) {
      if (res.status === 401) {
        Token.clear();
        if (global.AppAuth && global.AppAuth.onUnauthorized) global.AppAuth.onUnauthorized();
        return { success: false, code: 401, message: '登录已过期，请重新登录' };
      }
      return res.text().then(function (txt) {
        if (!txt) return { success: res.ok, message: res.ok ? '' : ('HTTP ' + res.status) };
        try {
          return JSON.parse(txt);
        } catch (e) {
          // 后端返回了 HTML（常见于登录页），如实报错而不是吞掉
          return { success: false, message: '接口返回的不是 JSON（HTTP ' + res.status + '）' };
        }
      });
    }).catch(function (e) {
      return { success: false, message: '网络异常：' + (e && e.message ? e.message : '未知错误') };
    });
  }

  /**
   * 图片上传（chat 页拍照/相册用）。
   * 先把图转成 dataURL 发给后端 —— 后端返回的是 URL 字符串字段，
   * 将来若接对象存储只需换这一处，前端不用动。
   * 上传失败/非图片一律走 reject 语义，最终返回 {success:false,message}
   */
  function uploadWithImage(path, file) {
    if (!file) return Promise.resolve({ success: false, message: '没有选择文件' });
    if (!/^image\//.test(file.type || '')) {
      return Promise.resolve({ success: false, message: '只支持图片文件（当前：' + (file.type || '未知') + '）' });
    }
    var reader = new FileReader();
    return new Promise(function (resolve) {
      reader.onload = function () {
        var headers = { 'Content-Type': 'application/json' };
        var token = Token.get();
        if (token) headers['Authorization'] = 'Bearer ' + token;
        fetch(API_BASE + path, {
          method: 'POST', headers: headers,
          body: JSON.stringify({ imageUrl: reader.result, imageName: file.name })
        }).then(function (res) { return res.text(); })
          .then(function (txt) {
            try { resolve(JSON.parse(txt)); }
            catch (e) { resolve({ success: false, message: '接口返回的不是 JSON' }); }
          })
          .catch(function (e) { resolve({ success: false, message: '上传失败：' + (e && e.message ? e.message : '未知错误') }); });
      };
      reader.onerror = function () { resolve({ success: false, message: '读取图片失败' }); };
      reader.readAsDataURL(file);
    });
  }

  var API = {
    // 鉴权
    login: function (username, password) {
      return request('/merchant/api/app/login', { method: 'POST', body: { username: username, password: password } });
    },
    // 修改自己的密码（2026-10-19 新增，配合 change-password.html）
    changePassword: function (body) {
      return request('/merchant/api/app/password', { method: 'POST', body: body });
    },
    // 只读
    todo: function () { return request('/merchant/api/app/todo'); },
    orders: function (q) { return request('/merchant/api/app/orders', { query: q || {} }); },
    tryonRecords: function (q) { return request('/merchant/api/app/tryon-records', { query: q || {} }); },
    customer: function (id) { return request('/merchant/api/app/customers/' + id); },
    processing: function (q) { return request('/merchant/api/app/processing', { query: q || {} }); },
    refunds: function (q) { return request('/merchant/api/app/refunds', { query: q || {} }); },
    staff: function () { return request('/merchant/api/app/staff'); },
    my: function () { return request('/merchant/api/app/my'); },
    expressCompanies: function () { return request('/merchant/api/app/express-companies'); },
    // AI 开单（chat 页用）
    aiDrafts: function (limit) { return request('/merchant/api/app/ai/drafts', { query: { limit: limit || 5 } }); },
    aiRecognize: function (file) { return uploadWithImage('/merchant/api/app/ai/recognize', file); },
    aiSendText: function (text) { return request('/merchant/api/app/ai/text', { method: 'POST', body: { text: text } }); },
    aiConfirm: function (draftId) { return request('/merchant/api/app/ai/confirm', { method: 'POST', body: { draftId: draftId } }); },
    // 297 裂变提现（2026-10-18）
    fissionWithdraws: function (q) { return request('/merchant/api/app/fission/withdraws', { query: q || {} }); },
    fissionWithdraw: function (id) { return request('/merchant/api/app/fission/withdraws/' + id); },
    fissionPay: function (id, data) { return request('/merchant/api/app/fission/withdraws/' + id + '/pay', { method: 'POST', body: data || {} }); },
    fissionReject: function (id, remark) { return request('/merchant/api/app/fission/withdraws/' + id + '/reject', { method: 'POST', body: { remark: remark } }); },
    // 商品现场建档（2026-10-18）
    quickCreateProduct: function (data) { return request('/merchant/api/app/products/quick-create', { method: 'POST', body: data }); },
    productCreateLogs: function (size) { return request('/merchant/api/app/products/create-logs', { query: { size: size || 30 } }); },
    // 写
    createOrder: function (data) { return request('/merchant/api/app/orders', { method: 'POST', body: data }); },
    ship: function (data) { return request('/merchant/api/app/ship', { method: 'POST', body: data }); },
    auditRefund: function (data) { return request('/merchant/api/app/refund/audit', { method: 'POST', body: data }); },
    assignProcessor: function (data) { return request('/merchant/api/app/processing/assign', { method: 'POST', body: data }); },
    outsource: function (data) { return request('/merchant/api/app/outsource', { method: 'POST', body: data }); },
    processParams: function (data) { return request('/merchant/api/app/processing/params', { method: 'POST', body: data }); },
    // 商品搜索（App 专用接口：后台那几个走 session 登录态，App 用 token 拿不到）
    products: function (kw) { return request('/merchant/api/app/products', { query: { keyword: kw } }); },
    // 顾客查询（2026-10-19：参数从 phone 改 keyword，后端现在姓名/手机号都能搜）
    // kw 传空字符串时，后端返回本店最近到店顾客（而不是空列表）
    searchMember: function (kw) { return request('/merchant/api/app/members', { query: { keyword: kw || '' } }); },
    // 试戴记录认领/分配
    //
    // 2026-10-18 修正：原来调的是后台 /merchant/guide-orders/claim-tryon，
    // 那是 **session 接口**，App 走 token 鉴权调不通（生产实测认领接口返 500）。
    // 改调 App 专用接口，归因规则与后台完全一致。
    claimTryon: function (id, guideId) {
      var b = { tryonRecordId: id };
      if (guideId) b.guideId = guideId;
      return request('/merchant/api/app/tryon/claim', { method: 'POST', body: b });
    },
    unassignedCount: function () { return request('/merchant/api/app/tryon-unassigned-count'); }
  };

  // ---------- 格式化 ----------
  var Fmt = {
    /** 金额：null/undefined → null（前端显示「—」），不给 0 冒充 */
    money: function (v) {
      if (v === null || v === undefined || v === '') return null;
      var n = Number(v);
      if (isNaN(n)) return null;
      return '¥' + n.toFixed(2);
    },
    /** 金额（带 0 显示）—— 仅用于明确知道是 0 的场景 */
    money0: function (v) {
      var m = Fmt.money(v);
      return m === null ? '¥0.00' : m;
    },
    /** 空值占位：null/undefined/'' → '—' */
    dash: function (v) {
      if (v === null || v === undefined || v === '') return '—';
      return v;
    },
    /** 手机号脱敏 */
    phone: function (v) {
      if (!v) return '—';
      var s = String(v);
      if (s.length < 7) return s;
      return s.substring(0, 3) + '****' + s.substring(s.length - 4);
    },
    /** 相对时间：now - t */
    ago: function (iso) {
      if (!iso) return '—';
      var t = new Date(String(iso).replace(' ', 'T'));
      if (isNaN(t.getTime())) return '—';
      var ms = Date.now() - t.getTime();
      if (ms < 0) return '刚刚';
      var min = Math.floor(ms / 60000);
      if (min < 1) return '刚刚';
      if (min < 60) return min + ' 分钟前';
      var h = Math.floor(min / 60);
      if (h < 24) return h + ' 小时前';
      var d = Math.floor(h / 24);
      if (d < 30) return d + ' 天前';
      return t.getFullYear() + '-' + pad(t.getMonth() + 1) + '-' + pad(t.getDate());
    },
    /** 时长秒 → 4分12秒 */
    dur: function (sec) {
      if (sec === null || sec === undefined) return '—';
      var s = Number(sec);
      if (isNaN(s)) return '—';
      var m = Math.floor(s / 60), r = s % 60;
      return m + '分' + pad(r) + '秒';
    },
    /** 订单状态 → 中文（只认后台真实枚举） */
    orderStatus: function (s) {
      var map = {
        PENDING: '待支付', CREATED: '待支付', PAID: '已支付',
        PENDING_PROCESS: '待加工', PROCESSING: '加工中', PENDING_DELIVERY: '待交付',
        COMPLETED: '已完成', REFUNDED: '已退款', CANCELLED: '已取消', SHIPPED: '已发货'
      };
      return map[s] || s || '—';
    },
    /** 加工状态 → 中文 */
    procStatus: function (s) {
      var map = {
        PRESCRIPTION_PENDING: '待确认处方', PENDING: '待加工', PROCESSING: '加工中',
        QC: '质检完成', READY: '待取货', SHIPPED: '已发货'
      };
      if (!s) return '—';
      return map[s] || ('其他(' + s + ')');
    },
    /** 售后类型 → 中文（后台 6 个真实枚举） */
    afterSale: function (s) {
      var map = {
        ONLY_REFUND: '仅退款', RETURN_REFUND: '退货退款', REMAKE: '度数重配',
        REPAIR: '镜框维修', LENS_CHANGE: '镜片更换', CARE: '售后保养'
      };
      return map[s] || '常规售后';
    },
    /** 售后状态 → 中文 */
    refundStatus: function (s) {
      var map = {
        SUBMITTED: '待审核', APPROVED: '待退货', RETURN_SHIPPED: '退货中',
        COMPLETED: '已完成', REJECTED: '已驳回'
      };
      return map[s] || s || '—';
    },
    /** 处理方向 → 中文 */
    refundType: function (s) {
      var map = { RETURN: '退货退款', EXCHANGE: '换货', REFUND: '仅退款' };
      return map[s] || s || '—';
    },
    /** 处方单眼显示：球镜/柱镜/轴位 */
    rxEye: function (sph, cyl, axis) {
      var parts = [];
      parts.push(sph === null || sph === undefined ? '—' : Number(sph).toFixed(2));
      parts.push(cyl === null || cyl === undefined ? '—' : Number(cyl).toFixed(2));
      parts.push(axis === null || axis === undefined ? '—' : axis);
      return parts.join(' / ');
    },
    /** 拼 class 的小工具 */
    cls: function () {
      var a = [];
      for (var i = 0; i < arguments.length; i++) if (arguments[i]) a.push(arguments[i]);
      return a.join(' ');
    },
    /** 转义 HTML（商品名/地址等来自数据库，必须转义） */
    esc: function (s) {
      if (s === null || s === undefined) return '';
      return String(s).replace(/[&<>"']/g, function (c) {
        return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
      });
    }
  };

  function pad(n) { return n < 10 ? '0' + n : '' + n; }

  // ---------- toast ----------
  function toast(msg, ms) {
    var el = document.getElementById('toast');
    if (!el) {
      el = document.createElement('div');
      el.id = 'toast';
      el.className = 'toast';
      document.body.appendChild(el);
    }
    el.textContent = msg;
    el.style.display = 'block';
    if (el._tm) clearTimeout(el._tm);
    el._tm = setTimeout(function () { el.style.display = 'none'; }, ms || 2200);
  }

  // ---------- 空态渲染 ----------
  function renderEmpty(box, icon, title, sub) {
    if (!box) return;
    box.innerHTML = '<div class="empty"><span class="ic">' + icon + '</span><b>' + Fmt.esc(title) + '</b>' +
      (sub ? '<div class="sub">' + Fmt.esc(sub) + '</div>' : '') + '</div>';
  }

  // ---------- 图标库（SVG path，供 emoji 替换层与页面共用） ----------
  // 全部 24x24viewBox、stroke 用 currentColor，跟随文字颜色。
  var Icons = {
    P: {
      box:     '<path d="M3 7.5 12 3l9 4.5v9L12 21l-9-4.5v-9Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><path d="m3 7.5 9 4.5 9-4.5M12 12v9" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>',
      glass:   '<circle cx="7" cy="14" r="3.6" stroke="currentColor" stroke-width="1.6"/><circle cx="17" cy="14" r="3.6" stroke="currentColor" stroke-width="1.6"/><path d="M10.6 13.4h2.8M3.4 12.2 1.8 10M20.6 12.2 22.2 10" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
      user:    '<circle cx="12" cy="8" r="3.6" stroke="currentColor" stroke-width="1.6"/><path d="M4.8 20c.6-3.8 3.6-5.6 7.2-5.6s6.6 1.8 7.2 5.6" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
      tap:     '<path d="M9 11V5.5a1.6 1.6 0 0 1 3.2 0V11m0-1.2a1.6 1.6 0 0 1 3.2 0V12m0-.8a1.6 1.6 0 0 1 3.2 0v4.3c0 3-2.4 5.5-5.5 5.5h-1.4c-2 0-3.4-.9-4.4-2.5L5 15c-.6-1 .8-2.1 1.6-1.2L9 16" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>',
      chat:    '<path d="M4 5.5h16v11H9l-5 4v-15Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>',
      phone:   '<rect x="7" y="3" width="10" height="18" rx="2.2" stroke="currentColor" stroke-width="1.6"/><path d="M11 18.2h2" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
      money:   '<rect x="3" y="6" width="18" height="12" rx="2.2" stroke="currentColor" stroke-width="1.6"/><circle cx="12" cy="12" r="2.6" stroke="currentColor" stroke-width="1.6"/><path d="M6 10v4M18 10v4" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
      doc:     '<path d="M6 3h8l4 4v14H6z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><path d="M14 3v4h4M9 12h6M9 16h4" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
      search:  '<circle cx="11" cy="11" r="6.2" stroke="currentColor" stroke-width="1.6"/><path d="m15.6 15.6 4 4" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/>',
      link:    '<path d="M10.5 13.5a3.6 3.6 0 0 0 5.1 0l2.6-2.6a3.6 3.6 0 0 0-5.1-5.1l-1.3 1.3" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/><path d="M13.5 10.5a3.6 3.6 0 0 0-5.1 0l-2.6 2.6a3.6 3.6 0 0 0 5.1 5.1l1.3-1.3" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
      clock:   '<circle cx="12" cy="12" r="8.2" stroke="currentColor" stroke-width="1.6"/><path d="M12 7.4V12l3.2 2" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
      in:      '<path d="M12 3v11m0 0 4-4m-4 4-4-4M4 17v3h16v-3" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>',
      out:     '<path d="M12 14V3m0 0 4 4m-4-4L8 7M4 17v3h16v-3" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>',
      gear:    '<circle cx="12" cy="12" r="3.2" stroke="currentColor" stroke-width="1.6"/><path d="M12 3.4v2.2M12 18.4v2.2M4.6 7.8l1.9 1.1M17.5 15.1l1.9 1.1M4.6 16.2l1.9-1.1M17.5 8.9l1.9-1.1" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
      truck:   '<path d="M2.6 6.5h10.8v9.2H2.6zM13.4 9.5H17l3 3.2v3H13.4z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><circle cx="7" cy="18" r="1.7" stroke="currentColor" stroke-width="1.6"/><circle cx="17" cy="18" r="1.7" stroke="currentColor" stroke-width="1.6"/>',
      ok:      '<path d="m4.5 12.5 5 5 10-11" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>',
      no:      '<path d="M6 6l12 12M18 6 6 18" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>',
      alert:   '<path d="M12 4 2.8 20h18.4L12 4Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><path d="M12 10v4.6M12 17.4v.2" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/>',
      store:   '<path d="M4 9.5h16v10.5H4zM4 9.5 6 4h12l2 5.5M9 20v-6h6v6" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>',
      wifi:    '<path d="M12 18.5v.2M8.2 14.8a5.4 5.4 0 0 1 7.6 0M5 11.4a9.8 9.8 0 0 1 14 0" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
      camera:  '<path d="M3.5 8.5h4l1.6-2.4h5.8l1.6 2.4h4v11h-17z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><circle cx="12" cy="14" r="3.2" stroke="currentColor" stroke-width="1.6"/>',
      bulb:    '<path d="M9 17.5h6M10 20.5h4M12 3.5a5.5 5.5 0 0 0-3.2 10c.5.4.8 1 .8 1.6h4.8c0-.6.3-1.2.8-1.6A5.5 5.5 0 0 0 12 3.5Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>',
      gift:    '<rect x="3.5" y="9" width="17" height="11.5" rx="1.6" stroke="currentColor" stroke-width="1.6"/><path d="M3.5 13h17M12 9v11.5M12 9c-2.5 0-4-.8-4-2.4S9.2 4.4 12 9Zm0 0c2.5 0 4-.8 4-2.4S14.8 4.4 12 9Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>',
      ticket:  '<path d="M3.5 7.5h17v3a2 2 0 0 0 0 4v3h-17v-3a2 2 0 0 0 0-4z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><path d="M13 8v9" stroke="currentColor" stroke-width="1.4" stroke-dasharray="2 2"/>',
      bank:    '<path d="M3.5 9.5 12 4l8.5 5.5M5.5 9.5v9M9.5 9.5v9M14.5 9.5v9M18.5 9.5v9M3.5 20.5h17" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>',
      lock:    '<rect x="4.5" y="10.5" width="15" height="10" rx="2" stroke="currentColor" stroke-width="1.6"/><path d="M8 10.5V7.8a4 4 0 0 1 8 0v2.7" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
      dot:     '<circle cx="12" cy="12" r="8" stroke="currentColor" stroke-width="1.6"/><circle cx="12" cy="12" r="3.4" fill="currentColor"/>',
      tool:    '<path d="M14.5 6.2a4 4 0 0 0 5.1 5.1l-8.6 8.6a2.3 2.3 0 1 1-3.2-3.2l8.6-8.6-1.9-1.9Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>',
      refresh: '<path d="M20 12a8 8 0 1 1-2.4-5.7M20 4.5V10h-5.5" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>',
      back:    '<path d="M19 12H5.5m0 0 5.5-5.5M5.5 12l5.5 5.5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/>',
      forward: '<path d="M5 12h13.5m0 0-5.5-5.5M18.5 12 13 17.5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/>',
      plus:    '<path d="M12 5v14M5 12h14" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/>',
      edit:    '<path d="M15.5 4.5l4 4L8 20H4v-4z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><path d="M13.5 6.5l4 4" stroke="currentColor" stroke-width="1.4"/>',
      cart:    '<path d="M3 4.5h2.6l2.4 10.4h9.6l2-7.4H6.4" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/><circle cx="9.4" cy="19" r="1.6" stroke="currentColor" stroke-width="1.6"/><circle cx="16.6" cy="19" r="1.6" stroke="currentColor" stroke-width="1.6"/>',
      star:    '<path d="m12 4 2.5 5.3 5.5.8-4 4 .9 5.6-4.9-2.7-4.9 2.7.9-5.6-4-4 5.5-.8z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>',
      heart:   '<path d="M12 20s-7.5-4.6-7.5-9.4A4.1 4.1 0 0 1 12 8a4.1 4.1 0 0 1 7.5 2.6C19.5 15.4 12 20 12 20Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>',
      // 开单助手专用
      keyboard:'<rect x="2.5" y="6.5" width="19" height="12" rx="2" stroke="currentColor" stroke-width="1.6"/><path d="M6.5 10h.01M10 10h.01M13.5 10h.01M17 10h.01M8 14.5h8" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/>',
      send:    '<path d="M4 12 20 4.5 14.5 20l-3-6.5L4 12Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>',
      mic:     '<rect x="9.5" y="3" width="5" height="10" rx="2.5" stroke="currentColor" stroke-width="1.6"/><path d="M6 11.5a6 6 0 0 0 12 0M12 17.5V21" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
      pin:    '<path d="M12 21s6.5-6.1 6.5-10.6A6.5 6.5 0 0 0 5.5 10.4C5.5 14.9 12 21 12 21Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><circle cx="12" cy="10.3" r="2.3" stroke="currentColor" stroke-width="1.6"/>',
      bolt:   '<path d="M13.5 3 5 13.5h5.5L10 21l8.5-10.5H13z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>',
      bell:    '<path d="M12 4a5.5 5.5 0 0 0-5.5 5.5c0 4-1.5 5.5-1.5 5.5h14s-1.5-1.5-1.5-5.5A5.5 5.5 0 0 0 12 4Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><path d="M10.2 18.5a2 2 0 0 0 3.6 0" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>'
    },
    /** 生成一个独立 SVG 图标（页面内直接用） */
    make: function (name, size) {
      var p = Icons.P[name];
      if (!p) return '';
      var s = size || 18;
      return '<svg width="' + s + '" height="' + s + '" viewBox="0 0 24 24" fill="none" aria-hidden="true">' + p + '</svg>';
    }
  };

  global.AppApi = API;
  global.AppFmt = Fmt;
  global.AppToken = Token;
  global.AppToast = toast;
  global.AppEmpty = renderEmpty;
  global.AppIcons = Icons;

  /**
   * uiRoot：找出用于挂 toast / 弹层的 UI 根节点。
   *
   * 2026-10-19 加：原来这个函数只在 chat.html 里定义，order.html 等页面没有，
   * 一用就报 "uiRoot is not defined"。它逻辑很简单又到处要用，统一放到 app.js，
   * chat.html 里的那份留着不动（同名同实现，不会打架）。
   *
   * 要点：输入栏、底部操作条这些是 .app 的直接子元素，不在 .screen 里，
   * 所以只往上找 .screen 会拿到 null —— 必须带 .app 和 body 两级兜底。
   */
  global.uiRoot = function (el) {
    return (el && el.closest && (el.closest('.screen') || el.closest('.app'))) || document.body;
  };

  /* ===================================================================
   * emoji 图标自动替换层
   * -------------------------------------------------------------------
   * 为什么需要：emoji 在很多安卓 WebView / 无emoji 字体的环境里会渲染成
   * 方框□，店员看到的是"图标变豆腐块"。全站曾有 200+ 个 emoji，
   * 逐页手改风险太高（改漏一个就还是方框），所以在公共层做兜底替换：
   * 扫描文本节点，把 emoji 换成内联 SVG（currentColor 跟随文字色）。
   *
   * 用MutationObserver 兜住 JS 动态渲染出来的 emoji（列表卡片是后插的）。
   * 只在文本节点上做替换，不碰属性、不碰已有 SVG。
   * =================================================================== */
  var EMOJI_SVG = {
    '📦': Icons.P.box, '📭': Icons.P.box, '📬': Icons.P.box, '📮': Icons.P.box,
    '👓': Icons.P.glass, '🕶': Icons.P.glass, '👁': Icons.P.glass,
    '👤': Icons.P.user, '👆': Icons.P.tap, '✋': Icons.P.tap, '☝': Icons.P.tap,
    '💬': Icons.P.chat, '📱': Icons.P.phone, '📞': Icons.P.phone,
    '💰': Icons.P.money, '💳': Icons.P.money, '💵': Icons.P.money,
    '📋': Icons.P.doc, '📝': Icons.P.doc, '🧾': Icons.P.doc,
    '🔍': Icons.P.search, '🔎': Icons.P.search, '🔗': Icons.P.link,
    '⏰': Icons.P.clock, '🕘': Icons.P.clock, '⏳': Icons.P.in,
    '⚙': Icons.P.gear, '⚙️': Icons.P.gear,
    '🚚': Icons.P.truck, '🚛': Icons.P.truck,
    '✅': Icons.P.ok, '☑': Icons.P.ok, '✓': Icons.P.ok,
    '✕': Icons.P.no, '❌': Icons.P.no, '✖': Icons.P.no,
    '⚠': Icons.P.alert, '⚠️': Icons.P.alert, '❗': Icons.P.alert,
    '⛔': Icons.P.no, '🚫': Icons.P.no,
    '🏪': Icons.P.store, '🏛': Icons.P.store, '🏬': Icons.P.store,
    '📡': Icons.P.wifi, '🔌': Icons.P.wifi,
    '📷': Icons.P.camera, '📸': Icons.P.camera,
    '💡': Icons.P.bulb, '🎁': Icons.P.gift, '🎟': Icons.P.ticket,
    '🏦': Icons.P.bank, '🔒': Icons.P.lock, '🔵': Icons.P.dot,
    '🔧': Icons.P.tool, '🧴': Icons.P.tool, '💊': Icons.P.tool,
    '🔄': Icons.P.refresh, '🔁': Icons.P.refresh, '↻': Icons.P.refresh,
    '↩': Icons.P.back, '←': Icons.P.back, '→': Icons.P.forward,
    '➕': Icons.P.plus, '✏': Icons.P.edit, '📝': Icons.P.edit,
    '🛒': Icons.P.cart, '★': Icons.P.star, '💚': Icons.P.heart,
    '❓': Icons.P.alert, '📤': Icons.P.out, '📥': Icons.P.in,
    // 开单助手（chat）专用：这三个之前漏网，实测在真机上显示成豆腐块□
    '⌨': Icons.P.keyboard, '➤': Icons.P.send, '🎤': Icons.P.mic,
    '＋': Icons.P.plus, '＋ ': Icons.P.plus,
    '✎': Icons.P.edit, '✏️': Icons.P.edit, '🖼': Icons.P.camera, '🖼️': Icons.P.camera,
    '📍': Icons.P.pin, '⚡': Icons.P.bolt, '🕘': Icons.P.clock
  };
  // 先长后短，避免 '⚙️' 被 '⚙' 抢先匹配后剩下变体选择符
  var EMOJI_KEYS = Object.keys(EMOJI_SVG).sort(function (a, b) { return b.length - a.length; });
  var EMOJI_RE = new RegExp('(' + EMOJI_KEYS.map(function (k) {
    return k.replace(/[.*+?^${}()|[\]\\\-]/g, '\\$&');
  }).join('|') + ')\\uFE0F?', 'g');

  function svgFor(ch) {
    var p = EMOJI_SVG[ch] || EMOJI_SVG[ch + '️'] || EMOJI_SVG[ch.replace('️', '')];
    if (!p) return null;
    return '<svg class="ei" width="1em" height="1em" viewBox="0 0 24 24" fill="none" ' +
      'aria-hidden="true" style="vertical-align:-.14em">' + p + '</svg>';
  }

  function convertNode(node) {
    var v = node.nodeValue;
    if (!v || v.indexOf('\uD83D') === -1 && !EMOJI_RE.test(v)) return;
    EMOJI_RE.lastIndex = 0;
    if (!EMOJI_RE.test(v)) return;
    var frag = document.createDocumentFragment();
    var last = 0, m;
    EMOJI_RE.lastIndex = 0;
    while ((m = EMOJI_RE.exec(v)) !== null) {
      var svg = svgFor(m[0]);
      if (!svg) continue;              // 认不出的原样保留
      if (m.index > last) frag.appendChild(document.createTextNode(v.slice(last, m.index)));
      var span = document.createElement('span');
      span.className = 'ei-wrap';
      span.innerHTML = svg;
      frag.appendChild(span.firstChild);
      last = m.index + m[0].length;
    }
    if (last === 0) return;
    if (last < v.length) frag.appendChild(document.createTextNode(v.slice(last)));
    node.parentNode && node.parentNode.replaceChild(frag, node);
  }

  function scan(root) {
    if (!root) return;
    var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, {
      acceptNode: function (n) {
        var p = n.parentNode;
        // 跳过脚本、样式、svg 内部、以及已经替换过的
        if (!p) return NodeFilter.FILTER_REJECT;
        var tag = p.nodeName;
        if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'SVG' ||
            tag === 'TEXTAREA' || tag === 'INPUT') return NodeFilter.FILTER_REJECT;
        var cn = String(p.className || '');
        // 已替换过的
        if (cn.indexOf('ei-wrap') >= 0) return NodeFilter.FILTER_REJECT;
        // ★ 白名单：快递公司等品牌标识（.ei 容器）是"可辨识的图标"，
        //   换成通用 SVG 会让 8 家快递长得一模一样，失去区分度，保留原样。
        if (cn === 'ei' || cn.indexOf('ei ') === 0 || cn.indexOf(' keep-emoji') >= 0) {
          return NodeFilter.FILTER_REJECT;
        }
        return NodeFilter.FILTER_ACCEPT;
      }
    });
    var list = [], n;
    while ((n = walker.nextNode())) list.push(n);
    list.forEach(convertNode);
  }

  // 启动：DOM 就绪扫全页，之后监听动态插入
  function boot() {
    scan(document.body);
    if (!global.MutationObserver) return;
    var mo = new MutationObserver(function (muts) {
      for (var i = 0; i < muts.length; i++) {
        var m = muts[i];
        if (m.type === 'characterData') { convertNode(m.target); continue; }
        for (var j = 0; j < m.addedNodes.length; j++) {
          var nd = m.addedNodes[j];
          if (nd.nodeType === 1) scan(nd);
          else if (nd.nodeType === 3) convertNode(nd);
        }
      }
    });
    mo.observe(document.body, { childList: true, subtree: true, characterData: true });
    Icons._mo = mo;
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', boot);
  } else {
    boot();
  }
  // 供页面手动调用（如列表刷新后）
  Icons.scan = scan;
})(window);
