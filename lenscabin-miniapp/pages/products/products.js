// pages/products/products.js
var app = getApp();

Page({
  data: {
    products: [],
    filtered: [],
    categories: [],
    searchValue: '',
    activeCat: null,
    loading: true
  },

  onLoad(options) {
    var that = this;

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
        var list = [];
        if (res.data && res.data.items) {
          list = res.data.items;
        } else if (res.data && res.data.products) {
          list = res.data.products;
        } else if (Array.isArray(res.data)) {
          list = res.data;
        }

        var products = list.map(function(p, index) {
          var brands = ['Ray-Ban', 'Oakley', 'Gentle Monster', 'Dior', 'Prada', 'Gucci'];
          var tags = ['新品', '热卖', '', '新品', '', '热卖'];
          var mainImage = p.main_image || p.mainImage || '';
          // 将相对路径转换为完整的URL
          if (mainImage && mainImage.indexOf('http') !== 0) {
            mainImage = 'https://lenscabin.com' + mainImage;
          }
          return {
            id: p.id,
            name: p.name,
            brand: p.brand || brands[index % brands.length] || 'LensCabin',
            mainImage: mainImage,
            price: p.price ? Number(p.price).toFixed(0) : (p.retailPrice ? Number(p.retailPrice).toFixed(0) : '0'),
            originalPrice: p.original_price ? Number(p.original_price).toFixed(0) : (p.marketPrice ? Number(p.marketPrice).toFixed(0) : null),
            material: p.material || '',
            shape: p.shape || '',
            categoryId: p.categoryId,
            tag: tags[index % tags.length] || ''
          };
        });

        that.setData({ products: products, loading: false });
        that.filter();
      },
      fail: function() {
        that.setData({ loading: false });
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

  // 筛选逻辑
  filter() {
    var kw = this.data.searchValue.toLowerCase();
    var cat = this.data.activeCat;
    var result = this.data.products;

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

  // 跳转到AI试戴
  goTryon(e) {
    var id = e.currentTarget.dataset.id;
    wx.navigateTo({ url: '/pages/tryon/tryon?productId=' + id });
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

  // 分享
  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: '/pages/products/products'
    };
  }
});
