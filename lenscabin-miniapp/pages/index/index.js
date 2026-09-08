Page({
  data: { storeName: "LensCabin", banners: [], categories: [], products: [] },
  onLoad() {
    var app = getApp();
    wx.request({
      url: app.globalData.siteBase + "/api/v1/products?page=0&size=20",
      success: (res) => {
        if (res.data && res.data.products) {
          this.setData({ products: res.data.products.map(p => ({
            id: p.id, name: p.name, mainImage: p.mainImage,
            price: p.price || p.retailPrice
          })) });
        }
      }
    });
  },
  goCategory(e) { wx.navigateTo({ url: "/pages/products/products?categoryId=" + e.currentTarget.dataset.id }); }
});