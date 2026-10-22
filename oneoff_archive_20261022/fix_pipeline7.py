# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 直接在admin-main上设置padding，而不是在workbench-container上
content = content.replace(
    '<div class="admin-main" style="background: #f8fafc !important; min-height: 100vh; padding: 0 !important; margin: 0 !important; flex: 1; display: flex; flex-direction: column; min-width: 0; overflow: hidden;">',
    '<div class="admin-main" style="background: #f8fafc !important; min-height: 100vh; padding: 32px 48px !important; margin: 0 !important; flex: 1; display: flex; flex-direction: column; min-width: 0; overflow: hidden; box-sizing: border-box;">'
)

# 去掉workbench-container的padding，让它占满整个admin-main的剩余空间
content = content.replace(
    '<div class="workbench-container" style="padding: 32px 48px !important; background: #f8fafc !important; min-height: calc(100vh - 60px) !important; box-sizing: border-box !important; width: 100% !important; max-width: 1200px !important; margin: 0 auto !important;">',
    '<div class="workbench-container" style="padding: 0 !important; background: #f8fafc !important; min-height: calc(100vh - 60px) !important; box-sizing: border-box !important; width: 100% !important; max-width: 100% !important; margin: 0 !important;">'
)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print('已修复样式：直接在admin-main上设置padding')
