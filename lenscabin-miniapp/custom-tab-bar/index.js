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

      /* selected 的取值必须以「本次渲染出来的 list」为准。
         坑（2026-11-18 修复）：后台把 aiTryon 关掉后，试戴页不再出现在 list 里，
         原写法匹配不到当前 route 就保留旧下标 2 ⇒ 第 3 项（购物车）被误高亮。
         现在匹配不到一律回落 0，并 clamp 到合法范围。 */
      var selected = 0;
      var matched = false;
      try {
        var pages = getCurrentPages();
        var cur = pages[pages.length - 1];
        var route = '/' + cur.route;
        for (var i = 0; i < list.length; i++) {
          if (list[i].pagePath === route) { selected = i; matched = true; break; }
        }
      } catch (e) {}
      if (!matched) selected = 0;
      if (list.length > 0 && selected > list.length - 1) selected = list.length - 1;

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
