# -*- coding: utf-8 -*-
"""生成「删除 19 个平台后」的绑定页静态预览。

用库里真实存在的账号数据（已剔除被删的 DUODUO_VIDEO / HUOSHAN），
主要看两件事：① 36 个平台是否按 6 个分组正确渲染 ② 直播 / 音频两个空分组是否消失。
"""
import io
import re

P = 'mod-merchant/src/main/resources/templates/merchant/platform-accounts.html'
OUT = '_preview_bind_del19.html'

s = io.open(P, encoding='utf-8', newline='').read().replace('\r\n', '\n')
s = s.replace('<div class="admin-sidebar" th:replace="~{layout :: sidebar}"></div>', '')
s = re.sub(r"<div th:replace=\"~\{layout :: header\(~\{'[^']*'\}\)\}\"></div>", '', s)

mock = """
<script>
/* ===== 预览专用（正式模板不含此段）=====
   数据 = 生产库 lc_platform_account 的真实分布（已剔除本次删除的 DUODUO_VIDEO / HUOSHAN） */
(function () {
    function boot() {
        if (typeof renderAccounts !== 'function') { setTimeout(boot, 300); return; }
        DS_PA_BYPLAT = {
            DOUYIN: [
                {id: 3, accountKey: 'default', accountName: '\\u6296\\u97f3\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 13:22'},
                {id: 31, accountKey: 'amv25uziy916', accountName: '\\u96e8\\u8431', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:00'}
            ],
            KUAISHOU: [{id: 32, accountKey: 'amv25z3v6434', accountName: '\\u6885\\u5976\\u5976', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:01'}],
            CHANNELS: [{id: 34, accountKey: 'amv265jx5615', accountName: '\\u6885\\u5976\\u5976', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:06'}],
            BILIBILI: [{id: 35, accountKey: 'amv269bxk847', accountName: '\\u6885\\u5976\\u5976', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:09'}],
            XIGUA: [{id: 40, accountKey: 'default', accountName: '\\u897f\\u74dc\\u89c6\\u9891\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 18:00'}],
            TOUTIAO: [{id: 36, accountKey: 'amv26aytc542', accountName: '\\u6885\\u5976\\u5976', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:11'}],
            XIAOHONGSHU: [{id: 33, accountKey: 'amv260scz501', accountName: '\\u6885\\u5976\\u5976', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:02'}],
            TAOBAO_LIVE: [{id: 41, accountKey: 'default', accountName: '\\u6dd8\\u5b9d\\u76f4\\u64ad\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 18:20'}],
            JD_LIVE: [{id: 42, accountKey: 'default', accountName: '\\u4eac\\u4e1c\\u76f4\\u64ad\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 18:30'}],
            DEWU: [{id: 39, accountKey: 'default', accountName: '\\u5f97\\u7269\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:34'}],
            DIANPING: [{id: 38, accountKey: 'default', accountName: '\\u5927\\u4f17\\u70b9\\u8bc4\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:31'}],
            MEITUAN: [{id: 9, accountKey: 'default', accountName: '\\u7f8e\\u56e2\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 10:05'}],
            VIPSHOP: [{id: 37, accountKey: 'amv26j3ow497', accountName: '\\u552f\\u54c1\\u4f1a\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:16'}],
            XIANYU: [{id: 43, accountKey: 'default', accountName: '\\u95f2\\u9c7c\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 18:52'}],
            WEIBO: [{id: 7, accountKey: 'default', accountName: '\\u5fae\\u535a\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'EXPIRED', lastActiveAt: '2026-10-10 09:33'}],
            ZHIHU: [{id: 8, accountKey: 'default', accountName: '\\u77e5\\u4e4e\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 09:33'}],
            DOUBAN: [{id: 44, accountKey: 'default', accountName: '\\u8c46\\u74e3\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 19:00'}],
            TIEBA: [{id: 45, accountKey: 'default', accountName: '\\u8d34\\u5427\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 19:51'}],
            MOMO: [{id: 46, accountKey: 'default', accountName: '\\u964c\\u964c\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:38'}],
            SOUL: [{id: 47, accountKey: 'default', accountName: 'Soul\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 18:36'}],
            QQZONE: [{id: 48, accountKey: 'default', accountName: 'QQ\\u7a7a\\u95f4\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 18:40'}],
            WECOM: [{id: 49, accountKey: 'amv29majj444', accountName: '\\u4f01\\u4e1a\\u5fae\\u4fe1\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 18:43'}],
            DINGTALK: [{id: 50, accountKey: 'default', accountName: '\\u9489\\u9489\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 18:52'}],
            FEISHU: [{id: 51, accountKey: 'default', accountName: '\\u98de\\u4e66\\u8d26\\u53f7', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 19:10'}]
            /* 梨视频(PEARVIDEO) 故意留空 = 未绑定 */
        };
        renderAccounts();
        var bar = document.createElement('div');
        bar.style.cssText = 'position:fixed;top:10px;right:10px;z-index:3000;background:#fff;border:1px solid #e4e4e7;border-radius:10px;padding:10px 12px;box-shadow:0 4px 16px rgba(0,0,0,.12);font-size:12px;max-width:230px;line-height:1.7;';
        bar.innerHTML = '<div style="font-weight:600;margin-bottom:4px;">\\u5220\\u9664 19 \\u4e2a\\u5e73\\u53f0\\u540e</div>'
            + '<div style="color:#71717a;">55 \\u2192 <b>36</b> \\u4e2a\\u5e73\\u53f0\\uff0c\\u5206\\u7ec4 8 \\u2192 <b>6</b><br>'
            + '\\u76f4\\u64ad\\u7ec4\\u3001\\u97f3\\u9891\\u7ec4\\u88ab\\u5220\\u7a7a\\uff0c\\u5df2\\u4e0d\\u518d\\u663e\\u793a</div>';
        document.body.appendChild(bar);
    }
    window.addEventListener('load', function () { setTimeout(boot, 800); });
})();
</script>
</body>"""

assert s.count('</body>') == 1
s = s.replace('</body>', mock, 1)
io.open(OUT, 'w', encoding='utf-8', newline='').write(s)

blocks = re.findall(r'<script[^>]*>(.*?)</script>', s, re.S)
io.open('_chk_prev19.js', 'w', encoding='utf-8').write('\n;\n'.join(blocks))
print('preview ->', OUT, len(s), 'bytes, blocks =', len(blocks))
