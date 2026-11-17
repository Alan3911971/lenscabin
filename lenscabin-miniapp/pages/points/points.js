// pages/points/points.js
// 2026-11-17（LC-MP-COUNTER-1117）：积分与「我的」页同源（后端 lc_store_member.points），
// 签到/兑换走后端真实落账（/points/sign、/points/exchange，原子 UPDATE + 流水）。
// 原来是本地假积分（storage 写死 580 + 假签到/假兑换，与会员账户完全脱节）。
var app = getApp();

Page({
  data: {
    points: 0,
    loggedIn: false,
    signing: false,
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

  authHeader() {
    var token = wx.getStorageSync('token') || '';
    return { Authorization: token ? 'Bearer ' + token : '' };
  },

  // 加载真实积分（与「我的」页 /member/stats 同源 lc_store_member.points）
  loadPoints() {
    var that = this;
    var token = wx.getStorageSync('token') || '';
    if (!token) {
      this.setData({ points: 0, loggedIn: false });
      return;
    }
    wx.request({
      url: app.globalData.apiBase + '/points',
      header: this.authHeader(),
      success: function(res) {
        var d = res.data || {};
        if (d.success) {
          that.setData({ points: d.balance || 0, loggedIn: true });
        }
      }
    });
  },

  // 每日签到（后端幂等：当日已签直接返回 alreadySigned）
  goSign() {
    var that = this;
    var token = wx.getStorageSync('token') || '';
    if (!token) {
      wx.navigateTo({ url: '/pages/login/login' });
      return;
    }
    if (this.data.signing) return;
    this.setData({ signing: true });
    wx.request({
      url: app.globalData.apiBase + '/points/sign',
      method: 'POST',
      header: this.authHeader(),
      success: function(res) {
        var d = res.data || {};
        if (d.success) {
          that.setData({ points: d.balance || 0 });
          wx.showToast({ title: '签到成功，+' + (d.reward || 5) + '积分', icon: 'success' });
        } else if (d.alreadySigned) {
          that.setData({ points: d.balance || 0 });
          wx.showToast({ title: '今日已签到', icon: 'none' });
        } else {
          wx.showToast({ title: d.error || '签到失败', icon: 'none' });
        }
      },
      fail: function() {
        wx.showToast({ title: '网络异常，请重试', icon: 'none' });
      },
      complete: function() {
        that.setData({ signing: false });
      }
    });
  },

  // 兑换商品（后端带余额守卫原子扣减，积分不足拒绝）
  exchange(e) {
    var id = e.currentTarget.dataset.id;
    var goods = this.data.goodsList.find(function(g) { return g.id == id; });
    if (!goods) return;

    var that = this;
    var token = wx.getStorageSync('token') || '';
    if (!token) {
      wx.navigateTo({ url: '/pages/login/login' });
      return;
    }
    wx.showModal({
      title: '确认兑换',
      content: '确定要兑换"' + goods.name + '"吗？\n\n需要积分：' + goods.points + '\n当前积分：' + that.data.points,
      success: function(res) {
        if (res.confirm) {
          wx.request({
            url: app.globalData.apiBase + '/points/exchange',
            method: 'POST',
            header: that.authHeader(),
            data: { goodsId: goods.id, goodsName: goods.name, points: goods.points },
            success: function(r2) {
              var d = r2.data || {};
              if (d.success) {
                that.setData({ points: d.balance || 0 });
                wx.showToast({ title: '兑换成功', icon: 'success' });
              } else {
                that.setData({ points: d.balance !== undefined ? d.balance : that.data.points });
                wx.showToast({ title: d.error || '兑换失败', icon: 'none' });
              }
            },
            fail: function() {
              wx.showToast({ title: '网络异常，请重试', icon: 'none' });
            }
          });
        }
      }
    });
  }
});
