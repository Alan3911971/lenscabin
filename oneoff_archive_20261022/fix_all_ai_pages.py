import os
import re

# 要修改的文件列表
files = [
    'mod-merchant/src/main/resources/templates/merchant/ai/chat.html',
    'mod-merchant/src/main/resources/templates/merchant/ai/draft-todo.html',
    'mod-merchant/src/main/resources/templates/merchant/ai/draft-review.html',
    'mod-merchant/src/main/resources/templates/merchant/platform-accounts.html'
]

for file_path in files:
    if not os.path.exists(file_path):
        print(f"文件不存在: {file_path}")
        continue
    
    with open(file_path, 'r', encoding='utf-8') as f:
        content = f.read()
    
    # 修改workbench-container样式，加上max-width和margin: 0 auto
    # 匹配各种可能的workbench-container样式
    patterns = [
        # 匹配 style="..." 里的workbench-container
        r'(class="workbench-container"\s*style="[^"]*)"',
    ]
    
    modified = False
    
    # 查找workbench-container的style属性
    match = re.search(r'class="workbench-container"\s*style="([^"]*)"', content)
    if match:
        old_style = match.group(1)
        # 添加max-width: 1200px; margin: 0 auto;
        new_style = old_style
        if 'max-width' not in new_style:
            new_style += '; max-width: 1200px'
        if 'margin' not in new_style:
            new_style += '; margin: 0 auto'
        if 'width' not in new_style:
            new_style += '; width: 100%'
        if 'box-sizing' not in new_style:
            new_style += '; box-sizing: border-box'
        
        # 替换旧的style
        content = content.replace(f'class="workbench-container" style="{old_style}"', 
                                 f'class="workbench-container" style="{new_style}"')
        modified = True
        print(f"修改了workbench-container样式: {file_path}")
    
    # 如果没有找到workbench-container，查找admin-main
    if not modified:
        match = re.search(r'class="admin-main"\s*style="([^"]*)"', content)
        if match:
            old_style = match.group(1)
            new_style = old_style
            if 'max-width' not in new_style:
                new_style += '; max-width: 1200px'
            if 'margin' not in new_style:
                new_style += '; margin: 0 auto'
            if 'width' not in new_style:
                new_style += '; width: 100%'
            if 'box-sizing' not in new_style:
                new_style += '; box-sizing: border-box'
            
            content = content.replace(f'class="admin-main" style="{old_style}"', 
                                     f'class="admin-main" style="{new_style}"')
            modified = True
            print(f"修改了admin-main样式: {file_path}")
    
    if modified:
        with open(file_path, 'w', encoding='utf-8') as f:
            f.write(content)
        print(f"已保存: {file_path}")
    else:
        print(f"未找到可修改的元素: {file_path}")

print("批量修改完成")
