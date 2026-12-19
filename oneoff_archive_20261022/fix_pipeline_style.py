# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修改mode-selector样式
old_mode = '''        /* ===== 创建任务 ===== */
        .mode-selector { display: flex; gap: 12px; margin: 12px 0; }
        .mode-card { 
            flex: 1; 
            padding: 16px; 
            border: 1px solid #e4e4e7; 
            border-radius: 10px; 
            cursor: pointer; 
            transition: all 0.15s ease; 
            display: flex; 
            align-items: center; 
            gap: 12px; 
            background: #ffffff;
        }
        .mode-card:hover { border-color: #d4d4d8; }
        .mode-card.active { border-color: #18181b; background: #fafafa; }
        .mode-card .mode-icon { font-size: 28px; }
        .mode-card .mode-title { font-size: 15px; font-weight: 600; margin-bottom: 2px; color: #09090b; }
        .mode-card .mode-desc { font-size: 13px; color: #71717a; margin: 0; }'''

new_mode = '''        /* ===== 创建任务 ===== */
        .mode-selector { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; margin: 16px 0; }
        .mode-card { 
            flex: 1; 
            padding: 20px; 
            border: 1px solid #e4e4e7; 
            border-radius: 12px; 
            cursor: pointer; 
            transition: all 0.15s ease; 
            display: flex; 
            align-items: flex-start; 
            gap: 16px; 
            background: #ffffff;
        }
        .mode-card:hover { border-color: #d4d4d8; background: #fafafa; }
        .mode-card.active { border-color: #18181b; background: #fafafa; }
        .mode-card .mode-icon { 
            font-size: 20px; 
            width: 40px; 
            height: 40px; 
            display: flex; 
            align-items: center; 
            justify-content: center; 
            background: #f4f4f5; 
            border-radius: 8px; 
            flex-shrink: 0;
        }
        .mode-card.active .mode-icon { background: #18181b; color: #fff; }
        .mode-card .mode-content { flex: 1; }
        .mode-card .mode-title { font-size: 15px; font-weight: 600; margin-bottom: 4px; color: #09090b; margin-top: 0; }
        .mode-card .mode-desc { font-size: 13px; color: #71717a; margin: 0; line-height: 1.5; }'''

content = content.replace(old_mode, new_mode)

# 修改btn-primary样式，从蓝色改成黑色
content = content.replace(
    '.btn-primary { background: #18181b; color: #fafafa; }',
    '.btn-primary { background: #18181b; color: #fafafa; width: 100%; padding: 12px 24px; font-size: 15px; }'
)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print('样式修改完成')
