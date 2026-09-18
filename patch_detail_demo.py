#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""detail.js 演示数据清理"""
import io

p = r"lenscabin-miniapp\pages\detail\detail.js"
s = io.open(p, encoding="utf-8").read()

# 1. 无图 unsplash 兜底 -> 留空
old = """          if (!mainImage) {
            mainImage = 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop';
          }"""
new = """          if (!mainImage) {
            mainImage = '';
          }"""
assert old in s, "img fallback missing"
s = s.replace(old, new, 1)

# 2. 未找到/API失败 不再用演示数据
old = """        } else {
          console.log('未找到商品ID=' + id + '，使用默认商品数据');
          that.useDefaultProduct(id);
        }"""
new = """        } else {
          console.log('未找到商品ID=' + id);
          wx.showToast({ title: '商品信息加载失败', icon: 'none' });
          that.setData({ loading: false });
        }"""
assert old in s, "not found branch missing"
s = s.replace(old, new, 1)

old = """      fail: function(err) {
        console.log('商品列表API失败:', err);
        that.useDefaultProduct(id);
      }"""
new = """      fail: function(err) {
        console.log('商品列表API失败:', err);
        wx.showToast({ title: '商品信息加载失败', icon: 'none' });
        that.setData({ loading: false });
      }"""
assert old in s, "fail branch missing"
s = s.replace(old, new, 1)

# 3. 删除 useDefaultProduct 函数
start = "  // 默认商品数据（终极备用方案）"
end = "  // 更新购物车数量"
si = s.find(start)
ei = s.find(end)
assert si != -1 and ei != -1 and si < ei, "useDefaultProduct block not found"
s = s[:si] + s[ei:]

io.open(p, "w", encoding="utf-8", newline="").write(s)
print("detail.js demo cleaned; unsplash left:", s.count("unsplash"))
