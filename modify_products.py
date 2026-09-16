#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""修改全部商品页面，添加立即购买按钮"""

file_path = r"D:\workspace-java\lenscabin-platform\products_prod.html"

with open(file_path, 'r', encoding='utf-8') as f:
    content = f.read()

# 1. 添加CSS样式 - 在.add-cart-btn样式后添加.buy-now-btn样式
old_css = """.product-actions .add-cart-btn { flex: 1; text-align: center; padding: 6px 0; font-size: 12px; font-weight: 500; background: var(--accent); color: #fff; border-radius: 50px; transition: all .2s; }
.product-actions .add-cart-btn:hover { background: #333; }"""

new_css = """.product-actions .add-cart-btn { flex: 1; text-align: center; padding: 6px 0; font-size: 12px; font-weight: 500; background: var(--accent); color: #fff; border-radius: 50px; transition: all .2s; }
.product-actions .add-cart-btn:hover { background: #333; }
.product-actions .buy-now-btn { flex: 1; text-align: center; padding: 6px 0; font-size: 12px; font-weight: 500; background: linear-gradient(135deg, #c0392b, #e74c3c); color: #fff; border-radius: 50px; transition: all .2s; }
.product-actions .buy-now-btn:hover { background: linear-gradient(135deg, #a93226, #c0392b); }"""

if old_css in content:
    content = content.replace(old_css, new_css)
    print("CSS样式添加成功")
else:
    print("CSS样式未找到匹配内容")

# 2. 修改商品卡片HTML - 在加入购物车按钮后添加立即购买按钮
# 找到renderPage函数中的商品卡片HTML
old_card_html = """<div class="product-actions"><span class="tryon-btn" onclick="event.stopPropagation();location.href=\\'/tryon.html?frame=\\'+p.id+\\'\\'">AI 试戴</span><span class="add-cart-btn" onclick="event.preventDefault();event.stopPropagation();addToCart({id:\\'+p.id+\\',name:\\''+p.name.replace(/'/g,"\\\\'")+'\\',price:\\'+p.price+\\',image:\\''+(p.main_image||\\'\\')+'\\'});return false;">加入购物车</span></div>"""

new_card_html = """<div class="product-actions"><span class="tryon-btn" onclick="event.stopPropagation();location.href=\\'/tryon.html?frame=\\'+p.id+\\'\\'">AI 试戴</span><span class="add-cart-btn" onclick="event.preventDefault();event.stopPropagation();addToCart({id:\\'+p.id+\\',name:\\''+p.name.replace(/'/g,"\\\\'")+'\\',price:\\'+p.price+\\',image:\\''+(p.main_image||\\'\\')+'\\'});return false;">加入购物车</span><span class="buy-now-btn" onclick="event.preventDefault();event.stopPropagation();buyNow(\\'+p.id+\\');return false;">立即购买</span></div>"""

if old_card_html in content:
    content = content.replace(old_card_html, new_card_html)
    print("商品卡片HTML修改成功")
else:
    print("商品卡片HTML未找到匹配内容")
    # 尝试查找部分匹配
    if "加入购物车</span></div>" in content:
        print("找到加入购物车按钮，尝试简单替换")
        content = content.replace(
            "加入购物车</span></div>",
            "加入购物车</span><span class=\"buy-now-btn\" onclick=\"event.preventDefault();event.stopPropagation();buyNow('+p.id+');return false;\">立即购买</span></div>"
        )
        print("简单替换成功")

# 3. 添加buyNow函数 - 在addToCart函数后添加
old_js_end = """function addToCart(p,_,$){if(!localStorage.getItem('lenscabin_token')){if(confirm('请先登录后再加入购物车，是否立即登录？')){window.location.href='/login.html'}return}if(p&&typeof p==='object'){p.price=Number(p.price);if(p.price>=1)p.price=p.price/100}if(typeof p!=='object'){var id=p,name=_,price=$;$=price;p={id:id,name:name,price:price,image:'',material:'',shape:''}}var c=JSON.parse(localStorage.getItem('lenscabin_cart')||'[]'),e=c.find(function(i){return i.id===p.id});if(e){e.qty=(e.qty||1)+1;if(p.image)e.image=p.image;if(p.material)e.material=p.material;if(p.shape)e.shape=p.shape}else{c.push({id:p.id,name:p.name,price:p.price,qty:1,image:p.image||'',material:p.material||'',shape:p.shape||''})}localStorage.setItem('lenscabin_cart',JSON.stringify(c));updateCartBadge();showToast(p.name+' 已加入购物车')}"""

new_js_end = """function addToCart(p,_,$){if(!localStorage.getItem('lenscabin_token')){if(confirm('请先登录后再加入购物车，是否立即登录？')){window.location.href='/login.html'}return}if(p&&typeof p==='object'){p.price=Number(p.price);if(p.price>=1)p.price=p.price/100}if(typeof p!=='object'){var id=p,name=_,price=$;$=price;p={id:id,name:name,price:price,image:'',material:'',shape:''}}var c=JSON.parse(localStorage.getItem('lenscabin_cart')||'[]'),e=c.find(function(i){return i.id===p.id});if(e){e.qty=(e.qty||1)+1;if(p.image)e.image=p.image;if(p.material)e.material=p.material;if(p.shape)e.shape=p.shape}else{c.push({id:p.id,name:p.name,price:p.price,qty:1,image:p.image||'',material:p.material||'',shape:p.shape||''})}localStorage.setItem('lenscabin_cart',JSON.stringify(c));updateCartBadge();showToast(p.name+' 已加入购物车')}
  function buyNow(productId){if(!localStorage.getItem('lenscabin_token')){if(confirm('请先登录后再购买，是否立即登录？')){window.location.href='/login.html'}return}window.location.href='/checkout.html?productId='+productId+'&quantity=1&directBuy=1'}"""

if old_js_end in content:
    content = content.replace(old_js_end, new_js_end)
    print("buyNow函数添加成功")
else:
    print("buyNow函数位置未找到匹配内容")
    # 尝试在loadProducts();前添加
    if "loadProducts();" in content:
        print("找到loadProducts()，在其前添加buyNow函数")
        content = content.replace(
            "loadProducts();",
            "function buyNow(productId){if(!localStorage.getItem('lenscabin_token')){if(confirm('请先登录后再购买，是否立即登录？')){window.location.href='/login.html'}return}window.location.href='/checkout.html?productId='+productId+'&quantity=1&directBuy=1'}\n  loadProducts();"
        )
        print("buyNow函数添加成功（备用方案）")

# 保存文件
with open(file_path, 'w', encoding='utf-8') as f:
    f.write(content)

print("文件保存成功")
