# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修改按钮逻辑：红色异常的平台显示醒目的"重新绑定"按钮
old_btn = '''        const btnHtml = st === 'valid'
            ? `<button class="btn btn-sm btn-outline-secondary flex-grow-1" onclick="reScan('${p}')">重新扫码</button><button class="btn btn-sm btn-outline-danger flex-grow-1" onclick="unbind(${a.id}, '${meta.name}')">解绑</button>`
            : st === 'expired'
                ? `<button class="btn btn-sm btn-primary flex-grow-1" onclick="bind('${p}')">重新扫码绑定</button><button class="btn btn-sm btn-outline-danger flex-grow-1" onclick="unbind(${a.id}, '${meta.name}')">解绑</button>`
                : `<button class="btn btn-sm btn-primary flex-grow-1" onclick="bind('${p}')">绑定账号</button>`;'''

new_btn = '''        let btnHtml;
        if (st === 'valid') {
            btnHtml = `<button class="btn btn-sm btn-outline-secondary flex-grow-1" onclick="reScan('${p}')">重新扫码</button><button class="btn btn-sm btn-outline-danger flex-grow-1" onclick="unbind(${a.id}, '${meta.name}')">解绑</button>`;
        } else if (st === 'expired') {
            // 已接入但异常，显示醒目的红色重新绑定按钮
            btnHtml = `<button class="btn btn-sm flex-grow-1" style="background:#dc2626;border-color:#dc2626;color:#fff;" onclick="bind('${p}')">⚠️ 重新绑定</button><button class="btn btn-sm btn-outline-danger flex-grow-1" onclick="unbind(${a.id}, '${meta.name}')">解绑</button>`;
        } else {
            btnHtml = `<button class="btn btn-sm btn-primary flex-grow-1" onclick="bind('${p}')">绑定账号</button>`;
        }'''

if old_btn in content:
    content = content.replace(old_btn, new_btn)
    print("修改了按钮逻辑！红色异常的平台显示醒目的红色重新绑定按钮！")
else:
    print("未找到旧的按钮代码")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
