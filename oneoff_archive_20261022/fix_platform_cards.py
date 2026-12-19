# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修改按钮样式，全部黑色#18181b，卡片统一Shadcn风格
old_render = '''        let btnHtml;
        if (st === 'valid') {
            btnHtml = `<button class="btn btn-sm btn-outline-secondary flex-grow-1" onclick="reScan('${p}')">重新扫码</button><button class="btn btn-sm btn-outline-danger flex-grow-1" onclick="unbind(${a.id}, '${meta.name}')">解绑</button>`;
        } else if (st === 'expired') {
            // 已接入但异常，显示醒目的红色重新绑定按钮
            btnHtml = `<button class="btn btn-sm flex-grow-1" style="background:#dc2626;border-color:#dc2626;color:#fff;" onclick="bind('${p}')">⚠️ 重新绑定</button><button class="btn btn-sm btn-outline-danger flex-grow-1" onclick="unbind(${a.id}, '${meta.name}')">解绑</button>`;
        } else {
            btnHtml = `<button class="btn btn-sm btn-primary flex-grow-1" onclick="bind('${p}')">绑定账号</button>`;
        }'''

new_render = '''        let btnHtml;
        if (st === 'valid') {
            btnHtml = `<button class="btn btn-sm flex-grow-1" style="background:#18181b;border-color:#18181b;color:#fff;border-radius:8px;" onclick="reScan('${p}')">重新扫码</button><button class="btn btn-sm flex-grow-1" style="background:#fff;border:1px solid #e4e4e7;color:#0f172a;border-radius:8px;" onclick="unbind(${a.id}, '${meta.name}')">解绑</button>`;
        } else if (st === 'expired') {
            // 已接入但异常，显示醒目的红色重新绑定按钮
            btnHtml = `<button class="btn btn-sm flex-grow-1" style="background:#dc2626;border-color:#dc2626;color:#fff;border-radius:8px;" onclick="bind('${p}')">⚠️ 重新绑定</button><button class="btn btn-sm flex-grow-1" style="background:#fff;border:1px solid #e4e4e7;color:#0f172a;border-radius:8px;" onclick="unbind(${a.id}, '${meta.name}')">解绑</button>`;
        } else {
            btnHtml = `<button class="btn btn-sm flex-grow-1" style="background:#18181b;border-color:#18181b;color:#fff;border-radius:8px;" onclick="bind('${p}')">绑定账号</button>`;
        }'''

content = content.replace(old_render, new_render)

# 修改卡片样式
old_card = '''        return `
        <div class="col-md-4 col-lg-4">
            <div class="card platform-card p-3 h-100" style="position:relative;">
                ${statusBadge}
                <div class="d-flex align-items-center mb-2">
                    <div class="plat-icon me-2" style="background:${meta.color}"><i class="bi ${meta.icon}"></i></div>
                    <div class="flex-grow-1">
                        <div class="fw-bold">${meta.name}</div>
                        <div class="small text-secondary">${isBound ? a.accountName : '未绑定'}</div>
                    </div>
                    ${badgeHtml}
                </div>
                <div class="small text-secondary mb-2">${isBound && a.remark ? a.remark : ''}${st === 'expired' ? ' <span style="color:#ff4d4f">连续7天未运行，登录态已失效</span>' : ''}</div>
                <div class="d-flex gap-2">
                    ${btnHtml}
                </div>
            </div>
        </div>`;'''

new_card = '''        return `
        <div class="col-md-4 col-lg-4">
            <div style="background:#ffffff;border:1px solid #e4e4e7;border-radius:12px;padding:20px;position:relative;height:100%;box-shadow:0 1px 3px rgba(0,0,0,.05);">
                ${statusBadge}
                <div class="d-flex align-items-center mb-3">
                    <div style="width:40px;height:40px;border-radius:10px;background:${meta.color};color:#fff;display:flex;align-items:center;justify-content:center;font-size:18px;margin-right:12px;">
                        <i class="bi ${meta.icon}"></i>
                    </div>
                    <div class="flex-grow-1">
                        <div class="fw-bold" style="font-size:16px;">${meta.name}</div>
                        <div class="small text-secondary">${isBound ? a.accountName : '未绑定'}</div>
                    </div>
                </div>
                <div class="small text-secondary mb-3" style="font-size:13px;">${isBound && a.remark ? a.remark : ''}${st === 'expired' ? ' <span style="color:#dc2626">连续7天未运行，登录态已失效</span>' : ''}</div>
                <div class="d-flex gap-2">
                    ${btnHtml}
                </div>
            </div>
        </div>`;'''

content = content.replace(old_card, new_card)

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("平台卡片样式已统一改成Shadcn风格，按钮全部黑色！")
