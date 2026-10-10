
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
var DS_PLATFORMS = [
    { name: '抖音',     icon: '🎵', bg: '#f4f4f5', fg: '#18181b' },
    { name: '快手',     icon: '⚡', bg: '#fff7ed', fg: '#ea580c' },
    { name: '小红书',   icon: '📕', bg: '#fff1f2', fg: '#e11d48' },
    { name: '哔哩哔哩', icon: '📺', bg: '#e0f2fe', fg: '#0284c7' },
    { name: '头条号',   icon: '📰', bg: '#fef3c7', fg: '#d97706' },
    { name: '视频号',   icon: '📹', bg: '#ecfdf5', fg: '#059669' }
];
var DS_ACCOUNTS = {};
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
/* 平台账号兼容三种形态：旧单值字符串 / 字符串数组 / [{id,name}] 数组 */
function dsAccList(name) {
    var v = DS_ACCOUNTS[name];
    if (!v) return [];
    if (typeof v === 'string') return v.trim() ? [{ id: v.trim(), name: '' }] : [];
    if (Object.prototype.toString.call(v) === '[object Array]') {
        var out = [];
        for (var i = 0; i < v.length; i++) {
            var x = v[i];
            var o = (typeof x === 'string') ? { id: x, name: '' } : { id: (x && x.id) || '', name: (x && x.name) || '' };
            if (o.id.trim()) out.push({ id: o.id.trim(), name: o.name });
        }
        return out;
    }
    return [];
}
function dsShort(s, n) { s = String(s || '').replace(/\s+/g, ' ').trim(); return s.length > n ? s.substring(0, n) + '…' : s; }
function dsFmt(v) { if (!v) return ''; return String(v).replace('T', ' ').substring(0, 16); }
function dsStatusMeta(st) {
    if (st === 'PUBLISHED') return { label: '已发布', cls: 'tag-green' };
    if (st === 'FAILED') return { label: '发布失败', cls: 'tag-red' };
    return { label: '待发布', cls: 'tag-orange' };
}
function loadAccounts() {
    dsApi('GET', DS_API + '/publish-config', null, function (d) {
        DS_ACCOUNTS = (d && d.accounts) ? d.accounts : {};
        renderAccounts();
    });
}
function renderAccounts() {
    var box = document.getElementById('platGrid');
    if (!box) return;
    var h = '';
    for (var i = 0; i < DS_PLATFORMS.length; i++) {
        var p = DS_PLATFORMS[i];
        var accs = dsAccList(p.name);
        var names = [];
        for (var k = 0; k < accs.length; k++) { names.push(accs[k].name || dsShort(accs[k].id, 8)); }
        h += '<div class="platform-card"><div class="p-info">'
            + '<div class="p-icon" style="background:' + p.bg + ';color:' + p.fg + ';">' + p.icon + '</div>'
            + '<div style="min-width:0;"><div class="p-name">' + p.name + '</div>'
            + '<div class="p-desc">' + (accs.length ? (accs.length + ' 个账号：' + dsEsc(names.join('、'))) : '未配置 · 审核通过后不会往该平台发布') + '</div>'
            + '</div></div>'
            + '<div>' + (accs.length ? '<span class="tag tag-green">已配置 ' + accs.length + '</span>' : '<span class="tag tag-orange">未配置</span>') + '</div></div>';
    }
    box.innerHTML = h;
}
function dsAccRow(id, name) {
    return '<div class="form-row" style="margin-bottom:8px;align-items:center;gap:8px;">'
        + '<input class="accId" value="' + dsEsc(id || '') + '" placeholder="账号 ID" style="flex:2;padding:8px 10px;border:1px solid #e4e4e7;border-radius:8px;font-size:13px;">'
        + '<input class="accName" value="' + dsEsc(name || '') + '" placeholder="备注名（选填，如：门店主号）" style="flex:2;padding:8px 10px;border:1px solid #e4e4e7;border-radius:8px;font-size:13px;">'
        + '<span onclick="this.parentElement.remove()" title="移除这个账号" style="cursor:pointer;color:#dc2626;font-size:13px;padding:0 2px;">✕</span></div>';
}
function dsAddAcc(i) {
    var box = document.getElementById('accBox_' + i);
    if (!box) return;
    var d = document.createElement('div');
    d.innerHTML = dsAccRow('', '');
    box.appendChild(d.firstChild);
}
function openPlatCfg() {
    var box = document.getElementById('platCfgBox');
    if (!box) return;
    var h = '';
    for (var i = 0; i < DS_PLATFORMS.length; i++) {
        var p = DS_PLATFORMS[i];
        var accs = dsAccList(p.name);
        h += '<div style="border:1px solid #e4e4e7;border-radius:10px;padding:12px;margin-bottom:12px;">'
            + '<div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:8px;">'
            + '<span style="font-size:13px;font-weight:600;">' + p.icon + ' ' + p.name + '</span>'
            + '<span onclick="dsAddAcc(' + i + ')" style="cursor:pointer;font-size:12px;color:#2563eb;">+ 添加账号</span></div>'
            + '<div id="accBox_' + i + '">';
        if (accs.length === 0) { h += dsAccRow('', ''); }
        for (var k = 0; k < accs.length; k++) { h += dsAccRow(accs[k].id, accs[k].name); }
        h += '</div></div>';
    }
    box.innerHTML = h;
    openModal('platCfgModal');
}
function savePlatCfg() {
    var acc = {};
    for (var i = 0; i < DS_PLATFORMS.length; i++) {
        var box = document.getElementById('accBox_' + i);
        if (!box) continue;
        var ids = box.querySelectorAll('.accId');
        var names = box.querySelectorAll('.accName');
        var list = [];
        for (var k = 0; k < ids.length; k++) {
            var v = ids[k].value ? ids[k].value.trim() : '';
            if (!v) continue;
            list.push({ id: v, name: (names[k] && names[k].value) ? names[k].value.trim() : '' });
        }
        if (list.length) acc[DS_PLATFORMS[i].name] = list;
    }
    if (DS_DEMO) { showToast('预览模式：不会真的保存'); closeModal('platCfgModal'); return; }
    dsApi('POST', DS_API + '/publish-config', { accounts: acc }, function () {
        showToast('平台账号已保存');
        closeModal('platCfgModal');
        loadAccounts();
    });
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
        var icon = pf ? pf.icon : '📣';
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
