# 读取文件
with open('规矩文档.txt', 'r', encoding='utf-8') as f:
    content = f.read()

# 在编译前确认规矩后面添加预览确认规矩
old_text = '''    - 编译失败时，先检查是否有文件被占用，清理 target 目录后再重新编译

二、部署与运维'''

new_text = '''    - 编译失败时，先检查是否有文件被占用，清理 target 目录后再重新编译
11. **修改预览确认规矩（2026-09-22 建立，强制执行）**：
    - 每次修改前端页面样式/功能后，先将修改后的文件上传到服务器对应目录，让用户在浏览器里直接预览效果
    - 用户确认效果符合要求后，再询问是否需要编译打包部署到正式环境
    - 对于纯前端静态文件（HTML/CSS/JS），直接上传即可生效，无需重新编译JAR
    - 只有涉及后端Java代码修改时，才需要编译打包部署
    - 禁止修改完直接编译部署，必须先让用户预览确认效果

二、部署与运维'''

if old_text in content:
    content = content.replace(old_text, new_text)
    print("已添加预览确认规矩！")
else:
    print("未找到位置")

# 写回文件
with open('规矩文档.txt', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
