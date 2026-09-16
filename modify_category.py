#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""修改首页分类卡片和商品列表页，实现分类筛选功能"""

import re

# ========== 1. 修改首页 index_prod.html ==========
index_path = r"D:\workspace-java\lenscabin-platform\index_prod.html"

with open(index_path, 'r', encoding='utf-8') as f:
    index_content = f.read()

# 修改4个分类卡片，添加onclick事件跳转到products.html并带上category参数
categories = [
    ("光学镜架", "optical"),
    ("太阳镜", "sunglasses"),
    ("蓝光防护", "bluelight"),
    ("儿童眼镜", "kids"),
]

for cat_name, cat_param in categories:
    # 查找包含该分类名称的category-card
    pattern = r'(<div class="category-card">)(.*?<span class="category-label">' + re.escape(cat_name) + r'</span>.*?</div>)'
    replacement = r'<div class="category-card" onclick="location.href=\'/products.html?category=' + cat_param + r'\'">\2'
    
    new_content, count = re.subn(pattern, replacement, index_content, flags=re.DOTALL)
    if count > 0:
        index_content = new_content
        print(f"首页分类 '{cat_name}' 修改成功")
    else:
        print(f"首页分类 '{cat_name}' 未找到匹配内容")

# 保存首页文件
with open(index_path, 'w', encoding='utf-8') as f:
    f.write(index_content)
print("首页文件保存成功")

# ========== 2. 修改商品列表页 products_prod.html ==========
products_path = r"D:\workspace-java\lenscabin-platform\products_prod.html"

with open(products_path, 'r', encoding='utf-8') as f:
    products_content = f.read()

# 添加CSS样式 - .buy-now-btn（如果还没有的话）
if ".buy-now-btn" not in products_content:
    old_css = ".product-actions .add-cart-btn:hover { background: #333; }"
    new_css = """.product-actions .add-cart-btn:hover { background: #333; }
.product-actions .buy-now-btn { flex: 1; text-align: center; padding: 6px 0; font-size: 12px; font-weight: 500; background: linear-gradient(135deg, #c0392b, #e74c3c); color: #fff; border-radius: 50px; transition: all .2s; }
.product-actions .buy-now-btn:hover { background: linear-gradient(135deg, #a93226, #c0392b); }"""
    if old_css in products_content:
        products_content = products_content.replace(old_css, new_css)
        print("商品列表页 CSS样式添加成功")
    else:
        print("商品列表页 CSS样式位置未找到")

# 修改商品卡片HTML - 添加立即购买按钮
if "立即购买" not in products_content:
    old_card = "加入购物车</span></div></div></div>'}).join('')"
    new_card = "加入购物车</span><span class=\"buy-now-btn\" onclick=\"event.preventDefault();event.stopPropagation();buyNow('+p.id+');return false;\">立即购买</span></div></div></div>'}).join('')"
    if old_card in products_content:
        products_content = products_content.replace(old_card, new_card)
        print("商品列表页 立即购买按钮添加成功")
    else:
        print("商品列表页 立即购买按钮位置未找到")

# 添加buyNow函数（如果还没有的话）
if "function buyNow" not in products_content:
    # 在loadProducts();前添加buyNow函数
    old_load = "loadProducts();"
    new_load = """function buyNow(productId){if(!localStorage.getItem('lenscabin_token')){if(confirm('请先登录后再购买，是否立即登录？')){window.location.href='/login.html'}return}window.location.href='/checkout.html?productId='+productId+'&quantity=1&directBuy=1'}
  loadProducts();"""
    if old_load in products_content:
        products_content = products_content.replace(old_load, new_load)
        print("商品列表页 buyNow函数添加成功")
    else:
        print("商品列表页 buyNow函数位置未找到")

# 添加分类筛选功能 - 从URL参数读取category并自动筛选
# 在applyFilters函数前添加URL参数解析逻辑
if "getUrlParams" not in products_content:
    # 在var API_BASE行后添加URL参数解析和分类映射
    old_var = "var API_BASE='/api/v1',allProducts=[],filteredProducts=[],currentPage=1,PAGE_SIZE=12,filters={shape:'',material:'',gender:''};"
    new_var = """var API_BASE='/api/v1',allProducts=[],filteredProducts=[],currentPage=1,PAGE_SIZE=12,filters={shape:'',material:'',gender:''};
  // 分类映射表
  var categoryMap={
    'optical':{search:'',gender:'',desc:'光学镜架'},
    'sunglasses':{search:'太阳',gender:'',desc:'太阳镜'},
    'bluelight':{search:'蓝光',gender:'',desc:'蓝光防护'},
    'kids':{search:'',gender:'kids',desc:'儿童眼镜'}
  };
  // 从URL参数获取分类
  function getUrlParam(name){var r=new RegExp('(^|&)'+name+'=([^&]*)(&|$)'),m=window.location.search.substr(1).match(r);return m?decodeURIComponent(m[2]):null}
  var urlCategory=getUrlParam('category');
  if(urlCategory&&categoryMap[urlCategory]){var cat=categoryMap[urlCategory];if(cat.search){document.getElementById('searchInput').value=cat.search}if(cat.gender){filters.gender=cat.gender}}"""
    
    if old_var in products_content:
        products_content = products_content.replace(old_var, new_var)
        print("商品列表页 分类筛选功能添加成功")
    else:
        print("商品列表页 分类筛选位置未找到")

# 保存商品列表页文件
with open(products_path, 'w', encoding='utf-8') as f:
    f.write(products_content)
print("商品列表页文件保存成功")

print("\n所有修改完成！")
