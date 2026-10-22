# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修复HTML标签关闭问题：添加正确的关闭标签
old_end = '''    </script>
</div>
</body>
</html>'''

new_end = '''    </script>
</div>
</div>
</div>
</body>
</html>'''

content = content.replace(old_end, new_end)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'w', encoding='utf-8') as f:
    f.write(content)

print('已修复HTML标签关闭问题')
