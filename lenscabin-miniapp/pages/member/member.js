// pages/member/member.js
// 2026-11-17（LC-MP-COUNTER-1117）：累计消费改为真实数据（后端 /member/stats 按已支付订单汇总），
// 会员等级按消费门槛动态判定。原来累计消费写死 ¥5280、黄金会员对任何人都高亮。
var app = getApp();

// 等级门槛（与页面展示文案一致：白银1000 / 黄金5000 / 钻石20000）
var LEVELS = [
  { id: 1, min: 0,     name: '普通会员' },
  { id: 2, min: 1000,  name: '白银会员' },
  { id: 3, min: 5000,  name: '黄金会员' },
  { id: 4, min: 20000, name: '钻石会员' }
];

Page({
  data: {
    user: null,
    totalSpent: 0,
    progress: 0,
    remaining: 20000,
    currentLevelName: '普通会员',
    benefits: [
      { id: 1, icon: '💰', name: '专属折扣', desc: '9.5折优惠' },
      { id: 2, icon: '🎁', name: '生日礼包', desc: '生日双倍积分' },
      { id: 3, icon: '🚚', name: '免费配送', desc: '全场免运费' },
      { id: 4, icon: '⭐', name: '优先客服', desc: '专属客服通道' },
      { id: 5, icon: '👓', name: '免费清洗', desc: '眼镜终身清洗' },
      { id: 6, icon: '📦', name: '新品优先', desc: '新品优先购买' },
      { id: 7, icon: '🎫', name: '专属优惠券', desc: '每月专属券' },
      { id: 8, icon: '💎', name: '积分加倍', desc: '消费积分1.5倍' }
    ],
    levels: [
      {
        id: 1,
        icon: '🥉',
        name: '普通会员',
        condition: '注册即可',
        current: false,
        benefits: ['基础购物', '积分累计', '标准客服']
      },
      {
        id: 2,
        icon: '🥈',
        name: '白银会员',
        condition: '累计消费满1000元',
        current: false,
        benefits: ['9.8折优惠', '积分1.2倍', '生日礼包']
      },
      {
        id: 3,
        icon: '🥇',
        name: '黄金会员',
        condition: '累计消费满5000元',
        current: false,
        benefits: ['9.5折优惠', '积分1.5倍', '免费配送', '优先客服']
      },
      {
        id: 4,
        icon: '💎',
        name: '钻石会员',
        condition: '累计消费满20000元',
        current: false,
        benefits: ['9折优惠', '积分2倍', '专属顾问', 'VIP活动', '免费验光']
      }
    ]
  },

  onLoad() {
    this.loadUserInfo();
  },

  onShow() {
    this.loadUserInfo();
  },

  // 加载用户信息（累计消费走后端真实统计，未登录/接口失败显示 0 而不是写死值）
  loadUserInfo() {
    var that = this;
    var user = app.globalData.userInfo || wx.getStorageSync('userInfo');
    var token = wx.getStorageSync('token') || '';

    var apply = function(totalSpent) {
      // 按消费门槛动态判定当前等级与进度
      var currentLevel = LEVELS[0];
      for (var i = 0; i < LEVELS.length; i++) {
        if (totalSpent >= LEVELS[i].min) currentLevel = LEVELS[i];
      }
      var nextIdx = Math.min(LEVELS.indexOf(currentLevel) + 1, LEVELS.length - 1);
      var nextMin = LEVELS[nextIdx].min;
      var baseMin = currentLevel.min;
      var progress = nextMin > baseMin
        ? Math.min(100, ((totalSpent - baseMin) / (nextMin - baseMin)) * 100)
        : 100;
      var remaining = Math.max(0, nextMin - totalSpent);
      var levels = that.data.levels.map(function(lv) {
        var cur = lv.id === currentLevel.id;
        return Object.assign({}, lv, { current: cur });
      });
      that.setData({
        user: user,
        totalSpent: totalSpent,
        progress: progress.toFixed(1),
        remaining: remaining,
        currentLevelName: currentLevel.name,
        levels: levels
      });
    };

    apply(0);

    if (token) {
      wx.request({
        url: app.globalData.apiBase + '/member/stats',
        header: { Authorization: 'Bearer ' + token },
        success: function(res) {
          var d = res.data || {};
          if (d.success && d.totalSpent !== undefined) {
            apply(Number(d.totalSpent) || 0);
          }
        }
      });
    }
  }
});
