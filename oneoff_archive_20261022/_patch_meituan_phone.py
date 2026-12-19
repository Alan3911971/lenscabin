# -*- coding: utf-8 -*-
"""美团「手机号 + 短信验证码」登录模式 —— 前端增量补丁。

背景：美团创作者开放平台 https://czz.meituan.com/new/login 只有手机号+短信验证码登录，
      压根没有二维码，原来的扫码弹窗只能显示「没找到二维码」，用户没法绑定。
方案：新增「手机号登录模式」—— 后台填手机号 → 服务端浏览器点「发送验证码」
      → 后台回填验证码 → 完成登录。验证码环节复用已有 sms_req / sms-code 契约。

设计原则（铁律）：只做增量，不动任何已有扫码逻辑、不改已有 DOM id / 函数名，
      仅在原有函数上「加一个可选的 phoneMode 参数 + 一条分支」。

用法：
    python _patch_meituan_phone.py preview   # 生成预览（默认，不改正式模板）
    python _patch_meituan_phone.py apply     # 应用到两个正式模板
"""
import io
import os
import re
import sys

BIND = 'mod-merchant/src/main/resources/templates/merchant/platform-accounts.html'
DIST = 'mod-merchant/src/main/resources/templates/merchant/ai/distribute.html'
PREVIEW = '_preview_bind_meituan.html'

# ---------------------------------------------------------------- 精确替换
# 每条 (说明, old, new)，要求 old 在文件里出现且仅出现 1 次
PATCHES = [
    ('P1 dsScanBind 增加手机号登录分支',
     "    accountKey = accountKey || 'default';\n"
     "    showToast('正在启动「' + m[1] + '」登录页…');\n"
     "    var body = { platform: code, accountKey: accountKey };",
     "    accountKey = accountKey || 'default';\n"
     "    /* 2026-10-10 手机号登录模式：美团创作者平台这类登录页根本没有二维码，\n"
     "       只有「手机号 + 短信验证码」。走独立弹窗先收手机号，再收验证码，不动扫码链路。 */\n"
     "    if (dsIsPhoneLogin(code)) { dsShowPhoneModal(code, m[1], accountKey, accountName || ''); return; }\n"
     "    showToast('正在启动「' + m[1] + '」登录页…');\n"
     "    var body = { platform: code, accountKey: accountKey };"),

    ('P2 scan-start 成功回调透传 phoneMode',
     "        dsShowScanModal(code, m[1], d.qrUrl, accountKey, accountName || '');",
     "        dsShowScanModal(code, m[1], d.qrUrl, accountKey, accountName || '', dsIsPhoneLogin(code));"),

    ('P3 dsShowScanModal 增加 phoneMode 参数',
     "function dsShowScanModal(code, name, qrUrl, accountKey, accountName) {\n"
     "    var old = document.getElementById('dsScanModal');\n"
     "    if (old) old.remove();",
     "function dsShowScanModal(code, name, qrUrl, accountKey, accountName, phoneMode) {\n"
     "    var old = document.getElementById('dsScanModal');\n"
     "    if (old) old.remove();\n"
     "    window._dsPhoneMode = phoneMode ? 1 : 0;"),

    ('P4 弹窗标题按模式切换文案',
     "+ '<div style=\"font-size:15px;font-weight:600;margin-bottom:6px;\">' + dsEsc(name) + (accountName ? ' · ' + dsEsc(accountName) : '') + ' 扫码绑定</div>'\n"
     "        + '<div style=\"font-size:12px;color:#71717a;margin-bottom:10px;\">用手机「' + dsEsc(name) + '」App 扫描下方二维码，并在手机上点确认登录</div>'",
     "+ '<div style=\"font-size:15px;font-weight:600;margin-bottom:6px;\">' + dsEsc(name) + (accountName ? ' · ' + dsEsc(accountName) : '') + (phoneMode ? ' 手机号登录' : ' 扫码绑定') + '</div>'\n"
     "        + '<div style=\"font-size:12px;color:#71717a;margin-bottom:10px;\">' + (phoneMode\n"
     "            ? '服务端浏览器正在用你填写的手机号登录，验证码会发到该手机号'\n"
     "            : '用手机「' + dsEsc(name) + '」App 扫描下方二维码，并在手机上点确认登录') + '</div>'"),

    ('P5 手机号模式隐藏二维码框',
     "+ '<div style=\"margin-bottom:10px;\"><div style=\"position:relative;width:240px;height:240px;margin:0 auto;",
     "+ '<div style=\"margin-bottom:10px;' + (phoneMode ? 'display:none;' : '') + '\"><div style=\"position:relative;width:240px;height:240px;margin:0 auto;"),

    ('P6 手机号模式隐藏「我已扫码完成」',
     "+ '<button class=\"btn btn-primary btn-sm\" onclick=\"dsConfirmBind(\\'' + code + '\\',\\'' + dsEsc(accountKey || 'default') + '\\')\">我已扫码完成</button>'",
     "+ (phoneMode ? '' : '<button class=\"btn btn-primary btn-sm\" onclick=\"dsConfirmBind(\\'' + code + '\\',\\'' + dsEsc(accountKey || 'default') + '\\')\">我已扫码完成</button>')"),

    ('P7 轮询新增 phone_required 状态',
     "            } else if (state === 'sms_required' || (d && d.smsRequired)) {",
     "            } else if (state === 'phone_required') {\n"
     "                /* 手机号登录模式：服务端浏览器已打开登录页，正在填手机号 / 点「发送验证码」。\n"
     "                   这期间根本没有二维码，不能显示「二维码生成中」骗用户干等。 */\n"
     "                st.textContent = '正在登录页填写手机号并发送验证码…';\n"
     "                dsScanPhase('<span style=\"color:#2563eb;\">等待服务端操作</span><br>'\n"
     "                    + '<span style=\"font-size:11px;color:#a1a1aa;line-height:1.7;\">已打开 ' + dsEsc(name) + ' 登录页<br>短信发出后这里会弹出验证码输入框</span>');\n"
     "            } else if (state === 'sms_required' || (d && d.smsRequired)) {"),

    ('P8 验证码提示里手机号打码',
     "            tip.innerHTML = '验证码已发到 <b>' + dsEsc(phone) + '</b>，查看短信后直接填写即可。';",
     "            tip.innerHTML = '验证码已发到 <b>' + dsEsc(dsMaskPhone(phone)) + '</b>，查看短信后直接填写即可。';"),
]

