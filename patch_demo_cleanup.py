#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""小程序业务假数据兜底全面清理（index/orders/order-detail/tryon-record/products）"""
import io

def wr(path, s):
    io.open(path, "w", encoding="utf-8", newline="").write(s)

# ===== index.js =====
p = r"lenscabin-miniapp\pages\index\index.js"
s = io.open(p, encoding="utf-8").read()

# 无图 unsplash 兜底 -> 留空
old = """            // 如果还是没有图片，使用默认图片
            if (!mainImage) {
              mainImage = 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop';
            }"""
new = ""
assert old in s, "index img fallback missing"
s = s.replace(old, new, 1)

# 写死 brand/tag -> 用接口字段
old = "              brand: brands[index] || 'LensCabin',"
new = "              brand: p.brand || p.brandName || 'LensCabin',"
assert old in s, "index brand line missing"
s = s.replace(old, new, 1)
old = "              tag: tags[index] || '',"
new = "              tag: p.tag || '',"
assert old in s, "index tag line missing"
s = s.replace(old, new, 1)

# 空/失败 -> 不再加载默认商品
old = """        } else {
          console.log('API返回数据格式不对，使用默认数据');
          that.loadDefaultProducts();
        }"""
new = """        } else {
          console.log('API返回数据格式不对');
          that.setData({ hotProducts: [] });
        }"""
assert old in s, "index empty branch missing"
s = s.replace(old, new, 1)
old = """      fail: function(err) {
        console.log('API请求失败:', err);
        // 加载失败时使用默认数据
        that.loadDefaultProducts();
      }"""
new = """      fail: function(err) {
        console.log('API请求失败:', err);
        that.setData({ hotProducts: [] });
        wx.showToast({ title: '商品加载失败', icon: 'none' });
      }"""
assert old in s, "index fail branch missing"
s = s.replace(old, new, 1)

# 删 loadDefaultProducts
start = "  // 加载默认商品数据"
end = "  // 更新购物车数量"
si = s.find(start)
ei = s.find(end)
assert si != -1 and ei != -1 and si < ei, "index loadDefaultProducts block not found"
s = s[:si] + s[ei:]
wr(p, s)
print("index.js OK; loadDefaultProducts:", s.count("loadDefaultProducts"))

# ===== orders.js =====
p = r"lenscabin-miniapp\pages\orders\orders.js"
s = io.open(p, encoding="utf-8").read()
old = """        if (orders.length === 0) {
          console.log('API返回订单列表为空，使用默认数据');
          orders = that.getDefaultOrders();
        }"""
new = """        if (orders.length === 0) {
          console.log('API返回订单列表为空');
        }"""
assert old in s, "orders empty branch missing"
s = s.replace(old, new, 1)
old = """      fail: function(err) {
        console.log('订单API请求失败:', err);
        // 加载失败时使用默认数据
        var orders = that.getDefaultOrders();
        that.setData({ orders: orders, loading: false });
        that.filterOrders();
      }"""
new = """      fail: function(err) {
        console.log('订单API请求失败:', err);
        that.setData({ orders: [], loading: false });
        that.filterOrders();
        wx.showToast({ title: '订单加载失败', icon: 'none' });
      }"""
assert old in s, "orders fail branch missing"
s = s.replace(old, new, 1)
start = "  // 获取默认订单数据"
end = "  // 切换标签"
si = s.find(start)
ei = s.find(end)
assert si != -1 and ei != -1 and si < ei, "orders getDefaultOrders block not found"
s = s[:si] + s[ei:]
wr(p, s)
print("orders.js OK; getDefaultOrders:", s.count("getDefaultOrders"))

# ===== order-detail.js =====
p = r"lenscabin-miniapp\pages\order-detail\order-detail.js"
s = io.open(p, encoding="utf-8").read()
old = """    if (!order) {
      // 如果本地没有，使用默认订单数据
      order = this.getDefaultOrder(orderId);
    }"""
new = """    if (!order) {
      wx.showToast({ title: '未找到订单', icon: 'none' });
      return;
    }"""
assert old in s, "order-detail not found branch missing"
s = s.replace(old, new, 1)
start = "  // 获取默认订单数据"
# 找到该函数结束：下一个同缩进的方法定义
si = s.find(start)
assert si != -1, "order-detail getDefaultOrder block not found"
# 函数体从 start 到下一个 "\n  // " 或 "\n  [a-zA-Z]" 的方法
rest = s[si:]
import re
m = re.search(r"\n  (?!//)", rest[3:])
end_off = m.start() + 3 if m else len(rest)
s = s[:si] + rest[end_off:]
wr(p, s)
print("order-detail.js OK; getDefaultOrder:", s.count("getDefaultOrder"))

# ===== tryon-record.js =====
p = r"lenscabin-miniapp\pages\tryon-record\tryon-record.js"
s = io.open(p, encoding="utf-8").read()
old = """      // 如果还是没有图片，使用默认图片
      if (!photoUrl) {
        photoUrl = 'https://images.unsplash.com/photo-1507003211169-0a1dd7228f2d?w=400&q=80&auto=format&fit=crop';
      }"""
new = """      if (!photoUrl) {
        photoUrl = '';
      }"""
assert old in s, "tryon-record photo fallback missing"
s = s.replace(old, new, 1)
old = """        if (!image) {
          image = 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop';
        }"""
new = """        if (!image) {
          image = '';
        }"""
assert old in s, "tryon-record frame image fallback missing"
s = s.replace(old, new, 1)
wr(p, s)
print("tryon-record.js OK; unsplash:", s.count("unsplash"))

# ===== products.js 无图兜底 =====
p = r"lenscabin-miniapp\pages\products\products.js"
s = io.open(p, encoding="utf-8").read()
old = """            mainImage = 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop';"""
new = """            mainImage = '';"""
assert old in s, "products img fallback missing"
s = s.replace(old, new, 1)
wr(p, s)
print("products.js OK; unsplash:", s.count("unsplash"))
