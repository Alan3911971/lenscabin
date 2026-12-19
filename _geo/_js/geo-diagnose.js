
function loadStores() {
    window.GEO.get('/merchant/api/geo/projects').then(function (res) {
        if (!res || !res.success) { return; }
        var sel = document.getElementById('fStore');
        var list = res.list || [];
        var seen = {};
        var h = '';
        for (var i = 0; i < list.length; i++) {
            var sid = list[i].storeId;
            if (seen[sid]) { continue; }
            seen[sid] = 1;
            h += '<option value="' + sid + '">' + window.GEO.esc(list[i].storeName || ('门店#' + sid)) + '</option>';
        }
        if (!h) { h = '<option value="">（当前登录门店）</option>'; }
        sel.innerHTML = h;
    });
}

function loadProjects() {
    window.GEO.get('/merchant/api/geo/projects').then(function (res) {
        var tb = document.getElementById('projList');
        if (!res || !res.success) {
            tb.innerHTML = '<tr><td colspan="8" style="color:#dc2626;">加载失败</td></tr>';
            return;
        }
        var list = res.list || [];
        if (!list.length) {
            tb.innerHTML = '<tr><td colspan="8" style="color:#a1a1aa;">还没有项目，先在上面建一个</td></tr>';
            return;
        }
        var h = '';
        for (var i = 0; i < list.length; i++) {
            var p = list[i];
            h += '<tr><td>' + window.GEO.esc(p.code) + '</td><td style="font-weight:600;">' + window.GEO.esc(p.brand) + '</td>'
                + '<td>' + window.GEO.esc(p.storeName || ('#' + p.storeId)) + '</td>'
                + '<td>' + window.GEO.esc(p.industry || '-') + '</td>'
                + '<td>' + window.GEO.esc(p.serviceArea || '-') + '</td>'
                + '<td>' + window.GEO.esc(p.packageType || '-') + '</td>'
                + '<td>' + window.GEO.esc(p.status || '-') + '</td>'
                + '<td style="font-size:12px;color:#71717a;">' + window.GEO.esc((p.startDate || '') + ' ~ ' + (p.endDate || '')) + '</td></tr>';
        }
        tb.innerHTML = h;
    });
}

function loadCompetitors(pid) {
    if (!pid) { return; }
    window.GEO.get('/merchant/api/geo/competitors?projectId=' + pid).then(function (res) {
        var box = document.getElementById('compBox');
        var list = (res && res.list) || [];
        if (!list.length) { box.innerHTML = '<span style="color:#a1a1aa;">还没录入竞品</span>'; return; }
        var h = '';
        for (var i = 0; i < list.length; i++) {
            h += '<span style="padding:4px 10px;background:#f4f4f5;border-radius:999px;color:#09090b;">' + window.GEO.esc(list[i].name) + '</span>';
        }
        box.innerHTML = h;
    });
}

/* 体检结论：后端 /merchant/api/geo/diagnose 从真实巡检结果推导，不调模型、不消耗 token */
var GEO_PAGE_URL = { questions: '/merchant/ai/geo-questions', knowledge: '/merchant/ai/geo-knowledge',
    sources: '/merchant/ai/geo-sources', inspect: '/merchant/ai/geo-inspect', overview: '/merchant/ai/geo' };
