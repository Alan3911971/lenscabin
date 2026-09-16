#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""修改首页文件，添加商品图片链接和操作按钮"""

import re

file_path = r"D:\workspace-java\lenscabin-platform\index_prod.html"

with open(file_path, 'r', encoding='utf-8') as f:
    content = f.read()

# 商品1: 经典圆形金属镜框
old_card1 = '''        <div class="product-card">
          <div class="product-image">
            <img src="https://images.unsplash.com/photo-1572635196237-14b3f281503f?w=400&q=80&auto=format&fit=crop" alt="Classic Round" loading="lazy">
            <span class="product-tag">新品</span>
          </div>
          <div class="product-info">
            <div class="product-brand">Ray-Ban</div>
            <div class="product-name">经典圆形金属镜框</div>
            <div class="product-price"><span class="current">¥1,280</span><span class="original">¥1,680</span></div>
            <div class="product-colors"><span style="background:#1a1a1a" class="active"></span><span style="background:#8b7355"></span><span style="background:#c0c0c0"></span></div>
            <a href="/tryon.html?v=20260907" class="product-tryon-btn">✨ AI 试戴</a>
          </div>
        </div>'''

new_card1 = '''        <div class="product-card">
          <a href="/product.html?id=1" class="product-image-link">
            <div class="product-image">
              <img src="https://images.unsplash.com/photo-1572635196237-14b3f281503f?w=400&q=80&auto=format&fit=crop" alt="Classic Round" loading="lazy">
              <span class="product-tag">新品</span>
            </div>
          </a>
          <div class="product-info">
            <div class="product-brand">Ray-Ban</div>
            <div class="product-name">经典圆形金属镜框</div>
            <div class="product-price"><span class="current">¥1,280</span><span class="original">¥1,680</span></div>
            <div class="product-colors"><span style="background:#1a1a1a" class="active"></span><span style="background:#8b7355"></span><span style="background:#c0c0c0"></span></div>
            <a href="/tryon.html?v=20260907" class="product-tryon-btn">✨ AI 试戴</a>
            <div class="product-actions">
              <button class="btn btn-add-cart" onclick="addToCart(1, '经典圆形金属镜框', 1280, 'https://images.unsplash.com/photo-1572635196237-14b3f281503f?w=400&q=80&auto=format&fit=crop')">🛒 加入购物车</button>
              <button class="btn btn-buy-now" onclick="buyNow(1)">⚡ 立即购买</button>
            </div>
          </div>
        </div>'''

# 商品2: 飞行员偏光太阳镜
old_card2 = '''        <div class="product-card">
          <div class="product-image">
            <img src="https://images.unsplash.com/photo-1548092372-0d1bd40894a3?w=400&q=80&auto=format&fit=crop" alt="Aviator" loading="lazy">
            <span class="product-tag hot">热卖</span>
          </div>
          <div class="product-info">
            <div class="product-brand">Oakley</div>
            <div class="product-name">飞行员偏光太阳镜</div>
            <div class="product-price"><span class="current">¥1,650</span></div>
            <div class="product-colors"><span style="background:#1a1a1a" class="active"></span><span style="background:#2c3e50"></span></div>
            <a href="/tryon.html?v=20260907" class="product-tryon-btn">✨ AI 试戴</a>
          </div>
        </div>'''

new_card2 = '''        <div class="product-card">
          <a href="/product.html?id=2" class="product-image-link">
            <div class="product-image">
              <img src="https://images.unsplash.com/photo-1548092372-0d1bd40894a3?w=400&q=80&auto=format&fit=crop" alt="Aviator" loading="lazy">
              <span class="product-tag hot">热卖</span>
            </div>
          </a>
          <div class="product-info">
            <div class="product-brand">Oakley</div>
            <div class="product-name">飞行员偏光太阳镜</div>
            <div class="product-price"><span class="current">¥1,650</span></div>
            <div class="product-colors"><span style="background:#1a1a1a" class="active"></span><span style="background:#2c3e50"></span></div>
            <a href="/tryon.html?v=20260907" class="product-tryon-btn">✨ AI 试戴</a>
            <div class="product-actions">
              <button class="btn btn-add-cart" onclick="addToCart(2, '飞行员偏光太阳镜', 1650, 'https://images.unsplash.com/photo-1548092372-0d1bd40894a3?w=400&q=80&auto=format&fit=crop')">🛒 加入购物车</button>
              <button class="btn btn-buy-now" onclick="buyNow(2)">⚡ 立即购买</button>
            </div>
          </div>
        </div>'''

# 商品3: 猫眼醋酸板材镜框
old_card3 = '''        <div class="product-card">
          <div class="product-image">
            <img src="https://images.unsplash.com/photo-1584302179602-e4c3d3fd629d?w=400&q=80&auto=format&fit=crop" alt="Cat Eye" loading="lazy">
          </div>
          <div class="product-info">
            <div class="product-brand">Gentle Monster</div>
            <div class="product-name">猫眼醋酸板材镜框</div>
            <div class="product-price"><span class="current">¥2,150</span></div>
            <div class="product-colors"><span style="background:#8b4513" class="active"></span><span style="background:#1a1a1a"></span><span style="background:#d4a574"></span></div>
            <a href="/tryon.html?v=20260907" class="product-tryon-btn">✨ AI 试戴</a>
          </div>
        </div>'''

