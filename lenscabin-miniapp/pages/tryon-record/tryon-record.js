// pages/tryon-record/tryon-record.js
var app = getApp();
var API_BASE = 'https://lenscabin.com/api/v1/device';

Page({
  data: {
    records: [],
    loading: true,
    needLogin: false,
    frameCount: 0,
    favoriteCount: 0
  },

  onLoad() {
    this.loadRecords();
  },

  onShow() {
    // 页面显示时刷新记录（登录回来/切账号都要重算，未登录态也刷新以更新登录引导）
    this.loadRecords();
  },

  // 加载试戴记录（2026-11-17：登录态优先查「我的」——原来按门店查会看到全店所有人的记录）
  // 2026-11-24：未登录不再按 storeId/deviceSn 兜底。后端 /records 已收紧为「仅本人可见」，
  // 无身份直接 401；前端提前拦下并给登录引导，不再发出能拉到别人照片的请求。
  loadRecords() {
    var that = this;
    var token = wx.getStorageSync('token') || '';
    if (!token) {
      that.setData({ loading: false, needLogin: true, records: [] });
      return;
    }

    this.setData({ loading: true, needLogin: false });
    var url = API_BASE + '/records?limit=50';
    var header = { Authorization: 'Bearer ' + token };

    // 直接从API加载（不用本地演示数据，后端为准）
    wx.request({
      url: url,
      method: 'GET',
      header: header,
      success: function(res) {
        console.log('试戴记录API返回:', JSON.stringify(res.data).substring(0, 500));
        // 401 = 登录态失效/未登录：转登录引导，不弹「暂无记录」误导
        if (res.statusCode === 401) {
          that.setData({ records: [], loading: false, needLogin: true });
          return;
        }
        var records = [];
        if (res.data && res.data.success && res.data.records) {
          records = res.data.records;
        } else if (res.data && Array.isArray(res.data)) {
          records = res.data;
        } else if (res.data && res.data.data) {
          records = res.data.data;
        }

        if (records.length > 0) {
          // 保存到本地存储
          wx.setStorageSync('tryonRecords', records);
          that.processRecords(records);
        } else {
          // API没有记录，显示空状态（不伪造数据）
          console.log('API没有返回记录');
          that.setData({ records: [], loading: false });
          wx.showToast({ title: '暂无试戴记录', icon: 'none' });
          return;
        }
        that.setData({ loading: false });
      },
      fail: function(err) {
        console.log('试戴记录API失败:', err);
        that.setData({ loading: false });
        wx.showModal({
          title: '加载失败',
          content: '试戴记录加载失败，请检查网络后重试',
          showCancel: false,
          confirmText: '知道了'
        });
      }
    });
  },

  // 2026-11-18：点击历史试戴照片 → 微信原生全屏预览。
  // urls 传全部记录照片，用户可左右滑动切换；双指缩放、单击关闭由原生提供。
  // processRecords 已把相对路径补成完整域名，此处只剔除不支持预览的 data URI 与空值。
  previewTryonPhoto: function (e) {
    var current = (e.currentTarget.dataset && e.currentTarget.dataset.src) || '';
    if (!current || String(current).indexOf('data:') === 0) {
      wx.showToast({ title: '图片暂不可预览', icon: 'none' });
      return;
    }
    var urls = (this.data.records || []).map(function (r) {
      return r.photoUrl || '';
    }).filter(function (u) {
      return !!u && String(u).indexOf('data:') !== 0;
    });
    if (urls.indexOf(current) < 0) urls.unshift(current);
    /* 真机上网络图若未配置 downloadFile 合法域名、证书异常或图片 404，
       previewImage 会走 fail 且默认静默 —— 用户只看到「点了没反应」。 */
    wx.previewImage({
      current: current,
      urls: urls,
      fail: function (err) {
        console.warn('[tryon-record] previewImage fail:', err);
        wx.showToast({ title: '图片预览失败，请检查网络后重试', icon: 'none' });
      }
    });
  },

  // 处理记录数据
  processRecords(records) {
    var that = this;
    var processed = records.map(function(record, index) {
      var photoUrl = record.photoUrl || record.photo || record.image || record.resultImage || record.snapshotUrl || '';
      // 将相对路径转换为完整的URL
      if (photoUrl && photoUrl.indexOf('http') !== 0) {
        photoUrl = 'https://lenscabin.com' + photoUrl;
      }
      if (!photoUrl) {
        photoUrl = '';
      }

      var frames = record.frames || record.recommendations || [];
      // 后端记录接口返回单条结果（frameId/frameName），包装成数组
      if (frames.length === 0 && record.frameId) {
        frames = [{
          id: record.frameId,
          name: record.frameName || '精选眼镜',
          image: photoUrl,
          score: 90,
          price: ''
        }];
      }
      frames = frames.map(function(frame) {
        var image = frame.image || frame.mainImage || frame.main_image || '';
        if (image && image.indexOf('http') !== 0) {
          image = 'https://lenscabin.com' + image;
        }
        if (!image) {
          image = '';
        }
        return {
          id: frame.frameId || frame.id || 0,
          name: frame.frameName || frame.name || '精选眼镜',
          image: image,
          score: frame.score ? Math.round(frame.score) : 85,
          price: frame.retailPrice || frame.price || ''
        };
      });

      return {
        id: record.id || record.recordId || (Date.now() + index),
        createTime: record.createTime || record.created_at || record.time || that.formatTime(new Date(Date.now() - index * 86400000)),
        photoUrl: photoUrl,
        frames: frames,
        faceAnalysis: record.faceAnalysis || record.face_analysis || null
      };
    });

    // 计算统计数据
    var frameIds = new Set();
    var favoriteCount = 0;
    processed.forEach(function(record) {
      record.frames.forEach(function(frame) {
        frameIds.add(frame.id);
      });
    });

    this.setData({
      records: processed,
      frameCount: frameIds.size,
      favoriteCount: favoriteCount
    });
  },

  // 格式化时间
  formatTime(date) {
    var year = date.getFullYear();
    var month = date.getMonth() + 1;
    var day = date.getDate();
    var hour = date.getHours();
    var minute = date.getMinutes();
    var second = date.getSeconds();
    return year + '-' + this.formatNumber(month) + '-' + this.formatNumber(day) + ' ' + this.formatNumber(hour) + ':' + this.formatNumber(minute) + ':' + this.formatNumber(second);
  },

  formatNumber(n) {
    n = n.toString();
    return n[1] ? n : '0' + n;
  },

  // 跳转到AI试戴页面
  goTryon() {
    wx.switchTab({ url: '/pages/tryon/tryon' });
  },

  // 2026-11-24：试戴记录仅本人可见，未登录时引导去登录
  goLogin() {
    wx.navigateTo({ url: '/pages/login/login' });
  },

  // 重新试戴
  retryTryon(e) {
    var id = e.currentTarget.dataset.id;
    console.log('重新试戴，记录ID：' + id);
    wx.switchTab({ url: '/pages/tryon/tryon' });
  },

  // 删除记录
  deleteRecord(e) {
    var that = this;
    var id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '确认删除',
      content: '确定要删除这条试戴记录吗？',
      success: function(res) {
        if (res.confirm) {
          var records = that.data.records.filter(function(r) { return r.id != id; });
          that.setData({ records: records });
          wx.setStorageSync('tryonRecords', records);
          wx.showToast({ title: '删除成功', icon: 'success' });
        }
      }
    });
  },

  // 清空全部记录
  clearAll() {
    var that = this;
    wx.showModal({
      title: '确认清空',
      content: '确定要清空全部试戴记录吗？此操作不可恢复。',
      success: function(res) {
        if (res.confirm) {
          that.setData({ records: [] });
          wx.setStorageSync('tryonRecords', []);
          wx.showToast({ title: '已清空', icon: 'success' });
        }
      }
    });
  },

  // 跳转到商品详情
  goDetail(e) {
    var id = e.currentTarget.dataset.id;
    wx.navigateTo({ url: '/pages/detail/detail?id=' + id });
  },

  // 购买镜框
  buyFrame(e) {
    var id = e.currentTarget.dataset.id;
    wx.navigateTo({ url: '/pages/detail/detail?id=' + id });
  },

  // 试戴镜框（tryon是tabBar页，用缓存+switchTab）
  tryonFrame(e) {
    var id = e.currentTarget.dataset.id;
    wx.setStorageSync('tryonDirectProductId', id);
    wx.switchTab({ url: '/pages/tryon/tryon' });
  },

  // 分享
  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - AI智能试戴',
      path: app.sharePath('/pages/index/index')
    };
  }
});
