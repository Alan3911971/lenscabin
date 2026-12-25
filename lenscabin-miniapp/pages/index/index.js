// pages/index/index.js
var app = getApp();
var shareCover = require('../../utils/share-cover.js');

// 后台「页面装修 → 拖拽设计首页」的组件配置归一化：只放行白名单类型，字段兜底，不会因脏配置白屏
function normalizeBlocks(blocks, flashSales) {
  if (!Array.isArray(blocks) || !blocks.length) return [];
  var allow = { banner: 1, imageAd: 1, title: 1, notice: 1, products: 1, flashSale: 1,
    category: 1, brands: 1, features: 1, reviews: 1,
    // 小程序首页详情拖拽的 7 类真实区块（LC-MP-HOME-DETAIL-1225）
    entryStore: 1, activityBanner: 1, search: 1, hero: 1, stats: 1, categories: 1, tryon: 1 };
  var out = [];
  for (var i = 0; i < Math.min(blocks.length, 30); i++) {
    var b = blocks[i];
    if (!b || !allow[b.t] || b.hidden === true) continue;
    var x = {
      t: b.t, id: b.id || i + 1, tag: b.tag || '', title: b.title || '', desc: b.desc || '',
      sub: b.sub || '', more: b.more || '', text: b.text || '', image: b.image || '', cd: b.cd || '',
      name: b.name || '', images: Array.isArray(b.images) ? b.images.slice(0, 30) : [],
      items: []
    };
    if (!x.image && x.images.length) x.image = x.images[0];
    var raw = Array.isArray(b.items) ? b.items.slice(0, 12) : [];
    if (b.t === 'flashSale' && Array.isArray(flashSales) && flashSales.length) {
      x.items = flashSales.slice(0, 6).map(function (a) {
        return { n: a.name || a.productName || '限时秒杀', p: a.activityPrice || '' };
      });
      if (!x.cd) x.cd = '限时特惠';
    } else {
      x.items = raw.map(function (it) {
        if (typeof it === 'string') return { n: it, p: '', ic: '', t: it, d: '', u: '', c: '' };
        if (!it || typeof it !== 'object') return { n: '', p: '', ic: '', t: '', d: '', u: '', c: '' };
        return { n: it.n || '', p: it.p || '', ic: it.ic || '', t: it.t || '', d: it.d || '', u: it.u || '', c: it.c || '' };
      });
    }
    out.push(x);
  }
  return out;
}