new_card3 = '''        <div class="product-card">
          <a href="/product.html?id=3" class="product-image-link">
            <div class="product-image">
              <img src="https://images.unsplash.com/photo-1584302179602-e4c3d3fd629d?w=400&q=80&auto=format&fit=crop" alt="Cat Eye" loading="lazy">
            </div>
          </a>
          <div class="product-info">
            <div class="product-brand">Gentle Monster</div>
            <div class="product-name">猫眼醋酸板材镜框</div>
            <div class="product-price"><span class="current">¥2,150</span></div>
            <div class="product-colors"><span style="background:#8b4513" class="active"></span><span style="background:#1a1a1a"></span><span style="background:#d4a574"></span></div>
            <a href="/tryon.html?v=20260907" class="product-tryon-btn">✨ AI 试戴</a>
            <div class="product-actions">
              <button class="btn btn-add-cart" onclick="addToCart(3, '猫眼醋酸板材镜框', 2150, 'https://images.unsplash.com/photo-1584302179602-e4c3d3fd629d?w=400&q=80&auto=format&fit=crop')">🛒 加入购物车</button>
              <button class="btn btn-buy-now" onclick="buyNow(3)">⚡ 立即购买</button>
            </div>
          </div>
        </div>'''

# 商品4: 方框钛金属光学镜
old_card4 = '''        <div class="product-card">
          <div class="product-image">
            <img src="https://images.unsplash.com/photo-1509695507497-903c140c43b0?w=400&q=80&auto=format&fit=crop" alt="Square" loading="lazy">
            <span class="product-tag">新品</span>
          </div>
          <div class="product-info">
            <div class="product-brand">Dior</div>
            <div class="product-name">方框钛金属光学镜</div>
            <div class="product-price"><span class="current">¥3,280</span><span class="original">¥3,880</span></div>
            <div class="product-colors"><span style="background:#c0c0c0" class="active"></span><span style="background:#1a1a1a"></span></div>
            <a href="/tryon.html?v=20260907" class="product-tryon-btn">✨ AI 试戴</a>
          </div>
        </div>'''

new_card4 = '''        <div class="product-card">
          <a href="/product.html?id=4" class="product-image-link">
            <div class="product-image">
              <img src="https://images.unsplash.com/photo-1509695507497-903c140c43b0?w=400&q=80&auto=format&fit=crop" alt="Square" loading="lazy">
              <span class="product-tag">新品</span>
            </div>
          </a>
          <div class="product-info">
            <div class="product-brand">Dior</div>
            <div class="product-name">方框钛金属光学镜</div>
            <div class="product-price"><span class="current">¥3,280</span><span class="original">¥3,880</span></div>
            <div class="product-colors"><span style="background:#c0c0c0" class="active"></span><span style="background:#1a1a1a"></span></div>
            <a href="/tryon.html?v=20260907" class="product-tryon-btn">✨ AI 试戴</a>
            <div class="product-actions">
              <button class="btn btn-add-cart" onclick="addToCart(4, '方框钛金属光学镜', 3280, 'https://images.unsplash.com/photo-1509695507497-903c140c43b0?w=400&q=80&auto=format&fit=crop')">🛒 加入购物车</button>
              <button class="btn btn-buy-now" onclick="buyNow(4)">⚡ 立即购买</button>
            </div>
          </div>
        </div>'''

# 替换商品卡片
replacements = [
    (old_card1, new_card1, "商品1"),
    (old_card2, new_card2, "商品2"),
    (old_card3, new_card3, "商品3"),
    (old_card4, new_card4, "商品4"),
]

for old, new, name in replacements:
    if old in content:
        content = content.replace(old, new)
        print(f"{name} 修改成功")
    else:
        print(f"{name} 未找到匹配内容")

# 添加JavaScript函数
old_js = '''    document.querySelectorAll(".product-colors").forEach(group => {
      group.querySelectorAll("span").forEach(swatch => {
        swatch.addEventListener("click", (e) => {
          e.stopPropagation();
          group.querySelectorAll("span").forEach(s => s.classList.remove("active"));
          swatch.classList.add("active");
        });
      });
    });
  </script>'''

new_js = '''    document.querySelectorAll(".product-colors").forEach(group => {
      group.querySelectorAll("span").forEach(swatch => {
        swatch.addEventListener("click", (e) => {
          e.stopPropagation();
          group.querySelectorAll("span").forEach(s => s.classList.remove("active"));
          swatch.classList.add("active");
        });
      });
    });
    
    // 加入购物车
    function addToCart(productId, productName, price, image) {
      let cart = JSON.parse(localStorage.getItem('lenscabin_cart') || '[]');
      const existingItem = cart.find(item => item.id === productId);
      if (existingItem) {
        existingItem.qty = (existingItem.qty || 1) + 1;
      } else {
        cart.push({
          id: productId,
          name: productName,
          price: price,
          image: image,
          qty: 1
        });
      }
      localStorage.setItem('lenscabin_cart', JSON.stringify(cart));
      updateCartBadge();
      showToast('已加入购物车');
    }
    
    // 立即购买
    function buyNow(productId) {
      window.location.href = '/checkout.html?productId=' + productId + '&quantity=1&directBuy=1';
    }
    
    // 显示Toast提示
    function showToast(message) {
      let container = document.getElementById('toastContainer');
      if (!container) {
        container = document.createElement('div');
        container.id = 'toastContainer';
        container.className = 'toast-container';
        document.body.appendChild(container);
      }
      const toast = document.createElement('div');
      toast.className = 'toast';
      toast.textContent = message;
      container.appendChild(toast);
      setTimeout(() => {
        toast.style.animation = 'toastOut .3s ease';
        setTimeout(() => toast.remove(), 300);
      }, 2000);
    }
  </script>'''

if old_js in content:
    content = content.replace(old_js, new_js)
    print("JavaScript函数添加成功")
else:
    print("JavaScript部分未找到匹配内容")

# 保存文件
with open(file_path, 'w', encoding='utf-8') as f:
    f.write(content)

print("文件保存成功")
