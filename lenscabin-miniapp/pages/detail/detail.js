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
            price: p.price ? fen2yuan(p.price) : (p.retailPrice ? fen2yuan(p.retailPrice) : '0'),
            originalPrice: p.original_price ? fen2yuan(p.original_price) : (p.marketPrice ? fen2yuan(p.marketPrice) : null),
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
            mainImage = 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop';
          }
          var product = {
            id: p.id,
            name: p.name || p.title || '精选眼镜',
            brand: p.brand || p.brandName || 'LensCabin',
            mainImage: mainImage,
            image2: '',
            image3: '',
            price: p.price ? fen2yuan(p.price) : (p.retailPrice ? fen2yuan(p.retailPrice) : (p.salePrice ? fen2yuan(p.salePrice) : '0')),
            originalPrice: p.original_price ? fen2yuan(p.original_price) : (p.marketPrice ? fen2yuan(p.marketPrice) : (p.originalPrice ? Number(p.originalPrice).toFixed(0) : null)),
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
          console.log('未找到商品ID=' + id + '，使用默认商品数据');
          that.useDefaultProduct(id);
        }
      },
      fail: function(err) {
        console.log('商品列表API失败:', err);
        that.useDefaultProduct(id);
      }
    });
  },

  // 默认商品数据（终极备用方案）
  useDefaultProduct(id) {
    var defaultProducts = [
      { id: 1, name: '经典圆形金属镜框', brand: 'Ray-Ban', price: '1280', originalPrice: '1680', material: '金属', shape: '圆形', weight: '18', image: 'https://images.unsplash.com/photo-1511499767150-a48a237f0083?w=400&q=80&auto=format&fit=crop' },
      { id: 2, name: '飞行员偏光太阳镜', brand: 'Oakley', price: '1650', originalPrice: null, material: '金属', shape: '飞行员', weight: '22', image: 'https://images.unsplash.com/photo-1572635196237-14b3f281503f?w=400&q=80&auto=format&fit=crop' },
      { id: 3, name: '猫眼醋酸板材镜框', brand: 'Gentle Monster', price: '2150', originalPrice: null, material: '板材', shape: '猫眼', weight: '25', image: 'https://images.unsplash.com/photo-1577803645773-f96470509666?w=400&q=80&auto=format&fit=crop' },
      { id: 4, name: '方框钛金属光学镜', brand: 'Dior', price: '3280', originalPrice: '3880', material: '钛金属', shape: '方框', weight: '15', image: 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop' }
    ];

    var p = defaultProducts.find(function(item) { return item.id == id; }) || defaultProducts[0];
    var product = {
      id: p.id,
      name: p.name,
      brand: p.brand,
      mainImage: p.image,
      image2: '',
      image3: '',
      price: p.price,
      originalPrice: p.originalPrice,
      description: '精选优质材料，舒适佩戴体验。专业验光师推荐，适合日常佩戴。',
      material: p.material,
      shape: p.shape,
      weight: p.weight
    };

    if (product.originalPrice && Number(product.originalPrice) > 0) {
      product.discount = (Number(product.price) / Number(product.originalPrice) * 10).toFixed(1);
    }

    console.log('使用默认商品数据:', JSON.stringify(product).substring(0, 300));
    this.setData({ product: product, loading: false });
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

  // 跳转到AI试戴（tryon是tabBar页，不能navigateTo，用缓存+switchTab）
  goTryon() {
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

// 描述 HTML: 相对图片路径转完整URL
function descHtml(html) {
  if (!html) return '';
  return String(html)
    .replace(/src="\/(uploads\/)/g, 'src="https://lenscabin.com/$1')
    .replace(/src='\/(uploads\/)/g, "src='https://lenscabin.com/$1");
}

// 分转元（去尾零）：100 -> "1"，12800 -> "128"
function fen2yuan(v) {
  var n = Number(v);
  if (!n && n !== 0) return '0';
  return (n / 100).toFixed(2).replace(/\.?0+$/, '');
}
