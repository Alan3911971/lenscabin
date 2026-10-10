
function showToast(msg) {
    let t = document.getElementById('globalToast');
    if(!t) {
        t = document.createElement('div');
        t.id = 'globalToast';
        t.style.cssText = 'position:fixed;top:20px;left:50%;transform:translateX(-50%);background:#18181b;color:#fff;padding:10px 20px;border-radius:8px;font-size:13px;z-index:9999;box-shadow:0 4px 12px rgba(0,0,0,0.2);transition:opacity 0.3s;';
        document.body.appendChild(t);
    }
    t.innerText = msg;
    t.style.opacity = '1';
    setTimeout(() => { t.style.opacity = '0'; }, 2200);
}

function switchTab(el, panelId){
    el.closest('.tabs').querySelectorAll('.tab').forEach(function(t){ t.classList.remove('active'); });
    el.classList.add('active');
    document.querySelectorAll('.tab-panel').forEach(function(p){ p.style.display = 'none'; });
    document.getElementById(panelId).style.display = 'block';
}
function openModal(id){ document.getElementById(id).classList.add('show'); }
function closeModal(id){ document.getElementById(id).classList.remove('show'); }
document.querySelectorAll('.modal-mask').forEach(function(m){
    m.addEventListener('click', function(e){ if(e.target === m){ m.classList.remove('show'); } });
});

/* ===== 真实数据接入（增量新增，不动原有函数） ===== */
var DS_API = '/merchant/api/ai/pipeline';
var DS_DEMO = null;
/* 平台清单：以蚁小二 3.2.20 实测为准（yxer schema get <平台中文名> <类型> 返回 ok 即通道可用）
 * types: video=可发视频 imageText=图文 article=文章；本项目当前只发视频，无 video 的仅展示
 * verified: 本项目已实测跑通（validate+dry-run）的平台，其余通道可用但未经本项目实测 */
