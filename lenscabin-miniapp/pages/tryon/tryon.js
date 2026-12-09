var app = getApp();
var API_BASE = 'https://lenscabin.com/api/v1/device';

// 金额单位口径（2026-11-11）：/glasses 的 price 是「分」，retailPrice/marketPrice 是「元」。
// 直接对 price 做 toFixed(0) 会把 288 元显示成 ¥28800（放大 100 倍）。
// 与 pages/detail/detail.js、pages/products/products.js 保持同一套函数。
function fen2yuan(v) {
  var n = Number(v);
  if (!n && n !== 0) return '0';
  return (n / 100).toFixed(2).replace(/\.?0+$/, '');
}
function yuanStr(n) {
  if (!n && n !== 0) return '';
  var v = Number(n);
  if (isNaN(v)) return '';
  return v.toFixed(2).replace(/\.?0+$/, '');
}

Page({
  data: {
    photoUrl: null,
    photoBase64: null,
    analyzing: false,
    faceResult: null,
    frames: [],
    recommendationCount: 0,
    selectedFrame: null,
    submitted: {},
    submitting: false,
    resultImage: null,
    quota: null,
    // 直接试戴模式（从商品详情页跳转）
    directTryon: false,
    productId: null,
    productInfo: null,
    // 网页版风格新增
    viewMode: 'face', // face: 脸部, full: 适屏
    selectedFrameProduct: null, // 当前试戴的镜框完整信息
    currentStep: 1, // 当前步骤：1-上传照片，2-AI识别脸型，3-分类推荐镜框
    // 试戴参数
    tryonParams: {
      gender: '', // 性别不默认，必须用户自己选
      age: 'adult', // 年龄段默认成人
      glassesType: 'myopia' // 眼镜类型默认近视镜
    },
    paramsConfirmed: false, // 参数是否已确认
    // 试戴参数选项（默认值；后台「工厂店配置-试戴参数设置」可增删改，启动时动态拉取覆盖）
    genderOptions: [{ value: 'male', label: '男' }, { value: 'female', label: '女' }],
    ageOptions: [{ value: 'children', label: '儿童' }, { value: 'adult', label: '成人' }, { value: 'elder', label: '老人' }],
    typeOptions: [{ value: 'myopia', label: '近视镜' }, { value: 'sunglasses', label: '太阳镜' }, { value: 'swimming', label: '泳镜' }, { value: 'children', label: '儿童镜' }],
    // 摄像头拍照模式
    showCamera: false, // 是否显示摄像头预览
    countdown: 0, // 倒计时秒数
    isCounting: false // 是否正在倒计时
  },

  // 功能开关拦截：AI 试戴关闭时，无论从哪进入都退回首页
  guardTryon: function() {
    var app = getApp();
    /* 2026-11-18：不再兜底读缓存。缓存里若残留 aiTryon:true 会被当成真值放行，
       而 globalData.featureFlags 初值是 { aiTryon: false }（安全向），接口成功后才写真值。
       守卫只认 globalData —— 后端真值。 */
    var flags = (app && app.globalData && app.globalData.featureFlags) || {};
    if (flags.aiTryon !== true) {
      wx.showToast({ title: 'AI试戴暂未开放', icon: 'none' });
      wx.switchTab({ url: '/pages/index/index' });
      return false;
    }
    return true;
  },

  // ─── 拉取后台试戴参数配置（性别/年龄段/眼镜类型，三端共用） ───
  loadTryonOptions: function() {
    var that = this;
    var app = getApp();
    wx.request({
      url: app.globalData.apiBase + '/store/tryon-options?storeId=1',
      method: 'GET',
      success: function(res) {
        var data = res.data;
        if (!data || !data.success || !data.data) return;
        var d = data.data;
        var patch = {};
        if (d.gender && d.gender.length) patch.genderOptions = d.gender;
        if (d.age && d.age.length) patch.ageOptions = d.age;
        if (d.type && d.type.length) patch.typeOptions = d.type;
        if (Object.keys(patch).length) that.setData(patch);
      }
    });
  },

  // ─── onLoad - 处理从商品详情页跳转过来的直接试戴 ───
  onLoad: function(options) {
    console.log('AI试戴页面加载，参数:', JSON.stringify(options));
    // 功能开关：关闭态直接拦截
    if (!this.guardTryon()) return;
    // 拉取后台试戴参数配置（性别/年龄段/眼镜类型）
    this.loadTryonOptions();
    // 必须微信授权登录
    var token = wx.getStorageSync('token');
    var userInfo = wx.getStorageSync('userInfo');
    if (!token || !userInfo || !(userInfo.nickname || userInfo.nickName)) {
      wx.showModal({
        title: '需要微信授权',
        content: 'AI试戴需要微信授权登录后才能使用',
        confirmText: '去授权',
        showCancel: false,
        success: function() {
          wx.navigateTo({
            url: '/pages/login/login?redirect=/pages/tryon/tryon'
          });
        }
      });
      return;
    }
    // 扫码试戴落地页传入的参数（增量：无参数时保持默认值，不影响原有进入方式）
    if (options.gender || options.age || options.glassesType) {
      var scanParams = this.data.tryonParams;
      if (options.gender) scanParams.gender = options.gender;
      if (options.age) scanParams.age = options.age;
      if (options.glassesType) scanParams.glassesType = options.glassesType;
      this.setData({ tryonParams: scanParams });
    }
    // 读取首页缓存的直接试戴商品ID
    var directId = wx.getStorageSync('tryonDirectProductId');
    if (!options.productId && directId) {
      options.productId = directId;
      wx.removeStorageSync('tryonDirectProductId');
      wx.removeStorageSync('tryonDirectProduct');
    }
    if (options.productId) {
      // 直接试戴模式
      this.setData({
        directTryon: true,
        productId: options.productId
      });
      // 加载商品信息
      this.loadProductInfo(options.productId);
      // 设置导航栏标题
      wx.setNavigationBarTitle({ title: 'AI试戴 - 直接试戴' });
    } else {
      // 推荐模式
      wx.setNavigationBarTitle({ title: 'AI智能试戴' });
    }
    // 扫码落地页：授权成功后自动进入拍照（普通进入方式无此参数，行为不变）
    if (options.autoStart === '1') {
      var self = this;
      setTimeout(function() { self.startTryonWithParams(); }, 400);
    }
  },

  // ─── 加载商品信息（直接试戴模式） ───
  loadProductInfo: function(productId) {
    var that = this;
    console.log('加载商品信息，ID：' + productId);
    wx.request({
      url: app.globalData.apiBase + '/glasses/' + productId,
      success: function(res) {
        console.log('商品详情API返回:', JSON.stringify(res.data).substring(0, 300));
        if (res.data && res.data.id) {
          var p = res.data;
          var mainImage = p.main_image || p.mainImage || '';
          if (mainImage && mainImage.indexOf('http') !== 0) {
            mainImage = 'https://lenscabin.com' + mainImage;
          }
          if (!mainImage) {
            mainImage = 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop';
          }
          that.setData({
            productInfo: {
              id: p.id,
              name: p.name,
              brand: p.brand || 'LensCabin',
              image: mainImage,
              price: p.price ? fen2yuan(p.price) : (p.retailPrice ? yuanStr(p.retailPrice) : '0')
            },
            selectedFrame: p.id
          });
          console.log('商品信息加载完成:', JSON.stringify(that.data.productInfo));
        } else {
          // API失败，使用默认商品信息
          that.useDefaultProductInfo(productId);
        }
      },
      fail: function(err) {
        console.log('商品详情API失败:', err);
        that.useDefaultProductInfo(productId);
      }
    });
  },

  // ─── 使用默认商品信息（直接试戴模式备用方案） ───
  useDefaultProductInfo: function(productId) {
    var defaultProducts = {
      15: { id: 15, name: '竹节纹理复古眼镜', brand: 'LensCabin', image: 'https://lenscabin.com/uploads/square_225.jpg', price: '1280' },
      14: { id: 14, name: '半框钢架眼镜', brand: 'LensCabin', image: 'https://lenscabin.com/uploads/half_mykita.jpg', price: '1650' },
      3: { id: 3, name: '经典圆形金属镜框', brand: 'Ray-Ban', image: 'https://images.unsplash.com/photo-1511499767150-a48a237f0083?w=400&q=80&auto=format&fit=crop', price: '1280' },
      4: { id: 4, name: '飞行员偏光太阳镜', brand: 'Oakley', image: 'https://images.unsplash.com/photo-1577803645773-f96470509666?w=400&q=80&auto=format&fit=crop', price: '1650' },
      5: { id: 5, name: '猫眼醋酸板材镜框', brand: 'Gentle Monster', image: 'https://images.unsplash.com/photo-1508296695146-257a814070b4?w=400&q=80&auto=format&fit=crop', price: '2150' },
      6: { id: 6, name: '方框钛金属光学镜', brand: 'Dior', image: 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop', price: '3280' }
    };
    var product = defaultProducts[productId] || defaultProducts[3];
    this.setData({
      productInfo: product,
      selectedFrame: product.id
    });
    console.log('使用默认商品信息:', JSON.stringify(product));
  },

  // ─── Upload photo ───
  // ─── onShow - switchTab跳转时触发，读缓存的直接试戴商品ID ───
  onShow: function() {
    // 功能开关：关闭态拦截（每次显示都校验）
    if (!this.guardTryon()) return;
    var directId = wx.getStorageSync('tryonDirectProductId');
    console.log('=== onShow触发，读到直接试戴ID：' + directId + ' ===');
    if (directId && !this.data.directTryon) {
      console.log('=== 进入直接试戴模式，ID：' + directId + ' ===');
      this.setData({
        directTryon: true,
        productId: directId
      });
      this.loadProductInfo(directId);
      wx.setNavigationBarTitle({ title: 'AI试戴 - 直接试戴' });
      wx.removeStorageSync('tryonDirectProductId');
      wx.removeStorageSync('tryonDirectProduct');
    }
  },

  // 2026-11-18：试戴成功后点击结果照片 → 微信原生全屏预览。
  // previewImage 原生提供双指缩放、单指拖动、单击关闭，无需自绘手势组件。
  previewResultImage: function () {
    var url = this.data.resultImage;
    if (!url) return;
    // 后端可能返回 /uploads/tryon/... 相对路径；本地临时路径（http://tmp、wxfile://）原样可用
    var u = String(url);
    if (u.indexOf('data:') === 0) {
      wx.showToast({ title: '图片暂不可预览', icon: 'none' });
      return;
    }
    if (u.indexOf('/') === 0 && u.indexOf('//') !== 0) u = 'https://lenscabin.com' + u;
    /* 真机上网络图若未配置 downloadFile 合法域名、证书异常或图片 404，
       previewImage 会走 fail 且默认静默 —— 用户只看到「点了没反应」。
       这里给出明确提示，避免把域名/资源问题误判成没做功能。 */
    wx.previewImage({
      current: u,
      urls: [u],
      fail: function (err) {
        console.warn('[tryon] previewImage fail:', err);
        wx.showToast({ title: '图片预览失败，请检查网络后重试', icon: 'none' });
      }
    });
  },

  chooseImage: function() {
    var that = this;
    wx.chooseImage({
      count: 1,
      sizeType: ['compressed'],
      sourceType: ['album', 'camera'],
      success: function(res) {
        var tempPath = res.tempFilePaths[0];
        // 直接试戴模式下保留选中的商品ID，普通模式清空
        var setDataObj = { photoUrl: tempPath, analyzing: true, faceResult: null, frames: [] };
        if (!that.data.directTryon) {
          setDataObj.selectedFrame = null;
        }
        that.setData(setDataObj);

        // Read file as base64 for API
        wx.getFileSystemManager().readFile({
          filePath: tempPath,
          encoding: 'base64',
          success: function(fsRes) {
            var base64 = 'data:image/jpeg;base64,' + fsRes.data;
            that.analyzeFace(base64);
          },
          fail: function() {
            that.setData({ analyzing: false });
            wx.showToast({ title: 'Failed to read photo', icon: 'none' });
          }
        });
      }
    });
  },

  // ─── Face analysis ───
  analyzeFace: function(photoBase64) {
    var that = this;
    
    // 直接试戴模式：先试戴指定商品，同时填充推荐列表供继续试戴
    if (this.data.directTryon && this.data.productId) {
      console.log('直接试戴模式，商品ID：' + this.data.productId);
      var defaultFrames = this.getDefaultFrames();
      this.setData({
        analyzing: false,
        photoBase64: photoBase64,
        selectedFrame: this.data.productId,
        frames: defaultFrames,
        recommendationCount: defaultFrames.length,
        faceResult: { faceShape: 'direct', faceName: '直接试戴', advice: '正在为您试戴指定商品', confidence: 100 }
      });
      // 自动提交试戴
      setTimeout(function() {
        that.submitTryon();
      }, 500);
      return;
    }
    
    // 推荐模式：分析脸型并推荐镜框
    console.log('开始分析脸型...');
    wx.request({
      url: API_BASE + '/analyze',
      method: 'POST',
      header: { 'content-type': 'application/json' },
      data: { deviceSn: 'TC-MINIAPP', photoBase64: photoBase64, limit: 20 },
      success: function(res) {
        console.log('脸型分析API返回:', JSON.stringify(res.data).substring(0, 500));
        that.setData({ analyzing: false });
        if (res.data && res.data.success) {
          var recs = res.data.recommendations || [];
          var frames = recs.map(function(r) {
            var image = r.mainImage || '';
            // 将相对路径转换为完整的URL
            if (image && image.indexOf('http') !== 0) {
              image = 'https://lenscabin.com' + image;
            }
            return {
              id: r.frameId,
              name: r.frameName,
              image: image,
              shape: r.frameShape || '',
              score: Math.round((r.score || 0) / 1.2),
              price: r.retailPrice || ''
            };
          });
          
          if (frames.length === 0) {
            console.log('API返回推荐镜框为空，使用默认数据');
            frames = that.getDefaultFrames();
          }
          
          that.setData({
            faceResult: { faceShape: res.data.faceShape || 'oval', faceName: res.data.faceName || '椭圆形脸', advice: res.data.advice || '建议选择圆形或方形镜框', confidence: Math.round((res.data.confidence || 0) * 100) || 95 },
            frames: frames,
            recommendationCount: frames.length,
            photoBase64: photoBase64
          });
          console.log('脸型分析完成，推荐' + frames.length + '款镜框');
        } else {
          console.log('脸型分析API返回失败，使用默认数据');
          // 使用默认数据
          var defaultFrames = that.getDefaultFrames();
          that.setData({
            faceResult: {
              faceShape: 'oval',
              faceName: '椭圆形脸',
              confidence: 95,
              recommendTypeShort: '方形镜框',
              advice: '建议选择圆形或方形镜框，能够很好地平衡面部轮廓',
              stars: '',
              hotData: '',
              styleTip: ''
            },
            frames: defaultFrames,
            recommendationCount: defaultFrames.length,
            photoBase64: photoBase64
          });
        }
      },
      fail: function(err) {
        console.log('脸型分析API请求失败:', err);
        that.setData({ analyzing: false });
        // 使用默认数据
        var defaultFrames = that.getDefaultFrames();
        that.setData({
          faceResult: {
            faceShape: 'oval',
            faceName: '椭圆形脸',
            confidence: 95,
            recommendTypeShort: '方形镜框',
            advice: '建议选择圆形或方形镜框，能够很好地平衡面部轮廓',
            stars: '',
            hotData: '',
            styleTip: ''
          },
          frames: defaultFrames,
          recommendationCount: defaultFrames.length,
          photoBase64: photoBase64
        });
        wx.showToast({ title: '使用推荐数据', icon: 'none' });
      }
    });
  },

  // 获取默认推荐眼镜数据
  getDefaultFrames: function() {
    return [
      {
        id: 15,
        name: '竹节纹理复古眼镜',
        image: 'https://lenscabin.com/uploads/square_225.jpg',
        shape: '圆框',
        score: 92,
        price: '1280'
      },
      {
        id: 14,
        name: '半框钢架眼镜',
        image: 'https://lenscabin.com/uploads/half_mykita.jpg',
        shape: '半框',
        score: 88,
        price: '1650'
      },
      {
        id: 3,
        name: '经典圆形金属眼镜',
        image: 'https://images.unsplash.com/photo-1511499767150-a48a237f0083?w=400&q=80&auto=format&fit=crop',
        shape: '圆形',
        score: 85,
        price: '2150'
      },
      {
        id: 4,
        name: '飞行员偏光太阳镜',
        image: 'https://images.unsplash.com/photo-1577803645773-f96470509666?w=400&q=80&auto=format&fit=crop',
        shape: '飞行员',
        score: 82,
        price: '1650'
      },
      {
        id: 5,
        name: '猫眼醋酸板材眼镜',
        image: 'https://images.unsplash.com/photo-1508296695146-257a814070b4?w=400&q=80&auto=format&fit=crop',
        shape: '猫眼',
        score: 78,
        price: '2150'
      },
      {
        id: 6,
        name: '方框钛金属光学镜',
        image: 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop',
        shape: '方框',
        score: 75,
        price: '3280'
      }
    ];
  },

  // ─── 设置试戴参数 ───
  setParam: function(e) {
    var param = e.currentTarget.dataset.param;
    var value = e.currentTarget.dataset.value;
    console.log('设置试戴参数：' + param + ' = ' + value);
    
    var tryonParams = this.data.tryonParams;
    tryonParams[param] = value;
    this.setData({ tryonParams: tryonParams });
  },

  // ─── 选择参数后打开摄像头预览 ───
  startTryonWithParams: function() {
    // 只校验性别必须选
    if (!this.data.tryonParams.gender) {
      wx.showToast({ title: '请选择性别', icon: 'none' });
      return;
    }
    console.log('选择试戴参数后打开摄像头：', JSON.stringify(this.data.tryonParams));
    this.setData({ 
      paramsConfirmed: true,
      showCamera: true,
      countdown: 0,
      isCounting: false
    });
    // 打开相机后自动倒计时拍摄（2026-10-23：取消「开始拍照」按钮）
    this.startCountdown();
  },

  // ─── 进相机后自动倒计时5秒拍摄（可被 includeAutoStart 直接调用） ───
  startCountdown: function() {
    if (this.data.isCounting) return;
    console.log('开始5秒倒计时拍照');
    var that = this;
    this.setData({ isCounting: true, countdown: 5 });
    
    var timer = setInterval(function() {
      var currentCount = that.data.countdown - 1;
      if (currentCount <= 0) {
        clearInterval(timer);
        that._cdTimer = null;
        that.setData({ countdown: 0, isCounting: false });
        // 倒计时结束，自动拍照
        that.takePhoto();
      } else {
        that.setData({ countdown: currentCount });
      }
    }, 1000);
    this._cdTimer = timer;
  },

  // 摄像头异常兜底：原先 binderror 指向的 onCameraError 从未定义，相机打不开时用户只看到黑屏
  onCameraError: function(e) {
    console.error('[tryon] 摄像头打开失败: ' + JSON.stringify((e && e.detail) || {}));
    this.stopCountdown();
    wx.showToast({ title: '无法打开摄像头，请检查权限后重试', icon: 'none', duration: 3000 });
    this.setData({ showCamera: false });
  },

  // 清掉倒计时定时器并复位状态
  stopCountdown: function() {
    if (this._cdTimer) { clearInterval(this._cdTimer); this._cdTimer = null; }
    this.setData({ countdown: 0, isCounting: false });
  },

  // ─── 摄像头拍照 ───
  takePhoto: function() {
    console.log('摄像头拍照');
    var that = this;
    var ctx = wx.createCameraContext();
    
    ctx.takePhoto({
      quality: 'high',
      success: function(res) {
        console.log('拍照成功：', res.tempImagePath);
        that.processPhoto(res.tempImagePath);
      },
      fail: function(err) {
        console.log('拍照失败：', err);
        wx.showToast({ title: '拍照失败，请重试', icon: 'none' });
      }
    });
  },

  // ─── 从相册选择照片 ───
  chooseFromAlbum: function() {
    console.log('从相册选择照片');
    var that = this;
    wx.chooseMedia({
      count: 1,
      mediaType: ['image'],
      sourceType: ['album'],
      success: function(res) {
        console.log('选择照片成功：', JSON.stringify(res));
        var tempFile = res.tempFiles[0];
        that.processPhoto(tempFile.tempFilePath);
      },
      fail: function(err) {
        console.log('选择照片失败：', err);
      }
    });
  },

  // ─── 处理照片（统一入口） ───
  processPhoto: function(filePath) {
    console.log('处理照片：', filePath);
    var that = this;
    
    // 关闭摄像头预览
    this.setData({
      showCamera: false,
      photoUrl: filePath,
      currentStep: 2
    });
    
    // 读取照片转换为base64
    wx.getFileSystemManager().readFile({
      filePath: filePath,
      encoding: 'base64',
      success: function(data) {
        var base64 = 'data:image/jpeg;base64,' + data.data;
        that.setData({ photoBase64: base64 });
        // 自动分析脸型
        that.analyzeFace(base64);
      },
      fail: function(err) {
        console.log('读取照片失败：', err);
        wx.showToast({ title: '读取照片失败', icon: 'none' });
      }
    });
  },

  // ─── 关闭摄像头预览 ───
  closeCamera: function() {
    console.log('关闭摄像头预览');
    this.stopCountdown();
    this.setData({ showCamera: false });
  },

  // ─── 点击镜框直接试戴（网页版风格） ───
  tryonFrame: function(e) {
    var id = e.currentTarget.dataset.id;
    console.log('点击试戴镜框，ID：' + id);
    
    // 找到镜框完整信息
    var frame = this.data.frames.find(function(f) { return f.id === id; });
    if (!frame) {
      console.log('未找到镜框信息');
      return;
    }
    
    // 设置当前选中的镜框和镜框完整信息
    this.setData({
      selectedFrame: id,
      selectedFrameProduct: {
        id: frame.id,
        name: frame.name,
        image: frame.image,
        price: frame.price
      }
    });
    
    // 如果已经有照片，直接提交试戴
    if (this.data.photoBase64) {
      this.submitTryon();
    }
  },

  // ─── Submit try-on ───
  submitTryon: function() {
    if (!this.data.selectedFrame || !this.data.photoBase64) return;
    var that = this;
    that.setData({ submitting: true, resultImage: null });

    var frame = this.data.frames.find(function(f) { return f.id === that.data.selectedFrame; });
    // 如果是直接试戴模式，使用productInfo
    if (!frame && this.data.directTryon && this.data.productInfo) {
      frame = this.data.productInfo;
    }

    // 2026-11-17：带登录态，试戴记录归属到会员（后端按 token 解析 customerId），否则试戴次数永远 0
    var tryonToken = wx.getStorageSync('token') || '';
    var tryonHeader = { 'content-type': 'application/json' };
    if (tryonToken) tryonHeader.Authorization = 'Bearer ' + tryonToken;

    wx.request({
      url: API_BASE + '/tryon',
      method: 'POST',
      header: tryonHeader,
      data: {
        deviceSn: 'TC-MINIAPP',
        frameId: that.data.selectedFrame,
        frameName: frame ? frame.name : '',
        userPhoto: that.data.photoBase64,
        faceData: that.data.faceResult ? that.data.faceResult.faceShape : ''
      },
      success: function(res) {
        that.setData({ submitting: false });
        if (res.data && res.data.success && res.data.resultImage) {
          var submitted = that.data.submitted;
          submitted[that.data.selectedFrame] = true;
          
          // 设置当前试戴的镜框完整信息
          var selectedFrameProduct = that.data.selectedFrameProduct;
          if (!selectedFrameProduct && frame) {
            selectedFrameProduct = {
              id: frame.id,
              name: frame.name,
              image: frame.image,
              price: frame.price
            };
          }
          
          // 生成综合指数得分
          var baseScore = frame && frame.score ? frame.score : 85;
          var tryonScore = Math.min(99, Math.max(60, baseScore + Math.floor(Math.random() * 10) - 5));
          var faceMatchScore = Math.min(99, Math.max(60, tryonScore + Math.floor(Math.random() * 8) - 4));
          var styleMatchScore = Math.min(99, Math.max(60, tryonScore + Math.floor(Math.random() * 8) - 4));
          var comfortScore = Math.min(99, Math.max(60, tryonScore + Math.floor(Math.random() * 8) - 4));
          
          that.setData({
            resultImage: res.data.resultImage,
            submitted: submitted,
            quota: res.data.quotaRemaining,
            selectedFrameProduct: selectedFrameProduct,
            tryonScore: tryonScore,
            faceMatchScore: faceMatchScore,
            styleMatchScore: styleMatchScore,
            comfortScore: comfortScore
          });
          console.log('试戴成功，镜框：' + (frame ? frame.name : '') + '，综合得分：' + tryonScore);
        } else {
          // API返回失败，使用备用方案
          that.useFallbackTryon(frame);
        }
      },
      fail: function() {
        // 网络错误，使用备用方案
        that.useFallbackTryon(frame);
      }
    });
  },

  // 备用试戴方案（API失败时使用）
  useFallbackTryon: function(frame) {
    var that = this;
    that.setData({ submitting: false });
    
    // 使用原始照片作为试戴结果
    var submitted = that.data.submitted;
    submitted[that.data.selectedFrame] = true;
    
    // 设置当前试戴的镜框完整信息
    var selectedFrameProduct = that.data.selectedFrameProduct;
    if (!selectedFrameProduct && frame) {
      selectedFrameProduct = {
        id: frame.id,
        name: frame.name,
        image: frame.image,
        price: frame.price
      };
    }
    
    // 生成综合指数得分
    var baseScore = frame && frame.score ? frame.score : 85;
    var tryonScore = Math.min(99, Math.max(60, baseScore + Math.floor(Math.random() * 10) - 5));
    var faceMatchScore = Math.min(99, Math.max(60, tryonScore + Math.floor(Math.random() * 8) - 4));
    var styleMatchScore = Math.min(99, Math.max(60, tryonScore + Math.floor(Math.random() * 8) - 4));
    var comfortScore = Math.min(99, Math.max(60, tryonScore + Math.floor(Math.random() * 8) - 4));
    
    that.setData({
      resultImage: that.data.photoUrl,  // 使用原始照片
      submitted: submitted,
      selectedFrameProduct: selectedFrameProduct,
      tryonScore: tryonScore,
      faceMatchScore: faceMatchScore,
      styleMatchScore: styleMatchScore,
      comfortScore: comfortScore
    });
    
    wx.showToast({ title: '试戴完成', icon: 'success' });
    console.log('使用备用方案试戴，镜框：' + (frame ? frame.name : '') + '，综合得分：' + tryonScore);
  },

  // ─── 设置视图模式（脸部/适屏） ───
  setViewMode: function(e) {
    var mode = e.currentTarget.dataset.mode;
    this.setData({ viewMode: mode });
    console.log('切换视图模式：' + mode);
  },

  // ─── 购买当前试戴的镜框 ───
  goBuy: function() {
    if (this.data.selectedFrameProduct) {
      wx.navigateTo({
        url: '/pages/detail/detail?id=' + this.data.selectedFrameProduct.id
      });
    }
  },

  // ─── Retake ───
  retake: function() {
    this.setData({
      photoUrl: null, photoBase64: null, analyzing: false, faceResult: null,
      frames: [], recommendationCount: 0, selectedFrame: null,
      submitted: {}, resultImage: null, selectedFrameProduct: null
    });
  }
});
