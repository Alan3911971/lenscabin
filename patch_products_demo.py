#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""products.js 演示数据清理"""
import io

p = r"lenscabin-miniapp\pages\products\products.js"
s = io.open(p, encoding="utf-8").read()

# 1. fail 分支不再加载默认数据
old = """      fail: function(err) {
        console.log('商品列表API请求失败:', err);
        // 加载失败时使用默认数据
        that.loadDefaultProducts();
      }"""
new = """      fail: function(err) {
        console.log('商品列表API请求失败:', err);
        wx.showToast({ title: '商品列表加载失败', icon: 'none' });
        that.setData({ products: [], loading: false });
        that.filter();
      }"""
assert old in s, "fail branch missing"
s = s.replace(old, new, 1)

# 2. 删除 loadDefaultProducts 函数
start = "  // 加载默认商品数据"
end = "  // 搜索输入"
si = s.find(start)
ei = s.find(end)
assert si != -1 and ei != -1 and si < ei, "loadDefaultProducts block not found"
s = s[:si] + s[ei:]

io.open(p, "w", encoding="utf-8", newline="").write(s)
print("products.js demo cleaned; loadDefaultProducts:", s.count("loadDefaultProducts"), "unsplash:", s.count("unsplash"))
