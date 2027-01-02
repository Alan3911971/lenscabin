/* =====================================================================
   店员端 App v2 · 公共 JS
   2026-10-17  API 封装 + 格式化 + 空值处理
   ===================================================================== */

/* [2026-10-21] 版本化跳转：给同源 html 跳转自动加 ?v=<时间戳>。
   ★ 原来写死 ?v=20261021b —— 这个 URL 一旦被 WebView 缓存，之后每次跳转
   都命中同一 URL，页面永远停在旧版本（用户反馈「开单/发货/记录没变化」的真因）。
   改成时间戳：每次跳转都是新 URL，必定走网络拿最新 HTML（内联皮肤随之生效）。 */
function AppGo(u) {
  if (typeof u !== 'string') { location.href = u; return; }
  var s = u.trim();
  if (/^[a-zA-Z0-9_.\-]+\.html(\?[^#]*)?(#.*)?$/i.test(s)) {
    var hash = '';
    var h = s.indexOf('#');
    if (h >= 0) { hash = s.slice(h); s = s.slice(0, h); }
    s += (s.indexOf('?') >= 0 ? '&' : '?') + 'v=' + Date.now();
    s += hash;
  }
  location.href = s;
}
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

  // ---------- 登录态兜底（2026-11-09 新增） ----------
  /* 原来 request() 在 401 时调 global.AppAuth.onUnauthorized()，但 AppAuth 全项目
     从未定义 —— 结果是「token 被清掉、页面却停在原地」，用户看到的是一张空白页，
     既没提示也没跳转，只能杀掉 App 重进。
     这里补上实现：清 token → 跳 login.html，并把当前页作为回跳地址带过去。 */
  var _redirecting = false;
  var AppAuth = {
    isLoginPage: function () {
      return /(^|\/)login\.html$/i.test(location.pathname);
    },
    /** 401 统一出口 */
    onUnauthorized: function () {
      Token.clear();
      if (_redirecting) return;         // 并发请求会同时 401，只跳一次
      if (this.isLoginPage()) return;   // 登录页自己 401 不能再跳，否则死循环
      _redirecting = true;
      var here = location.pathname.split('/').pop() + location.search + location.hash;
      location.href = 'login.html?ret=' + encodeURIComponent(here) + '&v=' + Date.now();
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
          return { success: false, message: '接口返回的不是 JSON（HTTP ' + res.status + '），可能这个接口还没发版到这台服务器' };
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

  /**
   * 把图片真正上传到服务端，返回可公网访问的绝对地址。
   *
   * ★ 为什么必须有这一步（2026-10-21 实测）：
   *   Agent 的视觉模型只吃 **http(s) 图片地址**。之前 aiRecognize 直接发 dataURL，
   *   实测返回「草稿保存失败…客户：；镜架：；金额：0.0」——识别字段全空。
   *   换成 https 地址后同一张图就能出草稿。所以先 POST /merchant/api/app/ai/upload
   *   （App 专用、返回 data.url），再拼成 https://lenscabin.com/... 交给识别接口。
   */
  function uploadAiFile(file) {
    if (!file) return Promise.reject(new Error('没有选择文件'));
    var fd = new FormData();
    fd.append('file', file);
    var headers = {};
    var token = Token.get();
    if (token) headers['Authorization'] = 'Bearer ' + token;
    return fetch(API_BASE + '/merchant/api/app/ai/upload', { method: 'POST', headers: headers, body: fd })
      .then(function (res) { return res.text(); })
      .then(function (txt) {
        var d = {};
        try { d = JSON.parse(txt); } catch (e) {}
        if (!d || !d.success || !d.data || !d.data.url) {
          throw new Error((d && d.message) || '上传失败');
        }
        var url = d.data.url;
        if (url.indexOf('http') !== 0) url = location.origin + url;
        return url;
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
    saveCustomerPrescription: function (id, data) {
      return request('/merchant/api/app/customers/' + id + '/prescription', { method: 'POST', body: data || {} });
    },
    processing: function (q) { return request('/merchant/api/app/processing', { query: q || {} }); },
    refunds: function (q) { return request('/merchant/api/app/refunds', { query: q || {} }); },
    staff: function () { return request('/merchant/api/app/staff'); },
    my: function () { return request('/merchant/api/app/my'); },
    expressCompanies: function () { return request('/merchant/api/app/express-companies'); },
    // AI 开单（chat 页用）
    aiDrafts: function (limit) { return request('/merchant/api/app/ai/drafts', { query: { limit: limit || 5 } }); },
    // 先上传拿 URL，再让 Agent 识别（Agent 只认 http(s) 图片地址，不认 dataURL）
    aiRecognize: function (file, selectedFrame) {
      return uploadAiFile(file).then(function (url) {
        var body = { imageUrl: url, imageName: (file && file.name) || 'photo.jpg' };
        if (selectedFrame && selectedFrame.name) body.selectedFrame = selectedFrame;
        return request('/merchant/api/app/ai/recognize', { method: 'POST', body: body });
      }).catch(function (e) {
        return { success: false, message: '上传失败：' + ((e && e.message) || '未知错误') };
      });
    },
    /* 2026-11-03 新增 · 视频开单：上传视频 → 服务端均匀抽帧 → 多模态识别。
       前端不做任何抽帧（WebView 里 <video>+canvas 抽帧在部分机型上会黑屏），
       只负责把文件传上去，帧的取舍由服务端的 cv2 决定，规则统一、可复现。 */
    aiRecognizeVideo: function (file) {
      return uploadAiFile(file).then(function (url) {
        return request('/merchant/api/app/ai/recognize', {
          method: 'POST', body: { videoUrl: url, imageName: (file && file.name) || 'clip.mp4' }
        });
      }).catch(function (e) {
        return { success: false, message: '视频上传失败：' + ((e && e.message) || '未知错误') };
      });
    },
    /* ===== 2026-11-24 进销存「商品上架」：图片/PDF/Excel → 后台商品字段草稿 → 确认落库 =====
       两步式：draft 只识别不落库，confirm 才建档并置 ACTIVE（上架）。
       isDoc=true 时把上传回来的地址当 pdfUrls 交给服务端抽文本（模型不直接读 PDF）。 */
    aiProductDraftFile: function (file, isDoc) {
      return uploadAiFile(file).then(function (url) {
        var body = isDoc
          ? { pdfUrls: [url], text: '请按这份品牌样册逐款识别，每一款商品出一份建档表单', batch: true, maxItems: 12 }
          : { imageUrls: [url], imageUrl: url, text: '请识别这张商品照片并按后台字段建档' };
        return request('/merchant/api/app/product-intake/draft', { method: 'POST', body: body })
          .then(function (r) {
            /* 2026-11-25：记下这份文档的地址，后面「继续识别后面的页」直接用，不用再传一遍 */
            if (r && r.success && isDoc) r._docUrl = url;
            return r;
          });
      }).catch(function (e) {
        return { success: false, message: '上传失败：' + ((e && e.message) || '未知错误') };
      });
    },
    /* 2026-11-29：一次选多张商品照，一起建档。后端 draft 本来就吃 imageUrls 数组，
       这里只要把每张分别传上去、凑成一个数组交过去即可（多款一起出确认单）。 */
    aiProductDraftImages: function (files) {
      var list = Array.prototype.slice.call(files || []);
      if (!list.length) return Promise.resolve({ success: false, message: '没有选择照片' });
      return Promise.all(list.map(function (f) { return uploadAiFile(f); })).then(function (urls) {
        var ok = [];
        for (var i = 0; i < urls.length; i++) if (urls[i]) ok.push(urls[i]);
        if (!ok.length) return { success: false, message: '照片上传失败，检查网络后重试' };
        return request('/merchant/api/app/product-intake/draft', {
          method: 'POST',
          body: {
            imageUrls: ok,
            imageUrl: ok[0],
            text: '请逐张识别这 ' + ok.length + ' 张商品照片（一张里可能有多款），每一款商品出一份建档表单',
            batch: true,
            maxItems: 12
          }
        });
      }).catch(function (e) {
        return { success: false, message: '上传失败：' + ((e && e.message) || '未知错误') };
      });
    },
    /* 2026-11-25：样册翻页续读。同一份 PDF 只换起始页，不重复上传 */
    aiProductDraftPages: function (url, pageFrom) {
      return request('/merchant/api/app/product-intake/draft', {
        method: 'POST',
        body: {
          pdfUrls: [url],
          text: '请按这份品牌样册第' + pageFrom + '页起逐款识别，每一款商品出一份建档表单',
          batch: true, maxItems: 12, pageFrom: pageFrom
        }
      }).then(function (r) {
        if (r && r.success) r._docUrl = url;
        return r;
      }).catch(function (e) {
        return { success: false, message: '识别失败：' + ((e && e.message) || '未知错误') };
      });
    },
    aiProductDraftText: function (text) {
      return request('/merchant/api/app/product-intake/draft', { method: 'POST', body: { text: text } });
    },
    /* 2026-11-24：确认单里「商品正面照」单独换图用——只上传拿 URL，不做识别 */
    aiUploadImage: function (file) { return uploadAiFile(file); },
    aiProductConfirm: function (fields, shelf, imageUrl, cat) {
      /* 2026-11-29：cat = {categoryId} 归入已有分类，或 {createCategory:"运动镜"} 自动新建分类 */
      var body = { fields: fields, shelf: shelf !== false, imageUrl: imageUrl || '' };
      if (cat) {
        if (cat.categoryId) body.categoryId = cat.categoryId;
        if (cat.createCategory) body.createCategory = cat.createCategory;
      }
      return request('/merchant/api/app/product-intake/confirm', {
        method: 'POST',
        body: body
      });
    },
    /* 2026-11-03 新增 · 语音开单：录音文件 → 服务端 ASR → 直接出草稿。
       注意返回里带 transcript（转写文本），前端要把它回填输入框，让店员看得见「AI 听到了什么」，
       否则听错了也无从校正。 */
    aiAudio: function (file) {
      if (!file) return Promise.resolve({ success: false, message: '没有录音' });
      var fd = new FormData();
      fd.append('file', file);
      var headers = {};
      var token = Token.get();
      if (token) headers['Authorization'] = 'Bearer ' + token;
      return fetch(API_BASE + '/merchant/api/app/ai/audio', { method: 'POST', headers: headers, body: fd })
        .then(function (res) { return res.text(); })
        .then(function (txt) {
          try { return JSON.parse(txt); } catch (e) { return { success: false, message: '语音接口返回异常' }; }
        })
        .catch(function (e) { return { success: false, message: '语音上传失败：' + ((e && e.message) || '未知错误') }; });
    },
    aiSendText: function (text) { return request('/merchant/api/app/ai/text', { method: 'POST', body: { text: text } }); },
    /* 通用 Agent 能力入口（2026-11-17）：只有 ENGINE 岗位会拿到 taskId 并轮询；
       开单仍走上面的 aiSendText / aiConfirm。无引擎岗位由后端返回重定向提示，不建任务。 */
    agentChat: function (agentCode, message) {
      return request('/merchant/api/app/ai/agent/chat', {
        method: 'POST', body: { agentCode: agentCode, message: message }
      });
    },
    agentTask: function (taskId) {
      return request('/merchant/api/app/ai/agent/task/' + encodeURIComponent(taskId), {});
    },
    /* 执行一条待确认动作（2026-11-18）：Agent 只登记 pending，店长点「确认上架」才真的写库 */
    agentPendingExecute: function (taskId, index) {
      return request('/merchant/api/app/ai/agent/pending/execute', {
        method: 'POST', body: { taskId: taskId, index: index }
      });
    },
    /* 商品上架/下架到商城（2026-11-18）：ON=上架 INACTIVE→ACTIVE，OFF=下架 ACTIVE→INACTIVE */
    productShelf: function (productId, action) {
      return request('/merchant/api/app/products/shelf', {
        method: 'POST', body: { productId: productId, action: action }
      });
    },
    /* 在架 + 已下架商品清单：已下架商品只从这里拿，绝不混进 /products */
    productShelfList: function () {
      return request('/merchant/api/app/products/shelf-list', {});
    },
    /* 2026-12-30 待补全商品（LC-PROD-KIND-1230）：AI 开单自动建档的自定义商品，
     * 只有单据上的名称与单价，补全前禁止上架商城。补全入口只做 App 端。 */
    incompleteProducts: function () {
      return request('/merchant/api/app/products/incomplete', {});
    },
    completeProduct: function (data) {
      return request('/merchant/api/app/products/complete', { method: 'POST', body: data || {} });
    },
    // 确认开单（2026-10-22 两段式）：不带 extra = 第一段预检（只回待确认单，不建单）；
    // 带 {finalConfirm:true, pickupMethod, shippingAddress, paymentMethod, packageId} = 第二段整单确认
    aiConfirm: function (draftId, extra) {
      var body = { draftId: draftId };
      if (extra) { for (var k in extra) { if (extra[k] !== undefined && extra[k] !== null) body[k] = extra[k]; } }
      return request('/merchant/api/app/ai/confirm', { method: 'POST', body: body });
    },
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
    /* 确认取镜 / 签收完成（2026-11-15 新增）
       POST /merchant/api/app/orders/{id}/complete
       body 两个字段都可选：pickupCode（传了就必须对上）、remark。
       允许入口状态：PENDING_DELIVERY（自取取镜）/ SHIPPED（快递签收）。
       ★ 成功后订单变 COMPLETED，并置 processingStatus=SHIPPED 从加工段移出
         （与 /ship 同口径，不然取完镜的单会一直留在加工段里）。 */
    completeOrder: function (id, data) {
      return request(`/merchant/api/app/orders/${id}/complete`,
        { method: 'POST', body: data || {} });
    },
    auditRefund: function (data) { return request('/merchant/api/app/refund/audit', { method: 'POST', body: data }); },
    assignProcessor: function (data) { return request('/merchant/api/app/processing/assign', { method: 'POST', body: data }); },
    outsource: function (data) { return request('/merchant/api/app/outsource', { method: 'POST', body: data }); },
    processParams: function (data) { return request('/merchant/api/app/processing/params', { method: 'POST', body: data }); },
    /* 处方补录 / 核对（2026-10-22 新增）
       后端：POST /merchant/api/app/orders/{id}/prescription
       加工台「补录处方」原来点了没反应（App 里根本没有能把度数写回订单的地方），
       处方为空的单子也就永远推进不到「待开工」。
       advance 默认 true：补完自动 处方待确认 → 待开工；只想存不想推进就传 advance:false。 */
    savePrescription: function (id, data) {
      return request('/merchant/api/app/orders/' + id + '/prescription', { method: 'POST', body: data || {} });
    },
    // 商品搜索（App 专用接口：后台那几个走 session 登录态，App 用 token 拿不到）
    // ★ 接口只有 keyword + size 两个参数，**没有 page**：服务端 findByStatus("ACTIVE")
    //   取全量后按 size 截断，也没有 ORDER BY。size 不传默认 30 ——
    //   生产 11 个在售商品时 30 够用，商品多的门店会静默少货，所以调用方要显式传大一点
    //   并自己判断「返回条数 == size 就可能被截断」。（2026-11-09）
    products: function (kw, size) {
      return request('/merchant/api/app/products', { query: { keyword: kw, size: size } });
    },
    // 扫码盘点建单（2026-11-09 新增，第 2 批第 1 屏 s-scan 的唯一写接口）
    //
    // ★ 只建 DRAFT，不改账面数：与 PC /merchant/inventory/stocktakes/save 是同一条链路，
    //   改 product.stock 发生在 PC 的 /complete。App 若直接改库存就绕过了复核闸。
    // ★ body 里的 systemQty/diff 传了也会被忽略 —— 账面数由后端从 merchant_product.stock 重取，
    //   差异由后端算。前端只需要给 [{productId, actualQty}]。
    createStocktake: function (body) {
      return request('/merchant/api/app/stocktake', { method: 'POST', body: body });
    },
    // 进销存单据列表（2026-11-09 新增，第 2 批第 2 屏 s-erp）
    //   type: 'IN' 入库 / 'OUT' 出库 / 'PD' 盘点
    //   ★ 只读列表：确认上架 / 完成盘点由 App 另有两个写接口（见下方 confirmInbound / completeStocktake，2026-11-15 补）
    //   ★ 金额是成本金额；后端整节限 OPERATOR（不含 GUIDE 导购）
    inventoryOrders: function (type, size) {
      return request('/merchant/api/app/inventory/orders',
        { query: { type: type || 'IN', size: size || 30 } });
    },
    // 新建入库单单头元信息（服务器日期 / 采购人 / 员工 / 历史供应商 / 本门店仓 / 入库方式）
    // 与电脑端 inbound-create.html 同源，按当前门店隔离
    inboundMeta: function () {
      return request('/merchant/api/app/inventory/inbound/meta');
    },
    /* 确认入库上架 / 完成盘点（2026-11-15 新增）
       —— 在此之前 App 只能建单（入库 PENDING / 盘点 DRAFT），真正动账面库存必须回电脑端：
       店员拿手机盘一圈，最后还要再坐到电脑前点一次，等于半件事。
       两个接口都在同一事务里「先解析校验、再动库存」，任一行不合法整单拒绝、状态不变
       （电脑端盘点那版把解析与改库存包在同一个 try 里、catch 不报错，会出现
       「状态已 COMPLETED 但库存没改」的静默不一致，App 这版没沿用）。 */
    confirmInbound: function (id) {
      return request(`/merchant/api/app/inventory/inbound/${id}/confirm`,
        { method: 'POST', body: {} });
    },
    completeStocktake: function (id, data) {
      return request(`/merchant/api/app/inventory/stocktake/${id}/complete`,
        { method: 'POST', body: data || {} });
    },
    // 收款流水（2026-11-09 新增，第 2 批 s-paylist；MerchantAppFinanceController）
    //   status: 空/ALL=全部，PAID=已收款，CREATED=待支付（已发起未支付），REFUNDED=已退款
    //   返回 {summary(全店累计口径，不受分页/筛选影响), total, page, size, list[]}
    //   ★ 只读：改金额/补单/拆单都在 PC 端；summary 只把 PAID 计入合计，CREATED 不算收入
    payments: function (status, page, size) {
      return request('/merchant/api/app/payments',
        { query: { status: status || 'ALL', page: page || 1, size: size || 30 } });
    },
    // 对账单列表（2026-11-09 新增，第 2 批 s-bills）
    //   平台按 lc_settlement 出单，门店只读；「本月待结」不造数 —— 出单前门店不知道金额
    settlements: function () {
      return request('/merchant/api/app/settlements');
    },
    // 财务概览（2026-11-09 新增，第 2 批 s-fin）
    //   返回 {today(今日实收，lc_payment_record 按平台分组), month(本月收入结构，订单三组件), pending}
    //   ★ 两个口径互相独立：今日实收看「钱到没到」，收入结构看「钱从哪类货来」
    financeOverview: function () {
      return request('/merchant/api/app/finance/overview');
    },
    // 财务对账（2026-11-09 新增，第 2 批 s-rec）
    //   返回 {summary(全时段累计：收款 PAID / 退款申请全状态 / 净收 / 分平台), refunds[](近 50 条)}
    //   ★ 退款是「申请口径」（SUBMITTED 未审核也计入）—— 与 PC /merchant/reconciliation 同源
    financeRecon: function () {
      return request('/merchant/api/app/finance/recon');
    },
    // 营收明细（2026-11-09 新增，第 2 批 s-revdetail）
    //   返回 {source, summary(全店累计 + 今日 + todayByPlatform), total, page, size, list[]}
    //   source: ALL=收款+退款 / PAY=只收款 / REFUND=只退款
    //   ★ 来源只有两类是真的：收款（lc_payment_record PAID）、退款（lc_store_refund 申请口径）。
    //     预览稿里的「会员储值」在 App 不提供 —— lc_member_wallet / lc_wallet_transaction 生产 0 行。
    financeRevenue: function (source, page, size) {
      return request('/merchant/api/app/finance/revenue',
        { query: { source: source || 'ALL', page: page || 1, size: size || 30 } });
    },
    // 经营分析（2026-11-09 新增，第 2 批 s-bizana）
    //   与 PC「全渠道运营控制大屏」共用同一个取数方法（MerchantBoardStatsController.statsFor），
    //   所以两处数字必然对得上。返回 {success, generatedAt, scope, kpi{}, ranks{}, tables{}, charts{}}
    //   ★ 各项是 Map，**有就渲染、没有就显示「—」**：没有数据来源的面板后端根本不输出，前端不补 0
    boardStats: function () {
      return request('/merchant/api/app/board/stats');
    },
    // 经营诊断（2026-11-30 新增，s-bizana「诊断」tab）
    //   履约负债 / 转化漏斗 / 品类表现 / 顾客分层 / 沉睡名单 / 风险预警 / 按日走势
    //   days 只接受 7 / 30 / 0（0=全部），其它值后端按 30 处理。返回 camelCase 字段，
    //   缺数据的段给空数组或「—」，前端不补 0。
    deepStats: function (days) {
      // 0 = 全部，不能被 `days || 30` 当成假值吞掉
      return request('/merchant/api/app/analytics/deep', { query: { days: (days === 0 ? 0 : (days || 30)) } });
    },
    // 顾客消费列表（2026-11-09 新增，第 2 批 s-revcust；MerchantAppCustomerController）
    //   返回 {summary(全店：customers/orders/amount/refund/net), total, page, size, list[]}
    //   ★ 归因键是**手机号**不是 member_id：生产上同一手机号挂着 4 个账号，
    //     按账号聚合会把一个人拆成 4 行。无手机号的单聚成 cid=NOPHONE 一条，不丢弃。
    //   ★ cid 是手机号原文（用于 detail/receipt 定位），展示一律用列表里的 phone（已脱敏）。
    customerList: function (q, page, size) {
      return request('/merchant/api/app/customers',
        { query: { q: q || '', page: page || 1, size: size || 20 } });
    },
    // 单个顾客的消费明细：{head, byPay{}, list[](订单+退款，最多 200)}
    customerDetail: function (cid) {
      return request('/merchant/api/app/customers/detail', { query: { cid: cid } });
    },
    // 单笔消费凭证：kind=ORDER|REFUND，id=订单/退款主键
    //   ★ 后端强校验 id + store_id，别的门店的单查不到（id 递增不能当权限用）
    customerReceipt: function (kind, id) {
      return request('/merchant/api/app/customers/receipt', { query: { kind: kind, id: id } });
    },
    // 折扣配置（2026-11-09 新增，第 2 批 s-discount；MerchantAppDiscountController）
    //   返回 {multi{total,activeCount,list[],settlementWired,settlementNote}, first{}, hits{}}
    //   ★ 两页签一次给全：同一屏里切页签不该再打一次请求（现场 4G 切一下就转圈很烦）
    //   ★ multi.list 生产是空的（0 行）且结算未接入 ⇒ 这屏只读，不给写
    discounts: function () {
      return request('/merchant/api/app/discounts');
    },
    // 首单折扣保存（真生效的那一套）：{enabled, discountRate, endTime, noticeEnabled, noticeText}
    //   ★ 这是 PUT。后端 400 时返回 {success:false, error:'…'}，注意读 error 不是 message。
    //   ★ 保存后用返回的 first 覆盖本地，不要自己推断「刚存了应该是生效中」——
    //     生效状态只有后端一处判定（规矩 309）。
    saveFirstOrderDiscount: function (body) {
      return request('/merchant/api/app/discounts/first-order', { method: 'PUT', body: body });
    },
    /* 经营页 3 个营销只读屏（2026-11-19，page-mktops.js / MerchantAppMarketingController）
       ★ 三个都是 GET，没有任何写入口：新建 / 编辑 / 结束活动仍在 PC 商家后台。
       ★ 类级 @RequireAppRole(MANAGER)：店员（STAFF）会拿到
         {success:false,code:403,message:'…'}，前端原样贴出，不自己预判角色。
       ★ hasData=false 时后端给 emptyReason 一句人话 + 空 list；前端照原文显示，
         不造数、不补 0、不出现「功能开发中」。
       ★ 状态中文（statusCn）与 running 都由服务端按「后台状态 + 当前时间」算，
         前端只显示，不自己拼「进行中」。 */
    coupons: function () {
      return request('/merchant/api/app/coupons');
    },
    flashSales: function () {
      return request('/merchant/api/app/flash-sales');
    },
    groupBuys: function () {
      return request('/merchant/api/app/group-buys');
    },
    /* 经营页第二批 · 9 个只读端点（2026-11-19，page-mktrest.js / page-bizrest.js）
       ★ 全部 GET，零 POST/PUT/DELETE、零写表。新建 / 编辑 / 审核 / 发布 / 暂停
         这些写操作一律不在 App 端做 —— 前端给「去电脑端」的真话提示，不摆假表单。
       ★ 类级 @RequireAppRole(MANAGER)：店员（STAFF）会拿到
         {success:false,code:403,message:'…'}，前端原样贴出，不自己预判角色。
       ★ hasData=false 时后端给 emptyReason 一句人话 + 空 list；前端照原文显示，
         不造数、不补 0、不出现「功能开发中」。
       ★ 状态中文（statusCn）与 running 都由服务端算，前端只显示。
       ★ 技能目录（marketingSkills）是**平台级**（lc_ai_marketing_skill 没有门店列），
         scopeNote 会明说「平台级技能目录，非本店数据」，前端必须原样上屏。 */
    blindBoxes: function () {
      return request('/merchant/api/app/blind-boxes');
    },
    blindBoxPrizes: function (id) {
      return request('/merchant/api/app/blind-boxes/' + encodeURIComponent(id) + '/prizes');
    },
    blindBoxRecords: function () {
      return request('/merchant/api/app/blind-box-records');
    },
    decorations: function () {
      return request('/merchant/api/app/decorations');
    },
    marketingTasks: function () {
      return request('/merchant/api/app/marketing/tasks');
    },
    marketingSkills: function () {
      return request('/merchant/api/app/marketing/skills');
    },
    zyOverview: function () {
      return request('/merchant/api/app/zy/overview');
    },
    marketingOverview: function () {
      return request('/merchant/api/app/marketing/overview');
    },
    marketingActivities: function () {
      return request('/merchant/api/app/marketing/activities');
    },
    // 顾客查询（2026-10-19：参数从 phone 改 keyword，后端现在姓名/手机号都能搜）
    // kw 传空字符串时，后端返回本店最近到店顾客（而不是空列表）
    searchMember: function (kw) { return request('/merchant/api/app/members', { query: { keyword: kw || '' } }); },
    // 会员储值余额 + 近 20 笔流水（2026-11-15 新增，P1-3）
    //   返回 {success, hasWallet, cashBalance, bonusBalance, frozenBalance, totalBalance, transactions[]}
    //   ★ hasWallet=false 表示这位顾客从没充过值（生产 lc_member_wallet 目前 0 行）。
    //     后端「只读不建」，所以看详情不会凭空造出空钱包。
    memberWallet: function (id) {
      return request(`/merchant/api/app/members/${id}/wallet`);
    },
    // 会员储值充值
    //   body: {amount, paymentMethod(CASH|WECHAT|ALIPAY|CARD), reqNo}
    //   ★ reqNo 是幂等键：开弹层时生成一次，提交重试要带同一个值。
    //     后端按 out_trade_no=RCG-<reqNo> 查重，重复提交只会返回 duplicated=true，
    //     不会给顾客多充一笔 —— 4G 抖动下双击提交，钱是要不回来的。
    //   ★ 只充现金余额，没有「赠送金」参数：赠送档位属产品规则，未定不做（两本账不能混）。
    rechargeMember: function (id, body) {
      return request(`/merchant/api/app/members/${id}/recharge`,
        { method: 'POST', body: body || {} });
    },
    // 试戴记录列表（2026-11-09 新增）
    //
    // 返回：{success, total, page, size, list[], stats{today, week7, unassigned, members}}
    // ★ 两个口径陷阱，前端必须照实处理：
    //   ① list 每条带 resultImage（TEXT 存 base64）+ snapshotUrl，单页 20 条体积已经不小，
    //      不要为了算统计去拉 size=500 —— 会把几 MB base64 全下载到手机上。
    //   ② stats.members 在服务端是 memberRepo.count()，**没有按门店过滤**（跨店混算），
    //      App 端不显示这个数；today/week7/unassigned 三格是带 storeId 的真口径，可用。
    tryonRecords: function (q) { return request('/merchant/api/app/tryon-records', { query: q || {} }); },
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
    // 我的导购档案（2026-11-16 新增，P1-4）
    //   返回 {success, hasProfile, staffName, linked, profile{}}
    //   ★ hasProfile=false 不是错误：店长/店员没建过档案就是这个值，前端据此给「建立档案」入口。
    myGuideProfile: function () {
      return request('/merchant/api/app/guide-profile');
    },
    // 一键建立自己的导购档案。
    //   ★ 一键（无参数）：可改价/可操作设备是店长对别人的授权，本人自助勾选等于自己给自己放权，
    //     所以全走默认，权限调整仍在电脑端。guideType 后端按登录角色推导，前端传什么都不认。
    //   ★ 建完当场生效不用重登：token 里的 gp 是每个请求都从库里重读的（权限以 DB 为准）。
    //   ★ 幂等：已有档案不建第二行，只补挂 staff.guide_profile_id。
    createGuideProfile: function () {
      return request(`/merchant/api/app/guide-profile`, { method: 'POST', body: {} });
    },
    unassignedCount: function () { return request('/merchant/api/app/tryon-unassigned-count'); },

    /* ==================================================================
     * 2026-11-09 第 2 批最后 3 屏的 App 写接口（s-erpnew / s-aierp /
     * s-pricezone）。★ 统一返回 {success, message, ...}：失败时 message 是
     * 服务端原文，调用方必须原样展示，不许自行改写或吞掉。
     * 只在这里登记路径，页面脚本不另造 URL。
     * ================================================================== */
    // 手动建单 · 入库（s-erpnew「入库单」页签；s-aierp docType=IN 复用同一条落库路径）
    //   body {supplierName, remark, items:[{productId, qty, unitPrice}]}
    //   成功 {success:true, id, orderNo, status:'PENDING', message}
    //   ★ status 由服务端给，前端不推断「刚建完应该已入库」。
    createInbound: function (body) {
      return request('/merchant/api/app/inventory/inbound', { method: 'POST', body: body });
    },
    // 手动建单 · 出库（s-erpnew「出库单」页签；s-aierp docType=OUT 复用）
    //   body {outboundType, relatedOrderNo, remark, items:[{productId, qty}]}
    //   ★ 关联单据由服务端强校验：前端只给提示、不预判「应该可以」，
    //     服务端拒绝时把 message 原文回显。
    createOutbound: function (body) {
      return request('/merchant/api/app/inventory/outbound', { method: 'POST', body: body });
    },
    // 单据文字解析（s-aierp）。★ 这是确定性文本解析，不是 OCR、不是大模型识别。
    //   body {docType:'IN'|'OUT'|'PD', text}
    //   成功 {success:true, rows:[{productId,name,barcode,qty,matched,reason}],
    //         matchedCount, unmatchedCount, message}
    //   未匹配行 matched=false 且带 reason，前端标「待核对」并让人手选商品。
    parseInventoryDoc: function (docType, text) {
      return request('/merchant/api/app/inventory/ai-parse',
        { method: 'POST', body: { docType: docType, text: text } });
    },
    // 价格专区列表（s-pricezone）
    //   {success:true, rows:[{id,zoneName,sortOrder,description,status}],
    //    total, enabledCount, scopeNote, message}
    //   ★ scopeNote 是服务端固定文案，页面必须原样展示（不许隐藏、不许改写）。
    priceZones: function () {
      return request('/merchant/api/app/price-zones');
    },
    // 新建 / 编辑专区：body {id(可空), zoneName, sortOrder, description, status}
    //   ★ 限权由服务端裁决（403 的 message 留在卡片里），前端不按 role 预判。
    savePriceZone: function (body) {
      return request('/merchant/api/app/price-zones', { method: 'POST', body: body });
    },
    // 专区启停：成功 {success:true, status, message}
    //   ★ 新状态只用返回的 status，不自己取反推断。
    togglePriceZone: function (id) {
      return request('/merchant/api/app/price-zones/' + id + '/toggle',
        { method: 'POST', body: {} });
    },
    // 自动化任务（s-agenttask）：GET /merchant/api/app/ai/automation
    //   成功 {success:true, tasks:[{id,name,type,freq,keywords,contentType,platform,status,lastRun}],
    //          history:[{time,task,ok,result,duration,count}], sched, generatedAt}
    aiAutomation: function () {
      return request('/merchant/api/app/ai/automation');
    },
    // 内容监测（s-monitor）：GET /merchant/api/app/ai/monitor
    //   成功 {success:true, summary:{total,published,failed,pending,platformCount},
    //          byPlatform:[{platform,platformZh,total,published,failed}],
    //          recent:[{id,taskId,platform,platformZh,title,status,statusZh,result,createdAt}],
    //          caliber, appStoreId, appRole}
    //   ★ 口径是发布台账 lc_ai_publish_task（真的发出去没有），不是流水线进度。
    aiMonitor: function () {
      return request('/merchant/api/app/ai/monitor');
    },
    // 成员与微信绑定（s-aimember）：GET /merchant/api/app/ai/members
    //   成功 {success:true, stats:{total,active,bound,unbound},
    //          members:[{id,name,username,roleCode,roleZh,phone,active,statusZh,wxBound,openidTail,joined}],
    //          binds:[{staffId,name,bound,statusZh,at,openidTail}], note, appStoreId, appRole}
    //   ★ 员工名单本体在 s-staff（/merchant/api/app/staff）；这里补的是它没有的「微信绑定」维度。
    aiMembers: function () {
      return request('/merchant/api/app/ai/members');
    },
    // GEO 巡检总览（s-ai）：GET /merchant/api/app/ai/geo
    //   成功 {success:true, kpi:{projectCount,sampleTotal,mentionRate,recommendRate,lastRunAt,running},
    //          projects:[{id,name,platforms,sampleTotal,mentionRate,recommendRate,lastRunAt}],
    //          recent:[{at,projectName,sampled,mentioned,statusZh}], caliber, appStoreId}
    //   ★ 比率分母为 0 时后端给 null（前端显示「—」），不要当成 0。
    aiGeo: function () {
      return request('/merchant/api/app/ai/geo');
    },
    /* ===== 内容生产流水线（s-pipe / s-pipeone，2026-11-17 接入）=====
       后端 MerchantAppContentPipelineController，整类限 MANAGER；
       门店隔离由服务端按 token 里的 storeId 裁决，前端不传也不猜。
       口径与首页「本店内容」格 / PC /board/stats 同源（未删除行）。
       ★ 只做「看任务 + 审步骤」；发起新任务仍在 PC，App 发起屏给诚实引导。 */
    // 列表 + 计数：GET /merchant/api/app/content/pipeline?filter=
    //   成功 {success:true, counts:{review,gen,done,failed,rej,total}, filter, total,
    //         data:[{id,taskId,title,mode,status,currentStep,publishStatus,videoStatus,
    //                retryCount,lastError,selectedTopic,createdAt,updatedAt,stepStatuses[]}]}
    pipelineList: function (filter) {
      return request('/merchant/api/app/content/pipeline', { query: filter ? { filter: filter } : {} });
    },
    // 详情（五步产出全文 + 审核记录）：GET /merchant/api/app/content/pipeline/{taskId}
    //   成功 {success:true, data:{taskId,title,mode,status,currentStep,publishStatus,
    //         videoStatus,videoUrl,publishPlatforms,retryCount,lastError,selectedTopic,
    //         finalContent,createdAt,updatedAt,steps:[{step,name,status,output,note,startedAt,completedAt}]}}
    pipelineDetail: function (taskId) {
      return request('/merchant/api/app/content/pipeline/' + encodeURIComponent(taskId));
    },
    // 审核（写）：POST /merchant/api/app/content/pipeline/{taskId}/review
    //   body {action:'APPROVE'|'REJECT'|'SELECT', note?, topic?}
    //   ★ 第 5 步 APPROVE 会触发视频生成，通过即放行不是暂存；REJECT 必须带 note。
    pipelineReview: function (taskId, body) {
      return request('/merchant/api/app/content/pipeline/' + encodeURIComponent(taskId) + '/review',
        { method: 'POST', body: body });
    },
    // 数字员工名册（s-airoster）：GET /merchant/api/app/ai/roster
    //   成功 {success:true, agents:[{code,label,realized,source,tone,statusText,
    //          metrics:[{label,value}], failures:[{id,at,error}],
    //          stuck:[{id,title,hours,stuckText,reason}], busy, busyCount, lastRunAt}],
    //          realizedCount, pendingCount, failedCount, stuckCount, busyCount, appStoreId}
    //   ★ realized 由后端「查不查得到产出表」判定，前端不自己拼「已上线」。
    aiRoster: function () {
      return request('/merchant/api/app/ai/roster');
    },
    // Agent 营销（s-wxagent）：GET /merchant/api/app/ai/wx
    //   成功 {success:true, stats:{accountTotal,online,running,done,failed},
    //          accounts:[{id,name,platform,status,statusZh,online,lastActiveAt,contactTotal,groupTotal,autoReply}],
    //          tasks:[{id,accountName,status,statusZh,progress,roundLimit,at,brief}], note, appStoreId}
    //   ★ 只读：新建群发=真发给顾客、应急停止=kill 微信进程，都不上 App。
    aiWx: function () {
      return request('/merchant/api/app/ai/wx');
    }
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
      /* 生产里有历史脏值把中文直接写进了枚举列（processing_status='已发货' 2 单），
         包成「其他(已发货)」等于给商家看一句病句 —— 已经是中文就原样出。 */
      if (/[\u4e00-\u9fa5]/.test(s)) return s;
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
  /* 2026-11-12 修复「toast 文案对但屏幕上什么都看不到」：
     app-split.css:602 的 .toast 是 opacity:0，只有 .toast.on 才把 opacity 抬到 1
     （:606，配 transform 过渡）。而这里原来只做 textContent + display:block，
     从不加 .on —— 于是在 6 个 split 页（ai/biz/goods/home/login/orders）里
     所有 AppToast 提示都是「DOM 里文案正确、像素上完全不可见」：
     「我的权限」三行说明、放行台两按钮说明、目录「第 N 批做」拦截提示全都白给；
     login 页的登录失败提示同理（老版页走 app.css 的 .toast{display:none}，
     display:block 就够了，所以只有 split 页中招）。
     修法：加 .on 让 opacity 过渡到 1，超时同时摘掉类和 display；
     中间强制一次 reflow，保证 display 与 class 同帧设置时过渡仍会真正跑起来。 */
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
    el.classList.add('on');
    void el.offsetWidth;                       // 强制 reflow，别让过渡被同帧样式合并吃掉
    if (el._tm) clearTimeout(el._tm);
    el._tm = setTimeout(function () {
      el.classList.remove('on');
      el.style.display = 'none';
    }, ms || 2200);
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
  global.AppAuth = AppAuth;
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

/* ===== 子页所属主 tab 高亮（2026-10-21） =====
   订单详情 / 加工台 / 售后 / 提现 / 改密 这些子页本身不是主 tab，
   但底部导航必须标出它「属于哪个主 tab」，否则五个 tab 全灰、用户不知道自己在哪。
   页面只要在 <body data-nav="记录"> 声明归属，不用每页抄一份逻辑。
   注意：refunds/ship 的 .tabbar 是动作条（驳回/确认发货），不能拿它当导航，
   所以优先取 .appnav；没有 .appnav 时才退回最后一个 .tabbar。 */
(function () {
  function mark() {
    var want = (document.body && document.body.getAttribute('data-nav')) || '';
    if (!want) return;
    var bars = Array.prototype.slice.call(document.querySelectorAll('.appnav'));
    if (!bars.length) {
      bars = Array.prototype.slice.call(document.querySelectorAll('.tabbar')).slice(-1);
    }
    bars.forEach(function (bar) {
      Array.prototype.forEach.call(bar.children, function (t) {
        var txt = (t.textContent || '').replace(/\s+/g, '');
        if (txt.indexOf(want) === 0) t.classList.add('on');
      });
    });
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mark);
  else mark();
})();

/* ===== AppPrompt：站内输入弹层，替代 window.prompt（2026-10-21） =====
   ★ 为什么必须换：Android WebView 壳（MainActivity）没有设置 WebChromeClient，
     而 WebView 在缺少 WebChromeClient 时不会显示原生 alert/confirm/prompt，
     `prompt()` 直接返回 null。结果是——认领试戴记录、分配加工人、填驳回原因、
     打款补真实姓名、手工新建商品这些流程，在真机上点完全没反应（浏览器里却是好的）。
   语义与 prompt 一致：确认返回输入字符串（可为空串），取消返回 null。 */
window.AppPrompt = function (opts) {
  opts = opts || {};
  return new Promise(function (resolve) {
    var old = document.getElementById('_appPrompt');
    if (old && old.parentNode) old.parentNode.removeChild(old);

    var mask = document.createElement('div');
    mask.id = '_appPrompt';
    mask.setAttribute('style', 'position:fixed;inset:0;z-index:300;background:rgba(17,20,28,.45);' +
      'display:flex;align-items:center;justify-content:center;padding:22px;' +
      'font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,"PingFang SC","Microsoft YaHei",sans-serif;');

    var msg = opts.message
      ? '<div style="font-size:12.5px;line-height:1.65;color:#6d7480;margin-bottom:10px;white-space:pre-wrap">' +
        String(opts.message).replace(/[&<>]/g, function (c) {
          return { '&': '&amp;', '<': '&lt;', '>': '&gt;' }[c];
        }) + '</div>'
      : '';

    var field = opts.multiline
      ? '<textarea id="_apIn" rows="3" style="width:100%;box-sizing:border-box;border:1px solid #e8e9ee;' +
        'border-radius:10px;padding:10px 11px;font-size:14px;color:#14161a;outline:0;resize:none;background:#fff"></textarea>'
      : '<input id="_apIn" ' + (opts.numeric ? 'inputmode="decimal" ' : '') +
        'style="width:100%;box-sizing:border-box;height:42px;border:1px solid #e8e9ee;border-radius:10px;' +
        'padding:0 11px;font-size:14px;color:#14161a;outline:0;background:#fff">';

    mask.innerHTML =
      '<div style="width:100%;max-width:330px;background:#fff;border-radius:16px;padding:16px;' +
        'box-shadow:0 18px 40px rgba(17,20,28,.22)">' +
        '<div style="font-size:16px;font-weight:700;color:#14161a;letter-spacing:-.01em;margin-bottom:8px">' +
          String(opts.title || '请输入').replace(/[&<>]/g, function (c) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;' }[c];
          }) + '</div>' +
        msg + field +
        '<div style="display:flex;gap:9px;margin-top:14px">' +
          '<button id="_apCancel" style="flex:1;height:42px;border-radius:11px;border:1px solid #e8e9ee;' +
            'background:#fff;color:#14161a;font-size:14px;font-weight:600">取消</button>' +
          '<button id="_apOk" style="flex:1;height:42px;border-radius:11px;border:0;' +
            'background:#3056d3;color:#fff;font-size:14px;font-weight:600">确定</button>' +
        '</div>' +
      '</div>';

    document.body.appendChild(mask);

    var input = mask.querySelector('#_apIn');
    if (input) {
      input.value = opts.value === undefined || opts.value === null ? '' : String(opts.value);
      if (opts.placeholder) input.setAttribute('placeholder', opts.placeholder);
      setTimeout(function () {
        try { input.focus(); if (input.select) input.select(); } catch (e) { /* 忽略 */ }
      }, 60);
    }

    function done(val) {
      if (mask.parentNode) mask.parentNode.removeChild(mask);
      resolve(val);
    }
    mask.querySelector('#_apCancel').onclick = function () { done(null); };
    mask.querySelector('#_apOk').onclick = function () {
      done(input ? input.value : '');
    };
    if (input && !opts.multiline) {
      input.addEventListener('keypress', function (e) {
        if (e.key === 'Enter') { e.preventDefault(); done(input.value); }
      });
    }
    mask.addEventListener('click', function (e) {
      if (e.target === mask) done(null);      // 点遮罩=取消
    });
  });
};

/* ===== AppConfirm：站内确认弹层，替代 window.confirm（2026-10-21） =====
   同 AppPrompt 的原因：WebView 缺少 WebChromeClient 时 confirm() 直接返回 false，
   「退出登录」「确认打款」这类必须用户点头的操作在真机上会永远被当成取消。
   返回 Promise<boolean>。 */
window.AppConfirm = function (opts) {
  opts = opts || {};
  return new Promise(function (resolve) {
    var old = document.getElementById('_appConfirm');
    if (old && old.parentNode) old.parentNode.removeChild(old);

    function esc(s) {
      return String(s === undefined || s === null ? '' : s)
        .replace(/[&<>]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;' }[c]; });
    }

    var mask = document.createElement('div');
    mask.id = '_appConfirm';
    mask.setAttribute('style', 'position:fixed;inset:0;z-index:300;background:rgba(17,20,28,.45);' +
      'display:flex;align-items:center;justify-content:center;padding:22px;' +
      'font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,"PingFang SC","Microsoft YaHei",sans-serif;');
    mask.innerHTML =
      '<div style="width:100%;max-width:330px;background:#fff;border-radius:16px;padding:16px;' +
        'box-shadow:0 18px 40px rgba(17,20,28,.22)">' +
        '<div style="font-size:16px;font-weight:700;color:#14161a;letter-spacing:-.01em;margin-bottom:8px">' +
          esc(opts.title || '请确认') + '</div>' +
        (opts.message
          ? '<div style="font-size:13px;line-height:1.7;color:#6d7480;white-space:pre-wrap">' +
            esc(opts.message) + '</div>'
          : '') +
        '<div style="display:flex;gap:9px;margin-top:16px">' +
          '<button id="_acNo" style="flex:1;height:42px;border-radius:11px;border:1px solid #e8e9ee;' +
            'background:#fff;color:#14161a;font-size:14px;font-weight:600">' + esc(opts.cancelText || '取消') + '</button>' +
          '<button id="_acYes" style="flex:1;height:42px;border-radius:11px;border:0;' +
            'background:' + (opts.danger ? '#de3b3b' : '#3056d3') + ';color:#fff;font-size:14px;font-weight:600">' +
            esc(opts.okText || '确定') + '</button>' +
        '</div>' +
      '</div>';
    document.body.appendChild(mask);

    function done(v) {
      if (mask.parentNode) mask.parentNode.removeChild(mask);
      resolve(v);
    }
    mask.querySelector('#_acNo').onclick = function () { done(false); };
    mask.querySelector('#_acYes').onclick = function () { done(true); };
    mask.addEventListener('click', function (e) { if (e.target === mask) done(false); });
  });
};
