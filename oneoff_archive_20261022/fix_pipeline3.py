# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 在admin-sidebar外面添加admin-wrapper包裹
old_body = '''<body style="background: #f8fafc !important;">
<div class="admin-sidebar" th:replace="~{layout :: sidebar}"></div>
<div class="admin-main" style="background: #f8fafc !important; min-height: 100vh; padding: 0 !important; margin: 0 !important;">'''

new_body = '''<body style="background: #f8fafc !important; margin: 0 !important; padding: 0 !important;">
<div class="admin-wrapper" style="display: flex; height: 100vh; overflow: hidden; width: 100%;">
<div class="admin-sidebar" th:replace="~{layout :: sidebar}"></div>
<div class="admin-main" style="background: #f8fafc !important; min-height: 100vh; padding: 0 !important; margin: 0 !important; flex: 1; display: flex; flex-direction: column; min-width: 0; overflow: hidden;">'''

content = content.replace(old_body, new_body)

# 在文件末尾添加admin-wrapper的关闭标签
# 找到</body>标签，在它前面添加</div>
old_end = '''</body>
</html>'''

new_end = '''</div>
</body>
</html>'''

content = content.replace(old_end, new_end)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print('已添加admin-wrapper包裹，修复布局')