# ---------------------------------------------------------------- 新增函数块
NEW_FUNCS_TPL = """/* ===== 手机号登录模式（美团等无二维码平台）=====
 * 2026-10-10：美团创作者开放平台（czz.meituan.com/new/login）登录页只有「手机号 + 短信验证码」，
 *   压根没有二维码 —— 原来的扫码弹窗在那儿只能显示「没找到二维码」，用户束手无策。
 * 独立流程：后台填手机号 → 服务端浏览器点「发送验证码」→ 用户在后台回填验证码 → 完成登录。
 * 验证码环节完全复用扫码那套 sms_req / sms-code 契约，不另起炉灶。
 * 哪些平台走这个模式由后端 /scan-platforms 的 phoneLogin 决定（唯一数据源，前端不写死）。 */
var DS_PA_PHONE_LOGIN = [];
function dsIsPhoneLogin(code) { return DS_PA_PHONE_LOGIN.indexOf(code) >= 0; }
function dsLoadScanMeta() {
    dsPaApi('GET', DS_PA_API + '/scan-platforms', null, function (d) {
        if (!d) return;
        DS_PA_PHONE_LOGIN = d.phoneLogin || [];
    });
}
/* 后台填的手机号是 11 位明文，展示时打码，别把完整号码摊在提示里 */
function dsMaskPhone(p) {
    p = (p || '').trim();
    return (/^1[3-9]\\d{9}$/.test(p)) ? (p.slice(0, 3) + '****' + p.slice(7)) : p;
}
/* 步骤一：收手机号。与扫码弹窗完全独立（独立 DOM id dsPhoneModal），互不影响 */
function dsShowPhoneModal(code, name, accountKey, accountName) {
    var old = document.getElementById('dsPhoneModal');
    if (old) old.remove();
    var wrap = document.createElement('div');
    wrap.id = 'dsPhoneModal';
    wrap.style.cssText = 'position:fixed;top:0;left:0;right:0;bottom:0;background:rgba(0,0,0,.55);z-index:2050;display:flex;align-items:center;justify-content:center;';
    wrap.innerHTML = '<div style="background:#fff;border-radius:14px;padding:20px;width:420px;max-width:94vw;box-shadow:0 8px 30px rgba(0,0,0,.2);">'
        + '<div style="font-size:15px;font-weight:600;margin-bottom:4px;">' + dsEsc(name) + ' · 手机号登录</div>'
        + '<div style="font-size:12px;color:#71717a;margin-bottom:14px;line-height:1.7;">该平台登录页没有二维码，需要用手机号接收短信验证码。<br>填好后，服务端浏览器会自动完成登录并保存登录态。</div>'
        + '<input id="dsPhoneInput" inputmode="numeric" autocomplete="tel" maxlength="11" placeholder="请输入手机号" style="width:100%;box-sizing:border-box;padding:11px 12px;border:1px solid #e4e4e7;border-radius:8px;font-size:16px;letter-spacing:1px;text-align:center;margin-bottom:10px;" onkeydown="if(event.key===\\'Enter\\'){dsPhoneSend(\\'' + code + '\\',\\'' + dsEsc(accountKey || 'default') + '\\',\\'' + dsEsc(accountName || '') + '\\');}">'
        + '<div id="dsPhoneMsg" style="font-size:12px;color:#71717a;margin-bottom:12px;"></div>'
        + '<div style="display:flex;gap:8px;justify-content:flex-end;">'
        + '<button class="btn btn-sm" onclick="var m=document.getElementById(\\'dsPhoneModal\\');if(m)m.remove();">取消</button>'
        + '<button id="dsPhoneSendBtn" class="btn btn-primary btn-sm" onclick="dsPhoneSend(\\'' + code + '\\',\\'' + dsEsc(accountKey || 'default') + '\\',\\'' + dsEsc(accountName || '') + '\\')">发送验证码</button></div></div>';
    document.body.appendChild(wrap);
    setTimeout(function () { var i = document.getElementById('dsPhoneInput'); if (i) i.focus(); }, 50);
}
/* 步骤二：把手机号交给后端启动脚本（后端会校验格式并写给脚本读的 phone_<slot>.txt） */
function dsPhoneSend(code, accountKey, accountName) {
    var inp = document.getElementById('dsPhoneInput');
    var v = inp ? (inp.value || '').trim().replace(/\\D/g, '') : '';
    if (!/^1[3-9]\\d{9}$/.test(v)) {
        var msg = document.getElementById('dsPhoneMsg');
        if (msg) msg.innerHTML = '<span style="color:#dc2626;">请填写正确的 11 位手机号</span>';
        if (inp) inp.focus();
        return;
    }
    var btn = document.getElementById('dsPhoneSendBtn');
    if (btn) { btn.disabled = true; btn.style.opacity = '.6'; btn.textContent = '发送中…'; }
    var m = dsPaMeta(code);
    var body = { platform: code, accountKey: accountKey || 'default', phone: v };
    if (accountName) body.accountName = accountName;
    dsPaApi('POST', DS_PA_API + '/scan-start', body, function (d) {
        var b2 = document.getElementById('dsPhoneSendBtn');
        if (!d || d.success === false) {
            if (b2) { b2.disabled = false; b2.style.opacity = ''; b2.textContent = '发送验证码'; }
            var mg = document.getElementById('dsPhoneMsg');
            if (mg) mg.innerHTML = '<span style="color:#dc2626;">' + dsEsc((d && d.message) || '启动失败') + '</span>';
            return;
        }
        var mdl = document.getElementById('dsPhoneModal');
        if (mdl) mdl.remove();
        dsShowScanModal(code, m ? m[1] : code, d.qrUrl, accountKey || 'default', accountName || '', true);
    });
}
dsLoadScanMeta();
"""

