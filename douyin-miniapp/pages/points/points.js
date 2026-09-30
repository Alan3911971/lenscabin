// pages/points/points.js
Page({
  data: {
    points: 580,
    goodsList: [
      { id: 1, name: '50元优惠券', points: 500, image: 'https://lenscabin.com/uploads/frame_223.jpg' },
      { id: 2, name: '120元优惠券', points: 1000, image: 'https://lenscabin.com/uploads/frame_225.jpg' },
      { id: 3, name: '眼镜清洁套装', points: 800, image: 'https://lenscabin.com/uploads/frame_226.jpg' },
      { id: 4, name: '眼镜布礼盒', points: 300, image: 'https://lenscabin.com/uploads/frame_227.jpg' }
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
    var points = tt.getStorageSync('points');
    if (!points) {
      points = 580;
      tt.setStorageSync('points', points);
    }
    this.setData({ points: points });
    console.log('加载积分：' + points);
  },

  // 每日签到
  goSign() {
    var lastSignDate = tt.getStorageSync('lastSignDate');
    var today = new Date().toDateString();
    if (lastSignDate === today) {
      tt.showToast({ title: '今日已签到', icon: 'none' });
      return;
    }
    var points = this.data.points + 5;
    tt.setStorageSync('points', points);
    tt.setStorageSync('lastSignDate', today);
    this.setData({ points: points });
    tt.showToast({ title: '签到成功，+5积分', icon: 'success' });
  },

  // 兑换商品
  exchange(e) {
    var id = e.currentTarget.dataset.id;
    var goods = this.data.goodsList.find(function(g) { return g.id == id; });
    if (!goods) return;
    
    var that = this;
    tt.showModal({
      title: '确认兑换',
      content: '确定要兑换"' + goods.name + '"吗？\n\n需要积分：' + goods.points + '\n当前积分：' + that.data.points,
      success: function(res) {
        if (res.confirm) {
          if (that.data.points < goods.points) {
            tt.showToast({ title: '积分不足', icon: 'none' });
            return;
          }
          var points = that.data.points - goods.points;
          tt.setStorageSync('points', points);
          that.setData({ points: points });
          tt.showToast({ title: '兑换成功', icon: 'success' });
        }
      }
    });
  }
});
