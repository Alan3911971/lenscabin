# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 替换workbench-container的样式
old_style = '<div class="workbench-container" style="padding: 24px 32px; background: #f8fafc;">'
new_style = '<div class="workbench-container" style="padding: 24px 32px; background: #f8fafc; min-height: calc(100vh - 60px); box-sizing: border-box; width: 100%;">'

content = content.replace(old_style, new_style)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print('已修复workbench-container样式')
