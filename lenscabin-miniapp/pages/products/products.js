// pages/products/products.js
var app = getApp();

Page({
  data: {
    products: [],
    filtered: [],
    categories: [],
    searchValue: '',
    activeCat: null,
    activeTab: 'all', // all=全部, hot=热门, new=新品, recommend=推荐
    showHot: true,
    showNew: true,
    showRecommend: true,
    aiTryon: false,
    loading: true
  },

  onShow() {
    var flags = app.globalData.featureFlags || {};
    this.setData({ aiTryon: flags.aiTryon === true });
  },

  applyFeatureFlags(flags) {
    this.setData({ aiTryon: flags && flags.aiTryon === true });
  },

  onLoad(options) {
    var that = this;

    // 加载工厂店装修配置
    wx.request({
      // 2026-12-16：装修配置跟随本次进店门店，不要写死 1。
      // 二级店有自己的装修配置（热门/新品/推荐开关），写死 1 会让二级店显示旗舰店的口径。
      url: app.globalData.apiBase + '/store/decoration?storeId=' + app.getEntryStoreId(),
      success: function(res) {
        if (res.data && res.data.success) {
          that.setData({
            showHot: res.data.showHot !== false,
            showNew: res.data.showNew !== false,
            showRecommend: res.data.showRecommend !== false
          });
        }
      }
    });

    // 加载分类
    wx.request({
      url: app.globalData.apiBase + '/categories',
      success: function(res) {
        if (res.data) {
          that.setData({ categories: res.data.categories || res.data || [] });
        }
      }
    });

    // 加载商品
    var url = app.globalData.apiBase + '/glasses/frames?page=1&limit=50';
    if (options.categoryId) {
      url += '&categoryId=' + options.categoryId;
      that.setData({ activeCat: parseInt(options.categoryId) });
    }

    wx.request({
      url: url,
      success: function(res) {
        console.log('商品列表API返回数据:', JSON.stringify(res.data).substring(0, 500));
        var list = [];
        if (res.data && res.data.items) {
          list = res.data.items;
        } else if (res.data && res.data.products) {
          list = res.data.products;
        } else if (res.data && res.data.data) {
          list = res.data.data;
        } else if (res.data && res.data.list) {
          list = res.data.list;
        } else if (res.data && res.data.result) {
          list = res.data.result;
        } else if (Array.isArray(res.data)) {
          list = res.data;
        }

        console.log('解析到商品列表，共' + list.length + '个商品');

        if (list.length === 0) {
          console.log('API返回商品列表为空');
          that.setData({ products: [], loading: false });
          return;
        }

        var products = list.map(function(p, index) {
          var brands = ['Ray-Ban', 'Oakley', 'Gentle Monster', 'Dior', 'Prada', 'Gucci'];
          var tags = ['新品', '热卖', '', '新品', '', '热卖'];
          var mainImage = p.main_image || p.mainImage || p.image || p.img || p.photo || '';
          // 将相对路径转换为完整的URL
          if (mainImage && mainImage.indexOf('http') !== 0) {
            mainImage = 'https://lenscabin.com' + mainImage;
          }
          // 如果还是没有图片，使用默认图片
          if (!mainImage) {
            mainImage = '';
          }
          console.log('商品' + index + '图片URL:', mainImage);
          return {
            id: p.id || p.frameId || (index + 1),
            name: p.name || p.title || p.frameName || '精选眼镜',
            brand: p.brand || p.brandName || brands[index % brands.length] || 'LensCabin',
            mainImage: mainImage,
            price: p.price ? fen2yuan(p.price) : (p.retailPrice ? fen2yuan(p.retailPrice) : (p.salePrice ? fen2yuan(p.salePrice) : '0')),
            originalPrice: p.original_price ? fen2yuan(p.original_price) : (p.marketPrice ? fen2yuan(p.marketPrice) : (p.originalPrice ? Number(p.originalPrice).toFixed(0) : null)),
            material: p.material || p.materialName || '',
            shape: p.shape || p.shapeName || '',
            categoryId: p.categoryId || p.category_id || null,
            tag: tags[index % tags.length] || ''
          };
        });

        that.setData({ products: products, loading: false });
        that.filter();
        console.log('商品列表加载完成，共' + products.length + '个商品');
      },
      fail: function(err) {
        console.log('商品列表API请求失败:', err);
        wx.showToast({ title: '商品列表加载失败', icon: 'none' });
        that.setData({ products: [], loading: false });
        that.filter();
      }
    });
  },

  // 搜索输入
  onSearchInput(e) {
    this.setData({ searchValue: e.detail.value });
    this.filter();
  },

  // 清除搜索
  clearSearch() {
    this.setData({ searchValue: '' });
    this.filter();
  },

  // 按分类筛选
  filterByCategory(e) {
    var catId = e.currentTarget.dataset.id;
    if (catId == 0) {
      this.setData({ activeCat: null });
    } else {
      this.setData({ activeCat: this.data.activeCat === catId ? null : catId });
    }
    this.filter();
  },

  // 清除所有筛选
  clearFilters() {
    this.setData({ searchValue: '', activeCat: null });
    this.filter();
  },

  // 切换分类标签
  switchTab(e) {
    var tab = e.currentTarget.dataset.tab;
    this.setData({ activeTab: tab });
    this.filter();
  },

  // 筛选逻辑
  filter() {
    var kw = this.data.searchValue.toLowerCase();
    var cat = this.data.activeCat;
    var tab = this.data.activeTab;
    var result = this.data.products;

    // 按分类标签筛选
    if (tab === 'hot') {
      result = result.filter(function(p) { return p.isHot || p.tag === '热卖'; });
    } else if (tab === 'new') {
      result = result.filter(function(p) { return p.isNew || p.tag === '新品'; });
    } else if (tab === 'recommend') {
      result = result.filter(function(p) { return p.isRecommend; });
    }

    if (cat) {
      result = result.filter(function(p) { return p.categoryId == cat; });
    }
    if (kw) {
      result = result.filter(function(p) {
        return (p.name || '').toLowerCase().indexOf(kw) >= 0 ||
               (p.brand || '').toLowerCase().indexOf(kw) >= 0 ||
               (p.material || '').toLowerCase().indexOf(kw) >= 0;
      });
    }

    this.setData({ filtered: result });
  },

  // 跳转到商品详情
  goDetail(e) {
    var id = e.currentTarget.dataset.id;
    wx.navigateTo({ url: '/pages/detail/detail?id=' + id });
  },

  // 跳转到AI试戴（tryon是tabBar页，不能navigateTo，用缓存+switchTab）
  goTryon(e) {
    var flags = app.globalData.featureFlags || {};
    if (flags.aiTryon !== true) { wx.showToast({ title: 'AI试戴暂未开放', icon: 'none' }); return; }
    var id = e.currentTarget.dataset.id;
    var product = this.data.products.find(function(p) { return p.id == id; });
    if (product) {
      wx.setStorageSync('tryonDirectProductId', id);
      wx.setStorageSync('tryonDirectProduct', {
        id: product.id,
        name: product.name,
        brand: product.brand || 'LensCabin',
        image: product.mainImage || '',
        price: product.price
      });
    }
    wx.switchTab({ url: '/pages/tryon/tryon' });
  },

  // 加入购物车
  addToCart(e) {
    var id = e.currentTarget.dataset.id;
    var product = this.data.products.find(function(p) { return p.id == id; });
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
    app.globalData.cartCount = cart.reduce(function(sum, item) { return sum + (item.quantity || 1); }, 0);
    wx.showToast({ title: '已加入购物车', icon: 'success' });
  },

  // 立即购买
  buyNow(e) {
    var id = e.currentTarget.dataset.id;
    var product = this.data.products.find(function(p) { return p.id == id; });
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
  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: app.sharePath('/pages/products/products')
    };
  }
});

// 分转元（去尾零）：100 -> "1"，12800 -> "128"
function fen2yuan(v) {
  var n = Number(v);
  if (!n && n !== 0) return '0';
  return (n / 100).toFixed(2).replace(/\.?0+$/, '');
}
