file_path = r"D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\products.html"

with open(file_path, 'r', encoding='utf-8') as f:
    content = f.read()

# 替换推荐列的HTML：只显示选中的单个标签
old_recommend_html = '''<td>
                  <span class="tag-chip" th:classappend="${p.isRecommend != null and p.isRecommend == 1} ? 'selected' : ''" th:attr="data-product-id=${p.id}, data-field='isRecommend'">精品</span>
                  <span class="tag-chip" th:classappend="${p.isNew != null and p.isNew == 1} ? 'selected' : ''" th:attr="data-product-id=${p.id}, data-field='isNew'">新品</span>
                  <span class="tag-chip" th:classappend="${p.isHot != null and p.isHot == 1} ? 'selected' : ''" th:attr="data-product-id=${p.id}, data-field='isHot'">热销</span>
                </td>'''

new_recommend_html = '''<td>
                  <span th:if="${p.isRecommend != null and p.isRecommend == 1}" class="tag-chip selected" th:attr="data-product-id=${p.id}" style="cursor:pointer" title="点击切换推荐类型">精品</span>
                  <span th:if="${p.isNew != null and p.isNew == 1}" class="tag-chip selected" th:attr="data-product-id=${p.id}" style="cursor:pointer" title="点击切换推荐类型">新品</span>
                  <span th:if="${p.isHot != null and p.isHot == 1}" class="tag-chip selected" th:attr="data-product-id=${p.id}" style="cursor:pointer" title="点击切换推荐类型">热销</span>
                  <span th:if="${(p.isRecommend == null or p.isRecommend == 0) and (p.isNew == null or p.isNew == 0) and (p.isHot == null or p.isHot == 0)}" class="text-muted small" th:attr="data-product-id=${p.id}" style="cursor:pointer" title="点击设置推荐类型">未设置</span>
                </td>'''

content = content.replace(old_recommend_html, new_recommend_html)

# 替换JS：点击标签循环切换 未设置 -> 精品 -> 新品 -> 热销 -> 未设置
old_js = '''<script>
document.addEventListener('DOMContentLoaded', function() {
    // 给所有推荐标签绑定点击事件
    document.querySelectorAll('.tag-chip[data-product-id]').forEach(chip => {
        chip.addEventListener('click', function() {
            const productId = this.dataset.productId;
            const field = this.dataset.field;
            const isSelected = this.classList.contains('selected');
            
            // 单选模式：如果已经选中，再次点击取消；如果未选中，选中当前并取消同商品其他标签
            const value = isSelected ? 0 : 1;
            
            fetch(`/merchant/products/toggle-recommend`, {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/x-www-form-urlencoded',
                },
                body: `productId=${productId}&field=${field}&value=${value}`
            })
            .then(res => res.json())
            .then(data => {
                if (data.success) {
                    // 找到同一商品的所有标签
                    const allChips = document.querySelectorAll(`.tag-chip[data-product-id="${productId}"]`);
                    if (value === 1) {
                        // 选中当前，取消其他
                        allChips.forEach(c => c.classList.remove('selected'));
                        this.classList.add('selected');
                    } else {
                        // 取消当前
                        this.classList.remove('selected');
                    }
                } else {
                    alert('操作失败：' + data.error);
                }
            })
            .catch(err => {
                alert('网络错误：' + err);
            });
        });
    });
});
</script>'''

new_js = '''<script>
document.addEventListener('DOMContentLoaded', function() {
    // 给所有推荐相关元素绑定点击事件
    document.querySelectorAll('[data-product-id]').forEach(el => {
        if (el.classList.contains('tag-chip') || el.textContent.trim() === '未设置') {
            el.addEventListener('click', function() {
                const productId = this.dataset.productId;
                const currentText = this.textContent.trim();
                
                // 循环切换：未设置 -> 精品 -> 新品 -> 热销 -> 未设置
                let nextField;
                let nextValue;
                if (currentText === '未设置') {
                    nextField = 'isRecommend';
                    nextValue = 1;
                } else if (currentText === '精品') {
                    nextField = 'isNew';
                    nextValue = 1;
                } else if (currentText === '新品') {
                    nextField = 'isHot';
                    nextValue = 1;
                } else if (currentText === '热销') {
                    nextField = 'isRecommend';
                    nextValue = 0;
                } else {
                    return;
                }
                
                fetch(`/merchant/products/toggle-recommend`, {
                    method: 'POST',
                    headers: {
                        'Content-Type': 'application/x-www-form-urlencoded',
                    },
                    body: `productId=${productId}&field=${nextField}&value=${nextValue}`
                })
                .then(res => res.json())
                .then(data => {
                    if (data.success) {
                        // 刷新当前页面
                        location.reload();
                    } else {
                        alert('操作失败：' + data.error);
                    }
                })
                .catch(err => {
                    alert('网络错误：' + err);
                });
            });
        }
    });
});
</script>'''

content = content.replace(old_js, new_js)

with open(file_path, 'w', encoding='utf-8') as f:
    f.write(content)

print("✅ 修改完成：")
print("1. 推荐列只显示当前选中的单个标签")
print("2. 未设置的显示灰色'未设置'")
print("3. 点击标签循环切换：未设置 -> 精品 -> 新品 -> 热销 -> 未设置")
