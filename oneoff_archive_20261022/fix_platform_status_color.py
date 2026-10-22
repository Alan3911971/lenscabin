# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修改状态标志逻辑：已接入但有问题（过期）显示红色
old_status = '''        const statusBadge = meta.status === 'ready' 
            ? '<span class="badge bg-success" style="position:absolute;top:12px;right:12px;">已接入</span>'
            : '<span class="badge bg-secondary" style="position:absolute;top:12px;right:12px;">待接入</span>';'''

new_status = '''        let statusBadge;
        if (meta.status === 'ready') {
            if (st === 'expired') {
                statusBadge = '<span class="badge bg-danger" style="position:absolute;top:12px;right:12px;">已接入·异常</span>';
            } else {
                statusBadge = '<span class="badge bg-success" style="position:absolute;top:12px;right:12px;">已接入</span>';
            }
        } else {
            statusBadge = '<span class="badge bg-secondary" style="position:absolute;top:12px;right:12px;">待接入</span>';
        }'''

if old_status in content:
    content = content.replace(old_status, new_status)
    print("修改了状态标志逻辑！已接入但过期显示红色！")
else:
    print("未找到旧的状态标志代码")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