var DIAG_PID = 0;
function loadDiagnose(pid) {
    var box = document.getElementById('diagBox'), meta = document.getElementById('diagMeta');
    if (pid) { DIAG_PID = pid; }
    if (!pid) {
        /* 体检页自身列出已有项目，未选中时默认诊断第一个，避免永远显示"请先建项目" */
        window.GEO.get('/merchant/api/geo/projects').then(function (res) {
            var first = res && res.list && res.list[0] && res.list[0].id;
            if (first) { loadDiagnose(first); }
            else { box.innerHTML = '<span style="color:#a1a1aa;">还没有 GEO 项目，先新建一个再做体检</span>'; meta.textContent = ''; }
        }).catch(function () { box.innerHTML = '<span style="color:#dc2626;">加载失败</span>'; meta.textContent = ''; });
        return;
    }
    window.GEO.get('/merchant/api/geo/diagnose?projectId=' + pid).then(function (res) {
        if (!res || !res.success) {
            box.innerHTML = '<span style="color:#dc2626;">' + window.GEO.esc((res && res.error) || '加载失败') + '</span>';
            meta.textContent = '';
            return;
        }
        meta.textContent = '问句 ' + (res.questionCount || 0) + ' · 知识 ' + (res.knowledgeCount || 0)
            + ' · 竞品 ' + (res.competitorCount || 0) + ' · 采样 ' + (res.sampleCount || 0)
            + ' · 提及率 ' + (res.mentionRate || 0) + '%（API 口径采样值）';
        if (res.clean) {
            box.innerHTML = '<div style="color:#16a34a;">' + window.GEO.esc(res.tip || '未发现问题') + '</div>';
            return;
        }
        var list = res.list || [], h = '';
        for (var i = 0; i < list.length; i++) {
            var it = list[i];
            var c = it.level === 'HIGH' ? '#dc2626' : (it.level === 'MID' ? '#d97706' : '#71717a');
            var bg = it.level === 'HIGH' ? '#fef2f2' : (it.level === 'MID' ? '#fffbeb' : '#fafafa');
            var tag = it.level === 'HIGH' ? '严重' : (it.level === 'MID' ? '中等' : '提示');
            h += '<div style="border:1px solid #e4e4e7;border-left:3px solid ' + c + ';border-radius:8px;padding:12px 14px;margin-bottom:10px;background:' + bg + ';">'
                + '<div style="font-weight:600;color:#09090b;">[' + tag + '] ' + window.GEO.esc(it.title) + '</div>'
                + '<div style="color:#71717a;margin-top:4px;">依据：' + window.GEO.esc(it.detail) + '</div>'
                + '<div style="color:#09090b;margin-top:6px;">建议：' + window.GEO.esc(it.action) + '</div>'
                + (GEO_PAGE_URL[it.page] ? '<a href="' + GEO_PAGE_URL[it.page] + '" style="display:inline-block;margin-top:8px;font-size:12px;color:#7c3aed;">去处理 →</a>' : '')
                + '</div>';
        }
        box.innerHTML = h || '<span style="color:#a1a1aa;">暂无结论</span>';
    }).catch(function () {
        box.innerHTML = '<span style="color:#dc2626;">加载失败</span>';
        meta.textContent = '';
    });
}

