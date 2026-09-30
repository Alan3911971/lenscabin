// pages/member/member.js
var app = getApp();

Page({
  data: {
    user: null,
    totalSpent: 5280,
    progress: 26.4,
    remaining: 14720,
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
        current: true,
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

  // 加载用户信息
  loadUserInfo() {
    var user = app.globalData.userInfo || tt.getStorageSync('userInfo');
    var totalSpent = tt.getStorageSync('totalSpent');
    if (!totalSpent) {
      totalSpent = 5280;
      tt.setStorageSync('totalSpent', totalSpent);
    }
    var progress = Math.min(100, (totalSpent / 20000) * 100);
    var remaining = Math.max(0, 20000 - totalSpent);
    this.setData({
      user: user,
      totalSpent: totalSpent,
      progress: progress.toFixed(1),
      remaining: remaining
    });
    console.log('加载会员信息，累计消费：' + totalSpent);
  }
});
