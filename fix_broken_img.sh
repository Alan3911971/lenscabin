#!/bin/bash
FILE="/www/wwwroot/lenscabin.com/index.html"

# 替换失效的图片链接
sed -i "s|https://images.unsplash.com/photo-1577800001378-9cbf2c2d2d6a|https://images.unsplash.com/photo-1591076482161-42ce6da69f67?w=400&q=80|g" "$FILE"

echo "✅ 失效图片链接已替换完成！"
