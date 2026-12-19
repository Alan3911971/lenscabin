// pages/help/help.js
Page({
  data: {
    keyword: '',
    categories: [
      { id: 1, icon: '👓', name: '商品相关' },
      { id: 2, icon: '📦', name: '订单物流' },
      { id: 3, icon: '💰', name: '支付退款' },
      { id: 4, icon: '✨', name: 'AI试戴' },
      { id: 5, icon: '👤', name: '账户相关' },
      { id: 6, icon: '🎫', name: '优惠券' }
    ],
    faqs: [
      {
        id: 1,
        question: '如何使用AI试戴？',
        answer: '点击底部"AI试戴"tab，上传一张正面清晰的照片，系统会自动分析您的脸型，并推荐适合您的镜框。点击推荐的镜框即可查看试戴效果。',
        open: false,
        category: 4
      },
      {
        id: 2,
        question: '如何下单购买？',
        answer: '在商品详情页点击"立即购买"或"加入购物车"，然后进入购物车或订单确认页，填写收货地址，选择支付方式，点击"提交订单"即可完成下单。',
        open: false,
        category: 2
      },
      {
        id: 3,
        question: '如何查看订单？',
        answer: '在"我的"页面点击"全部订单"，可以查看所有订单。也可以点击"待付款"、"待发货"、"待收货"、"已完成"等标签查看不同状态的订单。',
        open: false,
        category: 2
      },
      {
        id: 4,
        question: '如何申请退款？',
        answer: '在"我的"页面点击"退款/售后"，可以查看退款记录。已完成的订单可以申请退款，退款将在3-5个工作日内原路返回。如有问题请联系客服。',
        open: false,
        category: 3
      },
      {
        id: 5,
        question: '优惠券如何使用？',
        answer: '在"我的"页面点击"优惠券"，可以查看可用优惠券。下单时在订单确认页可以选择使用优惠券，每张优惠券有使用期限和使用条件，不能叠加使用。',
        open: false,
        category: 6
      },
      {
        id: 6,
        question: '积分如何获取和使用？',
        answer: '消费1元=1积分，每日签到=5积分，邀请好友=100积分。积分可以在积分商城兑换优惠券和礼品，也可以在下单时抵扣现金。',
        open: false,
        category: 5
      },
      {
        id: 7,
        question: '商品质量如何保证？',
        answer: '我们所有商品均为正品，支持7天无理由退换货。如有质量问题，可以联系客服申请退换货，我们将承担往返运费。',
        open: false,
        category: 1
      },
      {
        id: 8,
        question: '发货时间和物流？',
        answer: '下单后24小时内发货，偏远地区可能延迟。默认使用顺丰快递，全国大部分地区1-3天送达。可以在订单详情页查看物流信息。',
        open: false,
        category: 2
      }
    ],
    filteredFaqs: []
  },

  onLoad() {
    this.setData({ filteredFaqs: this.data.faqs });
  },

  // 搜索输入
  onSearchInput(e) {
    this.setData({ keyword: e.detail.value });
  },

  // 搜索
  onSearch() {
    var keyword = this.data.keyword.toLowerCase();
    var filtered = this.data.faqs.filter(function(faq) {
      return faq.question.toLowerCase().indexOf(keyword) >= 0 ||
             faq.answer.toLowerCase().indexOf(keyword) >= 0;
    });
    this.setData({ filteredFaqs: filtered });
  },

  // 选择分类
  selectCategory(e) {
    var id = e.currentTarget.dataset.id;
    var filtered = this.data.faqs.filter(function(faq) {
      return faq.category == id;
    });
    this.setData({ filteredFaqs: filtered });
  },

  // 展开/收起FAQ
  toggleFaq(e) {
    var id = e.currentTarget.dataset.id;
    var faqs = this.data.filteredFaqs.map(function(faq) {
      if (faq.id == id) {
        faq.open = !faq.open;
      }
      return faq;
    });
    this.setData({ filteredFaqs: faqs });
  },

  // 联系客服
  contactService() {
    wx.showModal({
      title: '联系客服',
      content: '客服电话：400-888-8888\n\n工作时间：9:00 - 21:00\n\n如有问题请随时联系我们！',
      showCancel: false
    });
  }
});
