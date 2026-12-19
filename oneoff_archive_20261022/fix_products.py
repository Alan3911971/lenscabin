import zipfile
import os
import shutil

# 服务器上的JAR路径
jar_path = '/opt/lenscabin/mod-merchant.jar'
tmp_dir = '/tmp/jar_fix'

# 创建临时目录
if os.path.exists(tmp_dir):
    shutil.rmtree(tmp_dir)
os.makedirs(tmp_dir)

# 解压JAR里的products.html
with zipfile.ZipFile(jar_path, 'r') as zip_ref:
    zip_ref.extract('BOOT-INF/classes/templates/merchant/products.html', tmp_dir)

# 读取products.html
products_html_path = os.path.join(tmp_dir, 'BOOT-INF/classes/templates/merchant/products.html')
with open(products_html_path, 'r', encoding='utf-8') as f:
    content = f.read()

# 修复placeholder属性没有闭合的问题
# 找到有问题的行，替换成正确的
old_line = '<input type="text" name="keyword" class="form-control" placeholder="鍚嶇О/缂栫爜/鍏抽敭璇? th:value="${keyword}">'
new_line = '<input type="text" name="keyword" class="form-control" placeholder="名称/编码/关键词" th:value="${keyword}">'

if old_line in content:
    content = content.replace(old_line, new_line)
    print("修复了placeholder属性")
else:
    print("没有找到有问题的行，尝试其他方式")
    # 尝试找到所有input标签，检查placeholder是否闭合
    import re
    # 匹配placeholder没有闭合的情况
    pattern = r'(<input[^>]*placeholder="[^"]*?)(?:\s+th:value=)'
    matches = re.findall(pattern, content)
    if matches:
        print(f"找到{len(matches)}个placeholder没有闭合的input")
        # 修复：在placeholder的值后面加上引号
        content = re.sub(pattern, r'\1" th:value=', content)

# 写回文件
with open(products_html_path, 'w', encoding='utf-8') as f:
    f.write(content)

print("products.html修复完成")
