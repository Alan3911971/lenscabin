# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 替换样式，把所有按钮都改成黑色
old_style = '''    <style>
        .workbench-container { padding: 24px 32px; background: #f8fafc; min-height: calc(100vh - 60px); width: 100%; }
        .card { border: 1px solid #e4e4e7 !important; border-radius: 12px !important; box-shadow: 0 1px 3px rgba(0,0,0,.05) !important; background: #ffffff !important; }
        .platform-card { transition: all .15s ease; padding: 20px !important; }
        .platform-card:hover { box-shadow: 0 4px 12px rgba(0,0,0,.08) !important; border-color: #d4d4d8 !important; }
        .badge-active { background: #dcfce7; color: #166534; }
        .badge-expired { background: #fee2e2; color: #991b1b; }
        .badge-unbound { background: #f4f4f5; color: #71717a; }
        .plat-icon { width: 48px; height: 48px; border-radius: 12px; display: inline-flex; align-items: center; justify-content: center; color: #fff; font-size: 22px; }
        .btn-primary { background: #18181b !important; border-color: #18181b !important; border-radius: 8px !important; }
        .btn-primary:hover { background: #27272a !important; border-color: #27272a !important; }
        .btn-outline-secondary { border-radius: 8px !important; }
        .btn-outline-danger { border-radius: 8px !important; }
    </style>'''

new_style = '''    <style>
        .workbench-container { padding: 24px 32px; background: #f8fafc; min-height: calc(100vh - 60px); width: 100%; }
        .card { border: 1px solid #e4e4e7 !important; border-radius: 12px !important; box-shadow: 0 1px 3px rgba(0,0,0,.05) !important; background: #ffffff !important; }
        .platform-card { transition: all .15s ease; padding: 20px !important; }
        .platform-card:hover { box-shadow: 0 4px 12px rgba(0,0,0,.08) !important; border-color: #d4d4d8 !important; }
        .badge-active { background: #dcfce7; color: #166534; }
        .badge-expired { background: #fee2e2; color: #991b1b; }
        .badge-unbound { background: #f4f4f5; color: #71717a; }
        .plat-icon { width: 48px; height: 48px; border-radius: 12px; display: inline-flex; align-items: center; justify-content: center; color: #fff; font-size: 22px; }
        .btn-primary, .btn-outline-secondary, .btn-outline-danger { 
            background: #18181b !important; 
            border: 1px solid #18181b !important; 
            color: #ffffff !important; 
            border-radius: 8px !important; 
            font-weight: 500;
        }
        .btn-primary:hover, .btn-outline-secondary:hover, .btn-outline-danger:hover { 
            background: #27272a !important; 
            border-color: #27272a !important; 
        }
    </style>'''

if old_style in content:
    content = content.replace(old_style, new_style)
    print("所有按钮已改成黑色！")
else:
    print("未找到旧样式")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
