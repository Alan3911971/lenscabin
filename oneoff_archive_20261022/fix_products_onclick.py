# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/products.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修复onclick语法错误
old_lines = [
    '''<span class="tag-chip" th:classappend="${p.isRecommend == 1} ? 'selected' : ''" th:attr="onclick='toggleRecommend(this, ' + ${p.id} + ', 'isRecommend')'">精品</span>''',
    '''<span class="tag-chip" th:classappend="${p.isNew == 1} ? 'selected' : ''" th:attr="onclick='toggleRecommend(this, ' + ${p.id} + ', 'isNew')'">新品</span>''',
    '''<span class="tag-chip" th:classappend="${p.isHot == 1} ? 'selected' : ''" th:attr="onclick='toggleRecommend(this, ' + ${p.id} + ', 'isHot')'">热销</span>'''
]

new_lines = [
    '''<span class="tag-chip" th:classappend="${p.isRecommend == 1} ? 'selected' : ''" th:onclick="'toggleRecommend(this, \\'' + ${p.id} + '\\', \\'isRecommend\\')'">精品</span>''',
    '''<span class="tag-chip" th:classappend="${p.isNew == 1} ? 'selected' : ''" th:onclick="'toggleRecommend(this, \\'' + ${p.id} + '\\', \\'isNew\\')'">新品</span>''',
    '''<span class="tag-chip" th:classappend="${p.isHot == 1} ? 'selected' : ''" th:onclick="'toggleRecommend(this, \\'' + ${p.id} + '\\', \\'isHot\\')'">热销</span>'''
]

for old, new in zip(old_lines, new_lines):
    if old in content:
        content = content.replace(old, new)
        print(f"修复了: {old[:30]}...")
    else:
        print(f"未找到: {old[:30]}...")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/products.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("修复完成")