var DS_IMG_BASE = '/merchant/img/platform/';
/* 图标取自各平台官方站点图标，本地化存放于 static/merchant/img/platform/；暂无图标的用品牌色首字兜底 */
var DS_GROUPS = [
    { name: '短视频', fg: '#18181b', items: [
        ['抖音', 'douyin.png', 'video,imageText,article'],
        ['快手', 'kuaishou.png', 'video,imageText'],
        ['快手-Open', 'kuaishou.png', 'video'],
        ['视频号', 'shipinhao.svg', 'video,imageText'],
        ['哔哩哔哩', 'bilibili.png', 'video,article'],
        ['哔哩哔哩-Open', 'bilibili.png', 'video'],
        ['小红书', 'xiaohongshu.png', 'video,imageText'],
        ['小红书商家号', 'xhs_shop.png', 'video'],
        ['腾讯微视', '', 'video'],
        ['美拍', 'meipai.png', 'video'],
        ['皮皮虾', '', 'video'],
        ['AcFun', 'acfun.png', 'video,article'],
        ['多多视频', '', 'video']
    ]},
    { name: '长视频 / 影视', fg: '#4338ca', items: [
        ['腾讯视频', 'tencentvideo.png', 'video'],
        ['爱奇艺', 'iqiyi.png', 'video,article'],
        ['搜狐视频', 'souhuvideo.png', 'video']
    ]},
    { name: '资讯号', fg: '#ea580c', items: [
        ['百家号', 'baijiahao.png', 'video,imageText,article'],
        ['头条号', 'toutiaohao.png', 'video,imageText,article'],
        ['企鹅号', '', 'video,article'],
        ['大鱼号', '', 'video,article'],
        ['网易号', '', 'video,article'],
        ['搜狐号', 'souhuhao.png', 'video,article'],
        ['一点号', 'yidianhao.png', 'video,article'],
        ['车家号', 'chejiahao.png', 'video,article'],
        ['易车号', 'yichehao.png', 'video,article'],
        ['蜂网', '', 'video'],
        ['快传号', '', 'article'],
        ['雪球号', 'xueqiuhao.png', 'article']
    ]},
    { name: '社交 / 社区', fg: '#a21caf', items: [
        ['新浪微博', 'sinaweibo.svg', 'video,imageText,article'],
        ['知乎', 'zhihu.png', 'video,imageText,article'],
        ['得物', '', 'video'],
        ['美柚', 'meiyou.png', 'video'],
        ['微信公众号', 'weixingzh.svg', 'imageText,article'],
        ['豆瓣', 'douban.png', 'article'],
        ['简书', 'jianshu.png', 'article'],
        ['CSDN', 'csdn.png', 'article']
    ]},
    { name: '电商内容', fg: '#d97706', items: [
        ['淘宝光合', 'taobao.png', 'video,imageText']
    ]},
    { name: '海外', fg: '#0891b2', items: [
        ['YouTube', 'youtube.svg', 'video'],
        ['TikTok', 'tiktok.svg', 'video'],
        ['Facebook', 'facebook.svg', 'video'],
        ['Instagram', 'instagram.svg', 'video']
    ]},
    { name: '暂无发布通道', fg: '#a1a1aa', noChannel: true, items: [
        ['美团', 'meituan.svg', ''],
        ['京东', '', ''],
        ['拼多多', '', ''],
        ['淘宝', 'taobao.png', ''],
        ['微信', 'weixin.svg', ''],
        ['西瓜视频', 'ixigua.png', '']
    ]}
];
var DS_PLATFORMS = [];
(function () {
    for (var g = 0; g < DS_GROUPS.length; g++) {
        var grp = DS_GROUPS[g];
        for (var i = 0; i < grp.items.length; i++) {
            var it = grp.items[i];
            DS_PLATFORMS.push({
                name: it[0], icon: it[1] || '', types: it[2] || '',
                fg: grp.fg, group: grp.name,
                noChannel: !!grp.noChannel
            });
        }
    }
})();
/* 图标地址：预览页会把图标内联进 __ICON_DATA，生产走真实静态路径 */
function dsIconUrl(f) {
    if (window.__ICON_DATA && window.__ICON_DATA[f]) return window.__ICON_DATA[f];
    return DS_IMG_BASE + f;
}
function dsIcon(p, gray) {
    var gs = gray ? 'filter:grayscale(1);opacity:.65;' : '';
    if (p.icon) {
        return '<div class="p-icon p-icon-img"><img src="' + dsIconUrl(p.icon) + '" alt="" style="' + gs + '"></div>';
    }
    var ch = String(p.name).replace(/[^\u4e00-\u9fa5A-Za-z0-9]/g, '').charAt(0) || '·';
    return '<div class="p-icon" style="background:' + p.fg + ';color:#fff;">' + dsEsc(ch) + '</div>';
}
function dsIconSm(p) {
    if (p.icon) return '<img src="' + dsIconUrl(p.icon) + '" style="width:16px;height:16px;object-fit:contain;vertical-align:-3px;margin-right:4px;" alt="">';
    var ch = String(p.name).replace(/[^\u4e00-\u9fa5A-Za-z0-9]/g, '').charAt(0) || '·';
    return '<span style="display:inline-flex;width:16px;height:16px;border-radius:4px;background:' + p.fg + ';color:#fff;font-size:10px;align-items:center;justify-content:center;vertical-align:-3px;margin-right:4px;">' + dsEsc(ch) + '</span>';
}
var DS_TASKS = [];
var DS_FILTER = 'ALL';

function dsApi(method, url, body, cb, errCb) {
    if (DS_DEMO) {
        var d = (url.indexOf('publish-tasks') >= 0) ? (DS_DEMO.tasks || []) : { apiKeyMasked: 'DEMO****DEMO', accounts: DS_DEMO.accounts || {} };
        setTimeout(function () { if (cb) cb(d); }, 120);
        return;
    }
    var opts = { method: method, headers: {}, credentials: 'same-origin' };
    if (body !== null && body !== undefined) { opts.headers['Content-Type'] = 'application/json'; opts.body = JSON.stringify(body); }
    fetch(url, opts).then(function (r) {
        var ct = (r.headers.get('content-type') || '');
        if (r.status === 401 || (r.url && r.url.indexOf('/merchant/login') >= 0) || ct.indexOf('json') < 0) {
            showToast('登录已过期，正在跳转登录页…');
            setTimeout(function () { location.href = '/merchant/login'; }, 1200);
            return null;
        }
        return r.json();
    }).then(function (j) {
        if (!j) return;
        if (j.success) { if (cb) cb(j.data); }
        else { showToast((j && j.message) ? j.message : '请求失败'); if (errCb) errCb(j); }
    }).catch(function (e) { showToast('网络错误：' + e.message); if (errCb) errCb(null); });
}
function dsEsc(s) {
    return String(s === null || s === undefined ? '' : s)
        .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}