ANCHOR_NEWFUNC = 'function dsShowSmsBox(phone) {'


def read(path):
    raw = io.open(path, encoding='utf-8', newline='').read()
    crlf = raw.count('\r\n')
    return raw.replace('\r\n', '\n'), (crlf * 2 > raw.count('\n'))


def write(path, text, crlf):
    if crlf:
        text = text.replace('\n', '\r\n')
    io.open(path, 'w', encoding='utf-8', newline='').write(text)


def apply_patches(text, tag):
    for desc, old, new in PATCHES:
        cnt = text.count(old)
        assert cnt == 1, '[%s] %s 命中 %d 次（应为 1）' % (tag, desc, cnt)
        text = text.replace(old, new, 1)
    if 'var DS_PA_PHONE_LOGIN = [];' not in text:
        cnt = text.count(ANCHOR_NEWFUNC)
        assert cnt == 1, '[%s] 新增函数块锚点命中 %d 次（应为 1）' % (tag, cnt)
        text = text.replace(ANCHOR_NEWFUNC, NEW_FUNCS_TPL + '\n' + ANCHOR_NEWFUNC, 1)
    return text


# ---------------------------------------------------------------- 预览注入
MOCK = """
<script>
/* ===== 预览专用（正式模板不含此段）：真实账号数据 + 手机号登录全流程模拟 ===== */
(function () {
    /* 拦截 fetch，让整条链路（发送验证码 → 收码 → 登录成功）都能在静态预览里走完。
       正式模板不含此段，线上走的是真实后端接口。 */
    var _mtStart = 0, _mtSms = 0, _fetch = window.fetch;
    function _json(data) {
        return Promise.resolve({
            status: 200, url: '/preview',
            headers: { get: function () { return 'application/json'; } },
            json: function () { return Promise.resolve(data); }
        });
    }
    window.fetch = function (url, opts) {
        if (typeof url === 'string' && url.indexOf('/scan-platforms') >= 0) {
            return _json({ success: true, platforms: [], blocked: [], phoneLogin: ['MEITUAN'] });
        }
        if (typeof url === 'string' && url.indexOf('/scan-start') >= 0) {
            _mtStart = Date.now(); _mtSms = 0;
            return _json({ success: true, platform: 'MEITUAN', accountKey: 'default', state: 'phone_required', qrReady: false, qrUrl: '/merchant/ai-files/qr/scan_x.png' });
        }
        if (typeof url === 'string' && url.indexOf('/scan-status') >= 0) {
            if (!_mtStart) return _json({ success: true, state: 'starting', qrReady: false });
            if (_mtSms) {
                if (Date.now() - _mtSms > 4000) return _json({ success: true, state: 'done', justScanned: true, bound: true, qrReady: false });
                return _json({ success: true, state: 'sms_required', smsRequired: true, smsPhone: '13812345678', qrReady: false });
            }
            if (Date.now() - _mtStart > 6000) return _json({ success: true, state: 'sms_required', smsRequired: true, smsPhone: '13812345678', qrReady: false });
            return _json({ success: true, state: 'phone_required', qrReady: false });
        }
        if (typeof url === 'string' && url.indexOf('/sms-code') >= 0) {
            _mtSms = Date.now();
            return _json({ success: true, message: '\\u9a8c\\u8bc1\\u7801\\u5df2\\u63d0\\u4ea4' });
        }
        return _fetch.apply(window, arguments);
    };
    function boot() {
        if (typeof renderAccounts !== 'function') { setTimeout(boot, 300); return; }
        DS_PA_PHONE_LOGIN = ['MEITUAN'];
        DS_PA_BYPLAT = {
            DOUYIN: [{id: 3, accountKey: 'default', accountName: '\\u6296\\u97f3\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 13:22'}],
            KUAISHOU: [{id: 32, accountKey: 'amv25z3v6434', accountName: '\\u6885\\u5976\\u5976', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:01'}],
            XIAOHONGSHU: [{id: 33, accountKey: 'amv260scz501', accountName: '\\u6885\\u5976\\u5976', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:02'}],
            CHANNELS: [{id: 34, accountKey: 'amv265jx5615', accountName: '\\u6885\\u5976\\u5976', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:06'}],
            BILIBILI: [{id: 35, accountKey: 'amv269bxk847', accountName: '\\u6885\\u5976\\u5976', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:09'}],
            TOUTIAO: [{id: 36, accountKey: 'amv26aytc542', accountName: '\\u6885\\u5976\\u5976', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:11'}],
            DIANPING: [{id: 38, accountKey: 'default', accountName: '\\u5927\\u4f17\\u70b9\\u8bc4\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:31'}]
            /* 美团(MEITUAN) 故意留空 = 未绑定，用来演示「绑定账号 → 手机号登录」 */
        };
        renderAccounts();
        addBar();
    }
    function addBar() {
        var bar = document.createElement('div');
        bar.style.cssText = 'position:fixed;top:10px;right:10px;z-index:3000;background:#fff;border:1px solid #e4e4e7;border-radius:10px;padding:10px 12px;box-shadow:0 4px 16px rgba(0,0,0,.12);font-size:12px;max-width:250px;';
        bar.innerHTML = '<div style="font-weight:600;margin-bottom:6px;">\\u9884\\u89c8\\u6f14\\u793a\\uff1a\\u7f8e\\u56e2\\u624b\\u673a\\u53f7\\u767b\\u5f55</div>'
            + '<div style="color:#71717a;line-height:1.7;margin-bottom:8px;">\\u76f4\\u63a5\\u70b9\\u9875\\u9762\\u91cc\\u300c\\u7f8e\\u56e2\\u300d\\u5361\\u7247\\u4e0a\\u7684<span style="color:#09090b;font-weight:600;">\\u7ed1\\u5b9a\\u8d26\\u53f7</span>\\u5373\\u53ef\\u5b8c\\u6574\\u8d70\\u4e00\\u904d\\uff08\\u586b\\u53f7\\u2192\\u53d1\\u9001\\u2192\\u6536\\u7801\\u2192\\u6210\\u529f\\uff09\\u3002<br>\\u4e0b\\u9762\\u662f\\u5feb\\u6377\\u5165\\u53e3\\uff0c\\u53ef\\u76f4\\u63a5\\u8df3\\u5230\\u67d0\\u4e00\\u6b65\\u770b\\u6548\\u679c\\u3002</div>'
            + '<button class="btn btn-primary btn-sm" style="width:100%;margin-bottom:6px;" onclick="dsShowPhoneModal(\\'MEITUAN\\',\\'\\u7f8e\\u56e2\\',\\'default\\',\\'\\')">\\u2460 \\u586b\\u624b\\u673a\\u53f7</button>'
            + '<button class="btn btn-sm" style="width:100%;margin-bottom:6px;" onclick="dsShowScanModal(\\'MEITUAN\\',\\'\\u7f8e\\u56e2\\',\\'/merchant/ai-files/qr/scan_x.png\\',\\'default\\',\\'\\',true);var s=document.getElementById(\\'dsScanState\\');if(s)s.textContent=\\'\\u6b63\\u5728\\u767b\\u5f55\\u9875\\u586b\\u5199\\u624b\\u673a\\u53f7\\u5e76\\u53d1\\u9001\\u9a8c\\u8bc1\\u7801\\u2026\\';dsScanPhase(\\'<span style="color:#2563eb;">\\u7b49\\u5f85\\u670d\\u52a1\\u7aef\\u64cd\\u4f5c</span><br><span style="font-size:11px;color:#a1a1aa;line-height:1.7;">\\u5df2\\u6253\\u5f00 \\u7f8e\\u56e2 \\u767b\\u5f55\\u9875<br>\\u77ed\\u4fe1\\u53d1\\u51fa\\u540e\\u8fd9\\u91cc\\u4f1a\\u5f39\\u51fa\\u9a8c\\u8bc1\\u7801\\u8f93\\u5165\\u6846</span>\\')">\\u2461 \\u53d1\\u9001\\u4e2d</button>'
            + '<button class="btn btn-sm" style="width:100%;" onclick="dsShowScanModal(\\'MEITUAN\\',\\'\\u7f8e\\u56e2\\',\\'/merchant/ai-files/qr/scan_x.png\\',\\'default\\',\\'\\',true);dsShowSmsBox(\\'13812345678\\');var s2=document.getElementById(\\'dsScanState\\');if(s2)s2.innerHTML=\\'<span style="color:#b45309;font-weight:600;">\\u8bf7\\u586b\\u5199\\u624b\\u673a\\u6536\\u5230\\u7684\\u9a8c\\u8bc1\\u7801\\u540e\\u63d0\\u4ea4</span>\\'">\\u2462 \\u586b\\u9a8c\\u8bc1\\u7801</button>';
        document.body.appendChild(bar);
    }
    window.addEventListener('load', function () { setTimeout(boot, 900); });
})();
</script>
</body>"""


