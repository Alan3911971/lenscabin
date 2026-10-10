/* ===== 创作流水线：真实数据接入（在原看板结构上增量接入，不改动原有布局与已有函数） ===== */
var PL_API = '/merchant/api/ai/pipeline';
var PL_TASKS = [];
var PL_GROUP = 'ALL';
var PL_TASK = null;
var PL_TOPIC = -1;
var PL_STEP = 0;
var PL_FILTER = 'ALL';
var PL_GROUPS = [
    { key: 'ALL',       name: '全部任务', color: '#f97316' },
    { key: 'PENDING',   name: '待生成',   color: '#3b82f6' },
    { key: 'RUNNING',   name: '生成中',   color: '#f59e0b' },
    { key: 'REVIEW',    name: '待审核',   color: '#8b5cf6' },
    { key: 'FAILED',    name: '生成失败', color: '#ef4444' },
    { key: 'COMPLETED', name: '已完成',   color: '#22c55e' }
];
var PL_STEPS = [
    { n: 1, name: '选题',     out: 'step1Output', st: 'step1Status' },
    { n: 2, name: '爆款标题', out: 'step2Output', st: 'step2Status' },
    { n: 3, name: '种草正文', out: 'step3Output', st: 'step3Status' },
    { n: 4, name: '视频脚本', out: 'step4Output', st: 'step4Status' },
    { n: 5, name: '发布建议', out: 'step5Output', st: 'step5Status' }
];
var PL_ST_COLOR = { PENDING: '#d4d4d8', RUNNING: '#f59e0b', REVIEW: '#8b5cf6', APPROVED: '#22c55e', EDITED: '#22c55e', FAILED: '#ef4444' };
var PL_ST_LABEL = { PENDING: '待生成', RUNNING: '生成中', REVIEW: '待审核', APPROVED: '已通过', EDITED: '人工改写', FAILED: '生成失败' };
var PL_PLAT_ICON = { '抖音': '🎵', '快手': '⚡', '小红书': '📕', 'B站': '📺', '视频号': '📹', '头条号': '📰', '微信': '💬', '微博': '🌐', '知乎': '💡', '百家号': '📰' };

function plApi(method, url, body, cb) {
    var opts = { method: method, headers: {}, credentials: 'same-origin' };
    if (body !== null && body !== undefined) {
        opts.headers['Content-Type'] = 'application/json';
        opts.body = JSON.stringify(body);
    }
    fetch(url, opts).then(function (r) { return r.json(); }).then(function (j) {
        if (j && j.success) { if (cb) cb(j.data); }
        else { showToast(((j && j.message) ? j.message : '请求失败')); }
    }).catch(function (e) { showToast('网络错误：' + e.message); });
}
function plEsc(s) {
    return String(s === null || s === undefined ? '' : s)
        .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}
function plOut(t, n) {
    if (!t) return '';
    var v = t['step' + n + 'Output'];
    return (v === null || v === undefined) ? '' : String(v);
}
function plSt(t, n) {
    if (!t) return 'PENDING';
    var v = t['step' + n + 'Status'];
    return (v === null || v === undefined || v === '') ? 'PENDING' : String(v);
}
function plTaskState(t) {
    if (!t) return 'PENDING';
    var s = String(t.status || 'PENDING');
    if (s === 'VIDEO_GENERATING') s = 'RUNNING';
    if (s === 'REVIEW' && t.currentStep === 6) s = 'COMPLETED';
    if (s === 'PUBLISHED') s = 'COMPLETED';
    return s;
}
function plShort(s, n) {
    s = String(s || '').replace(/\s+/g, ' ').trim();
    return s.length > n ? s.substring(0, n) + '…' : s;
}
function plSplitTopics(text) {
    if (!text) return [];
    var lines = String(text).split(/\r?\n/);
    var res = [];
    for (var i = 0; i < lines.length; i++) {
        var line = lines[i].replace(/^\s*[-*·]\s*/, '').trim();
        if (!line) continue;
        if (!/^\s*(\*\*)?\s*(选题|标题)?\s*\d+\s*[.、．:：)]/.test(line)) continue;
        line = line.replace(/^\s*(\*\*)?\s*(选题|标题)?\s*\d+\s*[.、．:：)]\s*/, '').replace(/\*\*/g, '').trim();
        if (line) res.push(line);
    }
    if (res.length === 0 && String(text).trim()) {
        var parts = String(text).split(/\r?\n\s*\r?\n/);
        for (var k = 0; k < parts.length; k++) { if (parts[k].trim()) res.push(parts[k].trim()); }
    }
    return res;
}
function plFmtTime(v) {
    if (!v) return '';
    return String(v).replace('T', ' ').substring(0, 16);
}

