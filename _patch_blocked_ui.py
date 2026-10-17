# -*- coding: utf-8 -*-
"""
无扫码入口平台的前端置灰（绑定页 + 分发页，纯增量）。

背景：后端 SCAN_BLOCKED / scan-platforms 的 blocked 字段一直存在，但**前端从来没读过**——
两个模板 grep "blocked" 都是 0 结果。结果是：陌陌这类平台点了「绑定账号」照样走扫码流程，
用户对着永远空白的二维码框等半天，最后只得到一句「没找到二维码」。
（2026-10-10 我误以为界面已置灰，实际没有，本补丁补上。）

改动（6 处，两个页面各一套）：
 1. 新增 DS_PA_BLOCKED / dsIsBlocked() / dsNoScanTip()
 2. dsLoadScanMeta 顺带读 d.blocked（唯一数据源仍是后端，前端不写死）
 3. dsPaCard 里算 blocked
 4. 卡片加「🚫 无扫码入口」红标签
 5. 未绑定时：主按钮变「无扫码入口」灰按钮，点击 toast 说明原因
    已绑定时：「重新扫码」变灰「无法扫码」、「＋新增账号」灰化并标注
 6. dsAddAccount / dsScanBind 入口双重拦截（防止别的入口绕过按钮直接触发）

用法：python _patch_blocked_ui.py apply|preview
"""
import io
import re
import sys

BIND = 'mod-merchant/src/main/resources/templates/merchant/platform-accounts.html'
DIST = 'mod-merchant/src/main/resources/templates/merchant/ai/distribute.html'
PREVIEW = '_preview_bind_blocked.html'

BLOCKED_DEMO = ['MOMO', 'SOUL', 'QQZONE', 'DINGTALK', 'JIANSHU']


def r(p):
    raw = io.open(p, encoding='utf-8', newline='').read()
    eol = '\r\n' if '\r\n' in raw else '\n'
    return raw.replace('\r\n', '\n'), eol


def w(p, s, eol):
    if eol == '\r\n':
        s = s.replace('\n', '\r\n')
    io.open(p, 'w', encoding='utf-8', newline='').write(s)


def sub1(s, old, new, cnt, label):
    n = s.count(old)
    assert n == cnt, '%s 命中 %d 次（应为 %d）' % (label, n, cnt)
    return s.replace(old, new)


# ---------- 1. 通用块 ----------
OLD_DECL = """var DS_PA_PHONE_LOGIN = [];
function dsIsPhoneLogin(code) { return DS_PA_PHONE_LOGIN.indexOf(code) >= 0; }"""
NEW_DECL = """var DS_PA_PHONE_LOGIN = [];
function dsIsPhoneLogin(code) { return DS_PA_PHONE_LOGIN.indexOf(code) >= 0; }
/* 2026-10-11 无扫码入口平台：由后端 /scan-platforms 的 blocked 决定（唯一数据源，前端不写死）。
   这些平台经真实浏览器实测拿不到登录二维码（判据＝cv2 解码 + URL 语义，
   例如陌陌首页那个码解出来是 App 下载码）。以前前端完全没读这个字段，
   点了照样走扫码流程，用户只会得到一个永远空白的二维码框和一句「没找到二维码」。 */
var DS_PA_BLOCKED = [];
function dsIsBlocked(code) { return DS_PA_BLOCKED.indexOf(code) >= 0; }
function dsNoScanTip(name) {
    showToast('\\u300c' + name + '\\u300dPC \\u7aef\\u6ca1\\u6709\\u626b\\u7801\\u767b\\u5f55\\u5165\\u53e3\\uff0c\\u5b9e\\u6d4b\\u62ff\\u4e0d\\u5230\\u4e8c\\u7ef4\\u7801\\uff0c\\u6682\\u4e0d\\u652f\\u6301\\u626b\\u7801\\u7ed1\\u5b9a');
}"""

# ---------- 2. 读 blocked ----------
OLD_LOAD = "        DS_PA_PHONE_LOGIN = d.phoneLogin || [];"
NEW_LOAD = ("        DS_PA_PHONE_LOGIN = d.phoneLogin || [];\n"
            "        DS_PA_BLOCKED = d.blocked || [];")

# ---------- 3. dsPaCard 里算 blocked ----------
OLD_CARD = "    var code = item[0], name = item[1];"
NEW_CARD = "    var code = item[0], name = item[1];\n    var blocked = dsIsBlocked(code);"

# ---------- 4. 红标签 ----------
OLD_TAG = ("        + '<div style=\"display:flex;gap:6px;flex-wrap:wrap;margin-top:7px;\">'"
           " + bindTag + chanTag + '</div>'")
