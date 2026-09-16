// pages/detail/detail.js
var app = getApp();

Page({
  data: {
    product: null,
    loading: true,
    selectedColor: 0,
    colors: ['#1a1a1a', '#8b7355', '#c0c0c0', '#d4a574'],
    cartCount: 0
  },

  onLoad(options) {
    var id = options.id;
    if (!id) {
      this.setData({ loading: false });
      return;
    }
    this.loadProduct(id);
  },

  onShow() {
    this.updateCartCount();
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
            price: p.price ? Number(p.price).toFixed(0) : (p.retailPrice ? Number(p.retailPrice).toFixed(0) : '0'),
            originalPrice: p.original_price ? Number(p.original_price).toFixed(0) : (p.marketPrice ? Number(p.marketPrice).toFixed(0) : null),
            description: p.description || '精选优质材料，舒适佩戴体验',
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
    wx.request({
      url: app.globalData.apiBase + '/glasses/frames?page=1&limit=50',
      success: function(res) {
        var list = [];
        if (res.data && res.data.items) {
          list = res.data.items;
        } else if (res.data && res.data.products) {
          list = res.data.products;
        } else if (Array.isArray(res.data)) {
          list = res.data;
        }

        var p = list.find(function(item) { return item.id == id; });
        if (p) {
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
            image2: '',
            image3: '',
            price: p.price ? Number(p.price).toFixed(0) : (p.retailPrice ? Number(p.retailPrice).toFixed(0) : '0'),
            originalPrice: p.original_price ? Number(p.original_price).toFixed(0) : (p.marketPrice ? Number(p.marketPrice).toFixed(0) : null),
            description: p.description || '精选优质材料，舒适佩戴体验',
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
          that.setData({ loading: false });
        }
      },
      fail: function() {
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

  // 跳转到AI试戴
  goTryon() {
    if (this.data.product) {
      wx.navigateTo({ url: '/pages/tryon/tryon?productId=' + this.data.product.id });
    } else {
      wx.switchTab({ url: '/pages/tryon/tryon' });
    }
  },

  // 跳转到购物车
  goCart() {
    wx.switchTab({ url: '/pages/cart/cart' });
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
        path: '/pages/detail/detail?id=' + this.data.product.id
      };
    }
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: '/pages/index/index'
    };
  }
});