/* ---------- 渲染：五列看板 ---------- */
function renderStats() {
    var todo = 0, review = 0;
    for (var i = 0; i < PL_TASKS.length; i++) {
        var s = plTaskState(PL_TASKS[i]);
        if (s === 'PENDING' || s === 'RUNNING' || s === 'FAILED') todo++;
        if (s === 'REVIEW') review++;
    }
    var a = document.getElementById('plStatTodo'), b = document.getElementById('plStatReview');
    if (a) a.textContent = todo;
    if (b) b.textContent = review;
}
function renderGroups() {
    var box = document.getElementById('grpCol');
    if (!box) return;
    var html = '';
    for (var i = 0; i < PL_GROUPS.length; i++) {
        var g = PL_GROUPS[i];
        var cnt = 0;
        for (var j = 0; j < PL_TASKS.length; j++) {
            if (g.key === 'ALL' || plTaskState(PL_TASKS[j]) === g.key) cnt++;
        }
        var active = (PL_GROUP === g.key);
        html += '<div onclick="selectGroup(this);plPickGroup(\'' + g.key + '\')" style="padding:12px;margin-bottom:8px;background:' + (active ? '#fff7ed' : '#fff') + ';border-radius:8px;border-left:3px solid ' + (active ? g.color : '#d4d4d8') + ';cursor:pointer;position:relative;">'
            + '<div style="display:flex;justify-content:space-between;align-items:center;"><div>'
            + '<div style="font-size:13px;font-weight:500;color:#09090b;">' + g.name + '</div>'
            + '<div style="font-size:11px;color:#71717a;margin-top:2px;">' + cnt + ' 个任务</div>'
            + '</div><span class="item-actions" onclick="openItemMenu(event, \'group\')">⋯</span></div></div>';
    }
    box.innerHTML = html;
}
function renderKwds() {
    var box = document.getElementById('kwdCol');
    if (!box) return;
    var list = [];
    for (var i = 0; i < PL_TASKS.length; i++) {
        if (PL_GROUP === 'ALL' || plTaskState(PL_TASKS[i]) === PL_GROUP) list.push(PL_TASKS[i]);
    }
    if (list.length === 0) {
        box.innerHTML = '<div style="padding:20px 8px;text-align:center;color:#a1a1aa;font-size:12px;">该分组下暂无任务<br>点右上角 ✨ 新建</div>';
        return;
    }
    var html = '';
    for (var k = 0; k < list.length; k++) {
        var t = list[k];
        var st = plTaskState(t);
        var col = (PL_GROUPS.filter(function (g) { return g.key === st; })[0] || { color: '#d4d4d8' }).color;
        var sel = (PL_TASK && PL_TASK.taskId === t.taskId);
        html += '<div onclick="selectKeyword(this);plPickTask(\'' + t.taskId + '\')" style="padding:12px;margin-bottom:8px;background:' + (sel ? '#eff6ff' : '#fff') + ';border-radius:8px;border-left:3px solid ' + (sel ? '#3b82f6' : col) + ';cursor:pointer;position:relative;">'
            + '<div style="display:flex;justify-content:space-between;align-items:center;"><div style="min-width:0;">'
            + '<div style="font-size:13px;font-weight:500;color:#09090b;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">' + plEsc(plShort(t.title, 22)) + '</div>'
            + '<div style="font-size:11px;color:#71717a;margin-top:2px;">第 ' + (t.currentStep || 0) + '/5 步 · ' + plFmtTime(t.createdAt) + '</div>'
            + '</div><span class="item-actions" onclick="openItemMenu(event, \'keyword\')">⋯</span></div></div>';
    }
    box.innerHTML = html;
}
function renderTopics() {
    var box = document.getElementById('topicCol');
    if (!box) return;
    if (!PL_TASK) {
        box.innerHTML = '<div style="padding:20px 8px;text-align:center;color:#a1a1aa;font-size:12px;">先在「关键词」列选择一个任务</div>';
        return;
    }
    var topics = plSplitTopics(plOut(PL_TASK, 1));
    if (topics.length === 0) {
        box.innerHTML = '<div style="padding:20px 8px;text-align:center;color:#a1a1aa;font-size:12px;">步骤一（选题）还没有产出<br>点列头 ✨ 生成</div>';
        return;
    }
    var html = '';
    for (var i = 0; i < topics.length; i++) {
        var sel = (PL_TOPIC === i);
        var isCur = (PL_TASK.selectedTopic && PL_TASK.selectedTopic === topics[i]);
        html += '<div onclick="selectTopic(this);plPickTopic(' + i + ')" style="padding:12px;margin-bottom:8px;background:' + (sel ? '#f5f3ff' : '#fff') + ';border-radius:8px;border-left:3px solid ' + (sel ? '#8b5cf6' : (isCur ? '#22c55e' : '#d4d4d8')) + ';cursor:pointer;position:relative;">'
            + '<div style="display:flex;justify-content:space-between;align-items:center;"><div style="min-width:0;">'
            + '<div style="font-size:13px;font-weight:500;color:#09090b;">' + plEsc(plShort(topics[i], 40)) + '</div>'
            + '<div style="font-size:11px;color:#71717a;margin-top:2px;">选题 ' + (i + 1) + (isCur ? ' · 已选定' : ' · 待选定') + '</div>'
            + '</div><span class="item-actions" onclick="openItemMenu(event, \'topic\')">⋯</span></div></div>';
    }
    box.innerHTML = html;
}
function renderContents() {
    var box = document.getElementById('contentCol');
    if (!box) return;
    if (!PL_TASK) {
        box.innerHTML = '<div style="padding:20px 8px;text-align:center;color:#a1a1aa;font-size:12px;">先在「关键词」列选择一个任务</div>';
        return;
    }
    var html = '';
    for (var i = 0; i < PL_STEPS.length; i++) {
        var s = PL_STEPS[i];
        var stt = plSt(PL_TASK, s.n);
        var out = plOut(PL_TASK, s.n);
        var col = PL_ST_COLOR[stt] || '#d4d4d8';
        var sel = (PL_STEP === s.n);
        var words = out.replace(/\s/g, '').length;
        html += '<div onclick="selectContent(this);plPickStep(' + s.n + ')" style="padding:12px;margin-bottom:8px;background:' + (sel ? '#f0fdf4' : '#fff') + ';border-radius:8px;border-left:3px solid ' + col + ';cursor:pointer;position:relative;">'
            + '<div style="display:flex;justify-content:space-between;align-items:center;"><div style="min-width:0;">'
            + '<div style="font-size:13px;font-weight:500;color:#09090b;">步骤' + s.n + ' · ' + s.name + '</div>'
            + '<div style="font-size:11px;color:#71717a;margin-top:4px;">'
            + '<span style="padding:2px 6px;background:' + col + '22;color:' + col + ';border-radius:4px;">' + (PL_ST_LABEL[stt] || stt) + '</span>'
            + '<span style="margin-left:8px;">' + words + ' 字</span>'
            + '</div></div><span class="item-actions" onclick="openItemMenu(event, \'content\')">⋯</span></div></div>';
    }
    var vs = PL_TASK.videoStatus || 'NONE';
    if (vs !== 'NONE') {
        html += '<div style="padding:12px;margin-bottom:8px;background:#fff;border-radius:8px;border-left:3px solid #db2777;">'
            + '<div style="font-size:13px;font-weight:500;color:#09090b;">🎬 成片</div>'
            + '<div style="font-size:11px;color:#71717a;margin-top:4px;">' + plEsc(vs) + (PL_TASK.videoUrl ? ' · <a href="' + plEsc(PL_TASK.videoUrl) + '" target="_blank" style="color:#db2777;">查看</a>' : '') + '</div></div>';
    }
    if (PL_TASK.lastError) {
        html += '<div style="padding:12px;background:#fef2f2;border-radius:8px;border-left:3px solid #ef4444;font-size:12px;color:#b91c1c;">最近失败：' + plEsc(plShort(PL_TASK.lastError, 120)) + (PL_TASK.retryCount ? '（已重试 ' + PL_TASK.retryCount + ' 次）' : '') + '</div>';
    }
    box.innerHTML = html;
}
function renderDetail() {
    var titleEl = document.getElementById('detailTitle');
    var bodyEl = document.getElementById('detailBody');
    var opsEl = document.getElementById('detailOps');
    if (!titleEl || !bodyEl) return;
    if (!PL_TASK) {
        titleEl.textContent = '请从「内容列表」中选择一条内容';
        bodyEl.innerHTML = '<p style="color:#71717a;">在左侧「关键词」列选择任务 →「选题与大纲」列选择选题 →「内容列表」列选择步骤，这里会显示该步骤的完整正文。</p>';
        if (opsEl) opsEl.innerHTML = '';
        return;
    }
    var step = PL_STEPS.filter(function (s) { return s.n === PL_STEP; })[0] || PL_STEPS[0];
    var out = plOut(PL_TASK, step.n);
    var stt = plSt(PL_TASK, step.n);
    titleEl.textContent = '步骤' + step.n + ' · ' + step.name + '｜' + plShort(PL_TASK.title, 24);
    if (!out) {
        bodyEl.innerHTML = '<p style="color:#71717a;">该步骤还没有产出。点下方「✨ 生成这一步」让 AI 生成，或先完成上一步。</p>';
    } else {
        var paras = out.split(/\r?\n/).filter(function (x) { return x.trim(); });
        var h = '';
        for (var i = 0; i < paras.length; i++) {
            var line = plEsc(paras[i]);
            if (/^\s*(\*\*|#|【)/.test(paras[i])) { h += '<p><strong>' + line.replace(/\*\*/g, '') + '</strong></p>'; }
            else { h += '<p>' + line + '</p>'; }
        }
        bodyEl.innerHTML = h;
    }
    if (opsEl) {
        var done = plTaskState(PL_TASK) === 'COMPLETED';
        var opHtml = '';
        opHtml += '<button onclick="plRunStep()" style="padding:7px 12px;background:#faf5ff;color:#7c3aed;border:1px solid #e9d5ff;border-radius:6px;font-size:12px;cursor:pointer;">✨ 生成这一步</button>';
        opHtml += '<button onclick="plRegenerate()" style="padding:7px 12px;background:#fff;color:#d97706;border:1px solid #fcd34d;border-radius:6px;font-size:12px;cursor:pointer;">🔄 重新生成</button>';
        opHtml += '<button onclick="plEditOpen()" style="padding:7px 12px;background:#fff;color:#374151;border:1px solid #e4e4e7;border-radius:6px;font-size:12px;cursor:pointer;">✍️ 人工改写</button>';
        opHtml += '<button onclick="plVideo()" style="padding:7px 12px;background:#fff;color:#db2777;border:1px solid #fbcfe8;border-radius:6px;font-size:12px;cursor:pointer;">🎬 生成/重试成片</button>';
        if (done) {
            opHtml += '<button onclick="plKit()" style="padding:7px 12px;background:#eff6ff;color:#2563eb;border:1px solid #bfdbfe;border-radius:6px;font-size:12px;cursor:pointer;">📦 发布素材包</button>';
        }
        opHtml += '<span style="font-size:12px;color:#71717a;align-self:center;">状态：' + (PL_ST_LABEL[stt] || stt) + '</span>';
        opsEl.innerHTML = opHtml;
    }
}
function renderDraftStats() {
    var all = PL_TASKS.length, review = 0, done = 0, rejected = 0;
    for (var i = 0; i < PL_TASKS.length; i++) {
        var s = plTaskState(PL_TASKS[i]);
        if (s === 'REVIEW') review++;
        else if (s === 'COMPLETED') done++;
        else if (s === 'FAILED') rejected++;
    }
    var set = function (id, v) { var e = document.getElementById(id); if (e) e.textContent = v; };
    set('drStatAll', all); set('drStatReview', review); set('drStatApproved', done); set('drStatRejected', rejected);
}
function renderDrafts() {
    var box = document.getElementById('draftList');
    if (!box) return;
    var list = [];
    for (var i = 0; i < PL_TASKS.length; i++) {
        var s = plTaskState(PL_TASKS[i]);
        if (PL_FILTER === 'ALL') list.push(PL_TASKS[i]);
        else if (PL_FILTER === 'REJECTED' && s === 'FAILED') list.push(PL_TASKS[i]);
        else if (PL_FILTER === s) list.push(PL_TASKS[i]);
    }
    if (list.length === 0) {
        box.innerHTML = '<div style="padding:24px;text-align:center;color:#71717a;font-size:13px;">暂无数据</div>';
        return;
    }
    var html = '';
    for (var k = 0; k < list.length; k++) {
        var t = list[k];
        var s2 = plTaskState(t);
        var label = { PENDING: '待生成', RUNNING: '生成中', REVIEW: '待审核', COMPLETED: '已完成', FAILED: '失败' }[s2] || s2;
        var bg = { PENDING: '#f4f4f5', RUNNING: '#fef3c7', REVIEW: '#fef3c7', COMPLETED: '#dcfce7', FAILED: '#fef2f2' }[s2] || '#f4f4f5';
        var fg = { PENDING: '#52525b', RUNNING: '#d97706', REVIEW: '#d97706', COMPLETED: '#16a34a', FAILED: '#ef4444' }[s2] || '#52525b';
        var last = (k === list.length - 1) ? '' : 'border-bottom:1px solid #e2e8f0;';
        html += '<div style="display:flex;align-items:center;padding:16px 20px;' + last + '">'
            + '<div style="flex:1;min-width:0;">'
            + '<div style="font-size:14px;font-weight:500;color:#09090b;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">' + plEsc(plShort(t.title, 40)) + '</div>'
            + '<div style="font-size:12px;color:#64748b;margin-top:2px;">第 ' + (t.currentStep || 0) + '/5 步 · ' + plFmtTime(t.createdAt) + (t.lastError ? ' · ' + plEsc(plShort(t.lastError, 40)) : '') + '</div>'
            + '</div>'
            + '<span style="font-size:12px;padding:4px 10px;border-radius:6px;background:' + bg + ';color:' + fg + ';font-weight:500;margin-right:12px;">' + label + '</span>'
            + '<button onclick="plOpenTask(\'' + t.taskId + '\')" style="padding:7px 14px;background:#fff;color:#7c3aed;border:1px solid #e9d5ff;border-radius:8px;font-size:13px;cursor:pointer;">去处理</button>'
            + '</div>';
    }
    box.innerHTML = html;
}
function renderAll() {
    renderStats(); renderGroups(); renderKwds(); renderTopics(); renderContents(); renderDetail(); renderDraftStats(); renderDrafts(); renderTopicSelect();
}
function renderTopicSelect() {
    var sel = document.getElementById('contentGenTopic');
    if (!sel) return;
    if (!PL_TASK) { sel.innerHTML = '<option value="">请先选择任务</option>'; return; }
    var topics = plSplitTopics(plOut(PL_TASK, 1));
    if (topics.length === 0) { sel.innerHTML = '<option value="">步骤一尚未产出选题</option>'; return; }
    var h = '';
    for (var i = 0; i < topics.length; i++) {
        var cur = (PL_TASK.selectedTopic === topics[i]) ? '（当前）' : '';
        h += '<option value="' + plEsc(topics[i]) + '">选题' + (i + 1) + '：' + plEsc(plShort(topics[i], 28)) + cur + '</option>';
    }
    sel.innerHTML = h;
}
function renderGroupSelect() {
    var sel = document.getElementById('topicGenGroup');
    if (!sel) return;
    var h = '<option value="">（可选）复用历史任务需求</option>';
    for (var i = 0; i < PL_TASKS.length && i < 30; i++) {
        h += '<option value="' + plEsc(PL_TASKS[i].title) + '">' + plEsc(plShort(PL_TASKS[i].title, 30)) + '</option>';
    }
    sel.innerHTML = h;
}
function loadPipeline() {
    plApi('GET', PL_API + '/list', null, function (data) {
        PL_TASKS = data || [];
        if (!PL_TASK && PL_TASKS.length > 0) PL_TASK = PL_TASKS[0];
        if (PL_TASK) {
            var cur = PL_TASKS.filter(function (t) { return t.taskId === PL_TASK.taskId; })[0];
            PL_TASK = cur || PL_TASKS[0];
        }
        if (PL_STEP === 0 && PL_TASK) {
            PL_STEP = Math.min(5, Math.max(1, (PL_TASK.currentStep || 0) === 0 ? 1 : PL_TASK.currentStep));
        }
        renderAll(); renderGroupSelect();
    });
}
function loadPlatforms() {
    plApi('GET', PL_API + '/publish-config', null, function (data) {
        var accs = (data && data.accounts) ? data.accounts : {};
        var names = Object.keys(accs);
        var t = document.getElementById('platTitle');
        var box = document.getElementById('platGrid');
        if (t) t.textContent = '已绑定平台（' + names.length + '）';
        if (!box) return;
        if (names.length === 0) {
            box.innerHTML = '<div style="padding:24px;text-align:center;color:#71717a;font-size:13px;grid-column:1/-1;">还没有配置任何发布账号。到「发布配置」里填写平台账号 ID 后这里会显示。</div>';
            return;
        }
        var h = '';
        for (var i = 0; i < names.length; i++) {
            var nm = names[i];
            h += '<div style="padding:16px;background:#fff;border:1px solid #e4e4e7;border-radius:12px;text-align:center;">'
                + '<div style="font-size:26px;margin-bottom:8px;">' + (PL_PLAT_ICON[nm] || '📣') + '</div>'
                + '<div style="font-size:14px;font-weight:600;color:#09090b;">' + plEsc(nm) + '</div>'
                + '<div style="font-size:12px;color:#16a34a;margin-top:4px;">✓ 已配置</div>'
                + '</div>';
        }
        box.innerHTML = h;
    });
}
function plPickGroup(key) { PL_GROUP = key; renderGroups(); renderKwds(); }
function plPickTask(taskId) {
    PL_TASK = PL_TASKS.filter(function (t) { return t.taskId === taskId; })[0] || null;
    if (PL_TASK) PL_STEP = Math.min(5, Math.max(1, (PL_TASK.currentStep || 0) === 0 ? 1 : PL_TASK.currentStep));
    PL_TOPIC = -1;
    renderKwds(); renderTopics(); renderContents(); renderDetail(); renderTopicSelect();
}
function plPickTopic(idx) {
    PL_TOPIC = idx;
    renderTopics();
    var topics = plSplitTopics(plOut(PL_TASK, 1));
    if (!PL_TASK || !topics[idx]) return;
    var val = topics[idx];
    plApi('POST', PL_API + '/' + PL_TASK.taskId + '/select', { selectedTopic: val }, function () {
        showToast('已选定选题：' + plShort(val, 20));
        loadPipeline();
    });
}
function plPickStep(n) { PL_STEP = n; renderContents(); renderDetail(); }
function plOpenTask(taskId) {
    switchTab('pipeline');
    PL_GROUP = 'ALL';
    plPickTask(taskId);
}
function plRunStep() {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    showToast('生成中，请稍候…');
    plApi('POST', PL_API + '/' + PL_TASK.taskId + '/next', null, function () { showToast('该步骤已生成'); loadPipeline(); });
}
function plRegenerate() {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    if (!confirm('重新生成会覆盖步骤' + PL_STEP + '的现有内容，继续？')) return;
    showToast('重新生成中…');
    plApi('POST', PL_API + '/' + PL_TASK.taskId + '/regenerate', { step: PL_STEP }, function () { showToast('已重新生成'); loadPipeline(); });
}
function plEditOpen() {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    var ti = document.getElementById('editTitle'), tb = document.getElementById('editBody');
    if (ti) ti.value = PL_TASK.title || '';
    if (tb) tb.value = plOut(PL_TASK, PL_STEP);
    openContentEditModal();
}
function plVideo() {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    showToast('已提交成片生成，约需数分钟');
    plApi('POST', PL_API + '/' + PL_TASK.taskId + '/video-retry', null, function () { showToast('成片任务已提交'); loadPipeline(); });
}
function plKit() {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    plApi('GET', PL_API + '/' + PL_TASK.taskId + '/publish-kit', null, function (kit) {
        var txt = kit.copyText || (kit.title + '\n\n' + kit.content);
        var ta = document.createElement('textarea');
        ta.value = txt; document.body.appendChild(ta); ta.select();
        try { document.execCommand('copy'); } catch (e) {}
        document.body.removeChild(ta);
        showToast('发布素材包已复制到剪贴板（标题+正文+话题+视频链接）');
    });
}
function filterDrafts(f) {
    PL_FILTER = f;
    var map = { ALL: 'drChipAll', REVIEW: 'drChipReview', COMPLETED: 'drChipApproved', REJECTED: 'drChipRejected' };
    for (var k in map) {
        var el = document.getElementById(map[k]);
        if (!el) continue;
        if (k === f) { el.style.background = '#f4f4f5'; el.style.color = '#52525b'; el.style.border = '1px solid transparent'; }
        else { el.style.background = '#fff'; el.style.color = '#71717a'; el.style.border = '1px solid #e4e4e7'; }
    }
    renderDrafts();
}