NEW_TAG = ("        + '<div style=\"display:flex;gap:6px;flex-wrap:wrap;margin-top:7px;\">'"
           " + bindTag + chanTag\n"
           "        + (blocked ? '<span class=\"tag\" style=\"background:#fee2e2;color:#dc2626;\""
           ">\\ud83d\\udeab \\u65e0\\u626b\\u7801\\u5165\\u53e3</span>' : '') + '</div>'")

# ---------- 5a. 未绑定主按钮 ----------
OLD_BTN = ("            + '<button class=\"btn btn-primary btn-sm\" onclick=\"dsAddAccount(\\'' "
           "+ code + '\\')\">绑定账号</button></div>';")
NEW_BTN = ("            + (blocked\n"
           "                ? '<button class=\"btn btn-sm\" style=\"background:#f4f4f5;color:#a1a1aa;cursor:not-allowed;\""
           " onclick=\"dsNoScanTip(\\'' + dsEsc(name) + '\\')\">\\u65e0\\u626b\\u7801\\u5165\\u53e3</button>'\n"
           "                : '<button class=\"btn btn-primary btn-sm\" onclick=\"dsAddAccount(\\'' + code + '\\')\">"
           "\\u7ed1\\u5b9a\\u8d26\\u53f7</button>') + '</div>';")

# ---------- 5b. 重新扫码 ----------
OLD_RESCAN = ("                + '<span class=\"link\" onclick=\"dsScanBind(\\'' + code + '\\',\\'' "
              "+ dsEsc(a.accountKey || 'default') + '\\')\">重新扫码</span>'")
NEW_RESCAN = ("                + (blocked\n"
              "                    ? '<span style=\"color:#a1a1aa;cursor:not-allowed;\">"
              "\\u65e0\\u6cd5\\u626b\\u7801</span>'\n"
              "                    : '<span class=\"link\" onclick=\"dsScanBind(\\'' + code + '\\',\\'' "
              "+ dsEsc(a.accountKey || 'default') + '\\')\">\\u91cd\\u65b0\\u626b\\u7801</span>')")

# ---------- 5c. ＋新增账号 ----------
OLD_ADD = ("            + '<button class=\"btn btn-sm\" style=\"border-style:dashed;color:#52525b;width:100%;\" "
           "onclick=\"dsAddAccount(\\'' + code + '\\')\">＋ 新增账号</button>';")
NEW_ADD = ("            + (blocked\n"
           "                ? '<button class=\"btn btn-sm\" style=\"border-style:dashed;color:#a1a1aa;width:100%;cursor:not-allowed;\" "
           "onclick=\"dsNoScanTip(\\'' + dsEsc(name) + '\\')\">\\uff0b \\u65b0\\u589e\\u8d26\\u53f7"
           "\\uff08\\u65e0\\u626b\\u7801\\u5165\\u53e3\\uff09</button>'\n"
           "                : '<button class=\"btn btn-sm\" style=\"border-style:dashed;color:#52525b;width:100%;\" "
           "onclick=\"dsAddAccount(\\'' + code + '\\')\">\\uff0b \\u65b0\\u589e\\u8d26\\u53f7</button>');")

# ---------- 6. 入口拦截（dsAddAccount + dsScanBind 各一处）----------
OLD_GUARD = ("    var m = dsPaMeta(code);\n    if (!m) return;\n"
             "    if (DS_DEMO) { showToast('预览模式：不会真的启动扫码'); return; }")
NEW_GUARD = ("    var m = dsPaMeta(code);\n    if (!m) return;\n"
             "    /* 无扫码入口平台直接拦在这里，别再启动脚本白等一场 */\n"
             "    if (dsIsBlocked(code)) { dsNoScanTip(m[1]); return; }\n"
             "    if (DS_DEMO) { showToast('预览模式：不会真的启动扫码'); return; }")


def patch(path):
    s, eol = r(path)
    s = sub1(s, OLD_DECL, NEW_DECL, 1, '1 DECL')
    s = sub1(s, OLD_LOAD, NEW_LOAD, 1, '2 LOAD')
    s = sub1(s, OLD_CARD, NEW_CARD, 1, '3 CARD')
    s = sub1(s, OLD_TAG, NEW_TAG, 1, '4 TAG')
    s = sub1(s, OLD_BTN, NEW_BTN, 1, '5a BTN')
    s = sub1(s, OLD_RESCAN, NEW_RESCAN, 1, '5b RESCAN')
    s = sub1(s, OLD_ADD, NEW_ADD, 1, '5c ADD')
    s = sub1(s, OLD_GUARD, NEW_GUARD, 2, '6 GUARD')
    w(path, s, eol)
    print('  patched', path.split('/')[-1], 'eol=%s' % ('CRLF' if eol == '\r\n' else 'LF'))
    return s


