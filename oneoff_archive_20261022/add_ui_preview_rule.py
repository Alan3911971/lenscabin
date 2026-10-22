# 读取文件
with open('规矩文档.txt', 'r', encoding='utf-8') as f:
    content = f.read()

# 添加UI修改先预览规矩
old_text = '''    - 禁止修改完直接编译部署，必须先让用户预览确认效果

二、部署与运维'''

new_text = '''    - 禁止修改完直接编译部署，必须先让用户预览确认效果
12. **UI修改静态演示规矩（2026-09-22 建立，强制执行）**：
    - 每次修改页面UI样式/布局前，先做一个静态HTML演示页面给用户看效果
    - 用户确认样式、布局、颜色、间距都满意后，再把样式应用到实际Thymeleaf模板代码里
    - 禁止直接改完代码就编译部署，让用户在正式页面里试错
    - 静态演示页面要完整展示最终效果，包括：卡片样式、颜色、间距、状态标签、布局结构
    - 用户确认后再批量应用到所有相关页面，保证风格统一
    - 避免反复改代码、反复编译、反复让用户刷新页面看效果的浪费

二、部署与运维'''

if old_text in content:
    content = content.replace(old_text, new_text)
    print("已添加UI静态演示规矩！")
else:
    print("未找到位置")

# 写回文件
with open('规矩文档.txt', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
