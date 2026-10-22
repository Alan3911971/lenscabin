file_path = r"D:\workspace-java\lenscabin-platform\index_prod.html"

with open(file_path, 'r', encoding='utf-8') as f:
    content = f.read()

# 修改首页标题
content = content.replace('<h2 class="section-title" style="margin-bottom:0" id="products">热门推荐</h2>', 
                          '<h2 class="section-title" style="margin-bottom:0" id="products">精品推荐</h2>')

with open(file_path, 'w', encoding='utf-8') as f:
    f.write(content)

print("✅ PC端首页标题修改完成！")
