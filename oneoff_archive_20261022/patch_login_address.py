#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""1) AI试戴/购买 登录拦截  2) order 地址保存改独立地址页  3) tryon 演示数据清理"""
import io

# ============ tryon.js ============
p = r"lenscabin-miniapp\pages\tryon\tryon.js"
s = io.open(p, encoding="utf-8").read()

# a) 登录拦截：startTryonWithParams / startCountdown / chooseFromAlbum / tryonFrame
anchors = [
    ("startTryonWithParams: function() {\n    console.log('选择试戴参数后打开摄像头：",
     "startTryonWithParams: function() {\n    if (!app.requireLogin()) return;\n    console.log('选择试戴参数后打开摄像头："),
    ("startCountdown: function() {\n    if (this.data.isCounting) return;",
     "startCountdown: function() {\n    if (!app.requireLogin()) return;\n    if (this.data.isCounting) return;"),
    ("chooseFromAlbum: function() {\n    console.log('从相册选择照片');",
     "chooseFromAlbum: function() {\n    if (!app.requireLogin()) return;\n    console.log('从相册选择照片');"),
]
for old, new in anchors:
    assert old in s, "tryon anchor missing: " + old[:40]
    s = s.replace(old, new, 1)

# tryonFrame 开头（418 行）
old = "tryonFrame: function(e) {"
new = "tryonFrame: function(e) {\n    if (!app.requireLogin()) return;"
assert old in s, "tryonFrame anchor missing"
s = s.replace(old, new, 1)

# b) 清理演示数据：useDefaultProductInfo 删除，调用点改 toast
old_call = "          // API失败，使用默认商品信息\n          that.useDefaultProductInfo(productId);"
new_call = "          // API失败，不加载演示数据\n          wx.showToast({ title: '商品信息加载失败', icon: 'none' });"
assert old_call in s, "useDefault call (success branch) missing"
s = s.replace(old_call, new_call, 1)

old_call2 = "        console.log('商品详情API失败:', err);\n        that.useDefaultProductInfo(productId);"
new_call2 = "        console.log('商品详情API失败:', err);\n        wx.showToast({ title: '商品信息加载失败', icon: 'none' });"
assert old_call2 in s, "useDefault call (fail branch) missing"
s = s.replace(old_call2, new_call2, 1)

# 删除 useDefaultProductInfo 整个函数（从注释行到函数结束的 }）
start_marker = "  // ─── 使用默认商品信息（直接试戴模式备用方案） ───"
end_marker = "  // ─── Upload photo ───"
si = s.find(start_marker)
ei = s.find(end_marker)
assert si != -1 and ei != -1 and si < ei, "useDefaultProductInfo block not found"
s = s[:si] + s[ei:]

# c) unsplash 兜底图删除（无图留空）
old_img = """          if (!mainImage) {
            mainImage = 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop';
          }"""
new_img = ""
assert old_img in s, "unsplash fallback missing"
s = s.replace(old_img, new_img, 1)

io.open(p, "w", encoding="utf-8", newline="").write(s)
print("tryon.js OK")

# ============ detail.js ============
p = r"lenscabin-miniapp\pages\detail\detail.js"
s = io.open(p, encoding="utf-8").read()
old = "  buyNow() {\n    var p = this.data.product;"
new = "  buyNow() {\n    if (!app.requireLogin()) return;\n    var p = this.data.product;"
assert old in s, "buyNow anchor missing"
s = s.replace(old, new, 1)
old = "  goTryon() {\n    if (this.data.product) {"
new = "  goTryon() {\n    if (!app.requireLogin()) return;\n    if (this.data.product) {"
assert old in s, "goTryon anchor missing"
s = s.replace(old, new, 1)
io.open(p, "w", encoding="utf-8", newline="").write(s)
print("detail.js OK")

# ============ cart.js ============
p = r"lenscabin-miniapp\pages\cart\cart.js"
s = io.open(p, encoding="utf-8").read()
old = "  checkout() {\n    if (this.data.selectedCount === 0) {"
new = "  checkout() {\n    if (!app.requireLogin()) return;\n    if (this.data.selectedCount === 0) {"
assert old in s, "checkout anchor missing"
s = s.replace(old, new, 1)
io.open(p, "w", encoding="utf-8", newline="").write(s)
print("cart.js OK")

# ============ order.js ============
p = r"lenscabin-miniapp\pages\order\order.js"
s = io.open(p, encoding="utf-8").read()

# 1) submit 登录拦截
old = "  submit() {\n    var d = this.data;"
new = "  submit() {\n    if (!app.requireLogin()) return;\n    var d = this.data;"
assert old in s, "submit anchor missing"
s = s.replace(old, new, 1)

# 2) selectAddress 改跳独立地址页
old = """  // 选择地址
  selectAddress() {
    var that = this;
    wx.showModal({
      title: '收货地址',
      content: '请填写收货信息',
      editable: true,
      placeholderText: '姓名 电话 详细地址',
      success: function(res) {
        if (res.confirm && res.content) {
          var parts = res.content.split(/\\s+/);
          var name = parts[0] || '';
          var phone = parts[1] || '';
          var address = parts.slice(2).join(' ') || '';

          that.setData({
            name: name,
            phone: phone,
            address: address
          });

          // 保存地址
          wx.setStorageSync('address', {
            name: name,
            phone: phone,
            address: address
          });
        }
      }
    });
  },"""
new = """  // 选择地址（跳独立地址管理页）
  selectAddress() {
    wx.navigateTo({ url: '/pages/address/address' });
  },

  // 从地址页返回时回填已选地址
  onShow() {
    var saved = wx.getStorageSync('address');
    if (saved && saved.name && (!this.data.name || this.data.name === '')) {
      this.setData({
        name: saved.name,
        phone: saved.phone,
        address: saved.address
      });
    }
  },"""
assert old in s, "selectAddress anchor missing"
s = s.replace(old, new, 1)

io.open(p, "w", encoding="utf-8", newline="").write(s)
print("order.js OK")
