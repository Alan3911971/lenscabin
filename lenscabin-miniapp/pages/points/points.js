// pages/points/points.js
Page({
  data: {
    points: 580,
    goodsList: [
      { id: 1, name: '50元优惠券', points: 500, image: 'https://images.unsplash.com/photo-1556742049-0cfed4f6a45d?w=400&q=80&auto=format&fit=crop' },
      { id: 2, name: '120元优惠券', points: 1000, image: 'https://images.unsplash.com/photo-1556742049-0cfed4f6a45d?w=400&q=80&auto=format&fit=crop' },
      { id: 3, name: '眼镜清洁套装', points: 800, image: 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop' },
      { id: 4, name: '眼镜布礼盒', points: 300, image: 'https://images.unsplash.com/photo-1511499767150-a48a237f0083?w=400&q=80&auto=format&fit=crop' }
    ]
  },

  onLoad() {
    this.loadPoints();
  },

  onShow() {
    this.loadPoints();
  },

  // 加载积分
  loadPoints() {
    var points = wx.getStorageSync('points');
    if (!points) {
      points = 580;
      wx.setStorageSync('points', points);
    }
    this.setData({ points: points });
    console.log('加载积分：' + points);
  },

  // 每日签到
  goSign() {
    var lastSignDate = wx.getStorageSync('lastSignDate');
    var today = new Date().toDateString();
    if (lastSignDate === today) {
      wx.showToast({ title: '今日已签到', icon: 'none' });
      return;
    }
    var points = this.data.points + 5;
    wx.setStorageSync('points', points);
    wx.setStorageSync('lastSignDate', today);
    this.setData({ points: points });
    wx.showToast({ title: '签到成功，+5积分', icon: 'success' });
  },

  // 兑换商品
  exchange(e) {
    var id = e.currentTarget.dataset.id;
    var goods = this.data.goodsList.find(function(g) { return g.id == id; });
    if (!goods) return;
    
    var that = this;
    wx.showModal({
      title: '确认兑换',
      content: '确定要兑换"' + goods.name + '"吗？\n\n需要积分：' + goods.points + '\n当前积分：' + that.data.points,
      success: function(res) {
        if (res.confirm) {
          if (that.data.points < goods.points) {
            wx.showToast({ title: '积分不足', icon: 'none' });
            return;
          }
          var points = that.data.points - goods.points;
          wx.setStorageSync('points', points);
          that.setData({ points: points });
          wx.showToast({ title: '兑换成功', icon: 'success' });
        }
      }
    });
  }
});
