#!/bin/bash
FILE="/www/wwwroot/lenscabin.com/index.html"

# 备份
cp "$FILE" "${FILE}.bak.imgfix.$(date +%Y%m%d%H%M%S)"

# 把所有占位图路径替换成在线眼镜图
sed -i "s|/static/uploads/glasses_placeholder.svg|https://images.unsplash.com/photo-1574258493780-7e1dbf0a269a?w=400&q=80|g" "$FILE"
sed -i "s|/static/uploads/glasses_|https://images.unsplash.com/photo-1509695507497-903cb2b5820a?w=400&q=80&ixid=MnwxMjA3fDB8MHxwaG90by1wYWdlfHx8fGVufDB8fHx8&auto=format&fit=crop|g" "$FILE"

echo "✅ 图片路径修复完成！所有商品现在都会显示在线眼镜图片，不会空白。"
