var app = getApp();
var API_BASE = 'https://lenscabin.com/api/v1/device';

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
      gender: '', // male: 男, female: 女
      age: 'adult', // child: 儿童, adult: 成人, old: 老年
      glassesType: 'myopia' // myopia: 近视镜, sunglasses: 太阳镜, swimming: 泳镜, kids: 儿童镜
    },
    paramsConfirmed: false, // 参数是否已确认
    // 摄像头拍照模式
    showCamera: false, // 是否显示摄像头预览
    countdown: 0, // 倒计时秒数
    isCounting: false // 是否正在倒计时
  },

  // ─── onLoad - 处理从商品详情页跳转过来的直接试戴 ───
  onLoad: function(options) {
    console.log('AI试戴页面加载，参数:', JSON.stringify(options));
    
    // 检查登录状态
    var token = wx.getStorageSync('token');
    var userInfo = wx.getStorageSync('userInfo');
    if (!token || !userInfo || !userInfo.phone) {
      // 未登录，跳转到登录页面
      wx.showToast({
        title: '请先登录',
        icon: 'none',
        duration: 2000
      });
      setTimeout(function() {
        wx.navigateTo({
          url: '/pages/login/login?redirect=/pages/tryon/tryon'
        });
      }, 1500);
      return;
    }

    // 启动空闲自动退出定时器
    this.startIdleTimer();
    
    // 从缓存读取直接试戴商品（tabBar页跳转不能带参数，用缓存传递）
    var directId = wx.getStorageSync('tryonDirectProductId');
    var directProduct = wx.getStorageSync('tryonDirectProduct');
    if (!options.productId && directId) {
      options.productId = directId;
      // 清除缓存，避免下次进入误触发
      wx.removeStorageSync('tryonDirectProductId');
      wx.removeStorageSync('tryonDirectProduct');
    }
    if (options.productId) {
      // 直接试戴模式
      this.setData({
        directTryon: true,
        productId: options.productId
      });
      // 有完整商品信息直接用，否则请求加载
      if (directProduct && String(directProduct.id) === String(options.productId)) {
        var mainImage = directProduct.image || '';
        if (mainImage && mainImage.indexOf('http') !== 0) {
          mainImage = 'https://lenscabin.com' + mainImage;
        }
        this.setData({
          productInfo: {
            id: directProduct.id,
            name: directProduct.name,
            brand: directProduct.brand || 'LensCabin',
            image: mainImage,
            price: directProduct.price ? Number(directProduct.price) : '0'
          },
          selectedFrame: directProduct.id
        });
        console.log('从缓存加载商品信息:', JSON.stringify(this.data.productInfo));
      } else {
        // 加载商品信息
        this.loadProductInfo(options.productId);
      }
      // 设置导航栏标题
      wx.setNavigationBarTitle({ title: 'AI试戴 - 直接试戴' });
    } else {
      // 推荐模式
      wx.setNavigationBarTitle({ title: 'AI智能试戴' });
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

          that.setData({
            productInfo: {
              id: p.id,
              name: p.name,
              brand: p.brand || 'LensCabin',
              image: mainImage,
              price: p.price ? fen2yuan(p.price) : (p.retailPrice ? Number(p.retailPrice) : '0')
            },
            selectedFrame: p.id
          });
          console.log('商品信息加载完成:', JSON.stringify(that.data.productInfo));
        } else {
          // API失败，不加载演示数据
          wx.showToast({ title: '商品信息加载失败', icon: 'none' });
        }
      },
      fail: function(err) {
        console.log('商品详情API失败:', err);
        wx.showToast({ title: '商品信息加载失败', icon: 'none' });
      }
    });
  },

  // ─── Upload photo ───
  chooseImage: function() {
    var that = this;
    wx.chooseImage({
      count: 1,
      sizeType: ['compressed'],
      sourceType: ['album', 'camera'],
      success: function(res) {
        var tempPath = res.tempFilePaths[0];
        that.setData({ photoUrl: tempPath, analyzing: true, faceResult: null, frames: [], selectedFrame: null });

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
    // 确保显示AI转圈
    this.setData({ analyzing: true });
    
    // 直接试戴模式：跳过推荐，直接试戴指定商品
    if (this.data.directTryon && this.data.productId) {
      console.log('直接试戴模式，商品ID：' + this.data.productId);
      this.setData({
        analyzing: false,
        photoBase64: photoBase64,
        selectedFrame: this.data.productId,
        faceResult: { faceShape: 'direct', faceName: '直接试戴', advice: '正在为您试戴指定商品', confidence: 100 }
      });
      // 自动提交试戴（保持转圈直到结果返回）
      this.setData({ analyzing: false, submitting: true });
      setTimeout(function() {
        that.submitTryon();
      }, 300);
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
            console.log('API返回推荐镜框为空');
            that.setData({ analyzing: false });
            wx.showModal({
              title: '暂无推荐',
              content: '未找到合适的眼镜，请换一张正面照片重试',
              showCancel: false,
              confirmText: '知道了'
            });
            return;
          }
          
          that.setData({
            faceResult: { faceShape: res.data.faceShape || 'oval', faceName: res.data.faceName || '椭圆形脸', advice: res.data.advice || '建议选择圆形或方形镜框', confidence: Math.round((res.data.confidence || 0) * 100) || 95 },
            frames: frames,
            recommendationCount: frames.length,
            photoBase64: photoBase64
          });
          console.log('脸型分析完成，推荐' + frames.length + '款镜框');
        } else {
          console.log('脸型分析API返回失败:', JSON.stringify(res.data));
          that.setData({ analyzing: false });
          var errMsg = (res.data && res.data.message) ? res.data.message : '脸型分析失败，请重试';
          wx.showModal({
            title: '分析失败',
            content: errMsg,
            showCancel: false,
            confirmText: '知道了'
          });
        }
      },
      fail: function(err) {
        console.log('脸型分析API请求失败:', JSON.stringify(err));
        that.setData({ analyzing: false });
        wx.showModal({
          title: '网络错误',
          content: '脸型分析请求未发送成功，请检查网络后重试',
          showCancel: false,
          confirmText: '知道了'
        });
      }
    });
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
    if (!app.requireLogin()) return;
    if (!this.data.tryonParams.gender) {
      wx.showToast({ title: '请先选择性别', icon: 'none' });
      return;
    }
    console.log('选择试戴参数后打开摄像头：', JSON.stringify(this.data.tryonParams));
    this.setData({ 
      paramsConfirmed: true,
      showCamera: true,
      countdown: 0,
      isCounting: false
    });
  },

  // ─── 开始倒计时5秒自动拍照 ───
  startCountdown: function() {
    if (!app.requireLogin()) return;
    if (this.data.isCounting) return;
    console.log('开始5秒倒计时拍照');
    var that = this;
    this.setData({ isCounting: true, countdown: 5 });
    
    var timer = setInterval(function() {
      var currentCount = that.data.countdown - 1;
      if (currentCount <= 0) {
        clearInterval(timer);
        that.setData({ countdown: 0, isCounting: false });
        // 倒计时结束，自动拍照
        that.takePhoto();
      } else {
        that.setData({ countdown: currentCount });
      }
    }, 1000);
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
    if (!app.requireLogin()) return;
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
      currentStep: 2,
      analyzing: true,
      faceResult: null,
      frames: [],
      recommendationCount: 0,
      selectedFrame: null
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
    this.setData({ 
      showCamera: false,
      countdown: 0,
      isCounting: false
    });
  },

  // ─── 摄像头不可用（权限被拒/模拟器不支持） ───
  onCameraError: function(e) {
    console.log('摄像头不可用:', JSON.stringify(e));
    var that = this;
    // 关闭摄像头界面，提示改用相册
    this.setData({ showCamera: false, countdown: 0, isCounting: false });
    wx.showModal({
      title: '摄像头不可用',
      content: '未获得摄像头权限或当前环境不支持拍照，请使用相册上传照片',
      confirmText: '去相册',
      cancelText: '取消',
      success: function(res) {
        if (res.confirm) {
          wx.chooseMedia({
            count: 1,
            mediaType: ['image'],
            sourceType: ['album'],
            success: function(r) {
              var tempFile = r.tempFiles[0];
              that.processPhoto(tempFile.tempFilePath);
            }
          });
        }
      }
    });
  },

  // ─── 点击镜框直接试戴（网页版风格） ───
  tryonFrame: function(e) {
    if (!app.requireLogin()) return;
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
    if (!this.data.selectedFrame || !this.data.photoBase64) {
      wx.showToast({ title: '请先拍照或选择照片', icon: 'none' });
      return;
    }
    var that = this;
    that.setData({ submitting: true, resultImage: null });

    var frame = this.data.frames.find(function(f) { return f.id === that.data.selectedFrame; });
    // 如果是直接试戴模式，使用productInfo
    if (!frame && this.data.directTryon && this.data.productInfo) {
      frame = this.data.productInfo;
    }

    wx.request({
      url: API_BASE + '/tryon',
      method: 'POST',
      header: { 'content-type': 'application/json' },
      data: {
        deviceSn: 'TC-MINIAPP',
        customerId: wx.getStorageSync('userId'),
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
          
          // 生成综合指数得分（根据脸型和眼镜动态计算）
          var faceType = that.data.faceResult ? that.data.faceResult.faceShape : 'oval';
          var frameType = frame && frame.shape ? frame.shape : 'round';
          
          // 不同脸型和眼镜的匹配度
          var matchScores = {
            'oval': { 'round': 88, 'square': 82, 'cat-eye': 90, 'aviator': 85, 'retro': 86 },
            'round': { 'round': 75, 'square': 90, 'cat-eye': 85, 'aviator': 88, 'retro': 82 },
            'square': { 'round': 88, 'square': 78, 'cat-eye': 86, 'aviator': 84, 'retro': 85 },
            'heart': { 'round': 85, 'square': 82, 'cat-eye': 92, 'aviator': 88, 'retro': 87 },
            'diamond': { 'round': 86, 'square': 84, 'cat-eye': 88, 'aviator': 90, 'retro': 89 }
          };
          
          var baseScore = (matchScores[faceType] && matchScores[faceType][frameType]) ? matchScores[faceType][frameType] : 80;
          baseScore += Math.floor(Math.random() * 10) - 5;
          var tryonScore = Math.min(99, Math.max(60, baseScore));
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
          // API返回失败，显示真实错误信息，不使用演示数据冒充
          console.log('试戴API返回失败:', JSON.stringify(res.data));
          that.setData({ submitting: false });
          var msg = (res.data && res.data.message) ? res.data.message : '试戴失败，请重试';
          wx.showModal({
            title: '试戴失败',
            content: msg,
            showCancel: false,
            confirmText: '知道了'
          });
        }
      },
      fail: function(err) {
        // 网络错误，明确提示，不使用原照片冒充试戴成功
        console.log('试戴API请求失败:', JSON.stringify(err));
        that.setData({ submitting: false });
        wx.showModal({
          title: '网络错误',
          content: '试戴请求未发送成功，请检查网络后重试',
          showCancel: false,
          confirmText: '知道了'
        });
      }
    });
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

// 分转元（去尾零）：100 -> "1"，12800 -> "128"
function fen2yuan(v) {
  var n = Number(v);
  if (!n && n !== 0) return '0';
  return (n / 100).toFixed(2).replace(/\.?0+$/, '');
}