def build_preview():
    text, crlf = read(BIND)
    text = apply_patches(text, 'preview')
    # 去掉 thymeleaf 片段（本地静态打开无法渲染）
    text = text.replace('<div class="admin-sidebar" th:replace="~{layout :: sidebar}"></div>', '')
    text = re.sub(r"<div th:replace=\"~\{layout :: header\(~\{'[^']*'\}\)\}\"></div>", '', text)
    assert text.count('</body>') == 1, 'body 标签 %d 个' % text.count('</body>')
    text = text.replace('</body>', MOCK, 1)
    io.open(PREVIEW, 'w', encoding='utf-8', newline='').write(text)
    # 抽出所有 script 做语法校验
    blocks = re.findall(r'<script[^>]*>(.*?)</script>', text, re.S)
    io.open('_chk_mt.js', 'w', encoding='utf-8').write('\n;\n'.join(blocks))
    print('preview -> %s (%d bytes, script blocks=%d)' % (PREVIEW, len(text), len(blocks)))


def build_apply():
    for p in (BIND, DIST):
        text, crlf = read(p)
        before = len(text)
        text = apply_patches(text, os.path.basename(p))
        write(p, text, crlf)
        print('applied -> %s (%d -> %d, crlf=%s)' % (p, before, len(text), crlf))


if __name__ == '__main__':
    mode = sys.argv[1] if len(sys.argv) > 1 else 'preview'
    if mode == 'preview':
        build_preview()
    elif mode == 'apply':
        build_apply()
    else:
        print('usage: python _patch_meituan_phone.py [preview|apply]')