Page({
  data: {
    storeName: "LensCabin",
    // 扫码进店的门店（2026-12-01）：有值时首页顶部显示「当前门店 <店名> <编号>」
    entryStoreName: '',
    entryStoreCode: '',
    // 首页公告文案：来自后台「营销中心 → 首单优惠」配置，停用/过期/未开启时为空（整条不显示）
    noticeText: '',
    banners: [
      { id: 1, image: 'https://lenscabin.com/uploads/banners/banner1.jpg', title: '大海与眼镜', desc: '夏日海边，时尚随行' },
      { id: 2, image: 'https://lenscabin.com/uploads/banners/banner2.jpg', title: '书本与眼镜', desc: '知识视界，清晰可见' },
      { id: 3, image: 'https://lenscabin.com/uploads/banners/banner3.jpg', title: 'AI智能试戴', desc: '足不出户，体验百变风格' },
      { id: 4, image: 'https://lenscabin.com/uploads/banners/banner4.jpg', title: '专业验光', desc: '专业验光师一对一服务' },
      { id: 5, image: 'https://lenscabin.com/uploads/banners/banner5.jpg', title: '品质保障', desc: '正品保障，售后无忧' },
      { id: 6, image: 'https://lenscabin.com/uploads/banners/banner6.jpg', title: '新用户专享', desc: '首单享8折，免费镜片升级' }
    ],
    brands: [
      'Ray-Ban', 'Oakley', 'Prada', 'Gucci', 'Dior',
      'Gentle Monster', 'Warby Parker', 'Moscot', 'Lindberg', 'Mykita'
    ],
    categories: [
      { id: 1, name: '光学镜架', count: 246, image: 'https://lenscabin.com/uploads/categories/cat_optical.jpg' },
      { id: 2, name: '太阳镜', count: 183, image: 'https://lenscabin.com/uploads/categories/cat_sunglass.jpg' },
      { id: 3, name: '蓝光防护', count: 97, image: 'https://lenscabin.com/uploads/categories/cat_blue.jpg' },
      { id: 4, name: '儿童眼镜', count: 64, image: 'https://lenscabin.com/uploads/categories/cat_kids.jpg' }
    ],
    hotProducts: [],
    newProducts: [],
    recommendProducts: [],
    // 内置兜底商品（接口失败/返回空时展示，保证首页始终有正式运营内容可体验）
    defaultHotProducts: [
      { id: 4, name: '时尚猫眼太阳镜', brand: 'LensCabin', mainImage: 'https://lenscabin.com/uploads/cat_226.jpg', price: '358', tag: '热卖' },
      { id: 6, name: '1.74超薄近视镜片', brand: 'LensCabin', mainImage: 'https://lenscabin.com/uploads/lens_round.png', price: '398', tag: '热卖' },
      { id: 10, name: '渐进多焦点老花镜', brand: 'LensCabin', mainImage: 'https://lenscabin.com/uploads/20260919/c57cdd85-0f0.png', price: '688', tag: '热卖' },
      { id: 13, name: '隐形眼镜护理液500ml', brand: 'LensCabin', mainImage: 'https://lenscabin.com/uploads/20260919/4eeeb7ca-5e5.png', price: '88', tag: '热卖' }
    ],
    defaultNewProducts: [
      { id: 2, name: '商务钛金方形眼镜', brand: 'LensCabin', mainImage: 'https://lenscabin.com/uploads/titan_biz.jpg', price: '458', tag: '新品' },
      { id: 6, name: '1.74超薄近视镜片', brand: 'LensCabin', mainImage: 'https://lenscabin.com/uploads/lens_round.png', price: '398', tag: '新品' },
      { id: 12, name: '1.56变色镜片', brand: 'LensCabin', mainImage: 'https://lenscabin.com/uploads/lens_titan.png', price: '298', tag: '新品' }
    ],
    defaultRecommendProducts: [
      { id: 7, name: '飞行员款墨镜', brand: 'LensCabin', mainImage: 'https://lenscabin.com/uploads/pilot_rayban.jpg', price: '428', tag: '推荐' },
      { id: 9, name: '近视成镜配镜套餐A', brand: 'LensCabin', mainImage: 'https://lenscabin.com/uploads/lens_half.png', price: '599', tag: '推荐' }
    ],
    showHot: true,
    showNew: true,
    showRecommend: true,
    // 后台「拖拽设计首页」组件；为空时渲染原固定首页，保证旧配置零影响
    customBlocks: [],
    aiTryon: false,
    features: [
      { icon: '🔍', title: '专业验光合作', desc: '与全国200+家专业验光机构合作' },
      { icon: '🚚', title: '免费配送', desc: '全场免运费，镜架+镜片套餐不满意就退' },
      { icon: '🛡️', title: '正品保障', desc: '品牌直供正品，附赠终身质保' }
    ],
    reviews: [
      {
        id: 'default-1',
        name: '陈小雅',
        initial: '陈',
        product: 'Classic Round',
        starText: '★★★★★',
        text: 'AI试戴功能太方便了！试了好几款最后选了个完全没想到的风格，收到实物比预览效果还要好。'
      },
      {
        id: 'default-2',
        name: '张明远',
        initial: '张',
        product: 'Blue Light Shield',
        starText: '★★★★★',
        text: '第二次在LensCabin买了，品质一如既往的好。这次选了蓝光防护镜，办公一整天眼睛舒服多了。'
      },
      {
        id: 'default-3',
        name: '李安妮',
        initial: '李',
        product: 'Aviator Sunglasses',
        starText: '★★★★★',
        text: '从下单到收到货不到48小时，包装非常精美，还有手写感谢卡。这个体验比线下配镜还要好。'
      }
    ]
  },

  onLoad() {
    // 先体验，再登录
    // 2026-12-01：扫码进店的门店名/编号从本地恢复，冷启动（从最近使用进来）也能看见自己在哪家店
    this.restoreEntryStore();
    this.loadStyleCategories();
    this.loadFirstOrderNotice();
    this.loadDecoration();
    this.loadHotProducts();
    this.loadNewProducts();
    this.loadRecommendProducts();
    // 2026-11-23（D7）：「顾客说」优先用真实评价；接口失败/无数据时保留上面内置兜底
    this.loadRealReviews();
  },

  /**
   * 2026-12-01 扫码进店：把已解析到的门店名/编号显示在首页顶部。
   * 数据源与 app.resolveEntryStore 写的是同一组 storage，所以冷启动也能恢复。
   */
  restoreEntryStore() {
    var name = '';
    var code = '';
    try {
      name = wx.getStorageSync('lc_entry_store_name') || '';
      code = wx.getStorageSync('lc_entry_store_code') || '';
    } catch (e) {
      return;
    }
    if (name) this.setData({ entryStoreName: name, entryStoreCode: code });
  },

  /**
   * 2026-11-30 扫码进店：app.resolveEntryStore() 换到 storeId 后回调这里，
   * 按新门店重刷首屏（装修、公告、风格分类），避免首屏还是平台店的配置。
   */
  onStoreResolved(info) {
    console.log('[index] 进店门店已切换:', info && info.storeCode);
    // 顶部门店条跟着切换（2026-12-01）：拿到店名才显示，解析失败时保留上一次
    if (info && info.storeName) {
      this.setData({
        entryStoreName: info.storeName,
        entryStoreCode: info.storeCode || ''
      });
    }
    this.loadStyleCategories();
    this.loadFirstOrderNotice();
    this.loadDecoration();
  },

  // 首页「顾客说」真实评价（GET /reviews/hot?limit=6）
  // 只映射现有 WXML 需要的字段，取不到数据就 return，绝不清空内置兜底
  loadRealReviews() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/reviews/hot?limit=6',
      method: 'GET',
      success: function(res) {
        var list = (res.data && res.data.data) || [];
        if (!list.length) return;
        var mapped = list.map(function(r, i) {
          var name = r.userNickname || '匿名用户';
          var rating = Number(r.rating) || 5;
          return {
            // wx:key 用 id（真实评价一定有），缺失时给稳定兜底 key
            id: r.id || ('hot-' + i),
            name: name,
            initial: name.substring(0, 1),
            product: r.productName || '',
            starText: '★★★★★'.substring(0, rating),
            text: r.content || '',
            rating: rating
          };
        });
        that.setData({ reviews: mapped });
      },
      fail: function(err) {
        console.log('真实评价加载失败，保留内置兜底:', err);
      }
    });
  },

  onShow() {
    // 页面显示时刷新购物车数量
    this.updateCartCount();
    this.syncFeatureFlags();
  },

  // 同步功能开关到页面
  syncFeatureFlags() {
    var flags = app.globalData.featureFlags || {};
    this.setData({ aiTryon: flags.aiTryon === true });
  },

  // app.js 拉到最新开关后的回调
  applyFeatureFlags(flags) {
    this.setData({ aiTryon: flags && flags.aiTryon === true });
  },

  // 首页公告：读后台「营销中心 → 首单优惠」配置；停用 / 已过期 / 未开启公告 → 清空不显示
  loadFirstOrderNotice() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/public/first-order/config?storeId=' + app.getEntryStoreId(),
      success: function(res) {
        var d = res.data || {};
        if (d.success && d.noticeEnabled && d.noticeText) {
          that.setData({ noticeText: d.noticeText });
        } else {
          that.setData({ noticeText: '' });
        }
      },
      fail: function() {
        that.setData({ noticeText: '' });
      }
    });
  },

  // 从工厂店装修配置加载"按风格选购"分类（真实图，后台可配置）
  loadStyleCategories() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/store/decoration?storeId=' + app.getEntryStoreId(),
      success: function(res) {
        if (res.data && res.data.success && res.data.styleCategories && res.data.styleCategories.length > 0) {
          var counts = { 1: 246, 2: 183, 3: 97, 4: 64 };
          var cats = res.data.styleCategories.map(function(c) {
            return {
              id: c.id,
              name: c.name,
              image: c.image,
              count: counts[c.id] || 0
            };
          });
          that.setData({ categories: cats });
          console.log('风格分类已从装修配置加载:', JSON.stringify(cats));
        }
      },
      fail: function(err) {
        console.log('装修配置加载失败，使用内置分类:', err);
      }
    });
  },

  // 加载工厂店装修配置
  loadDecoration() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/store/decoration?storeId=' + app.getEntryStoreId(),
      success: function(res) {
        if (res.data && res.data.success) {
          // 只有接口返回了非空内容才覆盖，空数组一律保留内置默认数据，避免页面白屏
          var patch = {
            showHot: res.data.showHot !== undefined ? res.data.showHot : true,
            showNew: res.data.showNew !== undefined ? res.data.showNew : true,
            showRecommend: res.data.showRecommend !== undefined ? res.data.showRecommend : true
          };
          if (res.data.banners && res.data.banners.length > 0) patch.banners = res.data.banners;
          if (res.data.brands && res.data.brands.length > 0) patch.brands = res.data.brands;
          if (res.data.features && res.data.features.length > 0) patch.features = res.data.features;
          if (res.data.reviews && res.data.reviews.length > 0) patch.reviews = res.data.reviews;
          // 拖拽首页组件：后台配了就按拖拽顺序渲染，没配则保持原固定首页
          patch.customBlocks = normalizeBlocks(res.data.blocks, res.data.flashSales);
          // 后台没配置模块开关时，默认全部显示
          if (!res.data.showHot && !res.data.showNew && !res.data.showRecommend) {
            patch.showHot = true;
            patch.showNew = true;
            patch.showRecommend = true;
          }
          that.setData(patch);
        } else {
          // 接口失败也默认显示
          that.setData({
            showHot: true,
            showNew: true,
            showRecommend: true
          });
        }
      },
      fail: function() {
        that.setData({
          showHot: true,
          showNew: true,
          showRecommend: true
        });
      }
    });
  },

  // 加载热门商品（热销）
  loadHotProducts() {
    var that = this;
    console.log('开始加载热销商品...');
    wx.request({
      url: app.globalData.apiBase + '/glasses/frames?isHot=true',
      method: 'GET',
      success: function(res) {
        console.log('热销API返回状态:', res.statusCode, '数据:', JSON.stringify(res.data).substring(0, 500));
        if (res.statusCode !== 200) {
          that.setData({ hotProducts: that.data.defaultHotProducts });
          return;
        }
        var list = [];
        if (res.data && Array.isArray(res.data)) {
          list = res.data;
        } else if (res.data && res.data.items) {
          list = res.data.items;
        }
        if (list.length > 0) {
          var products = list.slice(0, 4).map(function(p, index) {
            var mainImage = p.mainImage || p.main_image || '';
            if (mainImage && mainImage.indexOf('http') !== 0) {
              mainImage = 'https://lenscabin.com' + mainImage;
            }
            var price = p.retailPrice || p.price || 0;
            if (price > 1000) price = price / 100;
            var originalPrice = p.originalPrice || p.original_price || p.marketPrice || 0;
            if (originalPrice > 1000) originalPrice = originalPrice / 100;
            return {
              id: p.id,
              name: p.name,
              brand: p.brand || p.brandName || 'LensCabin',
              mainImage: mainImage || 'https://lenscabin.com/uploads/titan_biz.jpg',
              price: Number(price).toFixed(2).replace(/\.?0+$/, '') || '0',
              originalPrice: originalPrice ? Number(originalPrice).toFixed(2).replace(/\.?0+$/, '') : null,
              tag: '热卖'
            };
          });
          that.setData({ hotProducts: products });
          console.log('热销商品加载完成，共', products.length, '个');
        } else {
          that.setData({ hotProducts: that.data.defaultHotProducts });
        }
      },
      fail: function(err) {
        console.log('热销商品加载失败，使用内置兜底:', err);
        that.setData({ hotProducts: that.data.defaultHotProducts });
      }
    });
  },

  // 加载新品商品
  loadNewProducts() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/glasses/frames?isNew=true',
      method: 'GET',
      success: function(res) {
        if (res.statusCode !== 200) {
          that.setData({ newProducts: that.data.defaultNewProducts });
          return;
        }
        var list = [];
        if (res.data && Array.isArray(res.data)) {
          list = res.data;
        } else if (res.data && res.data.items) {
          list = res.data.items;
        }
        if (list.length > 0) {
          var products = list.slice(0, 4).map(function(p, index) {
            var mainImage = p.mainImage || p.main_image || '';
            if (mainImage && mainImage.indexOf('http') !== 0) {
              mainImage = 'https://lenscabin.com' + mainImage;
            }
            var price = p.retailPrice || p.price || 0;
            if (price > 1000) price = price / 100;
            var originalPrice = p.originalPrice || p.original_price || p.marketPrice || 0;
            if (originalPrice > 1000) originalPrice = originalPrice / 100;
            return {
              id: p.id,
              name: p.name,
              brand: p.brand || p.brandName || 'LensCabin',
              mainImage: mainImage || 'https://lenscabin.com/uploads/titan_biz.jpg',
              price: Number(price).toFixed(2).replace(/\.?0+$/, '') || '0',
              originalPrice: originalPrice ? Number(originalPrice).toFixed(2).replace(/\.?0+$/, '') : null,
              tag: '新品'
            };
          });
          that.setData({ newProducts: products });
        } else {
          that.setData({ newProducts: that.data.defaultNewProducts });
        }
      },
      fail: function(err) {
        console.log('新品加载失败，使用内置兜底:', err);
        that.setData({ newProducts: that.data.defaultNewProducts });
      }
    });
  },

  // 加载推荐商品（精品）
  loadRecommendProducts() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/glasses/frames?isRecommend=true',
      method: 'GET',
      success: function(res) {
        if (res.statusCode !== 200) {
          that.setData({ recommendProducts: that.data.defaultRecommendProducts });
          return;
        }
        var list = [];
        if (res.data && Array.isArray(res.data)) {
          list = res.data;
        } else if (res.data && res.data.items) {
          list = res.data.items;
        }
        if (list.length > 0) {
          var products = list.slice(0, 4).map(function(p, index) {
            var mainImage = p.mainImage || p.main_image || '';
            if (mainImage && mainImage.indexOf('http') !== 0) {
              mainImage = 'https://lenscabin.com' + mainImage;
            }
            var price = p.retailPrice || p.price || 0;
            if (price > 1000) price = price / 100;
            var originalPrice = p.originalPrice || p.original_price || p.marketPrice || 0;
            if (originalPrice > 1000) originalPrice = originalPrice / 100;
            return {
              id: p.id,
              name: p.name,
              brand: p.brand || p.brandName || 'LensCabin',
              mainImage: mainImage || 'https://lenscabin.com/uploads/titan_biz.jpg',
              price: Number(price).toFixed(2).replace(/\.?0+$/, '') || '0',
              originalPrice: originalPrice ? Number(originalPrice).toFixed(2).replace(/\.?0+$/, '') : null,
              tag: '推荐'
            };
          });
          that.setData({ recommendProducts: products });
        } else {
          that.setData({ recommendProducts: that.data.defaultRecommendProducts });
        }
      },
      fail: function(err) {
        console.log('精品加载失败，使用内置兜底:', err);
        that.setData({ recommendProducts: that.data.defaultRecommendProducts });
      }
    });
  },

  // 更新购物车数量
  updateCartCount() {
    var cart = wx.getStorageSync('cart') || [];
    var count = 0;
    for (var i = 0; i < cart.length; i++) {
      count += cart[i].quantity || 1;
    }
    app.globalData.cartCount = count;
  },

  // 跳转到搜索页
  goSearch() {
    wx.navigateTo({ url: '/pages/products/products' });
  },

  // 跳转到商品列表
  goProducts() {
    wx.switchTab({ url: '/pages/products/products' });
  },

  // 跳转知遇会员页
  goZhiyu() {
    wx.navigateTo({ url: '/pages/fission/fission' });
  },

  // 跳转到分类商品
  goCategory(e) {
    var id = e.currentTarget.dataset.id;
    wx.navigateTo({ url: '/pages/products/products?categoryId=' + id });
  },

  // 跳转到商品详情
  goDetail(e) {
    var id = e.currentTarget.dataset.id;
    wx.navigateTo({ url: '/pages/detail/detail?id=' + id });
  },

  // 跳转到AI试戴
  goTryon() {
    if (!this.tryonEnabled()) return;
    wx.switchTab({ url: '/pages/tryon/tryon' });
  },

  // 带商品跳转到AI试戴（tryon是tabBar页，不能navigateTo，用缓存+switchTab）
  goTryonWithProduct(e) {
    if (!this.tryonEnabled()) return;
    var id = e.currentTarget.dataset.id;
    console.log('=== 点试戴，商品ID：' + id + ' ===');
    // 直接存ID到缓存，不依赖找product
    wx.setStorageSync('tryonDirectProductId', id);
    wx.switchTab({ url: '/pages/tryon/tryon' });
  },

  // AI 试戴是否开启（关闭态拦截）
  tryonEnabled() {
    var on = app.globalData.featureFlags && app.globalData.featureFlags.aiTryon === true;
    if (!on) wx.showToast({ title: 'AI试戴暂未开放', icon: 'none' });
    return on;
  },

  // 从全部商品区（精品/新品/热销）查找商品
  findProduct(id) {
    var all = (this.data.recommendProducts || []).concat(this.data.newProducts || []).concat(this.data.hotProducts || []);
    for (var i = 0; i < all.length; i++) {
      if (all[i].id == id) return all[i];
    }
    return null;
  },

  // 加入购物车
  addToCart(e) {
    var id = e.currentTarget.dataset.id;
    var product = this.findProduct(id);
    if (!product) {
      wx.showToast({ title: '商品信息错误', icon: 'none' });
      return;
    }

    var cart = wx.getStorageSync('cart') || [];
    var idx = cart.findIndex(function(i) { return i.id == id; });
    if (idx >= 0) {
      cart[idx].quantity += 1;
    } else {
      cart.push({
        id: product.id,
        name: product.name,
        price: Number(product.price),
        image: product.mainImage,
        quantity: 1
      });
    }
    wx.setStorageSync('cart', cart);
    this.updateCartCount();
    wx.showToast({ title: '已加入购物车', icon: 'success' });
  },

  // 立即购买
  buyNow(e) {
    var id = e.currentTarget.dataset.id;
    var product = this.findProduct(id);
    if (!product) {
      wx.showToast({ title: '商品信息错误', icon: 'none' });
      return;
    }
    // 将商品信息存入storage
    wx.setStorageSync('buyNow', {
      id: product.id,
      name: product.name,
      price: Number(product.price),
      image: product.mainImage,
      quantity: 1
    });
    // 跳转到订单确认页
    wx.navigateTo({
      url: '/pages/order/order?from=buynow'
    });
  },

  // 分享
  // 2026-10-22：原先没设 imageUrl，微信自动截取首屏 → 公告栏+知遇广告+搜索栏已占 215pt，
  // 560rpx 的轮播只露出 30% 就被 5:4 裁掉，转发卡片「只显示一半」。
  // 现改为读后台「页面装修 → 小程序分享封面」（后台没配则回退默认网络图）。
  onShareAppMessage() {
    return shareCover.applyShare({
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: '/pages/index/index'
    }, shareCover.FALLBACK);
  }
});
