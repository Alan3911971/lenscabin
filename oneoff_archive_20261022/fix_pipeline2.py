# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 替换admin-main和workbench-container的样式
old_admin_main = '<div class="admin-main" style="background: #f8fafc !important; min-height: 100vh;">'
new_admin_main = '<div class="admin-main" style="background: #f8fafc !important; min-height: 100vh; padding: 0 !important; margin: 0 !important;">'

content = content.replace(old_admin_main, new_admin_main)

# 替换workbench-container的样式
old_workbench = '<div class="workbench-container">'
new_workbench = '<div class="workbench-container" style="padding: 24px 32px !important; background: #f8fafc !important; min-height: calc(100vh - 60px) !important; box-sizing: border-box !important; width: 100% !important; max-width: 100% !important; margin: 0 !important;">'

content = content.replace(old_workbench, new_workbench)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print('已修复admin-main和workbench-container样式')