function dsShort(s, n) { s = String(s || '').replace(/\s+/g, ' ').trim(); return s.length > n ? s.substring(0, n) + '…' : s; }
function dsFmt(v) { if (!v) return ''; return String(v).replace('T', ' ').substring(0, 16); }
function dsStatusMeta(st) {
    if (st === 'PUBLISHED') return { label: '已发布', cls: 'tag-green' };
    if (st === 'FAILED') return { label: '发布失败', cls: 'tag-red' };
    return { label: '待发布', cls: 'tag-orange' };
}
/* ===== 个人账号体系（与 /merchant/platform-accounts 页面同一套后端接口） =====
 * 存储：lc_platform_account；绑定：服务端浏览器出二维码 → 手机 App 扫码登录；
 * 发布：/opt/lenscabin-ai-publisher 的 Playwright Agent（当前已注册 6 个平台）。 */
var DS_PA_API = '/merchant/api/platform-accounts';
var DS_PA_LIST = [];       // 已绑账号原始列表
var DS_PA_ACC = {};        // code -> 账号（仅 ACTIVE）
var DS_PA_STATE = {};      // code -> valid | expired | missing
/* 平台清单与后端 MerchantPlatformAccountController.PLATFORMS 对齐：[编码, 中文名, 图标文件, 是否已接入自动发布] */
var DS_PA_PLATFORMS = [
    ['DOUYIN', '抖音', 'douyin.png', 1],
    ['KUAISHOU', '快手', 'kuaishou.png', 1],
    ['XIAOHONGSHU', '小红书', 'xiaohongshu.png', 1],
    ['BILIBILI', '哔哩哔哩', 'bilibili.png', 1],
    ['TOUTIAO', '头条号', 'toutiaohao.png', 1],
    ['CHANNELS', '视频号', 'shipinhao.svg', 1],
    ['WEIBO', '微博', 'sinaweibo.svg', 0],
    ['ZHIHU', '知乎', 'zhihu.png', 0],
    ['BAIJIAHAO', '百家号', 'baijiahao.png', 0],
    ['XIGUA', '西瓜视频', 'ixigua.png', 0],
    ['HUOSHAN', '火山引擎', '', 0],
    ['WECHAT_OA', '微信公众号', 'weixingzh.svg', 0],
    ['QIEHAO', '企鹅号', '', 0],
    ['DAYUHAO', '大鱼号', '', 0],
    ['WANGYIHAO', '网易号', '', 0],
    ['SOHUHAO', '搜狐号', 'souhuhao.png', 0],
    ['JIANSHU', '简书', 'jianshu.png', 0],
    ['DOUBAN', '豆瓣', 'douban.png', 0],
    ['DIANPING', '大众点评', '', 0],
    ['DEWU', '得物', '', 0],
    ['XIANYU', '闲鱼', '', 0],
    ['PDD', '拼多多', '', 0],
    ['VIPSHOP', '唯品会', '', 0],
    ['QQZONE', 'QQ空间', 'qqzone.png', 0],
    ['MOMO', '陌陌', '', 0],
    ['SOUL', 'Soul', '', 0],
    ['LISHIPIN', '梨视频', '', 0],
    ['MIAOPAI', '秒拍', '', 0],
    ['MEIPAI', '美拍', 'meipai.png', 0],
    ['DINGTALK', '钉钉', '', 0],
    ['WECOM', '企业微信', 'wecom.png', 0],
    ['FEISHU', '飞书', 'feishu.png', 0],
    ['QQKD', 'QQ看点', '', 0],
    ['XIMALAYA', '喜马拉雅', 'ximalaya.png', 0],
    ['WECHAT_MINI', '微信小程序', 'weixin.svg', 0],
    ['DOUYIN_MINI', '抖音小程序', 'douyin.png', 0],
    ['DOUYINSHOP', '抖音小店', 'douyin.png', 0],
    ['KUAISHOUSHOP', '快手小店', 'kuaishou.png', 0],
    ['XHSSHOP', '小红书店铺', 'xhs_shop.png', 0]
];
function dsPaMeta(code) {
    for (var i = 0; i < DS_PA_PLATFORMS.length; i++) { if (DS_PA_PLATFORMS[i][0] === code) return DS_PA_PLATFORMS[i]; }
    return null;
}
function dsPaItem(code) {
    var m = dsPaMeta(code);
    return m ? { name: m[1], icon: m[2], fg: '#52525b' } : { name: code, icon: '', fg: '#52525b' };
}
/* 个人账号接口返回 {success,list:[]} / {success,available,missing,expired}，与 pipeline 的 {data} 结构不同，单独封装 */
function dsPaApi(method, url, body, cb) {
    if (DS_DEMO) { setTimeout(function () { if (cb) cb(dsPaDemo(method, url, body)); }, 120); return; }
    var opts = { method: method, headers: {}, credentials: 'same-origin' };
    if (body !== null && body !== undefined) { opts.headers['Content-Type'] = 'application/json'; opts.body = JSON.stringify(body); }
    fetch(url, opts).then(function (r) {
        var ct = (r.headers.get('content-type') || '');
        if (r.status === 401 || (r.url && r.url.indexOf('/merchant/login') >= 0) || ct.indexOf('json') < 0) {
            showToast('登录已过期，正在跳转登录页…');
            setTimeout(function () { location.href = '/merchant/login'; }, 1200);
            return null;
        }
        return r.json();
    }).then(function (j) {
        if (!j) return;
        if (j.success === false && j.message) { showToast(j.message); return; }
        if (cb) cb(j);
    }).catch(function (e) { showToast('网络错误：' + e.message); });
}
function loadAccounts() {
    dsPaApi('GET', DS_PA_API, null, function (d) {
        DS_PA_LIST = (d && d.list) ? d.list : [];
        DS_PA_ACC = {};
        for (var i = 0; i < DS_PA_LIST.length; i++) {
            var a = DS_PA_LIST[i];
            if (a.status === 'ACTIVE') DS_PA_ACC[a.platform] = a;
        }
        /* 登录态有效性：后端按「连续 7 天未运行」判定过期 */
        dsPaApi('GET', DS_PA_API + '/available', null, function (v) {
            DS_PA_STATE = {};
            var mark = function (arr, s) { if (!arr) return; for (var i = 0; i < arr.length; i++) { DS_PA_STATE[arr[i]] = s; } };
            mark(v && v.available, 'valid');
            mark(v && v.expired, 'expired');
            mark(v && v.missing, 'missing');
            renderAccounts();
        });
    });
}
function renderAccounts() {
    var box = document.getElementById('platGrid');
    if (!box) return;
    var h = '';
    var sections = [
        { title: '✅ 已接入自动发布', desc: '审核通过后由服务端浏览器自动发布', live: 1 },
        { title: '🔜 可扫码绑定 · 发布通道接入中', desc: '可先绑定个人账号，发布能力开发中', live: 0 }
    ];
    for (var s = 0; s < sections.length; s++) {
        var sec = sections[s];
        var items = [];
        for (var i = 0; i < DS_PA_PLATFORMS.length; i++) {
            if ((DS_PA_PLATFORMS[i][3] ? 1 : 0) === sec.live) items.push(DS_PA_PLATFORMS[i]);
        }
        h += '<div style="grid-column:1/-1;display:flex;align-items:center;gap:8px;flex-wrap:wrap;margin-top:' + (s ? '14px' : '0') + ';">'
            + '<span style="font-size:13px;font-weight:600;color:#09090b;">' + sec.title + '</span>'
            + '<span style="font-size:12px;color:#a1a1aa;">' + items.length + ' 个平台</span>'
            + '<span style="font-size:12px;color:#a1a1aa;">· ' + sec.desc + '</span></div>';
        for (var k = 0; k < items.length; k++) { h += dsPaCard(items[k], sec.live); }
    }
    box.innerHTML = h;
}
function dsPaCard(item, live) {
    var code = item[0], name = item[1];
    var a = DS_PA_ACC[code];
    var st = DS_PA_STATE[code] || (a ? 'expired' : 'missing');
    var badge, sub, btns;
    if (!a) {
        badge = '<span class="tag" style="background:#f4f4f5;color:#71717a;">未绑定</span>';
        sub = live ? '未绑定 · 审核通过后会跳过该平台' : '未绑定 · 可先扫码绑定个人账号';
    } else if (st === 'valid') {
        badge = '<span class="tag tag-green">已登录·保持中</span>';
        sub = dsEsc(a.accountName || '已绑定') + '<span style="color:#a1a1aa;"> · 最近活跃 ' + dsShort(dsFmt(a.lastActiveAt) || '—', 16) + '</span>';
    } else {
        badge = '<span class="tag tag-red">登录态过期</span>';
        sub = dsEsc(a.accountName || '已绑定') + '<span style="color:#dc2626;"> · 需重新扫码</span>';
    }
    if (a) {
        btns = '<span class="link" onclick="dsScanBind(\'' + code + '\')">重新扫码</span>'
            + '<span class="link danger" style="margin-left:8px;" onclick="dsUnbind(' + a.id + ',\'' + dsEsc(name) + '\')">解绑</span>';
    } else {
        btns = '<button class="btn btn-primary btn-sm" onclick="dsScanBind(\'' + code + '\')">绑定账号</button>';
    }
    return '<div class="platform-card" style="flex-direction:column;align-items:stretch;gap:10px;">'
        + '<div class="p-info">' + dsIcon(dsPaItem(code))
        + '<div style="min-width:0;"><div class="p-name">' + dsEsc(name) + '</div>'
        + '<div class="p-desc">' + sub + '</div></div></div>'
        + '<div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">'
        + badge + '<div style="white-space:nowrap;">' + btns + '</div></div></div>';
}
/* ===== 扫码绑定：服务端浏览器出二维码 → 手机 App 扫码 → 自动写绑定记录 =====
 * 同时提供 noVNC 远程桌面（可折叠），需要时可直接操作服务端浏览器切"扫码登录"tab */
