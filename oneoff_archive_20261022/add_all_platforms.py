# 读取前端文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 把所有status: 'pending'改成status: 'ready'
import re
content = re.sub(r"status: 'pending'", "status: 'ready'", content)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("前端所有剩余平台状态已全部改成已接入！")
