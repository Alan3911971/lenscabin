# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 把微博的status改成ready
old = "    WEIBO: {name: '微博', icon: 'bi-sina-weibo', color: '#e6162d', status: 'pending'},"
new = "    WEIBO: {name: '微博', icon: 'bi-sina-weibo', color: '#e6162d', status: 'ready'},"
content = content.replace(old, new)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("前端微博状态已改成已接入！")
