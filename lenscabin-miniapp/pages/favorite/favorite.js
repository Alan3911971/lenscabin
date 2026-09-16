// pages/favorite/favorite.js
var app = getApp();

Page({
  data: {
    favorites: []
  },

  onLoad() {
    this.loadFavorites();
  },

  onShow() {
    this.loadFavorites();
  },

  // 加载收藏列表
  loadFavorites() {
    var favorites = wx.getStorageSync('favorites') || [];
    // 处理图片URL
    favorites = favorites.map(function(item) {
      if (item.image && item.image.indexOf('http') !== 0) {
        item.image = 'https://lenscabin.com' + item.image;
      }
      return item;
    });
    this.setData({ favorites: favorites });
    console.log('加载收藏列表，共' + favorites.length + '个商品');
  },

  // 跳转到商品详情
  goDetail(e) {
    var id = e.currentTarget.dataset.id;
    wx.navigateTo({ url: '/pages/detail/detail?id=' + id });
  },

  // 移除收藏
  removeFavorite(e) {
    var id = e.currentTarget.dataset.id;
    var that = this;
    wx.showModal({
      title: '确认移除',
      content: '确定要移除这个收藏吗？',
      confirmColor: '#e74c3c',
      success: function(res) {
        if (res.confirm) {
          var favorites = that.data.favorites.filter(function(item) { return item.id != id; });
          wx.setStorageSync('favorites', favorites);
          that.setData({ favorites: favorites });
          wx.showToast({ title: '已移除', icon: 'success' });
        }
      }
    });
  },

  // 加入购物车
  addToCart(e) {
    var id = e.currentTarget.dataset.id;
    var product = this.data.favorites.find(function(item) { return item.id == id; });
    if (product) {
      var cart = wx.getStorageSync('cart') || [];
      var existing = cart.find(function(item) { return item.id == id; });
      if (existing) {
        existing.quantity += 1;
      } else {
        cart.push({
          id: product.id,
          name: product.name,
          price: product.price,
          image: product.image,
          quantity: 1,
          selected: true
        });
      }
      wx.setStorageSync('cart', cart);
      wx.showToast({ title: '已加入购物车', icon: 'success' });
    }
  },

  // 去购物
  goShopping() {
    wx.switchTab({ url: '/pages/products/products' });
  }
});
