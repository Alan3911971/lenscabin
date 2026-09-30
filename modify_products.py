import re

file_path = r"D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\products.html"

with open(file_path, 'r', encoding='utf-8') as f:
    content = f.read()

# 1. 在分类td后面添加推荐td
old_category_td = '<td class="small" th:text="${p.categoryName}">-</td>'
new_recommend_html = '''<td class="small" th:text="${p.categoryName}">-</td>



                <td>
                  <span class="tag-chip" th:classappend="${p.isRecommend == 1} ? 'selected' : ''" th:attr="onclick='toggleRecommend(this, ' + ${p.id} + ', \'isRecommend\')'">精品</span>
                  <span class="tag-chip" th:classappend="${p.isNew == 1} ? 'selected' : ''" th:attr="onclick='toggleRecommend(this, ' + ${p.id} + ', \'isNew\')'">新品</span>
                  <span class="tag-chip" th:classappend="${p.isHot == 1} ? 'selected' : ''" th:attr="onclick='toggleRecommend(this, ' + ${p.id} + ', \'isHot\')'">热销</span>
                </td>'''

content = content.replace(old_category_td, new_recommend_html)

# 2. 在文件末尾添加toggleRecommend的JS函数
js_function = '''
<script>
function toggleRecommend(element, productId, field) {
    const isSelected = element.classList.contains('selected');
    // 发送AJAX请求更新状态
    fetch(`/merchant/products/toggle-recommend`, {
        method: 'POST',
        headers: {
            'Content-Type': 'application/x-www-form-urlencoded',
        },
        body: `productId=${productId}&field=${field}&value=${isSelected ? 0 : 1}`
    })
    .then(res => res.json())
    .then(data => {
        if (data.success) {
            if (isSelected) {
                element.classList.remove('selected');
            } else {
                element.classList.add('selected');
            }
        } else {
            alert('操作失败：' + data.error);
        }
    })
    .catch(err => {
        alert('网络错误：' + err);
    });
}
</script>
'''

# 找到</body>标签，在前面插入JS
content = content.replace('</body>', js_function + '\n</body>')

with open(file_path, 'w', encoding='utf-8') as f:
    f.write(content)

print("✅ 修改完成！")
