# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修复page-header的额外padding
content = content.replace(
    '<div class="page-header" style="margin-bottom: 32px; padding: 0 32px;">',
    '<div class="page-header" style="margin-bottom: 32px;">'
)

# 修复card的额外margin
content = content.replace(
    '<div class="card" id="createCard" style="background: #ffffff !important; border: 1px solid #e2e8f0 !important; border-radius: 12px !important; padding: 24px !important; margin: 0 32px 20px 32px !important; box-shadow: 0 1px 3px rgba(0,0,0,0.1) !important;">',
    '<div class="card" id="createCard" style="background: #ffffff !important; border: 1px solid #e2e8f0 !important; border-radius: 12px !important; padding: 24px !important; margin-bottom: 20px !important; box-shadow: 0 1px 3px rgba(0,0,0,0.1) !important;">'
)

# 修复taskListCard的额外margin（如果有的话）
content = content.replace(
    'margin: 0 32px 20px 32px !important;',
    'margin-bottom: 20px !important;'
)

# 修复detailCard的额外margin（如果有的话）
content = content.replace(
    'margin: 0 32px 20px 32px !important;',
    'margin-bottom: 20px !important;'
)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print('已修复双重padding问题，左右边距对称')
