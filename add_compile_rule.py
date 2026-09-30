# 读取文件
with open('规矩文档.txt', 'r', encoding='utf-8') as f:
    content = f.read()

# 添加编译前确认规矩
old_text = '''     - 完整闭环原则是项目的核心工作原则，任何人不得违反或降低标准

二、部署与运维'''

new_text = '''     - 完整闭环原则是项目的核心工作原则，任何人不得违反或降低标准
10. **编译前确认规矩（2026-09-22 建立，强制执行）**：
    - 每次执行 Maven 编译部署前，必须先询问用户："还有其它需要一起修改/编译的内容吗？"
    - 必须等用户确认"没有了"之后，再开始执行编译和部署操作
    - 禁止直接开始编译，避免多次重复编译浪费时间
    - 编译前必须确认所有修改都已完成，所有问题都已修复
    - 编译失败时，先检查是否有文件被占用，清理 target 目录后再重新编译

二、部署与运维'''

if old_text in content:
    content = content.replace(old_text, new_text)
    print("已添加编译前确认规矩！")
else:
    print("未找到位置")

# 写回文件
with open('规矩文档.txt', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
