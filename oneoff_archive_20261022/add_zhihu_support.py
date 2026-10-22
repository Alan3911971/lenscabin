# 读取前端文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 把知乎的status改成ready
old = "    ZHIHU: {name: '知乎', icon: 'bi-question-circle', color: '#0066ff', status: 'pending'},"
new = "    ZHIHU: {name: '知乎', icon: 'bi-question-circle', color: '#0066ff', status: 'ready'},"
content = content.replace(old, new)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("前端知乎状态已改成已接入！")
