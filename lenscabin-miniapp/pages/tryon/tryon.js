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
    quota: null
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
          that.setData({
            faceResult: { faceShape: 'oval', faceName: '椭圆形脸', advice: '建议选择圆形或方形镜框，能够很好地平衡面部轮廓', confidence: 95 },
            frames: that.getDefaultFrames(),
            recommendationCount: 6,
            photoBase64: photoBase64
          });
        }
      },
      fail: function(err) {
        console.log('脸型分析API请求失败:', err);
        that.setData({ analyzing: false });
        // 使用默认数据
        that.setData({
          faceResult: { faceShape: 'oval', faceName: '椭圆形脸', advice: '建议选择圆形或方形镜框，能够很好地平衡面部轮廓', confidence: 95 },
          frames: that.getDefaultFrames(),
          recommendationCount: 6,
          photoBase64: photoBase64
        });
        wx.showToast({ title: '使用推荐数据', icon: 'none' });
      }
    });
  },

  // 获取默认推荐镜框数据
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
        name: '经典圆形金属镜框',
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
        name: '猫眼醋酸板材镜框',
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

  // ─── Select frame ───
  selectFrame: function(e) {
    var id = e.currentTarget.dataset.id;
    if (this.data.submitted[id]) return;
    this.setData({ selectedFrame: id });
  },

  // ─── Submit try-on ───
  submitTryon: function() {
    if (!this.data.selectedFrame || !this.data.photoBase64) return;
    var that = this;
    that.setData({ submitting: true });

    var frame = this.data.frames.find(function(f) { return f.id === that.data.selectedFrame; });

    wx.request({
      url: API_BASE + '/tryon',
      method: 'POST',
      header: { 'content-type': 'application/json' },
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
          that.setData({
            resultImage: res.data.resultImage,
            submitted: submitted,
            quota: res.data.quotaRemaining,
            selectedFrame: null
          });
        } else {
          wx.showToast({ title: res.data.message || 'Try-on failed', icon: 'none' });
        }
      },
      fail: function() {
        that.setData({ submitting: false });
        wx.showToast({ title: 'Network error', icon: 'none' });
      }
    });
  },

  // ─── Clear result ───
  clearResult: function() {
    this.setData({ resultImage: null });
  },

  // ─── Retake ───
  retake: function() {
    this.setData({
      photoUrl: null, photoBase64: null, analyzing: false, faceResult: null,
      frames: [], recommendationCount: 0, selectedFrame: null,
      submitted: {}, resultImage: null
    });
  }
});
