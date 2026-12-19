file_path = r"D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\products.html"

with open(file_path, 'r', encoding='utf-8') as f:
    content = f.read()

old_html = '''                <td>
                  <span class="tag-chip" th:classappend="${p.isRecommend == 1} ? 'selected' : ''" th:onclick="'toggleRecommend(this, \\'' + ${p.id} + '\\', \\'isRecommend\\')'">精品</span>
                  <span class="tag-chip" th:classappend="${p.isNew == 1} ? 'selected' : ''" th:onclick="'toggleRecommend(this, \\'' + ${p.id} + '\\', \\'isNew\\')'">新品</span>
                  <span class="tag-chip" th:classappend="${p.isHot == 1} ? 'selected' : ''" th:onclick="'toggleRecommend(this, \\'' + ${p.id} + '\\', \\'isHot\\')'">热销</span>
                </td>'''

new_html = '''                <td>
                  <span th:if="${p.isRecommend != null and p.isRecommend == 1}" class="tag-chip selected" th:attr="data-product-id=${p.id}" style="cursor:pointer" title="点击切换推荐类型">精品</span>
                  <span th:if="${p.isNew != null and p.isNew == 1}" class="tag-chip selected" th:attr="data-product-id=${p.id}" style="cursor:pointer" title="点击切换推荐类型">新品</span>
                  <span th:if="${p.isHot != null and p.isHot == 1}" class="tag-chip selected" th:attr="data-product-id=${p.id}" style="cursor:pointer" title="点击切换推荐类型">热销</span>
                  <span th:if="${(p.isRecommend == null or p.isRecommend == 0) and (p.isNew == null or p.isNew == 0) and (p.isHot == null or p.isHot == 0)}" class="text-muted small" th:attr="data-product-id=${p.id}" style="cursor:pointer" title="点击设置推荐类型">未设置</span>
                </td>'''

content = content.replace(old_html, new_html)

with open(file_path, 'w', encoding='utf-8') as f:
    f.write(content)

print("✅ HTML替换完成！")
