# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 1. 修复workbench-container的padding，让左右对称
content = content.replace(
    '<div class="workbench-container" style="padding: 24px 32px !important; background: #f8fafc !important; min-height: calc(100vh - 60px) !important; box-sizing: border-box !important; width: 100% !important; max-width: 100% !important; margin: 0 !important;">',
    '<div class="workbench-container" style="padding: 32px 48px !important; background: #f8fafc !important; min-height: calc(100vh - 60px) !important; box-sizing: border-box !important; width: 100% !important; max-width: 1200px !important; margin: 0 auto !important;">'
)

# 2. 修复卡片样式，缩小padding
content = content.replace(
    '<div class="card" id="createCard" style="background: #ffffff !important; border: 1px solid #e2e8f0 !important; border-radius: 12px !important; padding: 24px !important; margin-bottom: 20px !important; box-shadow: 0 1px 3px rgba(0,0,0,0.1) !important;">',
    '<div class="card" id="createCard" style="background: #ffffff !important; border: 1px solid #e2e8f0 !important; border-radius: 12px !important; padding: 20px !important; margin-bottom: 16px !important; box-shadow: 0 1px 2px rgba(0,0,0,0.05) !important;">'
)

# 3. 修复按钮样式，缩小按钮
content = content.replace(
    '<button class="btn btn-primary" onclick="createTask()"><i class="fas fa-rocket"></i> 开始生产</button>',
    '<button class="btn btn-primary" style="padding: 8px 20px; font-size: 13px; border-radius: 8px;" onclick="createTask()"><i class="fas fa-rocket"></i> 开始生产</button>'
)

# 4. 修复任务列表样式，增加行间距
content = content.replace(
    '.task-item { \n            padding: 20px; \n            border: 1px solid #e2e8f0; \n            border-radius: 10px; \n            margin-bottom: 12px; \n            cursor: pointer; \n            transition: all 0.2s; \n            background: #f8fafc;\n        }',
    '.task-item { \n            padding: 16px 20px; \n            border: 1px solid #e2e8f0; \n            border-radius: 10px; \n            margin-bottom: 10px; \n            cursor: pointer; \n            transition: all 0.2s; \n            background: #ffffff;\n            line-height: 1.6;\n        }'
)

# 5. 修复页面标题样式，缩小标题
content = content.replace(
    '.page-title { font-size: 30px; font-weight: 700; color: #0f172a; letter-spacing: -0.025em; line-height: 1.2; }',
    '.page-title { font-size: 24px; font-weight: 700; color: #0f172a; letter-spacing: -0.025em; line-height: 1.2; }'
)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print('已修复布局、卡片、按钮、任务列表样式')
