# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修改bind函数，添加pending状态判断
old_bind = '''async function bind(platform) {
    const meta = PLATFORM_META[platform];
    // 启动服务端浏览器，弹出该平台登录二维码
    const r = await fetch('/merchant/api/platform-accounts/scan-start', {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({platform})
    });'''

new_bind = '''async function bind(platform) {
    const meta = PLATFORM_META[platform];
    if (meta.status === 'pending') {
        alert('「' + meta.name + '」平台正在紧急接入中，即将上线，敬请期待！\\n当前已支持：抖音、快手、小红书、哔哩哔哩、头条号、视频号');
        return;
    }
    // 启动服务端浏览器，弹出该平台登录二维码
    const r = await fetch('/merchant/api/platform-accounts/scan-start', {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({platform})
    });'''

if old_bind in content:
    content = content.replace(old_bind, new_bind)
    print("bind函数已添加pending状态判断！")
else:
    print("未找到bind函数")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
