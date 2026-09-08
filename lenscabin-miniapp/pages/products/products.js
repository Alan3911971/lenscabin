var app = getApp();
Page({
  data: { products: [], filtered: [], categories: [], searchValue: '', activeCat: null, loading: true },
  onLoad(o) {
    var that = this;
    // Load categories
    wx.request({
      url: app.globalData.apiBase + '/categories',
      success(res) {
        if (res.data) that.setData({ categories: res.data.categories || res.data || [] });
      }
    });
    // Load products
    var url = app.globalData.apiBase + '/products?page=0&size=50';
    if (o.categoryId) {
      url += '&categoryId=' + o.categoryId;
      that.setData({ activeCat: parseInt(o.categoryId) });
    }
    wx.request({
      url: url,
      success(res) {
        var list = [];
        if (res.data && res.data.products) list = res.data.products;
        else if (Array.isArray(res.data)) list = res.data;
        that.setData({ products: list.map(function(p) { return { id: p.id, name: p.name, mainImage: p.mainImage, price: p.price || p.retailPrice, categoryId: p.categoryId }; }), loading: false });
        that.filter();
      },
      fail() { that.setData({ loading: false }); }
    });
  },
  onSearchInput(e) {
    this.setData({ searchValue: e.detail.value });
    this.filter();
  },
  filterByCategory(e) {
    var catId = e.currentTarget.dataset.id;
    this.setData({ activeCat: this.data.activeCat === catId ? null : catId });
    this.filter();
  },
  filter() {
    var kw = this.data.searchValue.toLowerCase();
    var cat = this.data.activeCat;
    var result = this.data.products;
    if (cat) result = result.filter(function(p) { return p.categoryId == cat; });
    if (kw) result = result.filter(function(p) { return (p.name || '').toLowerCase().indexOf(kw) >= 0; });
    this.setData({ filtered: result });
  },
  addToCart(e) {
    var id = e.currentTarget.dataset.id;
    wx.request({
      url: app.globalData.apiBase + '/cart/add',
      method: 'POST',
      data: { productId: id, quantity: 1 },
      success: function() { wx.showToast({ title: '已加入购物车', icon: 'success' }); },
      fail: function() { wx.showToast({ title: '加入失败', icon: 'none' }); }
    });
  }
});
