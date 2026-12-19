// pages/review/review.js
// 订单评价页（2026-11-23 新增，缺陷 D7）
// 链路：已完成订单 → 本页（星级 + 文字 + 最多 3 张图）→ POST /reviews/submit-by-order
// 后端契约：GET /reviews/order/{orderNo} 拿订单摘要；POST /reviews/upload 传图；POST /reviews/submit-by-order 提交评价
var app = getApp();

var MAX_IMAGES = 3;
var MAX_CONTENT = 500;

// 评语文案（与后端 defaultText 口径无关，仅前端展示用）
var RATING_TEXT = {
  1: '很不满意',
  2: '不太满意',
  3: '一般',
  4: '满意',
  5: '非常满意'
};

Page({
  data: {
    orderNo: '',
    productId: '',
    orderInfo: null,
    loading: true,
    rated: false,        // 该订单已评价过（后端 rated=true）→ 禁止再次提交
    rating: 5,
    stars: [1, 2, 3, 4, 5],
    ratingText: RATING_TEXT[5],
    content: '',
    contentLen: 0,
    images: [],          // 已上传成功的图片 URL 列表（提交时直接回传）
    uploading: false,
    submitting: false,
    maxImages: MAX_IMAGES,
    maxContent: MAX_CONTENT
  },

  onLoad(options) {
    var orderNo = (options && options.orderNo) ? decodeURIComponent(options.orderNo) : '';
    var productId = (options && options.productId) ? decodeURIComponent(options.productId) : '';
    this.setData({ orderNo: orderNo, productId: productId });
    if (!orderNo) {
      this.setData({ loading: false });
      tt.showToast({ title: '缺少订单号，无法评价', icon: 'none' });
      return;
    }
    this.loadOrderInfo();
  },

  // 订单摘要（姓名已由后端脱敏；rated=true 表示该订单已评价过）
  loadOrderInfo() {
    var that = this;
    tt.request({
      url: app.globalData.apiBase + '/reviews/order/' + encodeURIComponent(that.data.orderNo),
      method: 'GET',
      success: function(res) {
        var d = res.data || {};
        if (d.success) {
          that.setData({
            orderInfo: {
              goods: d.goods || '',
              amount: d.amount || '',
              consumer: d.consumer || ''
            },
            rated: d.rated === true,
            loading: false
          });
        } else {
          that.setData({ loading: false });
          tt.showToast({ title: d.message || '订单信息加载失败', icon: 'none' });
        }
      },
      fail: function() {
        that.setData({ loading: false });
        tt.showToast({ title: '网络异常，请稍后重试', icon: 'none' });
      }
    });
  },

  // 点选星级
  setRating(e) {
    if (this.data.rated) return;
    var value = Number(e.currentTarget.dataset.value) || 5;
    this.setData({ rating: value, ratingText: RATING_TEXT[value] || '' });
  },

  // 文字输入 + 实时字数
  onContentInput(e) {
    var v = e.detail.value || '';
    if (v.length > MAX_CONTENT) v = v.substring(0, MAX_CONTENT);
    this.setData({ content: v, contentLen: v.length });
  },

  // 选图（最多补足到 3 张），逐张上传，任一失败即中断并提示
  chooseImage() {
    var that = this;
    if (that.data.rated) return;
    if (that.data.uploading) return;
    var remain = MAX_IMAGES - that.data.images.length;
    if (remain <= 0) {
      tt.showToast({ title: '最多上传 3 张图片', icon: 'none' });
      return;
    }
    tt.chooseMedia({
      count: remain,
      mediaType: ['image'],
      sizeType: ['compressed'],
      sourceType: ['album', 'camera'],
      success: function(res) {
        var files = res.tempFiles || [];
        if (!files.length) return;
        that.setData({ uploading: true });
        tt.showLoading({ title: '上传中...', mask: true });
        var uploaded = that.data.images.slice();
        var idx = 0;
        function next() {
          if (idx >= files.length) {
            tt.hideLoading();
            that.setData({ images: uploaded, uploading: false });
            return;
          }
          var f = files[idx];
          idx++;
          that.uploadOne(f.tempFilePath, function(url, errMsg) {
            if (!url) {
              // 第一张就失败也保留之前已成功的图，别让用户白等
              tt.hideLoading();
              that.setData({ images: uploaded, uploading: false });
              tt.showToast({ title: errMsg || '图片上传失败', icon: 'none' });
              return;
            }
            uploaded.push(url);
            next();
          });
        }
        next();
      }
    });
  },

  // 单张上传（字段名必须是 file，与后端 @RequestParam("file") 一致）
  uploadOne(filePath, cb) {
    tt.uploadFile({
      url: app.globalData.apiBase + '/reviews/upload',
      filePath: filePath,
      name: 'file',
      success: function(res) {
        var d = null;
        try { d = JSON.parse(res.data); } catch (e) { d = null; }
        if (d && d.success && d.data && d.data.url) {
          cb(d.data.url, '');
        } else {
          cb('', (d && d.message) || '图片上传失败');
        }
      },
      fail: function() {
        cb('', '图片上传失败，请重试');
      }
    });
  },

  removeImage(e) {
    if (this.data.rated) return;
    var index = Number(e.currentTarget.dataset.index);
    var images = this.data.images.slice();
    if (isNaN(index) || index < 0 || index >= images.length) return;
    images.splice(index, 1);
    this.setData({ images: images });
  },

  previewImage(e) {
    var url = e.currentTarget.dataset.url;
    if (!url) return;
    tt.previewImage({ current: url, urls: this.data.images });
  },

  // 提交评价（loading 态防重复点击）
  submit() {
    var that = this;
    if (that.data.rated) {
      tt.showToast({ title: '该订单已评价', icon: 'none' });
      return;
    }
    if (that.data.submitting) return;
    if (that.data.uploading) {
      tt.showToast({ title: '图片还在上传，请稍候', icon: 'none' });
      return;
    }
    var content = (that.data.content || '').trim();
    that.setData({ submitting: true });
    tt.request({
      url: app.globalData.apiBase + '/reviews/submit-by-order',
      method: 'POST',
      header: { 'Content-Type': 'application/json' },
      data: {
        orderNo: that.data.orderNo,
        rating: that.data.rating,
        content: content,
        images: that.data.images
      },
      success: function(res) {
        var d = res.data || {};
        if (d.success) {
          that.setData({ submitting: false });
          tt.showToast({ title: '评价已提交', icon: 'success' });
          setTimeout(function() {
            tt.navigateBack({
              fail: function() { tt.reLaunch({ url: '/pages/orders/orders' }); }
            });
          }, 1200);
        } else {
          that.setData({ submitting: false });
          tt.showToast({ title: d.message || '评价提交失败', icon: 'none' });
        }
      },
      fail: function() {
        that.setData({ submitting: false });
        tt.showToast({ title: '网络异常，请重试', icon: 'none' });
      }
    });
  }
});
