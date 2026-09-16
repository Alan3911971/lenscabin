// pages/tryon-record/tryon-record.js
var app = getApp();
var API_BASE = 'https://lenscabin.com/api/v1/device';

Page({
  data: {
    records: [],
    loading: true,
    frameCount: 0,
    favoriteCount: 0
  },

  onLoad() {
    this.loadRecords();
  },

  onShow() {
    // 页面显示时刷新记录
    if (this.data.records.length > 0) {
      this.loadRecords();
    }
  },

  // 加载试戴记录
  loadRecords() {
    var that = this;
    this.setData({ loading: true });

    // 先尝试从本地存储加载
    var localRecords = wx.getStorageSync('tryonRecords') || [];
    if (localRecords.length > 0) {
      console.log('从本地存储加载试戴记录，共' + localRecords.length + '条');
      this.processRecords(localRecords);
      this.setData({ loading: false });
      return;
    }

    // 尝试从API加载
    wx.request({
      url: API_BASE + '/records?deviceSn=TC-MINIAPP&limit=50',
      method: 'GET',
      success: function(res) {
        console.log('试戴记录API返回:', JSON.stringify(res.data).substring(0, 500));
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
          // API没有记录，使用默认示例数据
          console.log('API没有返回记录，使用默认示例数据');
          var defaultRecords = that.getDefaultRecords();
          wx.setStorageSync('tryonRecords', defaultRecords);
          that.processRecords(defaultRecords);
        }
        that.setData({ loading: false });
      },
      fail: function(err) {
        console.log('试戴记录API失败:', err);
        // API失败，使用默认示例数据
        var defaultRecords = that.getDefaultRecords();
        wx.setStorageSync('tryonRecords', defaultRecords);
        that.processRecords(defaultRecords);
        that.setData({ loading: false });
      }
    });
  },

  // 处理记录数据
  processRecords(records) {
    var that = this;
    var processed = records.map(function(record, index) {
      var photoUrl = record.photoUrl || record.photo || record.image || '';
      // 将相对路径转换为完整的URL
      if (photoUrl && photoUrl.indexOf('http') !== 0) {
        photoUrl = 'https://lenscabin.com' + photoUrl;
      }
      // 如果还是没有图片，使用默认图片
      if (!photoUrl) {
        photoUrl = 'https://images.unsplash.com/photo-1507003211169-0a1dd7228f2d?w=400&q=80&auto=format&fit=crop';
      }

      var frames = record.frames || record.recommendations || [];
      frames = frames.map(function(frame) {
        var image = frame.image || frame.mainImage || frame.main_image || '';
        if (image && image.indexOf('http') !== 0) {
          image = 'https://lenscabin.com' + image;
        }
        if (!image) {
          image = 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop';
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

  // 默认示例数据
  getDefaultRecords() {
    return [
      {
        id: 1,
        createTime: '2026-09-15 14:30:00',
        photoUrl: 'https://images.unsplash.com/photo-1507003211169-0a1dd7228f2d?w=400&q=80&auto=format&fit=crop',
        frames: [
          { id: 1, name: '经典圆形金属镜框', image: 'https://images.unsplash.com/photo-1511499767150-a48a237f0083?w=400&q=80&auto=format&fit=crop', score: 92, price: '1280' },
          { id: 2, name: '飞行员偏光太阳镜', image: 'https://images.unsplash.com/photo-1572635196237-14b3f281503f?w=400&q=80&auto=format&fit=crop', score: 88, price: '1650' },
          { id: 3, name: '猫眼醋酸板材镜框', image: 'https://images.unsplash.com/photo-1577803645773-f96470509666?w=400&q=80&auto=format&fit=crop', score: 85, price: '2150' }
        ],
        faceAnalysis: {
          faceShape: '椭圆形',
          recommendStyle: '圆形、方形、飞行员',
          avoidStyle: '过于宽大的镜框'
        }
      },
      {
        id: 2,
        createTime: '2026-09-14 10:15:00',
        photoUrl: 'https://images.unsplash.com/photo-1494790108377-be9c29b29330?w=400&q=80&auto=format&fit=crop',
        frames: [
          { id: 4, name: '方框钛金属光学镜', image: 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop', score: 90, price: '3280' },
          { id: 5, name: '半框钢架眼镜', image: 'https://images.unsplash.com/photo-1591076482161-42ce6da69f67?w=400&q=80&auto=format&fit=crop', score: 86, price: '1650' },
          { id: 6, name: '竹节纹理复古眼镜', image: 'https://images.unsplash.com/photo-1508296695146-257a814070b4?w=400&q=80&auto=format&fit=crop', score: 82, price: '1280' }
        ],
        faceAnalysis: {
          faceShape: '圆形',
          recommendStyle: '方形、长方形、猫眼',
          avoidStyle: '圆形、过于圆润的镜框'
        }
      },
      {
        id: 3,
        createTime: '2026-09-12 16:45:00',
        photoUrl: 'https://images.unsplash.com/photo-1438761681033-6461ffad8d80?w=400&q=80&auto=format&fit=crop',
        frames: [
          { id: 7, name: '时尚板材镜框', image: 'https://images.unsplash.com/photo-1577803645773-f96470509666?w=400&q=80&auto=format&fit=crop', score: 95, price: '980' },
          { id: 8, name: '高端钛金属镜框', image: 'https://images.unsplash.com/photo-1511499767150-a48a237f0083?w=400&q=80&auto=format&fit=crop', score: 89, price: '1880' }
        ],
        faceAnalysis: {
          faceShape: '方形',
          recommendStyle: '圆形、椭圆形、飞行员',
          avoidStyle: '方形、过于棱角分明的镜框'
        }
      }
    ];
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

  // 试戴镜框
  tryonFrame(e) {
    var id = e.currentTarget.dataset.id;
    wx.navigateTo({ url: '/pages/tryon/tryon?productId=' + id });
  },

  // 分享
  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - AI智能试戴',
      path: '/pages/index/index'
    };
  }
});
