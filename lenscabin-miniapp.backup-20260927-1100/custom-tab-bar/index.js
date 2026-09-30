// 自定义底部 tabBar：按功能开关渲染 4 或 5 个 tab
var ALL_TABS = [
  { key: 'home', pagePath: '/pages/index/index', text: '首页', icon: '/images/home.png', active: '/images/home-active.png' },
  { key: 'grid', pagePath: '/pages/products/products', text: '商品', icon: '/images/grid.png', active: '/images/grid-active.png' },
  { key: 'tryon', pagePath: '/pages/tryon/tryon', text: 'AI试戴', icon: '/images/tryon.png', active: '/images/tryon-active.png', feature: 'aiTryon' },
  { key: 'cart', pagePath: '/pages/cart/cart', text: '购物车', icon: '/images/cart.png', active: '/images/cart-active.png' },
  { key: 'user', pagePath: '/pages/user/user', text: '我的', icon: '/images/user.png', active: '/images/user-active.png' }
];

Component({
  data: {
    selected: 0,
    color: '#9a9a9a',
    selectedColor: '#1a1a1a',
    list: [],
    cartBadge: 0
  },

  lifetimes: {
    attached: function () { this.refresh(); }
  },

  pageLifetimes: {
    show: function () { this.refresh(); }
  },

  methods: {
    refresh: function () {
      var app = getApp();
      var flags = (app && app.globalData && app.globalData.featureFlags) || {};
      var list = ALL_TABS.filter(function (t) {
        return !t.feature || flags[t.feature] === true;
      });

      var selected = this.data.selected;
      try {
        var pages = getCurrentPages();
        var cur = pages[pages.length - 1];
        var route = '/' + cur.route;
        for (var i = 0; i < list.length; i++) {
          if (list[i].pagePath === route) { selected = i; break; }
        }
      } catch (e) {}

      var cartBadge = (app && app.globalData) ? (app.globalData.cartCount || 0) : 0;
      this.setData({ list: list, selected: selected, cartBadge: cartBadge });
    },

    switchTab: function (e) {
      var idx = e.currentTarget.dataset.index;
      var item = this.data.list[idx];
      if (!item) return;
      wx.switchTab({ url: item.pagePath });
    },

    // 供外部（app.js 拉到开关/购物车变化后）主动刷新
    updateFromApp: function () {
      this.refresh();
    }
  }
});