function dsScanBind(code) {
    var m = dsPaMeta(code);
    if (!m) return;
    if (DS_DEMO) { showToast('预览模式：不会真的启动扫码'); return; }
    showToast('正在启动「' + m[1] + '」登录页…');
    dsPaApi('POST', DS_PA_API + '/scan-start', { platform: code }, function (d) {
        if (!d || d.success === false) { showToast((d && d.message) || '启动扫码失败'); return; }
        dsShowScanModal(code, m[1], d.qrUrl);
    });
}
function dsShowScanModal(code, name, qrUrl) {
    var old = document.getElementById('dsScanModal');
    if (old) old.remove();
    var wrap = document.createElement('div');
    wrap.id = 'dsScanModal';
    wrap.style.cssText = 'position:fixed;top:0;left:0;right:0;bottom:0;background:rgba(0,0,0,.55);z-index:2000;display:flex;align-items:center;justify-content:center;';
    wrap.innerHTML = '<div style="background:#fff;border-radius:14px;padding:20px;width:1000px;max-width:96vw;text-align:center;box-shadow:0 8px 30px rgba(0,0,0,.2);max-height:96vh;overflow-y:auto;">'
        + '<div style="font-size:15px;font-weight:600;margin-bottom:6px;">' + dsEsc(name) + ' 扫码绑定</div>'
        + '<div style="font-size:12px;color:#71717a;margin-bottom:10px;">用手机「' + dsEsc(name) + '」App 扫描下方二维码，并在手机上点确认登录</div>'
        + '<div style="margin-bottom:10px;"><img id="dsScanImg" src="' + dsEsc(qrUrl || '') + '" alt="二维码" style="width:240px;height:240px;object-fit:contain;border:1px solid #e4e4e7;border-radius:10px;background:#fff;"></div>'
        + '<details style="text-align:left;margin-bottom:10px;"><summary style="cursor:pointer;font-size:12px;color:#2563eb;">二维码没出来？展开远程桌面直接操作服务端浏览器</summary>'
        + '<div style="margin-top:8px;height:520px;background:#000;border-radius:10px;overflow:hidden;">'
        + '<iframe src="/novnc/vnc.html?autoconnect=true&resize=remote&path=novnc/websockify" style="width:100%;height:100%;border:0;" allowfullscreen></iframe></div></details>'
        + '<div id="dsScanState" style="font-size:12px;color:#71717a;margin-bottom:10px;">已启动，等待扫码…</div>'
        + '<div style="display:flex;gap:8px;justify-content:center;">'
        + '<button class="btn btn-primary btn-sm" onclick="dsConfirmBind(\'' + code + '\')">我已扫码完成</button>'
        + '<button class="btn btn-sm" onclick="var m=document.getElementById(\'dsScanModal\');if(m)m.remove();">关闭</button></div></div>';
    document.body.appendChild(wrap);
    dsPollScan(code, name);
}
function dsPollScan(code, name) {
    var tries = 0;
    var timer = setInterval(function () {
        tries++;
        var el = document.getElementById('dsScanState');
        if (!el) { clearInterval(timer); return; }
        if (tries > 120) { clearInterval(timer); el.innerHTML = '<span style="color:#dc2626;">绑定超时，请关闭后重试</span>'; return; }
        dsPaApi('GET', DS_PA_API + '/scan-status?platform=' + code, null, function (d) {
            var st = document.getElementById('dsScanState');
            if (!st) { clearInterval(timer); return; }
            var state = (d && d.state) || 'idle';
            if (state === 'done') {
                clearInterval(timer);
                st.innerHTML = '<span style="color:#16a34a;font-weight:600;">✓ 扫码成功，账号已绑定</span>';
                setTimeout(function () { var m = document.getElementById('dsScanModal'); if (m) m.remove(); loadAccounts(); }, 1200);
            } else if (state === 'timeout') {
                clearInterval(timer);
                st.innerHTML = '<span style="color:#dc2626;">扫码超时，请关闭后重试</span>';
            } else if (state === 'waiting_scan') {
                st.textContent = '请用手机「' + name + '」App 扫码登录…';
                var img = document.getElementById('dsScanImg');
                if (img && d.qrUrl) { img.src = d.qrUrl + '?t=' + Date.now(); }
            } else if (state === 'starting') {
                st.textContent = '正在打开登录页…';
            }
        });
    }, 3000);
}
function dsConfirmBind(code) {
    var st = document.getElementById('dsScanState');
    if (st) st.innerHTML = '<span style="color:#2563eb;font-weight:600;">正在确认绑定…</span>';
    dsPaApi('POST', DS_PA_API + '/bind-scan', { platform: code }, function (d) {
        var el = document.getElementById('dsScanState');
        if (!el) return;
        if (d && d.success) {
            el.innerHTML = '<span style="color:#16a34a;font-weight:600;">✓ ' + dsEsc(d.platformName || '账号') + ' 已绑定</span>';
            setTimeout(function () { var m = document.getElementById('dsScanModal'); if (m) m.remove(); loadAccounts(); }, 1000);
        } else {
            el.innerHTML = '<span style="color:#dc2626;">绑定失败：' + dsEsc((d && d.message) || '未知错误') + '</span>';
        }
    });
}
function dsUnbind(id, name) {
    if (DS_DEMO) { showToast('预览模式：不会真的解绑'); return; }
    if (!confirm('确认解除「' + name + '」账号绑定？\n解绑后发布时会跳过该平台，需要重新扫码才能恢复。')) return;
    dsPaApi('POST', DS_PA_API + '/unbind', { id: id }, function () {
        showToast('已解绑「' + name + '」');
        loadAccounts();
    });
}
/* 预览模式：返回注入的数据快照（只读），不发起真实请求 */
function dsPaDemo(method, url) {
    var D = DS_DEMO || {};
    if (url.indexOf('/available') >= 0) return { success: true, available: D.paAvail || [], expired: D.paExpired || [], missing: D.paMissing || [] };
    if (url.indexOf('/scan-') >= 0 || url.indexOf('/bind') >= 0 || url.indexOf('/unbind') >= 0) return { success: false, message: '预览模式：不会真的操作' };
    return { success: true, list: D.paList || [] };
}
function loadPublishTasks() {
    dsApi('GET', DS_API + '/publish-tasks', null, function (list) {
        DS_TASKS = list || [];
        renderPubStats(); renderPubChips(); renderPubTasks();
    }, function () {
        DS_TASKS = [];
        renderPubStats(); renderPubChips(); renderPubTasks();
    });
}
function renderPubStats() {
    var box = document.getElementById('pubStats');
    if (!box) return;
    var all = DS_TASKS.length, ok = 0, fail = 0, pend = 0;
    for (var i = 0; i < DS_TASKS.length; i++) {
        var s = DS_TASKS[i].status;
        if (s === 'PUBLISHED') ok++; else if (s === 'FAILED') fail++; else pend++;
    }
    var defs = [['全部', all, '#09090b'], ['已发布', ok, '#16a34a'], ['发布失败', fail, '#dc2626'], ['待发布', pend, '#ea580c']];
    var h = '';
    for (var k = 0; k < defs.length; k++) {
        h += '<div style="padding:14px 16px;background:#fff;border:1px solid #e4e4e7;border-radius:10px;">'
            + '<div style="font-size:22px;font-weight:600;color:' + defs[k][2] + ';">' + defs[k][1] + '</div>'
            + '<div style="font-size:12px;color:#71717a;margin-top:2px;">' + defs[k][0] + '</div></div>';
    }
    box.innerHTML = h;
}
function renderPubChips() {
    var box = document.getElementById('pubChips');
    if (!box) return;
    var defs = [['ALL', '全部'], ['PUBLISHED', '已发布'], ['FAILED', '发布失败'], ['PENDING', '待发布']];
    var h = '';
    for (var k = 0; k < defs.length; k++) {
        var on = (DS_FILTER === defs[k][0]);
        h += '<div onclick="filterTasks(\'' + defs[k][0] + '\')" style="padding:6px 16px;border-radius:20px;font-size:13px;cursor:pointer;'
            + 'background:' + (on ? '#f4f4f5' : '#fff') + ';color:' + (on ? '#52525b' : '#71717a') + ';border:1px solid ' + (on ? 'transparent' : '#e4e4e7') + ';">'
            + defs[k][1] + '</div>';
    }
    box.innerHTML = h;
}
function filterTasks(f) { DS_FILTER = f; renderPubChips(); renderPubTasks(); }
function renderPubTasks() {
    var box = document.getElementById('taskTbody');
    if (!box) return;
    var list = [];
    for (var i = 0; i < DS_TASKS.length; i++) {
        if (DS_FILTER === 'ALL' || DS_TASKS[i].status === DS_FILTER) list.push(DS_TASKS[i]);
    }
    if (list.length === 0) { box.innerHTML = '<tr><td colspan="6" style="text-align:center;color:#a1a1aa;padding:24px;">该筛选下暂无发布记录</td></tr>'; return; }
    var h = '';
    for (var k = 0; k < list.length; k++) {
        var t = list[k];
        var m = dsStatusMeta(t.status);
        var pf = DS_PLATFORMS.filter(function (p) { return p.name === t.platform; })[0];
        var icon = pf ? dsIconSm(pf) : '📣 ';
        var res = dsShort(t.result || '', 42);
        var acct = t.accountName || (t.accountId ? dsShort(t.accountId, 10) : '');
        h += '<tr><td><b>' + dsEsc(dsShort(t.title, 26)) + '</b>'
            + (t.taskId ? '<div style="font-size:11px;color:#a1a1aa;margin-top:2px;">' + dsEsc(t.taskId) + '</div>' : '') + '</td>'
            + '<td>' + icon + ' ' + dsEsc(t.platform) + (acct ? '<div style="font-size:11px;color:#a1a1aa;margin-top:2px;">' + dsEsc(acct) + '</div>' : '') + '</td>'
            + '<td><span class="tag ' + m.cls + '">' + m.label + '</span></td>'
            + '<td style="max-width:260px;color:' + (t.status === 'FAILED' ? '#dc2626' : '#71717a') + ';">' + dsEsc(res || '—')
            + (t.result ? ' <span class="link" onclick="openResult(' + t.id + ')">详情</span>' : '') + '</td>'
            + '<td>' + dsEsc(dsFmt(t.createdAt)) + '</td>'
            + '<td>' + (t.videoUrl ? '<a class="link" href="' + dsEsc(t.videoUrl) + '" target="_blank">看视频</a> ' : '')
            + '<span class="link" onclick="gotoContent()">看内容</span></td></tr>';
    }
    box.innerHTML = h;
}
function openResult(id) {
    var t = DS_TASKS.filter(function (x) { return x.id === id; })[0];
    if (!t) return;
    var el = document.getElementById('resultTitle');
    if (el) el.textContent = t.platform + ' · 发布结果';
    var mt = document.getElementById('resultMeta');
    if (mt) mt.textContent = dsEsc(t.title) + ' ｜ ' + dsEsc(t.taskId || '') + ' ｜ ' + dsEsc(dsFmt(t.createdAt));
    var bd = document.getElementById('resultBody');
    if (bd) bd.textContent = t.result || '（无返回信息）';
    openModal('resultModal');
}
function gotoContent() { location.href = '/merchant/ai/pipeline?tab=pipeline'; }

loadAccounts();
loadPublishTasks();