/* 把体检结论落成工单：后端用同一套诊断结果推导，不调模型、不消耗 token，重复点不会建重复单 */
function genIssues() {
    if (!DIAG_PID) { window.GEO.toast('还没有可诊断的项目', false); return; }
    var btn = document.getElementById('btnGenIssue');
    if (btn) { btn.disabled = true; btn.textContent = '生成中…'; }
    window.GEO.post('/merchant/api/geo/issues/generate', { projectId: DIAG_PID }).then(function (res) {
        if (btn) { btn.disabled = false; btn.textContent = '生成工单'; }
        if (!res || !res.success) { window.GEO.toast((res && res.error) || '生成失败', false); return; }
        window.GEO.toast(res.tip || ('已生成 ' + (res.created || 0) + ' 条工单'), true);
        loadIssues(DIAG_PID);
    }).catch(function () {
        if (btn) { btn.disabled = false; btn.textContent = '生成工单'; }
        window.GEO.toast('生成失败', false);
    });
}
function loadIssues(pid) {
    var box = document.getElementById('issueBox'), meta = document.getElementById('issueMeta');
    if (!box) return;
    if (!pid) { box.innerHTML = '<span style="color:#a1a1aa;">还没有 GEO 项目</span>'; if (meta) meta.textContent = ''; return; }
    window.GEO.get('/merchant/api/geo/issues?projectId=' + pid).then(function (res) {
        if (!res || !res.success) {
            box.innerHTML = '<span style="color:#dc2626;">' + window.GEO.esc((res && res.error) || '加载失败') + '</span>';
            if (meta) meta.textContent = '';
            return;
        }
        var list = res.list || [], open = 0;
        for (var i = 0; i < list.length; i++) { if (list[i].status === 'OPEN') open++; }
        if (meta) meta.textContent = '共 ' + list.length + ' 条 · 待处理 ' + open + ' 条';
        if (!list.length) {
            box.innerHTML = '<span style="color:#a1a1aa;">还没有工单。点上方「生成工单」，把体检结论落成待办。</span>';
            return;
        }
        var h = '';
        for (var j = 0; j < list.length; j++) {
            var it = list[j];
            var c = it.level === 'HIGH' ? '#dc2626' : '#d97706';
            var st = it.status === 'OPEN' ? '<span style="color:#dc2626;">待处理</span>'
                : (it.status === 'CLOSED' ? '<span style="color:#16a34a;">已关闭</span>' : window.GEO.esc(it.status));
            h += '<div style="border:1px solid #e4e4e7;border-left:3px solid ' + c + ';border-radius:8px;padding:10px 14px;margin-bottom:8px;">'
                + '<div style="display:flex;justify-content:space-between;gap:10px;flex-wrap:wrap;">'
                + '<span style="font-weight:600;color:#09090b;">' + window.GEO.esc(it.title || '未命名工单') + '</span>'
                + '<span style="font-size:12px;color:#71717a;">' + st + ' · ' + window.GEO.esc(String(it.created_at || '').substring(0, 16)) + '</span></div>'
                + '<div style="color:#71717a;margin-top:4px;">' + window.GEO.esc(String(it.action || '').replace(/\n/g, ' ')) + '</div>'
                + (GEO_PAGE_URL[it.page] ? '<a href="' + GEO_PAGE_URL[it.page] + '" style="display:inline-block;margin-top:6px;font-size:12px;color:#7c3aed;">去处理 →</a>' : '')
                + '</div>';
        }
        box.innerHTML = h;
    }).catch(function () {
        box.innerHTML = '<span style="color:#dc2626;">加载失败</span>';
        if (meta) meta.textContent = '';
    });
}

function createProject() {
    var brand = document.getElementById('fBrand').value.trim();
    if (!brand) { window.GEO.toast('品牌名不能为空', false); return; }
    var alias = document.getElementById('fAlias').value.split(/[,，]/).map(function (x) { return x.trim(); }).filter(function (x) { return x; });
    var body = {
        brandName: brand,
        alias: alias,
        industry: document.getElementById('fIndustry').value.trim(),
        serviceArea: document.getElementById('fArea').value.trim(),
        packageType: document.getElementById('fPkg').value,
        targetModels: ['minimax']
    };
    var sv = document.getElementById('fStore').value;
    if (sv) { body.storeId = Number(sv); }
    window.GEO.post('/merchant/api/geo/projects', body).then(function (res) {
        if (!res || !res.success) { window.GEO.toast((res && res.error) || '创建失败', false); return; }
        window.GEO.toast('已建项目 ' + res.code + '。套餐档位只是服务标记，跑巡检按实际 token 计费');
        localStorage.setItem('geoPid', res.id);
        setTimeout(function () { location.reload(); }, 900);
    });
}

function addCompetitors() {
    var v = document.getElementById('fComp').value.trim();
    var pid = window.GEO.pid;
    if (!v) { window.GEO.toast('请输入竞品名', false); return; }
    if (!pid) { window.GEO.toast('请先建项目', false); return; }
    var names = v.split(/[,，]/).map(function (x) { return x.trim(); }).filter(function (x) { return x; });
    window.GEO.post('/merchant/api/geo/competitors', { projectId: pid, names: names }).then(function (res) {
        if (!res || !res.success) { window.GEO.toast((res && res.error) || '添加失败', false); return; }
        window.GEO.toast('已添加 ' + res.added + ' 个竞品');
        document.getElementById('fComp').value = '';
        loadCompetitors(pid);
    });
}

window.GEO.onReady(function (pid) {
    loadStores();
    loadProjects();
    loadCompetitors(pid);
    loadDiagnose(pid);
    loadIssues(pid);
});
