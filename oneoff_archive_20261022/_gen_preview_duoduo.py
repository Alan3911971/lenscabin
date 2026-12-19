# -*- coding: utf-8 -*-
"""生成绑定页静态预览：注入真实账号数据 + 渲染，用于确认「多多视频号」已进入短视频分组。
只写预览文件，不改正式模板。"""
import io
import re

P = 'mod-merchant/src/main/resources/templates/merchant/platform-accounts.html'
s = io.open(P, encoding='utf-8', newline='').read().replace('\r\n', '\n')

# 去掉 thymeleaf 片段（本地静态打开无法渲染）
s = s.replace('<div class="admin-sidebar" th:replace="~{layout :: sidebar}"></div>', '')
s = re.sub(r"<div th:replace=\"~\{layout :: header\(~\{'平台账号绑定'\}\)\}\"></div>", '', s)

mock = """
<script>
/* ===== 预览专用（正式模板不含此段）：直接摆真实账号数据，只为看渲染效果 ===== */
(function () {
    function boot() {
        if (typeof renderAccounts !== 'function') { setTimeout(boot, 300); return; }
        DS_PA_BYPLAT = {
            DOUYIN: [
                {id: 3, accountKey: 'default', accountName: '抖音账号', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 13:22'},
                {id: 31, accountKey: 'amv25uziy916', accountName: '雨萱', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:00'}
            ],
            KUAISHOU: [{id: 32, accountKey: 'amv25z3v6434', accountName: '梅奶奶', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:01'}],
            XIAOHONGSHU: [{id: 33, accountKey: 'amv260scz501', accountName: '梅奶奶', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:02'}],
            CHANNELS: [{id: 34, accountKey: 'amv265jx5615', accountName: '梅奶奶', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:06'}],
            BILIBILI: [{id: 35, accountKey: 'amv269bxk847', accountName: '梅奶奶', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:09'}],
            TOUTIAO: [{id: 36, accountKey: 'amv26aytc542', accountName: '梅奶奶', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:11'}],
            VIPSHOP: [{id: 37, accountKey: 'amv26j3ow497', accountName: '唯品会账号', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 17:16'}],
            ZHIHU: [{id: 8, accountKey: 'default', accountName: '知乎账号', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 09:33'}],
            WEIBO: [{id: 7, accountKey: 'default', accountName: '微博账号', status: 'ACTIVE', loginState: 'EXPIRED', lastActiveAt: '2026-10-10 09:33'}],
            MEITUAN: [{id: 9, accountKey: 'default', accountName: '美团账号', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 10:05'}],
            TAOBAO_LIVE: [{id: 21, accountKey: 'default', accountName: '淘宝直播账号', status: 'ACTIVE', loginState: 'VALID', lastActiveAt: '2026-10-10 10:10'}]
            /* 多多视频号(DUODUO_VIDEO) 故意留空 = 未绑定，观察它在短视频组里的位置 */
        };
        renderAccounts();
    }
    window.addEventListener('load', function () { setTimeout(boot, 800); });
})();
</script>
</body>"""

assert s.count('</body>') == 1, 'body 标签 %d 个' % s.count('</body>')
s = s.replace('</body>', mock, 1)

io.open('_preview_bind_duoduo.html', 'w', encoding='utf-8', newline='').write(s)
print('preview written')

# 顺带校验 JS
blocks = re.findall(r'<script[^>]*>(.*?)</script>', s, re.S)
io.open('_chk_prev2.js', 'w', encoding='utf-8').write('\n;\n'.join(blocks))
print('script blocks =', len(blocks))
