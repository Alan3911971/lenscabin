# 读取前端文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 把西瓜视频的status改成ready
old = "    XIGUA: {name: '西瓜视频', icon: 'bi-play-circle', color: '#ff6600', status: 'pending'},"
new = "    XIGUA: {name: '西瓜视频', icon: 'bi-play-circle', color: '#ff6600', status: 'ready'},"
content = content.replace(old, new)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("前端西瓜视频状态已改成已接入！")
