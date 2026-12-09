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

  // 加载试戴记录（2026-11-24：后端 /records 收紧为仅本人可见，改为带 token 查「我的」；
  // 未登录不再按门店/设备兜底，避免拉到全店顾客的试戴照片）
  loadRecords() {
    var that = this;
    var token = tt.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (!token) {
      that.setData({ loading: false, needLogin: true, records: [] });
      return;
    }

    this.setData({ loading: true, needLogin: false });
    var url = API_BASE + '/records?limit=50';
    var header = { Authorization: 'Bearer ' + token };

    // 直接从API加载（不用本地演示数据，后端为准）
    tt.request({
      url: url,
      method: 'GET',
      header: header,
      success: function(res) {
        console.log('试戴记录API返回:', JSON.stringify(res.data).substring(0, 500));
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
          tt.setStorageSync('tryonRecords', records);
          that.processRecords(records);
        } else {
          // API没有记录，显示空状态（不伪造数据）
          console.log('API没有返回记录');
          that.setData({ records: [], loading: false });
          tt.showToast({ title: '暂无试戴记录', icon: 'none' });
          return;
        }
        that.setData({ loading: false });
      },
      fail: function(err) {
        console.log('试戴记录API失败:', err);
        that.setData({ loading: false });
        tt.showModal({
          title: '加载失败',
          content: '试戴记录加载失败，请检查网络后重试',
          showCancel: false,
          confirmText: '知道了'
        });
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
    tt.switchTab({ url: '/pages/tryon/tryon' });
  },

  // 2026-11-24：试戴记录仅本人可见，未登录时引导去登录
  goLogin() {
    tt.navigateTo({ url: '/pages/login/login' });
  },

  // 重新试戴
  retryTryon(e) {
    var id = e.currentTarget.dataset.id;
    console.log('重新试戴，记录ID：' + id);
    tt.switchTab({ url: '/pages/tryon/tryon' });
  },

  // 删除记录
  deleteRecord(e) {
    var that = this;
    var id = e.currentTarget.dataset.id;
    tt.showModal({
      title: '确认删除',
      content: '确定要删除这条试戴记录吗？',
      success: function(res) {
        if (res.confirm) {
          var records = that.data.records.filter(function(r) { return r.id != id; });
          that.setData({ records: records });
          tt.setStorageSync('tryonRecords', records);
          tt.showToast({ title: '删除成功', icon: 'success' });
        }
      }
    });
  },

  // 清空全部记录
  clearAll() {
    var that = this;
    tt.showModal({
      title: '确认清空',
      content: '确定要清空全部试戴记录吗？此操作不可恢复。',
      success: function(res) {
        if (res.confirm) {
          that.setData({ records: [] });
          tt.setStorageSync('tryonRecords', []);
          tt.showToast({ title: '已清空', icon: 'success' });
        }
      }
    });
  },

  // 跳转到商品详情
  goDetail(e) {
    var id = e.currentTarget.dataset.id;
    tt.navigateTo({ url: '/pages/detail/detail?id=' + id });
  },

  // 购买镜框
  buyFrame(e) {
    var id = e.currentTarget.dataset.id;
    tt.navigateTo({ url: '/pages/detail/detail?id=' + id });
  },

  // 试戴镜框（tryon是tabBar页，用缓存+switchTab）
  tryonFrame(e) {
    var id = e.currentTarget.dataset.id;
    tt.setStorageSync('tryonDirectProductId', id);
    tt.switchTab({ url: '/pages/tryon/tryon' });
  },

  // 分享
  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - AI智能试戴',
      path: '/pages/index/index'
    };
  }
});
