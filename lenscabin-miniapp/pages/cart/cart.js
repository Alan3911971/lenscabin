// pages/cart/cart.js
var app = getApp();

Page({
  data: {
    items: [],
    total: '0.00',
    selectedCount: 0,
    allSelected: false,
    recommendProducts: []
  },

  onShow() {
    this.loadCart();
    this.loadRecommendProducts();
  },

  // 加载购物车
  loadCart() {
    var cart = wx.getStorageSync('cart') || [];
    // 确保每个商品都有selected属性，默认选中，并将相对路径转换为完整的URL
    var items = cart.map(function(item) {
      if (item.selected === undefined) {
        item.selected = true;
      }
      // 将相对路径转换为完整的URL
      if (item.image && item.image.indexOf('http') !== 0) {
        item.image = 'https://lenscabin.com' + item.image;
      }
      return item;
    });

    this.setData({ items: items });
    this.calculateTotal();
    this.updateAllSelected();
  },

  // 计算总价
  calculateTotal() {
    var total = 0;
    var selectedCount = 0;
    for (var i = 0; i < this.data.items.length; i++) {
      if (this.data.items[i].selected) {
        total += (this.data.items[i].price || 0) * (this.data.items[i].quantity || 1);
        selectedCount += 1;
      }
    }
    this.setData({
      total: total.toFixed(2),
      selectedCount: selectedCount
    });
  },

  // 更新全选状态
  updateAllSelected() {
    var allSelected = this.data.items.length > 0 && this.data.items.every(function(item) {
      return item.selected;
    });
    this.setData({ allSelected: allSelected });
  },

  // 切换商品选择
  toggleSelect(e) {
    var id = e.currentTarget.dataset.id;
    var items = this.data.items;
    for (var i = 0; i < items.length; i++) {
      if (items[i].id == id) {
        items[i].selected = !items[i].selected;
        break;
      }
    }
    wx.setStorageSync('cart', items);
    this.setData({ items: items });
    this.calculateTotal();
    this.updateAllSelected();
  },

  // 全选/取消全选
  toggleSelectAll() {
    var newState = !this.data.allSelected;
    var items = this.data.items.map(function(item) {
      item.selected = newState;
      return item;
    });
    wx.setStorageSync('cart', items);
    this.setData({ items: items, allSelected: newState });
    this.calculateTotal();
  },

  // 增加数量
  incr(e) {
    var id = e.currentTarget.dataset.id;
    var cart = wx.getStorageSync('cart') || [];
    for (var i = 0; i < cart.length; i++) {
      if (cart[i].id == id) {
        cart[i].quantity += 1;
        break;
      }
    }
    wx.setStorageSync('cart', cart);
    this.loadCart();
  },

  // 减少数量
  decr(e) {
    var id = e.currentTarget.dataset.id;
    var cart = wx.getStorageSync('cart') || [];
    for (var i = 0; i < cart.length; i++) {
      if (cart[i].id == id) {
        cart[i].quantity -= 1;
        if (cart[i].quantity <= 0) {
          cart.splice(i, 1);
        }
        break;
      }
    }
    wx.setStorageSync('cart', cart);
    this.loadCart();
  },

  // 删除商品
  removeItem(e) {
    var id = e.currentTarget.dataset.id;
    var that = this;
    wx.showModal({
      title: '确认删除',
      content: '确定要从购物车中删除这件商品吗？',
      confirmColor: '#e74c3c',
      success: function(res) {
        if (res.confirm) {
          var cart = wx.getStorageSync('cart') || [];
          cart = cart.filter(function(item) { return item.id != id; });
          wx.setStorageSync('cart', cart);
          that.loadCart();
          wx.showToast({ title: '已删除', icon: 'success' });
        }
      }
    });
  },

  // 加载推荐商品
  loadRecommendProducts() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/glasses/frames?page=1&limit=6',
      success: function(res) {
        if (res.data && res.data.items) {
          var products = res.data.items.map(function(p) {
            var mainImage = p.main_image || '';
            // 将相对路径转换为完整的URL
            if (mainImage && mainImage.indexOf('http') !== 0) {
              mainImage = 'https://lenscabin.com' + mainImage;
            }
            return {
              id: p.id,
              name: p.name,
              mainImage: mainImage,
              price: p.price ? (Number(p.price) / 100).toFixed(0) : '0'
            };
          });
          that.setData({ recommendProducts: products });
        }
      }
    });
  },

  // 跳转到商品详情
  goDetail(e) {
    var id = e.currentTarget.dataset.id;
    wx.navigateTo({ url: '/pages/detail/detail?id=' + id });
  },

  // 去购物
  goShopping() {
    wx.switchTab({ url: '/pages/products/products' });
  },

  // 结算
  checkout() {
    if (!app.requireLogin()) return;
    if (this.data.selectedCount === 0) {
      wx.showToast({ title: '请选择商品', icon: 'none' });
      return;
    }

    var selectedItems = this.data.items.filter(function(item) {
      return item.selected;
    });

    if (selectedItems.length === 0) {
      wx.showToast({ title: '购物车是空的', icon: 'none' });
      return;
    }

    wx.setStorageSync('checkoutCart', selectedItems);
    wx.navigateTo({ url: '/pages/order/order?from=cart' });
  },

  // 分享
  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: app.sharePath('/pages/index/index')
    };
  }
});
