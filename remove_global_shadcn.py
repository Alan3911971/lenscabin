# 读取文件
with open('mod-merchant/src/main/resources/static/merchant/merchant.css', 'r', encoding='utf-8') as f:
    lines = f.readlines()

# 找到全局Shadcn覆盖的开始行，删除从那里开始的所有内容
# 找到"/* ==================== Shadcn UI 全局风格覆盖 ==================== */"这一行
new_lines = []
found = False
for line in lines:
    if '/* ==================== Shadcn UI 全局风格覆盖 ==================== */' in line:
        found = True
        break
    new_lines.append(line)

# 写回文件
with open('mod-merchant/src/main/resources/static/merchant/merchant.css', 'w', encoding='utf-8') as f:
    f.writelines(new_lines)

print("已删除全局Shadcn覆盖！所有页面恢复原样！")
