import re

file_path = r"D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\products.html"

with open(file_path, 'r', encoding='utf-8') as f:
    content = f.read()

# 替换之前添加的推荐列HTML
old_recommend_html = '''<td>
                  <span class="tag-chip" th:classappend="${p.isRecommend == 1} ? 'selected' : ''" th:attr="onclick='toggleRecommend(this, ' + ${p.id} + ', \'isRecommend\')'">精品</span>
                  <span class="tag-chip" th:classappend="${p.isNew == 1} ? 'selected' : ''" th:attr="onclick='toggleRecommend(this, ' + ${p.id} + ', \'isNew\')'">新品</span>
                  <span class="tag-chip" th:classappend="${p.isHot == 1} ? 'selected' : ''" th:attr="onclick='toggleRecommend(this, ' + ${p.id} + ', \'isHot\')'">热销</span>
                </td>'''

new_recommend_html = '''<td>
                  <span class="tag-chip" th:classappend="${p.isRecommend != null and p.isRecommend == 1} ? 'selected' : ''" th:attr="data-product-id=${p.id}, data-field='isRecommend'">精品</span>
                  <span class="tag-chip" th:classappend="${p.isNew != null and p.isNew == 1} ? 'selected' : ''" th:attr="data-product-id=${p.id}, data-field='isNew'">新品</span>
                  <span class="tag-chip" th:classappend="${p.isHot != null and p.isHot == 1} ? 'selected' : ''" th:attr="data-product-id=${p.id}, data-field='isHot'">热销</span>
                </td>'''

content = content.replace(old_recommend_html, new_recommend_html)

# 替换之前的JS函数，改成单选模式
old_js = '''<script>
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
</script>'''

new_js = '''<script>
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

content = content.replace(old_js, new_js)

# 替换后端接口，支持单选：设置一个标签为1时，其他自动设为0
old_controller_code = '''    @PostMapping("/products/toggle-recommend")
    @ResponseBody
    public Map<String, Object> toggleRecommend(@RequestParam Long productId,
                                               @RequestParam String field,
                                               @RequestParam Integer value) {
        Map<String, Object> result = new HashMap<>();
        try {
            MerchantProduct p = productRepo.findById(productId).orElse(null);
            if (p == null) {
                result.put("success", false);
                result.put("error", "商品不存在");
                return result;
            }

            if ("isHot".equals(field)) {
                p.setIsHot(value);
            } else if ("isNew".equals(field)) {
                p.setIsNew(value);
            } else if ("isRecommend".equals(field)) {
                p.setIsRecommend(value);
            } else {
                result.put("success", false);
                result.put("error", "无效的字段");
                return result;
            }

            productRepo.save(p);
            result.put("success", true);
        } catch (Exception e) {
            result.put("success", false);
            result.put("error", e.getMessage());
        }
        return result;
    }'''

new_controller_code = '''    @PostMapping("/products/toggle-recommend")
    @ResponseBody
    public Map<String, Object> toggleRecommend(@RequestParam Long productId,
                                               @RequestParam String field,
                                               @RequestParam Integer value) {
        Map<String, Object> result = new HashMap<>();
        try {
            MerchantProduct p = productRepo.findById(productId).orElse(null);
            if (p == null) {
                result.put("success", false);
                result.put("error", "商品不存在");
                return result;
            }

            // 单选模式：设置一个标签为1时，其他自动设为0
            if (value == 1) {
                p.setIsHot(0);
                p.setIsNew(0);
                p.setIsRecommend(0);
            }

            if ("isHot".equals(field)) {
                p.setIsHot(value);
            } else if ("isNew".equals(field)) {
                p.setIsNew(value);
            } else if ("isRecommend".equals(field)) {
                p.setIsRecommend(value);
            } else {
                result.put("success", false);
                result.put("error", "无效的字段");
                return result;
            }

            productRepo.save(p);
            result.put("success", true);
        } catch (Exception e) {
            result.put("success", false);
            result.put("error", e.getMessage());
        }
        return result;
    }'''

# 这里我们需要修改Java文件
java_file_path = r"D:\workspace-java\lenscabin-platform\mod-merchant\src\main\java\com\lenscabin\merchant\controller\MerchantProductController.java"
with open(java_file_path, 'r', encoding='utf-8') as f:
    java_content = f.read()

java_content = java_content.replace(old_controller_code, new_controller_code)

with open(java_file_path, 'w', encoding='utf-8') as f:
    f.write(java_content)

with open(file_path, 'w', encoding='utf-8') as f:
    f.write(content)

print("✅ 修改完成：")
print("1. 推荐标签改为单选模式")
print("2. 修复选中状态显示")
print("3. 后端接口支持单选逻辑")