def gen_preview():
    """基于改好的绑定页生成静态预览：让 5 个无码平台显示置灰效果"""
    s = io.open(BIND, encoding='utf-8', newline='').read().replace('\r\n', '\n')
    s = s.replace('<div class="admin-sidebar" th:replace="~{layout :: sidebar}"></div>', '')
    s = re.sub(r"<div th:replace=\"~\{layout :: header\(~\{'[^']*'\}\)\}\"></div>", '', s)

    demo = """
<script>
/* ===== 预览专用（正式模板不含此段）=====
   演示「无扫码入口」平台的置灰效果。DS_PA_BLOCKED 由后端 blocked 下发，预览里直接灌值。 */
(function () {
    function boot() {
        if (typeof renderAccounts !== 'function') { setTimeout(boot, 300); return; }
        DS_PA_BLOCKED = %s;
        DS_PA_BYPLAT = {
            DOUYIN: [{id: 3, accountKey: 'default', accountName: '\\u6296\\u97f3\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 13:22'}],
            KUAISHOU: [{id: 32, accountKey: 'amv25z3v6434', accountName: '\\u6885\\u5976\\u5976', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:01'}],
            DIANPING: [{id: 38, accountKey: 'default', accountName: '\\u5927\\u4f17\\u70b9\\u8bc4\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:31'}],
            /* 下面 4 个是本次新增置灰的，故意都给一个已绑账号，好看「无法扫码 / ＋新增账号」两种灰态 */
            SOUL: [{id: 47, accountKey: 'default', accountName: 'Soul\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 18:36'}],
            QQZONE: [{id: 48, accountKey: 'default', accountName: 'QQ\\u7a7a\\u95f4\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 18:40'}],
            DINGTALK: [{id: 50, accountKey: 'default', accountName: '\\u9489\\u9489\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 18:52'}],
            MOMO: [{id: 46, accountKey: 'default', accountName: '\\u964c\\u964c\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:38'}]
            /* JIANSHU 故意留空 = 未绑定，看「无扫码入口」灰按钮 */
        };
        renderAccounts();
        var bar = document.createElement('div');
        bar.style.cssText = 'position:fixed;top:10px;right:10px;z-index:3000;background:#fff;border:1px solid #e4e4e7;border-radius:10px;padding:10px 12px;box-shadow:0 4px 16px rgba(0,0,0,.12);font-size:12px;max-width:250px;line-height:1.7;';
        bar.innerHTML = '<div style="font-weight:600;margin-bottom:4px;">\\u65e0\\u626b\\u7801\\u5165\\u53e3\\u5e73\\u53f0\\u7f6e\\u7070</div>'
            + '<div style="color:#71717a;">\\u964c\\u964c / Soul / QQ\\u7a7a\\u95f4 / \\u9489\\u9489 / \\u7b80\\u4e66<br>'
            + '\\u5361\\u7247\\u5e26 <span style="color:#dc2626;">\\ud83d\\udeab \\u65e0\\u626b\\u7801\\u5165\\u53e3</span> \\u7ea2\\u6807\\u7b7e\\uff0c'
            + '\\u6309\\u94ae\\u53d8\\u7070\\u4e14\\u70b9\\u51fb\\u8bf4\\u660e\\u539f\\u56e0\\uff0c\\u4e0d\\u518d\\u542f\\u52a8\\u811a\\u672c\\u767d\\u7b49</div>';
        document.body.appendChild(bar);
    }
    window.addEventListener('load', function () { setTimeout(boot, 800); });
})();
</script>
</body>""" % repr(BLOCKED_DEMO).replace("'", '"')

    assert s.count('</body>') == 1
    s = s.replace('</body>', demo, 1)
    io.open(PREVIEW, 'w', encoding='utf-8', newline='').write(s)
    blocks = re.findall(r'<script[^>]*>(.*?)</script>', s, re.S)
    io.open('_chk_blocked.js', 'w', encoding='utf-8').write('\n;\n'.join(blocks))
    print('preview ->', PREVIEW, len(s), 'bytes, blocks =', len(blocks))


def main():
    mode = sys.argv[1] if len(sys.argv) > 1 else 'apply'
    if mode == 'apply':
        patch(BIND)
        patch(DIST)
        print('applied')
    elif mode == 'preview':
        gen_preview()
    else:
        raise SystemExit('用法: python _patch_blocked_ui.py apply|preview')


if __name__ == '__main__':
    main()
