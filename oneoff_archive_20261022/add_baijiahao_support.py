# 读取前端文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 把百家号的status改成ready
old = "    BAIJIAHAO: {name: '百家号', icon: 'bi-google', color: '#4e6ef2', status: 'pending'},"
new = "    BAIJIAHAO: {name: '百家号', icon: 'bi-google', color: '#4e6ef2', status: 'ready'},"
content = content.replace(old, new)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("前端百家号状态已改成已接入！")
