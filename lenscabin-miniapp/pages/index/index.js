// pages/index/index.js
var app = getApp();

Page({
  data: {
    storeName: "LensCabin",
    banners: [
      { id: 1, image: 'https://images.unsplash.com/photo-1577803645773-f96470509666?w=800&q=80&auto=format&fit=crop', title: '大海与眼镜', desc: '夏日海边，时尚随行' },
      { id: 2, image: 'https://images.unsplash.com/photo-1591076482161-42ce6da69f67?w=800&q=80&auto=format&fit=crop', title: '书本与眼镜', desc: '知识视界，清晰可见' },
      { id: 3, image: 'https://images.unsplash.com/photo-1511499767150-a48a237f0083?w=800&q=80&auto=format&fit=crop', title: 'AI智能试戴', desc: '足不出户，体验百变风格' },
      { id: 4, image: 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=800&q=80&auto=format&fit=crop', title: '品牌精选', desc: '全球大牌，正品保障' },
      { id: 5, image: 'https://images.unsplash.com/photo-1508296695146-257a814070b4?w=800&q=80&auto=format&fit=crop', title: '太阳镜系列', desc: '防晒护眼，时尚百搭' },
      { id: 6, image: 'https://images.unsplash.com/photo-1615485290382-441e4d049cb5?w=800&q=80&auto=format&fit=crop', title: '儿童眼镜', desc: '守护孩子的清晰视界' }
    ],
    brands: [
      'Ray-Ban', 'Oakley', 'Prada', 'Gucci', 'Dior',
      'Gentle Monster', 'Warby Parker', 'Moscot', 'Lindberg', 'Mykita'
    ],
    categories: [
      { id: 1, name: '光学镜架', count: 246, image: 'https://images.unsplash.com/photo-1591076482161-42ce6da69f67?w=400&q=80&auto=format&fit=crop' },
      { id: 2, name: '太阳镜', count: 183, image: 'https://images.unsplash.com/photo-1508296695146-257a814070b4?w=400&q=80&auto=format&fit=crop' },
      { id: 3, name: '蓝光防护', count: 97, image: 'https://images.unsplash.com/photo-1577803645773-f96470509666?w=400&q=80&auto=format&fit=crop' },
      { id: 4, name: '儿童眼镜', count: 64, image: 'https://images.unsplash.com/photo-1615485290382-441e4d049cb5?w=400&q=80&auto=format&fit=crop' }
    ],
    hotProducts: [],
    features: [
      { icon: '🔍', title: '专业验光合作', desc: '与全国200+家专业验光机构合作' },
      { icon: '🚚', title: '免费配送', desc: '全场免运费，30天无理由退换' },
      { icon: '🛡️', title: '正品保障', desc: '品牌直供正品，附赠两年质保' }
    ],
    reviews: [
      {
        name: '陈小雅',
        product: 'Classic Round',
        text: 'AI试戴功能太方便了！试了好几款最后选了个完全没想到的风格，收到实物比预览效果还要好。',
        avatar: 'https://images.unsplash.com/photo-1605993439219-9d09d2020fa5?w=80&q=80&auto=format&fit=crop'
      },
      {
        name: '张明远',
        product: 'Blue Light Shield',
        text: '第二次在LensCabin买了，品质一如既往的好。这次选了蓝光防护镜，办公一整天眼睛舒服多了。',
        avatar: 'https://images.unsplash.com/photo-1599661046289-e31897846e41?w=80&q=80&auto=format&fit=crop'
      },
      {
        name: '李安妮',
        product: 'Aviator Sunglasses',
        text: '从下单到收到货不到48小时，包装非常精美，还有手写感谢卡。这个体验比线下配镜还要好。',
        avatar: 'https://images.unsplash.com/photo-1595853035070-59a39fe84de3?w=80&q=80&auto=format&fit=crop'
      }
    ]
  },

  onLoad() {
    this.loadHotProducts();
  },

  onShow() {
    // 页面显示时刷新购物车数量
    this.updateCartCount();
  },

  // 加载热门商品
  loadHotProducts() {
    var that = this;
    console.log('开始加载热门商品...');
    wx.request({
      url: app.globalData.apiBase + '/glasses/frames?page=1&limit=4',
      success: function(res) {
        console.log('API返回数据:', JSON.stringify(res.data).substring(0, 500));
        if (res.data && res.data.items && res.data.items.length > 0) {
          var products = res.data.items.map(function(p, index) {
            var tags = ['新品', '热卖', '', '新品'];
            var brands = ['Ray-Ban', 'Oakley', 'Gentle Monster', 'Dior'];
            var colors = [
              ['#1a1a1a', '#8b7355', '#c0c0c0'],
              ['#1a1a1a', '#2c3e50'],
              ['#8b4513', '#1a1a1a', '#d4a574'],
              ['#c0c0c0', '#1a1a1a']
            ];
            var mainImage = p.main_image || p.mainImage || '';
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
              id: p.id,
              name: p.name,
              brand: brands[index] || 'LensCabin',
              mainImage: mainImage,
              price: p.price != null && Number(p.price) > 0 ? (Number(p.price) / 100).toFixed(2).replace(/\.?0+$/, '') : (p.retailPrice ? Number(p.retailPrice).toFixed(2).replace(/\.?0+$/, '') : '0'),
              originalPrice: p.original_price ? (Number(p.original_price) / 100).toFixed(2).replace(/\.?0+$/, '') : (p.marketPrice ? Number(p.marketPrice).toFixed(2).replace(/\.?0+$/, '') : null),
              tag: tags[index] || '',
              colors: colors[index] || ['#1a1a1a']
            };
          });
          that.setData({ hotProducts: products });
          console.log('热门商品加载完成，共' + products.length + '个商品');
        } else {
          console.log('API返回数据格式不对，使用默认数据');
          that.loadDefaultProducts();
        }
      },
      fail: function(err) {
        console.log('API请求失败:', err);
        // 加载失败时使用默认数据
        that.loadDefaultProducts();
      }
    });
  },

  // 加载默认商品数据
  loadDefaultProducts() {
    this.setData({
      hotProducts: [
        { id: 1, name: '经典圆形金属镜框', brand: 'Ray-Ban', mainImage: 'https://lenscabin.com/uploads/square_225.jpg', price: '1280', originalPrice: '1680', tag: '新品', colors: ['#1a1a1a', '#8b7355', '#c0c0c0'] },
        { id: 2, name: '飞行员偏光太阳镜', brand: 'Oakley', mainImage: 'https://lenscabin.com/uploads/half_mykita.jpg', price: '1650', originalPrice: null, tag: '热卖', colors: ['#1a1a1a', '#2c3e50'] },
        { id: 3, name: '猫眼醋酸板材镜框', brand: 'Gentle Monster', mainImage: 'https://images.unsplash.com/photo-1511499767150-a48a237f0083?w=400&q=80&auto=format&fit=crop', price: '2150', originalPrice: null, tag: '', colors: ['#8b4513', '#1a1a1a', '#d4a574'] },
        { id: 4, name: '方框钛金属光学镜', brand: 'Dior', mainImage: 'https://images.unsplash.com/photo-1577803645773-f96470509666?w=400&q=80&auto=format&fit=crop', price: '3280', originalPrice: '3880', tag: '新品', colors: ['#c0c0c0', '#1a1a1a'] }
      ]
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
    wx.switchTab({ url: '/pages/tryon/tryon' });
  },

  // 带商品跳转到AI试戴（tryon是tabBar页，不能navigateTo，用缓存+switchTab）
  goTryonWithProduct(e) {
    var id = e.currentTarget.dataset.id;
    var product = this.data.hotProducts.find(function(p) { return p.id == id; });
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
    var product = this.data.hotProducts.find(function(p) { return p.id == id; });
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
    var product = this.data.hotProducts.find(function(p) { return p.id == id; });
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
      path: '/pages/index/index'
    };
  }
});
