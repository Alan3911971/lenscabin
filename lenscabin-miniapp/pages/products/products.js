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
            mainImage = 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop';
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
        // 加载失败时使用默认数据
        that.loadDefaultProducts();
      }
    });
  },

  // 加载默认商品数据
  loadDefaultProducts() {
    var defaultProducts = [
      { id: 15, name: '竹节纹理复古眼镜', brand: 'LensCabin', mainImage: 'https://lenscabin.com/uploads/square_225.jpg', price: '1', originalPrice: '368', material: '板材', shape: '圆框', categoryId: 2, tag: '新品' },
      { id: 14, name: '半框钢架眼镜', brand: 'LensCabin', mainImage: 'https://lenscabin.com/uploads/half_mykita.jpg', price: '1', originalPrice: null, material: '金属', shape: '半框', categoryId: 2, tag: '热卖' },
      { id: 3, name: '经典圆形金属镜框', brand: 'Ray-Ban', mainImage: 'https://images.unsplash.com/photo-1511499767150-a48a237f0083?w=400&q=80&auto=format&fit=crop', price: '1280', originalPrice: '1680', material: '金属', shape: '圆形', categoryId: 1, tag: '' },
      { id: 4, name: '飞行员偏光太阳镜', brand: 'Oakley', mainImage: 'https://images.unsplash.com/photo-1577803645773-f96470509666?w=400&q=80&auto=format&fit=crop', price: '1650', originalPrice: null, material: '金属', shape: '飞行员', categoryId: 2, tag: '新品' },
      { id: 5, name: '猫眼醋酸板材镜框', brand: 'Gentle Monster', mainImage: 'https://images.unsplash.com/photo-1508296695146-257a814070b4?w=400&q=80&auto=format&fit=crop', price: '2150', originalPrice: null, material: '板材', shape: '猫眼', categoryId: 1, tag: '' },
      { id: 6, name: '方框钛金属光学镜', brand: 'Dior', mainImage: 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop', price: '3280', originalPrice: '3880', material: '钛金属', shape: '方框', categoryId: 1, tag: '热卖' }
    ];
    this.setData({ products: defaultProducts, loading: false });
    this.filter();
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

  // 跳转到AI试戴（tryon是tabBar页，不能navigateTo，用缓存+switchTab）
  goTryon(e) {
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
      path: '/pages/products/products'
    };
  }
});

// 分转元（去尾零）：100 -> "1"，12800 -> "128"
function fen2yuan(v) {
  var n = Number(v);
  if (!n && n !== 0) return '0';
  return (n / 100).toFixed(2).replace(/\.?0+$/, '');
}
