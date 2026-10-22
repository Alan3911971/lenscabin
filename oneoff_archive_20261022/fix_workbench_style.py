# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/workbench.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修改所有卡片样式为统一的Shadcn风格
# 替换边框颜色、圆角、阴影
content = content.replace('border: 1px solid #e2e8f0; border-radius: 12px;', 'border: 1px solid #e4e4e7; border-radius: 12px;')
content = content.replace('box-shadow: 0 1px 3px rgba(0,0,0,0.1);', 'box-shadow: 0 1px 3px rgba(0,0,0,.05);')

# 修改快捷操作卡片的图标大小和圆角，和平台卡片统一
content = content.replace('width: 48px; height: 48px; border-radius: 10px;', 'width: 48px; height: 48px; border-radius: 12px;')

# 修改统计卡片的图标大小
content = content.replace('width: 40px; height: 40px; border-radius: 8px;', 'width: 48px; height: 48px; border-radius: 12px;')

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/workbench.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("AI工作台卡片样式已统一为Shadcn风格！")
