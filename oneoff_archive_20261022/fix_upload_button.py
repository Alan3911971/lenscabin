# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修改上传按钮样式
old_button = '''
                    <button class="btn btn-default" type="button" onclick="document.getElementById('productImageInput').click()">
                        <i class="fas fa-upload"></i> 上传产品图
                    </button>
'''

new_button = '''
                    <button type="button" onclick="document.getElementById('productImageInput').click()" style="display: inline-flex; align-items: center; gap: 8px; padding: 10px 20px; background: #f4f4f5; border: 1px solid #e4e4e7; border-radius: 8px; color: #18181b; font-size: 14px; font-weight: 500; cursor: pointer; transition: all 0.15s ease;">
                        <i class="fas fa-upload"></i> 上传产品图
                    </button>
'''

if old_button in content:
    content = content.replace(old_button, new_button)
    print("修改了上传按钮样式")
else:
    print("未找到旧的上传按钮代码")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("修复完成")
