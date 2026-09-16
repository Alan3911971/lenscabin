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
    wx.request({
      url: API_BASE + '/analyze',
      method: 'POST',
      header: { 'content-type': 'application/json' },
      data: { deviceSn: 'TC-MINIAPP', photoBase64: photoBase64, limit: 20 },
      success: function(res) {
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
          that.setData({
            faceResult: { faceShape: res.data.faceShape, faceName: res.data.faceName, advice: res.data.advice, confidence: Math.round((res.data.confidence || 0) * 100) },
            frames: frames,
            recommendationCount: frames.length,
            photoBase64: photoBase64
          });
        } else {
          wx.showToast({ title: 'Analysis failed, retry', icon: 'none' });
        }
      },
      fail: function() {
        that.setData({ analyzing: false });
        wx.showToast({ title: 'Network error', icon: 'none' });
      }
    });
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
