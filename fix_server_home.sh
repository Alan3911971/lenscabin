#!/bin/bash
# 修改PC端首页标题
FILE="/www/wwwroot/lenscabin.com/lenscabin/frontend_dist/index.html"

# 备份原文件
cp "$FILE" "${FILE}.bak.$(date +%Y%m%d%H%M%S)"

# 替换标题
sed -i 's/🔥 热门推荐/👍 热销/g' "$FILE"
sed -i 's/本月最受欢迎的设计师镜框/销量最高的热门镜框/g' "$FILE"
sed -i 's/✨ 新品上架/✨ 新品/g' "$FILE"
sed -i 's/最新到店的潮流款式/最新上架的设计师镜框/g' "$FILE"
sed -i 's/👍 首页推荐/🔥 精品/g' "$FILE"
sed -i 's/专业配镜师精选推荐/本月最受欢迎的精选设计师镜框/g' "$FILE"

echo "✅ PC端首页标题修改完成！"
grep -n "热销\|新品\|精品" "$FILE" | head -10
