// pages/detail/detail.js
var app = getApp();

Page({
  data: {
    product: null,
    loading: true,
    selectedColor: 0,
    colors: ['#1a1a1a', '#8b7355', '#c0c0c0', '#d4a574'],
    cartCount: 0,
    aiTryon: false,
    // 2026-11-23（D7）：商品真实评价（GET /reviews/product/{id}）
    reviewList: [],
    reviewTotal: 0,
    reviewAvg: '',
    reviewShow: false,
    // 接口成功才置 true：失败时整块静默隐藏（含「暂无评价」提示），不白屏也不误导
    reviewLoaded: false
  },

  onLoad(options) {
    var id = options.id;
    if (!id) {
      this.setData({ loading: false });
      return;
    }
    this.loadProduct(id);
    // 评价与商品详情并行拉取，互不阻塞（失败静默隐藏整块）
    this.loadReviews(id);
  },

  onShow() {
    this.updateCartCount();
    var flags = app.globalData.featureFlags || {};
    this.setData({ aiTryon: flags.aiTryon === true });
  },

  // 加载商品详情
  loadProduct(id) {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/glasses/frames/' + id,
      success: function(res) {
        if (res.data && res.data.id) {
          var p = res.data;
          var mainImage = p.main_image || p.mainImage || '';
          // 将相对路径转换为完整的URL
          if (mainImage && mainImage.indexOf('http') !== 0) {
            mainImage = 'https://lenscabin.com' + mainImage;
          }
          var product = {
            id: p.id,
            name: p.name,
            brand: p.brand || 'LensCabin',
            mainImage: mainImage,
            image2: p.image2 || '',
            image3: p.image3 || '',
            price: p.price ? fen2yuan(p.price) : (p.retailPrice ? yuanStr(p.retailPrice) : '0'),
            originalPrice: p.original_price ? fen2yuan(p.original_price) : (p.marketPrice ? yuanStr(p.marketPrice) : null),
            description: descHtml(p.description) || '精选优质材料，舒适佩戴体验',
            material: p.material || '',
            shape: p.shape || '',
            weight: p.weight || ''
          };

          // 计算折扣
          if (product.originalPrice && Number(product.originalPrice) > 0) {
            product.discount = (Number(product.price) / Number(product.originalPrice) * 10).toFixed(1);
          }

          that.setData({ product: product, loading: false });
        } else {
          // 商品详情API返回数据格式不对，使用备用方案
          that.loadProductFromList(id);
        }
      },
      fail: function() {
        // 商品详情API失败，使用备用方案从商品列表API获取
        that.loadProductFromList(id);
      }
    });
  },

  // 备用方案：从商品列表API获取商品详情
  loadProductFromList(id) {
    var that = this;
    console.log('使用备用方案加载商品详情，ID：' + id);
    wx.request({
      url: app.globalData.apiBase + '/glasses/frames?page=1&limit=50',
      success: function(res) {
        console.log('商品列表API返回:', JSON.stringify(res.data).substring(0, 500));
        var list = [];
        if (res.data && res.data.items) {
          list = res.data.items;
        } else if (res.data && res.data.products) {
          list = res.data.products;
        } else if (res.data && res.data.data) {
          list = res.data.data;
        } else if (res.data && res.data.list) {
          list = res.data.list;
        } else if (Array.isArray(res.data)) {
          list = res.data;
        }

        console.log('解析到商品列表，共' + list.length + '个商品');

        var p = list.find(function(item) { return item.id == id; });
        if (p) {
          console.log('找到商品:', JSON.stringify(p).substring(0, 300));
          var mainImage = p.main_image || p.mainImage || p.image || p.img || '';
          // 将相对路径转换为完整的URL
          if (mainImage && mainImage.indexOf('http') !== 0) {
            mainImage = 'https://lenscabin.com' + mainImage;
          }
          // 如果还是没有图片，使用默认图片
          if (!mainImage) {
            mainImage = '';
          }
          var product = {
            id: p.id,
            name: p.name || p.title || '精选眼镜',
            brand: p.brand || p.brandName || 'LensCabin',
            mainImage: mainImage,
            image2: '',
            image3: '',
            price: p.price ? fen2yuan(p.price) : (p.retailPrice ? yuanStr(p.retailPrice) : (p.salePrice ? fen2yuan(p.salePrice) : '0')),
            originalPrice: p.original_price ? fen2yuan(p.original_price) : (p.marketPrice ? yuanStr(p.marketPrice) : (p.originalPrice ? yuanStr(p.originalPrice) : null)),
            description: descHtml(p.description) || descHtml(p.desc) || '精选优质材料，舒适佩戴体验',
            material: p.material || '',
            shape: p.shape || '',
            weight: p.weight || ''
          };

          // 计算折扣
          if (product.originalPrice && Number(product.originalPrice) > 0) {
            product.discount = (Number(product.price) / Number(product.originalPrice) * 10).toFixed(1);
          }

          console.log('商品详情处理完成:', JSON.stringify(product).substring(0, 300));
          that.setData({ product: product, loading: false });
        } else {
          console.log('未找到商品ID=' + id);
          wx.showToast({ title: '商品信息加载失败', icon: 'none' });
          that.setData({ loading: false });
        }
      },
      fail: function(err) {
        console.log('商品列表API失败:', err);
        wx.showToast({ title: '商品信息加载失败', icon: 'none' });
        that.setData({ loading: false });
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
    this.setData({ cartCount: count });
    app.globalData.cartCount = count;
  },

  // 选择颜色
  selectColor(e) {
    var index = e.currentTarget.dataset.index;
    this.setData({ selectedColor: index });
  },

  // 加入购物车
  addToCart() {
    var p = this.data.product;
    if (!p) {
      wx.showToast({ title: '商品信息错误', icon: 'none' });
      return;
    }

    var cart = wx.getStorageSync('cart') || [];
    var idx = cart.findIndex(function(i) { return i.id == p.id; });
    if (idx >= 0) {
      cart[idx].quantity += 1;
    } else {
      cart.push({
        id: p.id,
        name: p.name,
        price: Number(p.price),
        image: p.mainImage,
        quantity: 1,
        color: this.data.colors[this.data.selectedColor]
      });
    }
    wx.setStorageSync('cart', cart);
    this.updateCartCount();
    wx.showToast({ title: '已加入购物车', icon: 'success' });
  },

  // 立即购买
  buyNow() {
    // 先检查是否登录
    if (!app.requireLogin()) return;
    var p = this.data.product;
    if (!p) {
      wx.showToast({ title: '商品信息错误', icon: 'none' });
      return;
    }

    wx.setStorageSync('buyNow', {
      id: p.id,
      name: p.name,
      price: Number(p.price),
      image: p.mainImage,
      quantity: 1,
      color: this.data.colors[this.data.selectedColor]
    });
    wx.navigateTo({ url: '/pages/order/order?from=buynow' });
  },

  // 跳转到AI试戴（tryon是tabBar页，不能navigateTo，用缓存+switchTab）
  goTryon() {
    var flags = app.globalData.featureFlags || {};
    if (flags.aiTryon !== true) { wx.showToast({ title: 'AI试戴暂未开放', icon: 'none' }); return; }
    if (!app.requireLogin()) return;
    if (this.data.product) {
      wx.setStorageSync('tryonDirectProductId', this.data.product.id);
      wx.setStorageSync('tryonDirectProduct', {
        id: this.data.product.id,
        name: this.data.product.name,
        brand: this.data.product.brand || 'LensCabin',
        image: this.data.product.mainImage || '',
        price: this.data.product.price
      });
    }
    wx.switchTab({ url: '/pages/tryon/tryon' });
  },

  // 跳转到购物车
  goCart() {
    wx.switchTab({ url: '/pages/cart/cart' });
  },

  // 咨询客服（跳转客服聊天页，携带当前商品上下文，与PC商品页「咨询客服」一致）
  goCustomerService() {
    if (this.data.product) {
      wx.setStorageSync('cs_consult_product', {
        id: this.data.product.id,
        name: this.data.product.name,
        price: this.data.product.price,
        image: this.data.product.mainImage || ''
      });
    }
    wx.navigateTo({
      url: '/pages/customer-service/customer-service',
      // 2026-11-23（D10）：补 fail 回调，真机打不开时能直接看到 errMsg 定位问题
      fail: function(err) {
        console.log('打开客服页失败', err);
        wx.showToast({ title: '客服页打开失败：' + ((err && err.errMsg) || '未知错误'), icon: 'none' });
      }
    });
  },

  // 商品真实评价（2026-11-23 D7）：只取前 3 条展示；接口失败/无数据 → 静默隐藏整块，不白屏
  loadReviews(productId) {
    var that = this;
    if (!productId) return;
    wx.request({
      url: app.globalData.apiBase + '/reviews/product/' + productId,
      method: 'GET',
      success: function(res) {
        var d = (res.data && res.data.data) || null;
        if (!d || !d.reviews || !d.reviews.length) {
          that.setData({ reviewList: [], reviewTotal: 0, reviewAvg: '', reviewShow: false, reviewLoaded: true });
          return;
        }
        var list = d.reviews.slice(0, 3).map(function(r) {
          var rating = Number(r.rating) || 5;
          var images = (r.imageList && r.imageList.length) ? r.imageList.slice(0, 3) : [];
          // 相对路径补全域名（历史数据可能是 /uploads/... 形态）
          images = images.map(function(u) {
            return (u && u.indexOf('http') !== 0) ? ('https://lenscabin.com' + u) : u;
          });
          return {
            id: r.id,
            nickname: r.userNickname || '匿名顾客',
            rating: rating,
            starText: '★★★★★'.substring(0, rating),
            content: r.content || '',
            images: images,
            createdAtText: r.createdAtText || ''
          };
        });
        that.setData({
          reviewList: list,
          reviewTotal: d.total || list.length,
          // avgRating 后端已保留 1 位小数，这里只做展示兜底
          reviewAvg: (d.avgRating === null || d.avgRating === undefined) ? '' : String(d.avgRating),
          reviewShow: true,
          reviewLoaded: true
        });
      },
      fail: function(err) {
        console.log('商品评价加载失败（静默隐藏）', err);
        // reviewLoaded 保持 false → WXML 两个分支都不渲染，整块消失
        that.setData({ reviewList: [], reviewTotal: 0, reviewAvg: '', reviewShow: false });
      }
    });
  },

  // 评价图片预览
  previewReviewImage(e) {
    var ds = e.currentTarget.dataset || {};
    var urls = ds.urls || [];
    if (!urls.length) return;
    wx.previewImage({ current: ds.url || urls[0], urls: urls });
  },

  // 返回商品列表
  goBack() {
    wx.navigateBack();
  },

  // 分享
  onShareAppMessage() {
    if (this.data.product) {
      return {
        title: this.data.product.name + ' - LensCabin 试镜舱',
        path: app.sharePath('/pages/detail/detail?id=' + this.data.product.id)
      };
    }
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: app.sharePath('/pages/index/index')
    };
  }
});

// 描述 HTML: 相对图片路径转完整URL
function descHtml(html) {
  if (!html) return '';
  return String(html)
    .replace(/src="\/(uploads\/)/g, 'src="https://lenscabin.com/$1')
    .replace(/src='\/(uploads\/)/g, "src='https://lenscabin.com/$1");
}

// 元展示（后端已为元，如 398.00 -> "398"）：不做除100
function yuanStr(n) {
  if (!n && n !== 0) return '';
  var v = Number(n);
  if (isNaN(v)) return '';
  return v.toFixed(2).replace(/\.?0+$/, '');
}

// 分转元（去尾零）：100 -> "1"，12800 -> "128"
function fen2yuan(v) {
  var n = Number(v);
  if (!n && n !== 0) return '0';
  return (n / 100).toFixed(2).replace(/\.?0+$/, '');
}
