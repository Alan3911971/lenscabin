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
    searchMember: function (kw) { return request('/merchant/api/app/members', { query: { phone: kw } }); },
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

  global.AppApi = API;
  global.AppFmt = Fmt;
  global.AppToken = Token;
  global.AppToast = toast;
  global.AppEmpty = renderEmpty;
})(window);
