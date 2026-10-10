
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

function plApi(method, url, body, cb, errCb) {
    var opts = { method: method, headers: {}, credentials: 'same-origin' };
    if (body !== null && body !== undefined) {
        opts.headers['Content-Type'] = 'application/json';
        opts.body = JSON.stringify(body);
    }
    fetch(url, opts).then(function (r) {
        /* 会话失效时后端会把接口请求重定向到 /merchant/login 并返回登录页 HTML，
           直接 r.json() 会抛 "Unexpected token '<', "<!DOCTYPE"... is not valid JSON"。
           这里先识别重定向/非 JSON 响应，给出可读提示并引导重新登录。 */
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
        else { showToast(((j && j.message) ? j.message : '请求失败')); if (errCb) errCb(j); }
    }).catch(function (e) { showToast('网络错误：' + e.message); if (errCb) errCb(null); });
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
            + '</div><span class="item-actions" onclick="openItemMenu(event, \'keyword\', \'' + t.taskId + '\')">⋯</span></div></div>';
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
    var canSel = plCanSelectTopic();
    if (!canSel) {
        html += '<div style="padding:8px 10px;margin-bottom:8px;background:#fffbeb;border:1px solid #fde68a;border-radius:8px;font-size:11px;color:#92400e;">'
            + '该任务已过了选题阶段（第 ' + (PL_TASK.currentStep || 0) + '/5 步），不能再改选题；如需换一批选题，用「🔄 重跑步骤1」重新生成。</div>';
    }
    for (var i = 0; i < topics.length; i++) {
        var sel = (PL_TOPIC === i);
        var isCur = (PL_TASK.selectedTopic && PL_TASK.selectedTopic === topics[i]);
        html += '<div onclick="selectTopic(this);plPickTopic(' + i + ')" title="' + (canSel ? '点击选定这个选题' : '该任务已过了选题阶段，不能改选') + '" style="padding:12px;margin-bottom:8px;background:' + (sel ? '#f5f3ff' : '#fff') + ';border-radius:8px;border-left:3px solid ' + (sel ? '#8b5cf6' : (isCur ? '#22c55e' : '#d4d4d8')) + ';cursor:pointer;position:relative;' + (canSel ? '' : 'opacity:.62;') + '">'
            + '<div style="display:flex;justify-content:space-between;align-items:center;"><div style="min-width:0;">'
            + '<div style="font-size:13px;font-weight:500;color:#09090b;">' + plEsc(plShort(topics[i], 40)) + '</div>'
            + '<div style="font-size:11px;color:#71717a;margin-top:2px;">选题 ' + (i + 1) + (isCur ? ' · 已选定' : ' · 待选定') + '</div>'
            + '</div><span class="item-actions" onclick="openItemMenu(event, \'topic\', ' + i + ')">⋯</span></div></div>';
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
            + '</div></div><span class="item-actions" onclick="openItemMenu(event, \'content\', ' + s.n + ')">⋯</span></div></div>';
    }
    var vs = PL_TASK.videoStatus || 'NONE';
    if (vs !== 'NONE') {
        html += '<div style="padding:12px;margin-bottom:8px;background:#fff;border-radius:8px;border-left:3px solid #db2777;">'
            + '<div style="font-size:13px;font-weight:500;color:#09090b;">🎬 成片</div>'
            + '<div style="font-size:11px;color:#71717a;margin-top:4px;">' + plEsc(vs) + (PL_TASK.videoUrl ? ' · <a href="' + plEsc(PL_TASK.videoUrl) + '" target="_blank" style="color:#db2777;">查看</a>' : '') + '</div></div>';
    }
    if (plIsStuck(PL_TASK)) {
        var fs = plFailedStep(PL_TASK);
        html += '<div style="padding:12px;background:#fef2f2;border-radius:8px;border-left:3px solid #ef4444;font-size:12px;color:#b91c1c;">最近失败：' + (PL_TASK.lastError ? plEsc(plShort(PL_TASK.lastError, 120)) : '任务卡在步骤' + fs + '，状态 ' + plEsc(PL_TASK.status || 'FAILED')) + (PL_TASK.retryCount ? '（已重试 ' + PL_TASK.retryCount + ' 次）' : '') + '</div>'
            + '<div style="margin-top:8px;"><span onclick="plRerun(' + fs + ')" style="display:inline-block;font-size:12px;padding:5px 12px;background:#ef4444;color:#fff;border-radius:6px;cursor:pointer;">🔄 重跑步骤' + fs + '</span></div>';
    }
    box.innerHTML = html;
}
function renderDetail() {
    var titleEl = document.getElementById('detailTitle');
    var bodyEl = document.getElementById('detailBody');
    var opsEl = document.getElementById('detailOps');
    var procEl = document.getElementById('detailProc');
    var genEl = document.getElementById('detailGen');
    var tuneEl = document.getElementById('detailTune');
    if (!titleEl || !bodyEl) return;
    if (!PL_TASK) {
        titleEl.textContent = '请从「内容列表」中选择一条内容';
        bodyEl.innerHTML = '<p style="color:#71717a;">在左侧「关键词」列选择任务 →「选题与大纲」列选择选题 →「内容列表」列选择步骤，这里会显示该步骤的完整正文。</p>';
        if (opsEl) opsEl.innerHTML = '';
        if (procEl) procEl.innerHTML = '';
        if (genEl) genEl.innerHTML = '';
        if (tuneEl) tuneEl.innerHTML = '';
        return;
    }
    if (procEl) procEl.innerHTML = plProcessBar(PL_TASK);
    var step = PL_STEPS.filter(function (s) { return s.n === PL_STEP; })[0] || PL_STEPS[0];
    var out = plOut(PL_TASK, step.n);
    var stt = plSt(PL_TASK, step.n);
    titleEl.textContent = '步骤' + step.n + ' · ' + step.name + '｜' + plShort(PL_TASK.title, 24);
    if (!out) {
        bodyEl.innerHTML = plVideoBox(PL_TASK) + '<p style="color:#71717a;">该步骤还没有产出。点下方「✨ 生成这一步」让 AI 生成，或先完成上一步。</p>';
    } else {
        var paras = out.split(/\r?\n/).filter(function (x) { return x.trim(); });
        var h = '';
        for (var i = 0; i < paras.length; i++) {
            var line = plEsc(paras[i]);
            if (/^\s*(\*\*|#|【)/.test(paras[i])) { h += '<p><strong>' + line.replace(/\*\*/g, '') + '</strong></p>'; }
            else { h += '<p>' + line + '</p>'; }
        }
        bodyEl.innerHTML = plVideoBox(PL_TASK) + h;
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
    var pubEl = document.getElementById('detailPub');
    if (pubEl) pubEl.innerHTML = plPublishBox(PL_TASK);
    if (tuneEl) tuneEl.innerHTML = plTuneBox(PL_TASK);
    if (genEl) genEl.innerHTML = plGenProcess(PL_TASK);
}

/* 二次调整：内容详情里的输入窗口，可直接改文字保存，也可写指令让 AI 按指令重写（增量新增） */
var PL_TUNE_QUICK = [
    '语气更口语化，像朋友聊天一样',
    '更专业权威，增加验光/镜片行业术语',
    '精简篇幅，控制在300字以内',
    '增加产品卖点与门店地理位置',
    '换个角度重新切入，避免和上次雷同',
    '结尾加强互动引导和提问',
    '去掉夸张表述，更真实克制'
];
function plTuneBox(t) {
    if (!t) return '';
    var step = PL_STEPS.filter(function (s) { return s.n === PL_STEP; })[0] || PL_STEPS[0];
    var out = plOut(t, step.n);
    var h = '<div style="padding:12px;background:#fffbeb;border:1px solid #fde68a;border-radius:10px;">';
    h += '<div onclick="plTuneToggle()" style="display:flex;align-items:center;gap:8px;cursor:pointer;">';
    h += '<span style="font-size:13px;font-weight:600;color:#92400e;">🛠 二次调整（步骤' + step.n + ' · ' + step.name + '）</span>';
    h += '<span style="font-size:11px;color:#a16207;">直接改文字保存，或写指令让 AI 按你的要求重写</span>';
    h += '<span id="tuneArrow" style="margin-left:auto;font-size:11px;color:#a16207;">收起 ▲</span>';
    h += '</div>';
    h += '<div id="tunePanel">';
    h += '<div style="margin-top:10px;display:flex;gap:6px;flex-wrap:wrap;">';
    for (var i = 0; i < PL_TUNE_QUICK.length; i++) {
        h += '<span onclick="plTuneQuick(' + i + ')" style="cursor:pointer;font-size:11px;padding:4px 8px;border-radius:6px;background:#fff;border:1px solid #fcd34d;color:#92400e;">' + plEsc(PL_TUNE_QUICK[i]) + '</span>';
    }
    h += '</div>';
    h += '<textarea id="tuneIns" rows="2" placeholder="写你的调整要求，例如：语气更口语化，去掉促销味，重点讲验光专业性" style="width:100%;margin-top:8px;padding:8px;border:1px solid #fcd34d;border-radius:6px;font-size:12px;font-family:inherit;resize:vertical;"></textarea>';
    h += '<div style="margin-top:8px;display:flex;align-items:center;gap:8px;">';
    h += '<span style="font-size:11px;color:#a16207;">当前内容（可直接修改后保存，改完状态变「人工改写」）</span>';
    h += '<span onclick="plTuneReset()" style="margin-left:auto;cursor:pointer;font-size:11px;color:#92400e;text-decoration:underline;">↩ 还原为 AI 原文</span>';
    h += '</div>';
    h += '<textarea id="tuneDoc" rows="9" style="width:100%;margin-top:6px;padding:10px;border:1px solid #fcd34d;border-radius:6px;font-size:13px;line-height:1.7;font-family:inherit;resize:vertical;">' + plEsc(out) + '</textarea>';
    h += '<div style="margin-top:8px;display:flex;gap:8px;flex-wrap:wrap;align-items:center;">';
    h += '<button onclick="plTuneSave()" style="padding:7px 12px;background:#fff;color:#374151;border:1px solid #e4e4e7;border-radius:6px;font-size:12px;cursor:pointer;">💾 保存我的修改</button>';
    h += '<button onclick="plTuneRegen()" style="padding:7px 12px;background:#d97706;color:#fff;border:none;border-radius:6px;font-size:12px;cursor:pointer;">🔄 按指令重新生成</button>';
    h += '<span style="font-size:11px;color:#a16207;">按指令重跑会覆盖本步内容并清空后续步骤</span>';
    h += '</div>';
    h += '</div></div>';
    return h;
}
function plTuneToggle() {
    var p = document.getElementById('tunePanel'), a = document.getElementById('tuneArrow');
    if (!p) return;
    var hide = (p.style.display === 'none');
    p.style.display = hide ? '' : 'none';
    if (a) a.textContent = hide ? '收起 ▲' : '展开 ▼';
}
function plTuneQuick(i) {
    var el = document.getElementById('tuneIns');
    if (!el) return;
    var txt = PL_TUNE_QUICK[i] || '';
    el.value = el.value ? (el.value.replace(/[；;]\s*$/, '') + '；' + txt) : txt;
    el.focus();
}
function plTuneReset() {
    var el = document.getElementById('tuneDoc');
    if (el && PL_TASK) el.value = plOut(PL_TASK, PL_STEP);
    showToast('已还原为 AI 原文（未保存）');
}
function plTuneSave() {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    var el = document.getElementById('tuneDoc');
    var v = el ? el.value : '';
    if (!v.trim()) { showToast('内容不能为空'); return; }
    if (v === plOut(PL_TASK, PL_STEP)) { showToast('内容没有改动'); return; }
    showToast('保存中…');
    plApi('POST', PL_API + '/' + PL_TASK.taskId + '/step/' + PL_STEP + '/edit', { content: v }, function () {
        showToast('已保存，该步骤状态改为「人工改写」');
        loadPipeline();
    });
}
function plTuneRegen() {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    var el = document.getElementById('tuneIns');
    var v = el ? el.value.trim() : '';
    if (!v) { showToast('请先填写调整要求；不写指令请点上方「🔄 重新生成」'); return; }
    if (!confirm('将按你的调整要求重新生成步骤' + PL_STEP + '，该步及后续步骤内容会被覆盖，继续？')) return;
    showToast('正在按调整要求重新生成…');
    plApi('POST', PL_API + '/' + PL_TASK.taskId + '/regenerate', { step: PL_STEP, instruction: v }, function () {
        showToast('已按调整要求重新生成');
        if (el) el.value = '';
        loadPipeline();
    });
}


function plProcessBar(t) {
    if (!t) return '';
    var h = '<div style="display:flex;gap:6px;flex-wrap:wrap;align-items:center;">';
    h += '<span style="font-size:12px;color:#71717a;margin-right:2px;">操作过程</span>';
    for (var i = 0; i < PL_STEPS.length; i++) {
        var s = PL_STEPS[i];
        var stt = plSt(t, s.n);
        var col = PL_ST_COLOR[stt] || '#d4d4d8';
        var sel = (PL_STEP === s.n);
        h += '<span onclick="plPickStep(' + s.n + ')" title="点击切换到步骤' + s.n + '"'
           + ' style="cursor:pointer;font-size:11px;padding:4px 8px;border-radius:6px;'
           + 'background:' + col + (sel ? '33' : '18') + ';color:' + col + ';'
           + 'border:1px solid ' + col + (sel ? 'aa' : '55') + ';'
           + (sel ? 'font-weight:600;' : '') + '">'
           + (i + 1) + '. ' + s.name + ' · ' + (PL_ST_LABEL[stt] || stt) + '</span>';
        if (i < PL_STEPS.length - 1) {
            h += '<span style="color:#d4d4d8;font-size:11px;">›</span>';
        }
    }
    var vs = t.videoStatus || '';
    if (vs && vs !== 'NONE') {
        h += '<span style="font-size:11px;padding:4px 8px;border-radius:6px;background:#fce7f3;color:#db2777;border:1px solid #fbcfe8;">🎬 成片 · ' + plEsc(vs) + '</span>';
    }
    h += '</div>';
    return h;
}


function plGenProcess(t) {
    if (!t) return '';
    var fs = plFailedStep(t);
    var h = '<div style="margin-top:16px;padding:12px;background:#fafafa;border:1px solid #e4e4e7;border-radius:10px;">';
    h += '<div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;margin-bottom:10px;">'
       + '<span style="font-size:13px;font-weight:600;color:#09090b;">🧭 生成过程</span>'
       + '<span style="font-size:11px;color:#71717a;">' + plEsc(t.taskId || '')
       + ' · 创建 ' + plFmtTime(t.createdAt) + ' · 更新 ' + plFmtTime(t.updatedAt) + '</span></div>';
    h += '<div style="border-left:2px solid #e4e4e7;padding-left:14px;">';
    for (var i = 0; i < PL_STEPS.length; i++) {
        var s = PL_STEPS[i];
        var stt = plSt(t, s.n);
        var out = plOut(t, s.n);
        var inp = t['step' + s.n + 'Input'] || '';
        var note = t['step' + s.n + 'ReviewNote'] || '';
        var col = PL_ST_COLOR[stt] || '#d4d4d8';
        var words = out ? out.replace(/\s/g, '').length : 0;
        var gid = 'genOut' + s.n, iid = 'genIn' + s.n;
        h += '<div style="position:relative;margin-bottom:10px;">'
           + '<span style="position:absolute;left:-19px;top:6px;width:8px;height:8px;border-radius:50%;background:' + col + ';"></span>'
           + '<div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap;">'
           + '<span style="font-size:12px;font-weight:500;color:#09090b;">步骤' + s.n + ' · ' + s.name + '</span>'
           + '<span style="font-size:11px;padding:2px 6px;background:' + col + '22;color:' + col + ';border-radius:4px;">' + (PL_ST_LABEL[stt] || stt) + '</span>'
           + '<span style="font-size:11px;color:#a1a1aa;">' + words + ' 字</span>'
           + (out ? '<span onclick="plToggleGen(\'' + gid + '\')" style="font-size:11px;color:#2563eb;cursor:pointer;">查看产出</span>' : '')
           + (inp ? '<span onclick="plToggleGen(\'' + iid + '\')" style="font-size:11px;color:#7c3aed;cursor:pointer;">查看指令</span>' : '')
           + (note ? '<span style="font-size:11px;color:#d97706;">审核备注：' + plEsc(plShort(note, 40)) + '</span>' : '')
           + ((stt === 'FAILED' || (t.status === 'FAILED' && s.n === fs)) ? '<span onclick="plRerun(' + s.n + ')" style="font-size:11px;padding:2px 8px;background:#ef4444;color:#fff;border-radius:4px;cursor:pointer;">🔄 重跑这一步</span>' : '')
           + '</div>';
        if (out) {
            h += '<div id="' + gid + '" style="display:none;margin-top:6px;padding:8px;background:#fff;border:1px solid #e4e4e7;border-radius:6px;font-size:12px;line-height:1.7;color:#374151;white-space:pre-wrap;max-height:240px;overflow-y:auto;">' + plEsc(out) + '</div>';
        }
        if (inp) {
            h += '<div id="' + iid + '" style="display:none;margin-top:6px;padding:8px;background:#faf5ff;border:1px solid #e9d5ff;border-radius:6px;font-size:11px;line-height:1.6;color:#4c1d95;white-space:pre-wrap;max-height:240px;overflow-y:auto;">' + plEsc(inp) + '</div>';
        }
        h += '</div>';
    }
    var vs = t.videoStatus || '';
    if (vs && vs !== 'NONE') {
        var vcol = (vs === 'SUCCESS') ? '#22c55e' : ((vs === 'FAILED') ? '#ef4444' : '#f59e0b');
        h += '<div style="position:relative;margin-bottom:10px;">'
           + '<span style="position:absolute;left:-19px;top:6px;width:8px;height:8px;border-radius:50%;background:' + vcol + ';"></span>'
           + '<div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap;">'
           + '<span style="font-size:12px;font-weight:500;color:#09090b;">🎬 成片生成</span>'
           + '<span style="font-size:11px;padding:2px 6px;background:' + vcol + '22;color:' + vcol + ';border-radius:4px;">' + plEsc(vs) + '</span>'
           + (t.videoTaskId ? '<span style="font-size:11px;color:#a1a1aa;">任务号 ' + plEsc(String(t.videoTaskId)) + '</span>' : '')
           + (t.videoUrl ? '<a href="' + plEsc(t.videoUrl) + '" target="_blank" style="font-size:11px;color:#db2777;">播放 / 下载</a>' : '')
           + '</div></div>';
    }
    if (plIsStuck(t)) {
        h += '<div style="position:relative;margin-bottom:10px;">'
           + '<span style="position:absolute;left:-19px;top:6px;width:8px;height:8px;border-radius:50%;background:#ef4444;"></span>'
           + '<div style="font-size:12px;color:#b91c1c;">最近失败：' + (t.lastError ? plEsc(plShort(t.lastError, 160)) : '任务卡在步骤' + fs + '（' + (PL_STEPS[fs - 1] ? PL_STEPS[fs - 1].name : '') + '），状态 ' + plEsc(t.status || 'FAILED'))
           + (t.retryCount ? '（已重试 ' + t.retryCount + ' 次）' : '') + '</div>'
           + '<div style="margin-top:6px;"><span onclick="plRerun(' + fs + ')" style="display:inline-block;font-size:12px;padding:5px 12px;background:#ef4444;color:#fff;border-radius:6px;cursor:pointer;">🔄 重跑步骤' + fs + '</span>'
           + '<span style="margin-left:8px;font-size:11px;color:#a16207;">重跑会覆盖该步内容并清空后续步骤</span></div></div>';
    }
    var ps = t.publishStatus || '';
    if (ps && ps !== 'DRAFT' && ps !== 'REVIEW') {
        h += '<div style="position:relative;">'
           + '<span style="position:absolute;left:-19px;top:6px;width:8px;height:8px;border-radius:50%;background:#2563eb;"></span>'
           + '<div style="font-size:12px;color:#1e40af;">发布：' + plEsc(ps)
           + (t.publishPlatforms ? ' · ' + plEsc(t.publishPlatforms) : '') + '</div></div>';
    }
    h += '</div></div>';
    return h;
}


function plToggleGen(id) {
    var el = document.getElementById(id);
    if (!el) return;
    el.style.display = (el.style.display === 'block') ? 'none' : 'block';
}

/* 是否处于"卡住/失败"状态：任务 STATUS=FAILED、任一步骤 FAILED、或有 lastError 都算。
   老任务的失败只写了 status=FAILED（步骤状态仍 PENDING、lastError 为空），只看单一条件会漏判。 */
function plIsStuck(t) {
    if (!t) return false;
    if (t.lastError) return true;
    if (t.status === 'FAILED') return true;
    for (var i = 0; i < PL_STEPS.length; i++) {
        if (plSt(t, PL_STEPS[i].n) === 'FAILED') return true;
    }
    return false;
}
/* 该重跑哪一步：优先第一个 FAILED 的步骤 → 第一个 PENDING 的步骤 → currentStep+1 */
function plFailedStep(t) {
    if (!t) return 0;
    var i, s;
    for (i = 0; i < PL_STEPS.length; i++) {
        if (plSt(t, PL_STEPS[i].n) === 'FAILED') return PL_STEPS[i].n;
    }
    for (i = 0; i < PL_STEPS.length; i++) {
        s = plSt(t, PL_STEPS[i].n);
        if (s === 'PENDING') return PL_STEPS[i].n;
    }
    return (t.currentStep || 0) + 1;
}

/* 一键重跑失败步骤：复用后端 regenerate（会清空该步及后续步骤后重新生成） */
var PL_RERUNNING = false;
function plRerun(step) {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    if (PL_RERUNNING) { showToast('正在重跑中，请稍候…'); return; }
    var s = (step === undefined || step === null || !step) ? ((PL_TASK.currentStep || 0) + 1) : step;
    if (s < 1 || s > 5) { showToast('没有可重跑的步骤'); return; }
    var name = (PL_STEPS[s - 1] && PL_STEPS[s - 1].name) ? PL_STEPS[s - 1].name : ('步骤' + s);
    if (PL_TASK.status === 'RUNNING') { showToast('任务正在执行中，请稍候'); return; }
    PL_RERUNNING = true;
    showToast('正在重跑步骤' + s + '（' + name + '）…');
    plApi('POST', PL_API + '/' + PL_TASK.taskId + '/regenerate', { step: s }, function () {
        PL_RERUNNING = false;
        showToast('步骤' + s + '（' + name + '）已重新生成');
        loadPipeline();
    }, function () {
        PL_RERUNNING = false;
    });
}

/* 成片预览：内容详情里直接播放审核（增量新增，不改动原有逻辑） */
function plVideoBox(t) {
    if (!t || !t.videoUrl) return '';
    var vs = t.videoStatus || '';
    var h = '<div style="margin-bottom:14px;padding:12px;background:#fff;border:1px solid #fce7f3;border-radius:10px;">';
    h += '<div style="display:flex;align-items:center;gap:8px;margin-bottom:8px;flex-wrap:wrap;">'
       + '<span style="font-size:13px;font-weight:600;color:#09090b;">🎬 成片预览（播放审核）</span>'
       + '<span style="font-size:11px;padding:2px 6px;background:#fce7f3;color:#db2777;border-radius:4px;">' + plEsc(vs) + '</span>'
       + '</div>';
    h += '<video src="' + plEsc(t.videoUrl) + '" controls preload="metadata" playsinline style="width:100%;max-height:320px;background:#000;border-radius:8px;display:block;"></video>';
    h += '<div style="display:flex;gap:10px;align-items:center;margin-top:8px;flex-wrap:wrap;">'
       + '<a href="' + plEsc(t.videoUrl) + '" target="_blank" style="font-size:12px;color:#db2777;">新窗口打开</a>'
       + '<a href="' + plEsc(t.videoUrl) + '" download style="font-size:12px;color:#2563eb;">下载视频</a>'
       + '<span style="font-size:11px;color:#a1a1aa;word-break:break-all;">' + plEsc(t.videoUrl) + '</span>'
       + '</div></div>';
    return h;
}

/* 发布结果展示：审核通过后到底发到哪了、成功没成功 */
function plPublishBox(t) {
    if (!t) return '';
    var ps = t.publishStatus || '';
    if (!ps || ps === 'DRAFT' || ps === 'REVIEW') return '';
    var items = [];
    try { items = t.publishResult ? JSON.parse(t.publishResult) : []; } catch (e) { items = []; }
    var noPlat = (ps === 'NO_PLATFORM');
    var h = '<div style="padding:10px 12px;background:' + (noPlat ? '#fffbeb' : '#f8fafc') + ';border:1px solid ' + (noPlat ? '#fde68a' : '#e2e8f0') + ';border-radius:8px;font-size:12px;">';
    h += '<div style="font-weight:600;color:#0f172a;margin-bottom:6px;">发布结果</div>';
    if (noPlat) {
        h += '<div style="color:#b45309;">该门店还没有绑定发布平台账号，本次只完成审核，未产生发布。请到「AI 发布配置」绑定平台账号后再审核，或用「📦 发布素材包」复制人工发。</div>';
    } else if (!items.length) {
        h += '<div style="color:#71717a;">目标平台：' + plEsc(t.publishPlatforms || '') + '｜状态：' + plEsc(ps) + '</div>';
    } else {
        for (var i = 0; i < items.length; i++) {
            var st = String(items[i].status || '');
            var ok = (st === 'SUCCESS' || st === 'PUBLISHED');
            var color = ok ? '#16a34a' : (st === 'MANUAL' ? '#b45309' : '#dc2626');
            h += '<div style="display:flex;gap:8px;padding:3px 0;border-top:' + (i ? '1px dashed #e2e8f0' : 'none') + ';">'
                + '<span style="flex:0 0 76px;color:#0f172a;">' + plEsc(String(items[i].platform || '')) + '</span>'
                + '<span style="flex:0 0 64px;color:' + color + ';font-weight:600;">' + plEsc(plPubLabel(st)) + '</span>'
                + '<span style="flex:1;color:#71717a;">' + plEsc(plShort(String(items[i].message || ''), 90)) + '</span></div>';
        }
    }
    h += '</div>';
    return h;
}
function plPubLabel(st) {
    if (st === 'SUCCESS' || st === 'PUBLISHED') return '已发布';
    if (st === 'MANUAL') return '待人工发';
    if (st === 'FAILED') return '发布失败';
    return st || '待发布';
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
            var list = plAccListOf(accs[nm]);
            var sub = list.length ? (list.length + ' 个账号' + (list[0].name ? '：' + list[0].name + (list.length > 1 ? ' 等' : '') : '')) : '未配置';
            h += '<div style="padding:16px;background:#fff;border:1px solid #e4e4e7;border-radius:12px;text-align:center;">'
                + '<div style="font-size:26px;margin-bottom:8px;">' + (PL_PLAT_ICON[nm] || '📣') + '</div>'
                + '<div style="font-size:14px;font-weight:600;color:#09090b;">' + plEsc(nm) + '</div>'
                + '<div style="font-size:12px;color:' + (list.length ? '#16a34a' : '#71717a') + ';margin-top:4px;">' + (list.length ? '✓ ' : '') + plEsc(sub) + '</div>'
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
/* 只有「步骤1 + 待审核」阶段才能选/改选题——后端 selectTopic 就是这个条件，
   已完成任务点选题以前会打到后端抛异常再兜成 500，这里前端先拦住。 */
function plCanSelectTopic() {
    return !!PL_TASK && (PL_TASK.currentStep || 0) === 1 && PL_TASK.status === 'REVIEW';
}
function plPickTopic(idx) {
    PL_TOPIC = idx;
    renderTopics();
    var topics = plSplitTopics(plOut(PL_TASK, 1));
    if (!PL_TASK || !topics[idx]) return;
    if (!plCanSelectTopic()) {
        showToast('该任务已过了选题阶段（第 ' + (PL_TASK.currentStep || 0) + '/5 步），如需换选题请重跑步骤1');
        return;
    }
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



function openModal(id) { document.getElementById(id).style.display = 'flex'; }
function closeModal(id) { document.getElementById(id).style.display = 'none'; }
function openPlatformModal() { document.getElementById('platformModal').style.display = 'flex'; }
function switchTab(tab) {
    ['workbench', 'platform', 'pipeline', 'drafts'].forEach(function(t) {
        var el = document.getElementById('tab-' + t);
        var btn = document.getElementById('tabbtn-' + t);
        if (el) el.style.display = (t === tab) ? 'block' : 'none';
        if (btn) {
            if (t === tab) {
                btn.style.background = '#fce7f3';
                btn.style.color = '#db2777';
                btn.style.fontWeight = '700';
            } else {
                btn.style.background = 'transparent';
                btn.style.color = '#71717a';
                btn.style.fontWeight = '600';
            }
        }
    });
    try { history.replaceState(null, '', '?tab=' + tab); } catch (e) {}
    if (tab === 'workbench' && typeof loadRealtime === 'function') loadRealtime();
    if ((tab === 'pipeline' || tab === 'drafts') && typeof loadPipeline === 'function') loadPipeline();
    if (tab === 'platform' && typeof loadPlatforms === 'function') loadPlatforms();
}
(function() {
    var t = new URLSearchParams(location.search).get('tab');
    if (!t || ['workbench', 'platform', 'pipeline', 'drafts'].indexOf(t) < 0) t = 'workbench';
    switchTab(t);
})();
function openGroupAddModal() { document.getElementById('groupAddModal').style.display = 'flex'; }
function openKeywordAddModal() { document.getElementById('keywordAddModal').style.display = 'flex'; }
function openGroupAiModal() { document.getElementById('groupAiModal').style.display = 'flex'; }
function openKwdCombineModal() { document.getElementById('kwdCombineModal').style.display = 'flex'; }
function openKwdAiModal() { document.getElementById('kwdAiModal').style.display = 'flex'; }

function showPlusMenu(e, items, handlers) {
    e.stopPropagation();
    let menu = document.createElement('div');
    menu.className = 'dropdown-menu';
    menu.style.position = 'fixed';
    items.forEach((item, i) => {
        let d = document.createElement('div');
        d.innerText = item;
        d.onclick = () => { menu.remove(); handlers[i](); };
        menu.appendChild(d);
    });
    document.body.appendChild(menu);
    menu.style.left = Math.min(e.clientX - 40, window.innerWidth - 150) + 'px';
    menu.style.top = (e.clientY + 14) + 'px';
    menu.style.display = 'block';
    setTimeout(() => document.addEventListener('click', () => menu.remove(), { once:true }), 200);
}
function openGroupAddMenu(e) {
    showPlusMenu(e, ['✍️ 手动添加', '🤖 AI生成'], [openGroupAddModal, openGroupAiModal]);
}
function openKeywordAddMenu(e) {
    showPlusMenu(e, ['✍️ 手动添加', '🔗 组合拓词', '🤖 AI生成'], [openKeywordAddModal, openKwdCombineModal, openKwdAiModal]);
}

/* ===== 组合拓词规则 ===== */
function addKwdRule() {
    let box = document.getElementById('kwdRuleBox');
    let rule = document.createElement('div');
    rule.className = 'kwd-rule';
    rule.style.cssText = 'border:1px solid #e4e4e7;border-radius:8px;padding:12px;margin-bottom:10px;position:relative;background:#fafafa;';
    rule.innerHTML = `
        <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">
            <span style="font-size:12px;font-weight:600;color:#09090b;">组合规则 ${box.children.length + 1}</span>
            <button onclick="this.parentElement.parentElement.remove()" style="background:none;border:none;color:#ef4444;font-size:12px;cursor:pointer;">删除规则</button>
        </div>
        <div style="font-size:11px;color:#71717a;margin-bottom:4px;">A 词库（品类）</div>
        <div style="display:flex;gap:6px;flex-wrap:wrap;margin-bottom:8px;">
            <span class="kwd-chip" data-v="近视镜">近视镜</span>
            <span class="kwd-chip" data-v="太阳镜">太阳镜</span>
            <span class="kwd-chip" data-v="儿童镜">儿童镜</span>
            <span class="kwd-chip" data-v="老花镜">老花镜</span>
            <span class="kwd-chip" data-v="隐形眼镜">隐形眼镜</span>
        </div>
        <div style="font-size:11px;color:#71717a;margin-bottom:4px;">B 词库（意图）</div>
        <div style="display:flex;gap:6px;flex-wrap:wrap;margin-bottom:8px;">
            <span class="kwd-chip" data-v="怎么选">怎么选</span>
            <span class="kwd-chip" data-v="什么牌子好">什么牌子好</span>
            <span class="kwd-chip" data-v="推荐">推荐</span>
            <span class="kwd-chip" data-v="测评">测评</span>
            <span class="kwd-chip" data-v="多少钱">多少钱</span>
        </div>
        <div style="font-size:11px;color:#71717a;margin-bottom:4px;">C 词库（修饰）</div>
        <div style="display:flex;gap:6px;flex-wrap:wrap;">
            <span class="kwd-chip" data-v="2026">2026</span>
            <span class="kwd-chip" data-v="新款">新款</span>
            <span class="kwd-chip" data-v="性价比">性价比</span>
            <span class="kwd-chip" data-v="防蓝光">防蓝光</span>
            <span class="kwd-chip" data-v="高清">高清</span>
        </div>`;
    box.appendChild(rule);
    rule.querySelectorAll('.kwd-chip').forEach(ch => {
        ch.style.cssText = 'padding:4px 10px;border:1px solid #e4e4e7;border-radius:6px;font-size:12px;cursor:pointer;color:#374151;';
        ch.onclick = function() {
            let sel = this.style.borderColor === 'rgb(124, 58, 237)' || this.style.border === '1px solid #7c3aed';
            if(sel) { this.style.border = '1px solid #e4e4e7'; this.style.background = '#fff'; this.style.color = '#374151'; }
            else { this.style.border = '1px solid #7c3aed'; this.style.background = '#faf5ff'; this.style.color = '#7c3aed'; }
        };
    });
}
function genKwdCombine() {
    let selected = [];
    document.querySelectorAll('.kwd-rule').forEach(rule => {
        let groups = [];
        ['A 词库', 'B 词库', 'C 词库'].forEach(label => {
            let chips = [];
            let header = Array.from(rule.children).find(d => d.innerText.includes(label));
            let list = header.nextElementSibling;
            list.querySelectorAll('.kwd-chip').forEach(ch => {
                if(ch.style.borderColor === 'rgb(124, 58, 237)' || ch.style.border === '1px solid #7c3aed') chips.push(ch.innerText);
            });
            groups.push(chips);
        });
        let a = groups[0], b = groups[1], c = groups[2];
        if(!a.length) a = ['近视镜']; if(!b.length) b = ['怎么选']; if(!c.length) c = [''];
        a.forEach(x => b.forEach(y => c.forEach(z => {
            selected.push((x + y + z).trim());
        })));
    });
    if(!selected.length) { showToast('组合拓词依赖关键词表，本轮未接入'); selected = ['近视镜怎么选2026', '太阳镜推荐新款']; }
    let uniq = Array.from(new Set(selected)).slice(0, 8);
    let col = document.getElementById('kwdCol');
    let added = 0;
    uniq.forEach(kw => { if(!document.body.innerText.includes(kw)) { appendKwdCard(kw, 0); added++; } });
    showToast('组合拓词依赖关键词表，本轮未接入');
    closeModal('kwdCombineModal');
}
function appendKwdCard(name, count) {
    let col = document.getElementById('kwdCol');
    let d = document.createElement('div');
    d.onclick = function() { selectKeyword(d); };
    d.style.cssText = 'padding:12px;margin-bottom:8px;background:#fff;border-radius:8px;border-left:3px solid #d4d4d8;cursor:pointer;position:relative;';
    d.innerHTML = '<div style="display:flex;justify-content:space-between;align-items:center;"><div><div style="font-size:13px;font-weight:500;color:#09090b;">' + name + '</div><div style="font-size:11px;color:#71717a;margin-top:2px;">' + count + ' 篇内容</div></div><span class="item-actions" onclick="openItemMenu(event,\'keyword\')">⋯</span></div>';
    col.appendChild(d);
}
function appendGroupCard(name, count) {
    let col = document.getElementById('grpCol');
    let d = document.createElement('div');
    d.onclick = function() { selectGroup(d); };
    d.style.cssText = 'padding:12px;margin-bottom:8px;background:#fff;border-radius:8px;border-left:3px solid #d4d4d8;cursor:pointer;position:relative;';
    d.innerHTML = '<div style="display:flex;justify-content:space-between;align-items:center;"><div><div style="font-size:13px;font-weight:500;color:#09090b;">' + name + '</div><div style="font-size:11px;color:#71717a;margin-top:2px;">' + count + ' 个关键词</div></div><span class="item-actions" onclick="openItemMenu(event,\'group\')">⋯</span></div>';
    col.appendChild(d);
}
/* ===== AI 智能生成 ===== */
function groupAiGen() {
    let btn = document.getElementById('groupAiGenBtn');
    btn.innerText = 'AI 生成中…'; btn.disabled = true;
    setTimeout(() => {
        let box = document.getElementById('groupAiResult');
        box.style.display = 'block';
        box.innerHTML = '<div style="font-size:12px;font-weight:600;color:#09090b;margin-bottom:8px;">🤖 AI 已生成 4 个分组建议：</div>'
            + ['近视镜', '太阳镜', '儿童镜', '老花镜'].map((g, i) =>
                '<div style="padding:8px 12px;margin-bottom:6px;background:#faf5ff;border:1px solid #e9d5ff;border-radius:8px;font-size:13px;color:#374151;">' + (i+1) + '. ' + g + ' <span style="font-size:11px;color:#71717a;">（预计 15-20 个关键词）</span></div>').join('');
        btn.innerText = '🤖 AI 生成'; btn.disabled = false;
    }, 900);
}
function groupAiAdd() {
    appendGroupCard('老花镜', 0);
    showToast('AI 生成分组依赖关键词表，本轮未接入');
    closeModal('groupAiModal');
}
function kwdAiGen() {
    let btn = document.getElementById('kwdAiGenBtn');
    btn.innerText = 'AI 生成中…'; btn.disabled = true;
    setTimeout(() => {
        let box = document.getElementById('kwdAiResult');
        box.style.display = 'block';
        box.innerHTML = '<div style="font-size:12px;font-weight:600;color:#09090b;margin-bottom:8px;">🤖 AI 已生成 5 个关键词：</div>'
            + ['近视镜品牌排行榜', '近视镜镜片厚度对比', '高度近视配镜注意事项', '防蓝光镜片真的有用吗', '儿童近视防控镜片推荐'].map((k, i) =>
                '<div style="padding:8px 12px;margin-bottom:6px;background:#eff6ff;border:1px solid #bfdbfe;border-radius:8px;font-size:13px;color:#374151;">' + (i+1) + '. ' + k + '</div>').join('');
        btn.innerText = '🤖 AI 生成'; btn.disabled = false;
    }, 900);
}
function kwdAiAdd() {
    appendKwdCard('近视镜品牌排行榜', 0);
    appendKwdCard('高度近视配镜注意事项', 0);
    showToast('AI 生成关键词依赖关键词表，本轮未接入');
    closeModal('kwdAiModal');
}
function selectContentType(el, type) {
    el.parentElement.querySelectorAll('div').forEach(i => {
        i.style.border = '1px solid #e4e4e7';
        i.style.background = '#fff';
    });
    el.style.border = '1px solid #7c3aed';
    el.style.background = '#faf5ff';
}
function openItemMenu(e, type, id) {
    e.stopPropagation();
    let menu = document.createElement('div');
    menu.className = 'dropdown-menu';
    let items = [];
    if(type === 'group') {
        /* 分组列是任务状态筛选（前端常量，无后端对象），没有可真实执行的动作：
           按"不留假按钮"原则，直接不弹菜单，不再显示「尚未接入后端」的占位项。 */
        return;
    } else if(type === 'keyword') {
        items = ['删除任务'];
    } else if(type === 'topic') {
        items = ['编辑大纲', '删除选题'];
    } else if(type === 'content') {
        items = ['编辑内容', '删除内容'];
    }
    if(items.length === 0) return;
    items.forEach(item => {
        let d = document.createElement('div');
        d.innerText = item;
        d.onclick = () => {
            menu.remove();
            if(item === '删除任务') { openDeleteConfirm('任务', '删除后该任务不再展示（数据保留可恢复），确定删除吗？', 'task', id); }
            else if(item === '编辑大纲') { plPickStep(1); openContentEditModal(); }
            else if(item === '编辑内容') { plPickStep(id); openContentEditModal(); }
            else if(item === '删除选题') { openDeleteConfirm('选题', '该选题会从候选列表移除；若它正是已选定的选题，选定状态会一并取消。确定删除吗？', 'topic', id); }
            else if(item === '删除内容') { openDeleteConfirm('内容', '将清空步骤' + id + '及其后所有步骤的产出（之后可重新生成），确定删除吗？', 'content', id); }
            else { showToast(item + '：该操作尚未接入后端'); }
        };
        menu.appendChild(d);
    });
    document.body.appendChild(menu);
    menu.style.left = (e.clientX - 100) + 'px';
    menu.style.top = (e.clientY + 10) + 'px';
    menu.style.display = 'block';
    setTimeout(() => document.addEventListener('click', () => menu.remove(), { once:true }), 200);
}
function selectGroup(el) {
    if(!el || !el.style) return;
    document.querySelectorAll('[onclick*="selectGroup"]').forEach(i => {
        if(i.style) i.style.borderLeft = '3px solid #d4d4d8';
    });
    el.style.borderLeft = '3px solid #f97316';
}
function selectKeyword(el) {
    if(!el || !el.style) return;
    document.querySelectorAll('[onclick*="selectKeyword"]').forEach(i => {
        if(i.style) i.style.borderLeft = '3px solid #d4d4d8';
    });
    el.style.borderLeft = '3px solid #3b82f6';
}
function selectTopic(el) {
    if(!el || !el.style) return;
    document.querySelectorAll('[onclick*="selectTopic"]').forEach(i => {
        if(i.style) i.style.borderLeft = '3px solid #d4d4d8';
    });
    el.style.borderLeft = '3px solid #8b5cf6';
}
function selectContent(el) {
    if(!el || !el.style) return;
    document.querySelectorAll('[onclick*="selectContent"]').forEach(i => {
        if(i.style) i.style.borderLeft = '3px solid #d4d4d8';
    });
    el.style.borderLeft = '3px solid #22c55e';
}
/* ===== 新增交互函数 ===== */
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
function openFullscreen(el) {
    let col = el.parentElement.parentElement.parentElement;
    let title = col.querySelector('span').innerText || '列';
    let html = col.innerHTML;
    let modal = document.getElementById('fullscreenModal');
    document.getElementById('fullscreenTitle').innerText = title + ' - 全屏查看';
    document.getElementById('fullscreenBody').innerHTML = html;
    modal.style.display = 'flex';
}
var DEL_TARGET = null;
function openDeleteConfirm(name, msg, kind, id) {
    document.getElementById('deleteConfirmTitle').innerText = '删除' + name;
    document.getElementById('deleteConfirmMsg').innerText = msg;
    DEL_TARGET = kind ? { kind: kind, id: id } : null;
    document.getElementById('deleteConfirmModal').style.display = 'flex';
}
function confirmDeleteAction() {
    closeModal('deleteConfirmModal');
    if (!DEL_TARGET) { showToast('该删除项尚未接入后端'); return; }
    if (DEL_TARGET.kind === 'task') {
        if (!DEL_TARGET.id) { showToast('未取到任务标识，无法删除'); return; }
        var delId = DEL_TARGET.id;
        plApi('DELETE', PL_API + '/' + delId, null, function () {
            showToast('已删除');
            if (PL_TASK && PL_TASK.taskId === delId) PL_TASK = null;
            DEL_TARGET = null;
            loadPipeline();
        });
        return;
    }
    if (DEL_TARGET.kind === 'topic') {
        if (!PL_TASK) { showToast('请先选择一个任务'); return; }
        var ts = plSplitTopics(plOut(PL_TASK, 1));
        var tv = ts[DEL_TARGET.id];
        if (!tv) { showToast('未取到该选题'); return; }
        if (!plCanSelectTopic()) { showToast('当前不在选题选择阶段，不能删除选题'); return; }
        plApi('POST', PL_API + '/' + PL_TASK.taskId + '/topic/remove', { topic: tv }, function () {
            showToast('选题已删除');
            DEL_TARGET = null;
            loadPipeline();
        });
        return;
    }
    if (DEL_TARGET.kind === 'content') {
        if (!PL_TASK) { showToast('请先选择一个任务'); return; }
        var st = DEL_TARGET.id;
        plApi('DELETE', PL_API + '/' + PL_TASK.taskId + '/step/' + st, null, function () {
            showToast('步骤' + st + '及后续内容已清空');
            DEL_TARGET = null;
            loadPipeline();
        });
        return;
    }
    showToast('该删除项尚未接入后端');
}
function openTopicGenModal() { document.getElementById('topicGenModal').style.display = 'flex'; }
function openContentGenModal() { document.getElementById('contentGenModal').style.display = 'flex'; }
function openContentEditModal() { document.getElementById('contentEditModal').style.display = 'flex'; }
function topicGenSubmit() {
    var input = document.getElementById('topicGenInput');
    var sel = document.getElementById('topicGenGroup');
    var title = (input && input.value.trim()) ? input.value.trim() : ((sel && sel.value) ? sel.value : '');
    if (!title) { showToast('请填写需求描述，或选择一个历史任务来复用'); return; }
    closeModal('topicGenModal');
    showToast('已创建任务，正在生成步骤一（选题）…');
    plApi('POST', PL_API + '/create', { title: title, mode: 'STEP_REVIEW' }, function (p) {
        plApi('POST', PL_API + '/' + p.taskId + '/start', null, function () {
            PL_GROUP = 'ALL'; PL_TASK = null; PL_STEP = 0;
            loadPipeline();
            showToast('步骤一已生成，请在「选题与大纲」列查看');
        });
    });
}
function contentGenSubmit() {
    if (!PL_TASK) { showToast('请先在「关键词」列选择一个任务'); closeModal('contentGenModal'); return; }
    var sel = document.getElementById('contentGenTopic');
    var topic = sel ? sel.value : '';
    closeModal('contentGenModal');
    var go = function () {
        showToast('正在生成下一步…');
        plApi('POST', PL_API + '/' + PL_TASK.taskId + '/next', null, function () {
            loadPipeline();
            showToast('已生成，请在「内容列表」列查看');
        });
    };
    if (topic) { plApi('POST', PL_API + '/' + PL_TASK.taskId + '/select', { selectedTopic: topic }, go); }
    else { go(); }
}
function contentEditSave() {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    var tb = document.getElementById('editBody');
    var content = tb ? tb.value : '';
    if (!content.trim()) { showToast('正文不能为空'); return; }
    closeModal('contentEditModal');
    plApi('POST', PL_API + '/' + PL_TASK.taskId + '/step/' + PL_STEP + '/edit', { content: content }, function () {
        showToast('已保存（步骤' + PL_STEP + ' 标记为人工改写）');
        loadPipeline();
    });
}
function genMedia(type) {
    var box = document.getElementById('mediaResult');
    var content = document.getElementById('mediaResultContent');
    if (!PL_TASK) { showToast('请先在左侧选择一个任务'); return; }
    if (type === 'video') {
        plVideo();
        if (box && content) {
            content.innerHTML = '<div style="font-size:13px;color:#09090b;font-weight:600;margin-bottom:8px;">成片生成已提交</div>'
                + '<div style="font-size:11px;color:#71717a;">当前状态：' + plEsc(PL_TASK.videoStatus || '排队中') + '</div>';
            box.style.display = 'block';
        }
        return;
    }
    if (box && content) {
        content.innerHTML = '<div style="font-size:13px;color:#09090b;font-weight:600;margin-bottom:8px;">AI 配图</div>'
            + '<div style="font-size:12px;color:#b45309;">配图生成服务尚未接入。当前真实链路产出的是「种草正文 + 视频脚本 + 成片」，接好后这里直接出图，不会用假图占位。</div>';
        box.style.display = 'block';
    }
    showToast('AI 配图能力尚未接入');
}
function optimizeContent() {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    if (!confirm('将用 AI 重新生成步骤3（种草正文），现有正文会被覆盖，继续？')) return;
    showToast('正在重新生成正文…');
    plApi('POST', PL_API + '/' + PL_TASK.taskId + '/regenerate', { step: 3 }, function () {
        loadPipeline();
        showToast('正文已重新生成');
    });
}
/* ===== 审核通过并发布：一平台可绑多账号，默认全选，可临时取消 ===== */
function plAccListOf(v) {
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
function plPublishConfirm(map) {
    var box = document.getElementById('pubSelList');
    var tip = document.getElementById('pubSelTip');
    var keys = Object.keys(map || {});
    var h = '';
    for (var i = 0; i < keys.length; i++) {
        var p = keys[i];
        var accs = plAccListOf(map[p]);
        if (!accs.length) continue;
        h += '<div style="border:1px solid #e4e4e7;border-radius:10px;padding:12px;margin-bottom:10px;">'
            + '<div style="font-size:13px;font-weight:600;color:#09090b;margin-bottom:6px;">' + (PL_PLAT_ICON[p] || '📣') + ' ' + plEsc(p) + '</div>';
        for (var k = 0; k < accs.length; k++) {
            var label = accs[k].name ? (accs[k].name + '（' + plShort(accs[k].id, 10) + '）') : plShort(accs[k].id, 18);
            h += '<label style="display:flex;align-items:center;gap:8px;padding:5px 0;font-size:13px;color:#374151;cursor:pointer;">'
                + '<input type="checkbox" class="pubSelBox" data-p="' + plEsc(p) + '" data-id="' + plEsc(accs[k].id) + '" checked onchange="plPublishCount()">'
                + '<span>' + plEsc(label) + '</span></label>';
        }
        h += '</div>';
    }
    if (box) box.innerHTML = h || '<div style="font-size:13px;color:#71717a;">没有已绑定账号</div>';
    if (tip) tip.textContent = '默认全选，取消勾选的账号本次不发布。发布后可在「分发」页看每个账号的结果。';
    plPublishCount();
    openModal('publishSelectModal');
}
function plPublishCount() {
    var els = document.querySelectorAll('.pubSelBox');
    var n = 0;
    for (var i = 0; i < els.length; i++) { if (els[i].checked) n++; }
    var el = document.getElementById('pubSelCount');
    if (el) el.textContent = '已选 ' + n + ' 个账号';
}
function plPublishDo() {
    var els = document.querySelectorAll('.pubSelBox');
    var accounts = {};
    var platforms = [];
    for (var i = 0; i < els.length; i++) {
        if (!els[i].checked) continue;
        var p = els[i].getAttribute('data-p');
        var id = els[i].getAttribute('data-id');
        if (!accounts[p]) { accounts[p] = []; platforms.push(p); }
        accounts[p].push(id);
    }
    if (platforms.length === 0) { showToast('至少选择一个账号'); return; }
    closeModal('publishSelectModal');
    plPublishSend({ platforms: platforms, accounts: accounts });
}
function plPublishSend(body) {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    var tid = PL_TASK.taskId;
    showToast('审核通过，正在发布…');
    plApi('POST', PL_API + '/' + tid + '/publish', body, function () {
        PL_TASK = null;
        loadPipeline();
        showToast('已发布，请在详情区下方查看各平台结果');
    });
}

function auditContent(action) {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    var tid = PL_TASK.taskId;
    if (action === 'approve') {
        if (plTaskState(PL_TASK) === 'COMPLETED') {
            plApi('GET', PL_API + '/publish-config', null, function (cfg) {
                var map = (cfg && cfg.accounts) ? cfg.accounts : {};
                var keys = Object.keys(map);
                var has = false;
                for (var i = 0; i < keys.length; i++) { if (plAccListOf(map[keys[i]]).length) { has = true; break; } }
                if (!has) {
                    if (!confirm('该门店还没有绑定发布平台账号。\n审核通过后将无法自动发布，只能用「📦 发布素材包」复制人工发。\n仍需继续吗？')) return;
                    plPublishSend({});
                    return;
                }
                plPublishConfirm(map);
            });
            return;
        }
        plApi('POST', PL_API + '/' + tid + '/approve', {}, function (p) {
            showToast('当前步骤已通过');
            var nxt = Math.min(5, (p.currentStep || 0) + 1);
            var noOut = !plOut(p, nxt);
            if ((p.status === 'PENDING' || p.status === 'REVIEW') && noOut) {
                plApi('POST', PL_API + '/' + tid + '/next', null, function () { loadPipeline(); });
            } else {
                loadPipeline();
            }
        });
    } else {
        var note = prompt('驳回原因（可留空）', '');
        if (note === null) return;
        plApi('POST', PL_API + '/' + tid + '/reject', { reviewNote: note }, function () {
            showToast('已驳回，该步骤退回待生成');
            loadPipeline();
        });
    }
}
addKwdRule();

// ===== AI 数字员工中心：组织架构图（总指挥带领全部 AGENT）=====
var WECHAT_LOGO = "data:image/png;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjL/wAARCAKKA2IDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD3+iiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACis3VNe07R0zeXKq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ix/5B9t/1yX+QqxVex/5B9t/1yX+QqxX30PhR9lH4UFFFFUUFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAeL+K/wDkadR/66/0FY9bHiv/AJGnUf8Arr/QVj18LiP40/V/mfIV/wCLL1YUlLSViZBS0lLQAlFFLQAlLSUUALRRRQAlLSU+ONpZEjQZZ2Cge5pjPYfB1r9k8LWSkYaRTKffccj9MVu1FbQLbWsUCfdiRUH0AxWLr3i2w0QNGW8+77Qoen+8e386+3UoYailN2SR9YnChSXO7JI25p4reFpppFjjUZZ3OAK4PXviD9630cexuXH/AKCD/M/lXJ6z4g1DXJt11LiMHKQpwi/h3Puayq8HF5vOfu0dF36/8A8fE5nKfu0tF36kk08tzM008jySOcs7nJNR0UV4zberPLbuFFFFIQUUUUAFFFFABRS0lABRRS0AJRRRQB6x4BvftXhpYScvbSNH+B+Yfzx+FdTXl/w71H7PrMtkzYS5T5f95eR+m6vUK+xy2r7XDR7rT7v+AfUYCr7ShHy0EopaK7zsCkpaKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigDkfiHeeR4fS2B+a4lAI/2V5P67a8srrfiDqH2rXltVbKWse0/7x5P6Y/KuTr4/M6vtMTK3TT7v+CfMZhU9pXfloJRS0V55xCUUtFAHvFj/wAg+2/65L/IVYqvY/8AIPtv+uS/yFWK++h8KPso/CgoooqigooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigDxfxX/yNOo/9df6CsetjxX/yNOo/9df6CsevhcR/Gn6v8z5Cv/Fl6sKSlorEyEoopaAEopaKAEopaKACiiigBK0tBa3j12zlu5FjgikEjs3+zz/TFZ1FVCXLJS7FRlyyUux2Wv8Aj25vd1vpga2g6GU/6xvp/d/nXGkliSTknkk0UVrXxFSvLmqO5pWrzrS5pu4UlLRWBiFJS0lABRS0lABRS0UAJRS0lABRS0lABRRS0AJRS0UATWd1JY3sN1EcSQuHX8DXudndR31nDdQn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4sP7Nw/b8Web/wDCtLv/AKCEH/fBo/4Vpd/9BCD/AL4NekUUf2Thf5fxYf2bh+34s83/AOFaXf8A0EIP++DR/wAK0u/+ghB/3wa9Ioo/snC/y/iw/s3D9vxZ5v8A8K0u/wDoIQf98GpE+GcxP7zVEUf7MJP9RXolFNZVhf5fxYLLsP8Ay/izirf4baehBuL24l9kAQf1ras/CWh2JDR2EbuP4psv/Pituit6eCw9P4YI2hhKEPhihFVUUKoAUcAAcCloorqOgKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKAP/2Q==";
var QQ_LOGO = "data:image/png;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjL/wAARCAMfA1wDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD3+iiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKKKKAK/wBq/wBj9aPtX+x+tVqKALP/AB8/7O38aPsv+3+lFr/H+FWKAK/2X/b/AEo+1f7H61YrOoAs/av9j9aP+Pn/AGdv41Wqza/x/hQAfZf9v9KPsv8At/pViigCv9q/2P1o+1f7H61WooAs/wDHz/s7fxo+y/7f6UWv8f4VYoAr/Zf9v9KPtX+x+tWKzqALP2r/AGP1o/4+f9nb+NVqs2v8f4UAH2X/AG/0o+y/7f6VYooAr/av9j9aPtX+x+tVqKALP/Hz/s7fxo+y/wC3+lFr/H+FWKAK/wBl/wBv9KPtX+x+tWKzqALP2r/Y/Wj/AI+f9nb+NVqs2v8AH+FAB9l/2/0o+y/7f6VYooAr/av9j9aPtX+x+tVqKALP/Hz/ALO38aPsv+3+lFr/AB/hVigCv9l/2/0o+1f7H61YrOoAs/av9j9aP+Pn/Z2/jVarNr/H+FAB9l/2/wBKPsv+3+lWKKAK/wBq/wBj9aPtX+x+tVqKALP/AB8/7O38aPsv+3+lFr/H+FWKAK/2X/b/AEo+1f7H61YrOoAs/av9j9aP+Pn/AGdv41Wqza/x/hQAfZf9v9KPsv8At/pViigCv9q/2P1o+1f7H61WooAs/wDHz/s7fxo+y/7f6UWv8f4VYoAr/Zf9v9KPtX+x+tWKzqALP2r/AGP1o/4+f9nb+NVqs2v8f4UAH2X/AG/0o+y/7f6VYooAr/av9j9aPtX+x+tVqKALP/Hz/s7fxo+y/wC3+lFr/H+FWKAK/wBl/wBv9KPtX+x+tWKzqALP2r/Y/Wj/AI+f9nb+NVqs2v8AH+FAB9l/2/0o+y/7f6VYooAr/av9j9aPtX+x+tVqKALP/Hz/ALO38aPsv+3+lFr/AB/hVigCv9l/2/0o+1f7H61YrOoAs/av9j9aP+Pn/Z2/jVarNr/H+FAB9l/2/wBKPsv+3+lWKKAK/wBq/wBj9aPtX+x+tVqKALP/AB8/7O38aPsv+3+lFr/H+FWKAK/2X/b/AEo+1f7H61YrOoAs/av9j9aP+Pn/AGdv41Wqza/x/hQAfZf9v9KPsv8At/pViigCv9q/2P1o+1f7H61WooAs/wDHz/s7fxo+y/7f6UWv8f4VYoAr/Zf9v9KPtX+x+tWKzqALP2r/AGP1o/4+f9nb+NVqs2v8f4UAH2X/AG/0o+y/7f6VYooAr/av9j9aPtX+x+tVqKALP/Hz/s7fxo+y/wC3+lFr/H+FWKAK/wBl/wBv9KPtX+x+tWKzqALP2r/Y/Wj7V/sfrVaigAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8f4VYqvdfwfjQBYorOooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6rNr/AB/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8f4VYqvdfwfjQBYorOooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6rNr/AB/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8f4VYqteMFCliAOeTQBZormb/wATaLpkbvd6lbRhOo8wE/lXH3/xq8JWaZinluGzgqi4oA9Forxu5/aPsllkW30iR0H3GZ8ZrCb9o7V9x26Vbbe2SaAPoq1/j/CrFfK198fPFNzcF4Vt4Y+yBM4qt/wvPxd/z0g/79igD6yrOr5e/wCF5+Lv+ekH/fsVq2P7Q3iOCNhdWttcMTw2MY/KgD6Mqza/x/hXgFh+0fdB2+3aRGy4+Xy2xW9p/wC0DoV+yrfWk1qc4yOQBQB7TRXA6b8S/Cmqttg1WNWzgCT5c11ENzBcIGhmjkVuhVgc0AS0Vo0UAV7X+P8ACrFV7r+D8arUAaNZ1FaNAGdVm1/j/CrFV7r+D8aALFFZ1FABRWjRQBXtf4/wqxVe6/g/Gq1AGjWdRWjQBnVZtf4/wqxVe6/g/GgCxRWdRQAUVo0UAV7X+P8ACrFV7r+D8arUAaNZ1FaNAGdVm1/j/CrFV7r+D8aALFFZ1FABRWjRQBXtf4/wqxVe6/g/Gq1AGjWdRWjQBnVZtf4/wqxVe6/g/GgCxRWdRQAUVo0UAV7X+P8ACrFV7r+D8arUAaNZ1FaNAGdRWjRQAUVX+1f7H60fav8AY/WgAuv4PxqtVn/j5/2dv40fZf8Ab/SgCtWjVf7L/t/pR9q/2P1oAsVXuv4Pxo+1f7H60f8AHz/s7fxoArUVZ+y/7f6UfZf9v9KALFFV/tX+x+tH2r/Y/WgAuv4PxqtVn/j5/wBnb+NH2X/b/SgCtWjVf7L/ALf6Ufav9j9aALFV7r+D8aPtX+x+tH/Hz/s7fxoArUVZ+y/7f6UfZf8Ab/SgCxRVf7V/sfrR9q/2P1oALr+D8arVZ/4+f9nb+NH2X/b/AEoArVo1X+y/7f6Ufav9j9aALFV7r+D8aPtX+x+tH/Hz/s7fxoArUVZ+y/7f6UfZf9v9KALFFV/tX+x+tH2r/Y/WgAuv4PxqtVn/AI+f9nb+NH2X/b/SgCtWjVf7L/t/pR9q/wBj9aALFV7r+D8aPtX+x+tH/Hz/ALO38aAK1FWfsv8At/pR9l/2/wBKALFFV/tX+x+tH2r/AGP1oALr+D8arVZ/4+f9nb+NZWuaxpXhyzN1qd8kEY6A9T9BQBcqDW/FGjeHrZ59RvoYgv8ADuBY/hXgPjL453V2JLPw+hgjyR556sPavIb/AFS+1OZpr26lmdjkl2zQB9A67+0VZQiSPR9PaVwSFklPH1xXkniD4neKPELt9o1CSOI9I4zgAVx1FAEst1POxaaaRyepZiaioooAKKKKACiiigAooooAKKKKAFBKnIJB9q1LHxJrOnOrWuo3EZXgYc8VlUUAev8Ahf4965pflwatGt7AvBY8P+deueGPjJ4Y8RMsLTGzuGOBHL3/ABr5EpVZkYMpIYcgjtQB96XDrIsbIwZTnBByDUFfInhv4neI/DkyeXePPAOsUpyMV754K+K+heKIUiurhbG+PBjk6E+xoA7+tGqq26uoZZAVIyCB1p32r/Y/WgCxVe6/g/Gj7V/sfrR/x8/7O38aAK1FWfsv+3+lH2X/AG/0oAsUVX+1f7H60fav9j9aAC6/g/Gq1Wf+Pn/Z2/jR9l/2/wBKAK1aNV/sv+3+lH2r/Y/WgCxVe6/g/Gj7V/sfrR/x8/7O38aAK1FWfsv+3+lH2X/b/SgCxRVf7V/sfrR9q/2P1oALr+D8arVZ/wCPn/Z2/jR9l/2/0oArVo1X+y/7f6Ufav8AY/WgCxVe6/g/Gj7V/sfrR/x8/wCzt/GgCtRVn7L/ALf6UfZf9v8ASgCxRVf7V/sfrR9q/wBj9aAC6/g/Gq1Wf+Pn/Z2/jR9l/wBv9KAK1aNV/sv+3+lH2r/Y/WgCxVe6/g/Gj7V/sfrR/wAfP+zt/GgCtRVn7L/t/pR9l/2/0oAsUVX+1f7H60fav9j9aAC6/g/Gq1Wf+Pn/AGdv40fZf9v9KAK1aNV/sv8At/pR9q/2P1oAsUVX+1f7H60fav8AY/WgCtRRRQBZtf4/wqxVe1/j/CrFABWdWjWdQAVZtf4/wqtVm1/j/CgCxRRRQBnUUUUAWbX+P8KsVXtf4/wqxQAVnVo1nUAFWbX+P8KrVZtf4/woAsUUUUAZ1FFFAFm1/j/CrFV7X+P8KsUAFZ1aNZ1ABVm1/j/Cq1WbX+P8KALFFFFAGdRRRQBZtf4/wqxVe1/j/CrFABWdWjWdQAVZtf4/wqtVm1/j/CgCxRRRQBnUhIUEkgAdSajubmGzt3uLiVY4kGWdjgAV4B8Tfi9LeSvpXh6cpbjiSder+woA7nxz8Y9O8MwTWelut1qJ4BHKpXznr3iXVfEd49zqV3JKWOQpPA+grKd2kcu7FmJySTyabQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUquyMGRirDoQcEUlFAHrfw8+NGoeH5YrHWXa60/ON55ZK+gtG1zTtfsVu9OuUmjYZODyv1r4irofCvjLVfCV+s9jOwi3AyRE/KwoA+zas2v8AH+FcX4M8eaV4xsla1lC3SqPMhbqD7V2lr/H+FAFiiiigDOooooAs2v8AH+FWKr2v8f4VYoAKzq0azqACrNr/AB/hVarNr/H+FAFiiiigDOooooAs2v8AH+FWKr2v8f4VYoAKzq0azqACrNr/AB/hVarNr/H+FAFiiiigDOooooAs2v8AH+FWKr2v8f4VYoAKzq0azqACrNr/AB/hVarNr/H+FAFiiiigDOooooAs2v8AH+FWKr2v8f4VYoAKzq0azqACiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWqK6uYbO2kuLiRY4oxuZmPAFSMwVSzEAAZJNfPPxa+KLak82gaQ5Fsp2zSj+I+lAFD4rfFafxNdSaVpUjR6ZGcMynBkP+FeT0UUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAaeg69f8Ah3VYtQ0+Zo5Yzng8MPQ19XeBviHY+N9KiZWWO/jGJoSec+or4+rT0HXLzw9q0N/ZSsjxsCQp+8PSgD7borm/Bni+x8X6NHd2rjzVAEsfdTXSUAaNFFFAFe6/g/Gq1Wbr+D8arUAFaNZ1aNABVe6/g/GrFV7r+D8aAK1FFFAGjRRRQBXuv4PxqtVm6/g/Gq1ABWjWdWjQAVXuv4PxqxVe6/g/GgCtRRRQBo0UUUAV7r+D8arVZuv4PxqtQAVo1nVo0AFV7r+D8asVXuv4PxoArUUUUAaNFFFAFe6/g/Gq1Wbr+D8arUAFaNZ1aNABRRRQBX+1f7H60fav9j9arUUAWf8Aj5/2dv40fZf9v9KLX+P8KsUAV/sv+3+lH2r/AGP1qxWdQBZ+1f7H60f8fP8As7fxqtVm1/j/AAoAPsv+3+lH2X/b/SrFFAFf7V/sfrR9q/2P1qtRQBZ/4+f9nb+NH2X/AG/0otf4/wAKsUAV/sv+3+lH2r/Y/WrFZ1AFn7V/sfrR/wAfP+zt/Gq1WbX+P8KAD7L/ALf6UfZf9v8ASrFFAFf7V/sfrR9q/wBj9arUUAWf+Pn/AGdv40fZf9v9KLX+P8KsUAV/sv8At/pR9q/2P1qxWdQBZ+1f7H60f8fP+zt/Gq1WbX+P8KAD7L/t/pR9l/2/0qxRQBX+1f7H60fav9j9arUUAWf+Pn/Z2/jR9l/2/wBKLX+P8KsUAV/sv+3+lH2r/Y/WrFZ1AFn7V/sfrR/x8/7O38arVz/jPxbD4P8ADF3qDMvn42woT1agDhvjL8QU0G0fQdOlJvpl/eOv8Ar5rZmdyzElicknvVzVtUudZ1Oe/u3LzTMWJz09qpUAFFFFABRRRQAUUUUAFFWtP0681a+isrC2kuLmU4SONck17F4d/Z01a9hWfXdSisAwz5EK+Y4+p4A/WgDxOivo24/Zr0ow4t/EF4suOskSsv5DFebeMPg14m8JxPdrGmo2CDLT2wOVH+0vUfrQB53RRRQAUUUUAFFFFABRRWpoPh3VfE2orY6RZSXM55IUcKPUnoBQBl0V7xon7N1zLEsmua2sDkZMVqm4r7Fjx+laN9+zXYGI/YPEFykuOPtEKsD+WKAPnaiuy8Y/DHxH4KzLf2wmss4F3Adyfj3X8a42gAooooAKKKKACiiigDrfh/4zuPB+vxXAkb7HIwE6DuPWvrzSLy01vS4NQspxJBMuVIH6V8LV7T8DfiB/ZWof8I/qEv8Aos5/csx+63pQB9Hfav8AY/Wj7V/sfrVbqMiigCz/AMfP+zt/Gj7L/t/pRa/x/hVigCv9l/2/0o+1f7H61YrOoAs/av8AY/Wj/j5/2dv41Wqza/x/hQAfZf8Ab/Sj7L/t/pViigCv9q/2P1o+1f7H61WooAs/8fP+zt/Gj7L/ALf6UWv8f4VYoAr/AGX/AG/0o+1f7H61YrOoAs/av9j9aP8Aj5/2dv41Wqza/wAf4UAH2X/b/Sj7L/t/pViigCv9q/2P1o+1f7H61WooAs/8fP8As7fxo+y/7f6UWv8AH+FWKAK/2X/b/Sj7V/sfrVis6gCz9q/2P1o/4+f9nb+NVqs2v8f4UAH2X/b/AEo+y/7f6VYooAr/AGr/AGP1o+1f7H61WooAs/8AHz/s7fxo+y/7f6UWv8f4VYoAr/Zf9v8ASj7V/sfrVis6gCz9q/2P1o+1f7H61WooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6rNr/AB/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8f4VYqvdfwfjQBYorOooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6rNr/AB/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzJJEhieSRgqICzE9gK+Uvit4zk8UeJJIYZSbC2bZGB0J9a9y+NXi8eHfCbWUEmLu9+QAHkL3NfJ5JYkk5J5NACUUUUAFFFFABRRRQAVa03TrrVtSt9PsojLc3DiONB3JqrX0B+zx4PQrdeKruMEgm3tNw6f3mH8vzoA9I+HPw60/wJo6AIk2qzKPtNzjnP91fRR+tdvRRQAUhAYEEAg8EGlooA+e/jP8ACeG2hn8UeH7cRxr815axjAH+2o7e4/GvBK+/JYkmieKVQ8bqVZWGQQeor42+KHhD/hDfGl1ZRIRZTfv7U/7B7fgcigDjKKKKACiiigDe8H+FL/xl4hg0mwXBc7pZSPliQdWNfYfhPwjpXg3Ro9O0uBVwAZZiPnlb1Y1yfwW8Fp4X8HRXtxEBqOpKJpSRyqfwr+XP416VQAUUUUARXFvDd28lvcxJLDIpV43GQwPYivlf4v8AwwPg2/GqaWjHRrl8BevkP/d+npX1bWX4i0O08SaBeaReoGhuYymf7p7MPcHBoA+FKKvazpVxomtXml3S7Z7WVomH0PWqNABRRRQAUUUUAFPhmkt5kmiYrIjBlYdjTKKAPrX4XeMI/FXhiIO3+l2wEcoJ5PvXc18n/CTxa3hfxjB5jkWlyRHKM8c96+v0dZEV0IKsMgjuKAIbX+P8KsVXuv4PxqtQBo1nUVo0AZ1WbX+P8KsVXuv4PxoAsUVnUUAFFaNFAFe1/j/CrFV7r+D8arUAaNZ1FaNAGdVm1/j/AAqxVe6/g/GgCxRWdRQAUVo0UAV7X+P8KsVXuv4PxqtQBo1nUVo0AZ1WbX+P8KsVXuv4PxoAsUVnUUAFFaNFAFe1/j/CrFV7r+D8arUAaNZ1FaNAGdRWjRQAUVX+1f7H60fav9j9aAC6/g/Gq1Wf+Pn/AGdv40fZf9v9KAK1aNV/sv8At/pR9q/2P1oAsVXuv4Pxo+1f7H60f8fP+zt/GgCtRVn7L/t/pR9l/wBv9KALFFV/tX+x+tH2r/Y/WgAuv4PxqtVn/j5/2dv40fZf9v8ASgCtWjVf7L/t/pR9q/2P1oAsVXuv4Pxo+1f7H60f8fP+zt/GgCtRVn7L/t/pR9l/2/0oAsUVX+1f7H60fav9j9aAC6/g/Gq1Wf8Aj5/2dv40fZf9v9KAK1aNV/sv+3+lH2r/AGP1oAsVXuv4Pxo+1f7H60f8fP8As7fxoArUVZ+y/wC3+lH2X/b/AEoAsUVX+1f7H60fav8AY/WgAuv4PxqtVn/j5/2dv40fZf8Ab/SgCtV+R1ijaRjhVBJPtUP2X/b/AErhviv4tPh/wVcmIhLm4HlR/Nzz1oA+d/il4rk8U+MbmUMfs8DGOJfQCuJpXdndnY5Zjkn3pKACiiigAooooAKKKKAFVS7hVGWY4AHc19w+DNFTw94O0rS0UAwWyB8d3Iyx/MmvjfwjZjUPGOj2rDKy3kQI9twr7kAAGB0FAC0UUUAJ0FVF1XTnuPIW/tmm/wCeYlXd+Wa+e/jP8U7241a48M6HdPBaW52XU0Rw0r91B7KPbrXiizypIJFlcSA53BjnP1oA++68c/aH0Bb7wja6zGmZrCYKxHXy34/nj86yfgn8UrzUbxPC+u3BnlZT9juJD8xwPuE9+Ohr1P4h6eNT+Huu2pXcWs3ZR7qNw/UUAfE1FFFABXR+A9C/4SPxvpWmFd0ck6mX/cXk/oK5yvX/ANnbTxdeO7u8ZQRaWbEH0ZmA/lmgD6fVVRFVQAqjAA7CloqG5urezgae6njhhQZZ5GCqPxNAE1Fef6n8afAumSGM6v8AanBwRaxM4/Pp+tUrf48+BZ5AjXd3CD/FJbNj9M0Aem0ViaJ4w8O+Ix/xKdYtLpv7ivhx/wABPNbdAHy9+0Loa6f43t9TjXCahbgvj++vB/TFeQ19J/tIWQk8M6Te7fmiuimfZl/+tXzZQAUUUUAFFFFABRRRQAqMyOHU4YHINfXXwe8XDxN4PiilcG7swI5Bnkjsa+RK9H+DHig+HvGkUUhPkXY8thnAz2NAH1hdfwfjVarH/H1/s7fxzml+y/7f6UAVq0ar/Zf9v9KPtX+x+tAFiq91/B+NH2r/AGP1o/4+f9nb+NAFairP2X/b/Sj7L/t/pQBYoqv9q/2P1o+1f7H60AF1/B+NVqs/8fP+zt/Gj7L/ALf6UAVq0ar/AGX/AG/0o+1f7H60AWKr3X8H40fav9j9aP8Aj5/2dv40AVqKs/Zf9v8ASj7L/t/pQBYoqv8Aav8AY/Wj7V/sfrQAXX8H41Wqz/x8/wCzt/Gj7L/t/pQBWrRqv9l/2/0o+1f7H60AWKr3X8H40fav9j9aP+Pn/Z2/jQBWoqz9l/2/0o+y/wC3+lAFiiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/wAfP+zt/Gj7L/t/pQBWrRqv9l/2/wBKPtX+x+tAFiiq/wBq/wBj9aPtX+x+tAFaiiigCza/x/hViq9r/H+FWKACs6tGs6gAqza/x/hVarNr/H+FAFiiiigDOooooAs2v8f4VYqva/x/hVigArOrRrOoAKs2v8f4VWqza/x/hQBYooooAzqKKKALNr/H+FWKr2v8f4VYoAKzq0azqACrNr/H+FVqs2v8f4UAWKKKKAM6iiigCza/x/hViq9r/H+FWKACvlj466+uoeKY9OhlLR2iYZc8Bq+mdY1BNJ0a7v3GVgiL4+lfD2t6i+ra1d30hJaaQtz9aAM+iiigAooooAKKKKACiiigDqfhuQPiPoBPT7Ylfa1fDHhO8Gn+LtIu2OFiu42J9twr7mBDAEdDQAtU9WujY6Pe3Y6wwPIPwUmrlVNTtft2lXdp/wA9oXj/ADBFAHwhczvdXU1xIxZ5XLsT3JOaiqe9tZLG/uLSZSssMjRsp7EHFQUAaGhahNpWv6ffwMVlt7hJFI9iK+3tWK3Hhy+b+GS0kPPoUNfEOg6fLqviDT7CBS0txcJGoHuRX2r4nnTTfBerSk4SCxl5PshoA+GyMMR6GkoooAK92/ZpQHU/EL9xDCB+LP8A4V4TXtv7Nt0sfibWbUnBmtFcD12t/wDZUAe2eN/G2m+BtCbUL5t8r5W3t1PzSv6fT1NfJvi7x7r3jS9abU7tvIz+7tYziNB9O59zXrfx38GeJtd8Q6ffaXY3N/Z+T5QjgXcYnzzkdgeOfat/4bfBXTtBtodT8QwJeaqwDCF/mjg9sd296APnnTfB3iTWI/M0/Q7+4T+8kDY/Om6l4S8RaQu7UNEv7ZR/FJAwH54r7kVVjQIihVAwABgCh0SRCkiqyngqwyDQB8DQTzWs6TQSvFKhyroxBB9jX2R8KdU1TWfhzpd9q7tJdOHHmMOXQMQrH8BUGsfB/wAFa3qS39xpXlS5y4t5DGsn+8Bx+WK7S1tYLK0itbaJYoIUCRoowFUdAKAPKf2iMf8ACvrfOM/bkx/3y1fLlfSH7SN8I/D2j2IPzS3LSEeyrj+tfN9ABRRRQAUUUUAFFFFABUttO9rdRTxsVeNgwI9qiooA+2fAesLrvhOyvlbczxKHP+0OtdNXhf7O2vPPYX+jyy58oiSNT6d690oAKzq0azqACrNr/H+FVqs2v8f4UAWKKKKAM6iiigCza/x/hViq9r/H+FWKACs6tGs6gAqza/x/hVarNr/H+FAFiiiigDOooooAs2v8f4VYqva/x/hVigArOrRrOoAKs2v8f4VWqza/x/hQBYooooAzqKKKALNr/H+FWKr2v8f4VYoAKzq0azqACiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagDzr4za6+j+CJIoZAst03l49R3r5W6mva/2g9WMmqWGlqx2xJvYdsmvFKACiiigAooooAKKKKACiiigBQSpBBwRyDX274H1xPEXgrSdTUgtLbqJAD0cDDD8wa+Ia98/Z38XLG934WupQN5NxaZPU/xqP0P50AfQdFFFAHz58Z/hRez6lN4n0C2a4Wb5ru2jXLBu7qO+e9eFLY3bT+QtrMZs48sRndn6da++KhFrbiXzRBEJP7+wZ/OgDw74K/Cu80u8XxNr1uYZ1UiztpB8y5/jYdjjoK7H436yuk/DO+iDAS3zLbKPUE5b9Afzr0avl34/eLF1nxXFotrIGttMUh9p4Mp6/kMD86APIqKKKACu++DWsro3xL01pH2xXO62Yk8fMOP1xXA1JBPJbXEc8LFZYmDow7EHINAH33RXPeCfE0Hi3wlYatCRvkjCzID9yQcMPzroaACiiigAoorK8S67a+GfDt7q92wEVtGWAJ+83ZR7k4FAHzf+0Fri6j46i06JgU06AI2D/G3zH9MV5LVzVdSuNY1a71G6YtPcytK59yc1ToAKKKKACiiigAooooAKKKKAO3+FOuHRPHNmxYiKc+U4+tfW9fDmmXbWOp210pwYpFbP419qaLfpqei2d5G24SxK2ffHNAF+tGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAooooAr/av9j9aPtX+x+tVqKALP8Ax8/7O38aPsv+3+lFr/H+FWKAK/2X/b/Sj7V/sfrVis6gCz9q/wBj9aP+Pn/Z2/jVarNr/H+FAB9l/wBv9KPsv+3+lWKKAK/2r/Y/Wj7V/sfrVaigCz/x8/7O38aPsv8At/pRa/x/hVigCv8AZf8Ab/Sj7V/sfrVis6gCz9q/2P1o/wCPn/Z2/jVarNr/AB/hQAfZf9v9KPsv+3+lWKKAK/2r/Y/Wj7V/sfrVaigCz/x8/wCzt/Gj7L/t/pRa/wAf4VYoAr/Zf9v9KPtX+x+tWKzqALP2r/Y/Wj/j5/2dv41Wqza/x/hQAfZf9v8ASj7L/t/pViigCv8Aav8AY/Wj7V/sfrVaigCz/wAfP+zt/Gk+y/7f6Utr/H+FN1O4W00u6uHztjiZjj2FAHyD8WNVOq+P79gxZIW8tc9sVxFXNWuBdavdzgkiSVmBPXrVOgAooooAKKKKACiiigAooooAKtabqN1pOpW+oWUpiubdxJG47EVVooA+zPh38QLDx1oaTRukeowqBdW2eVb+8PVTXZ18H6PrOoaBqcWo6XdSW11Ecq6H9D6j2r3jwv8AtF2rwpB4m0+SOUcG5tRuVvcqeR+FAHvFFecn45eAxD5n9pynj7v2d935Yrh/Ff7RSGCS28Mae4kYYF3dcbfcIP60Ad38VPiPbeCdEe3tpFfWblCLeIH/AFYP8bew7etfI000lxPJNM5eSRizsx5JPU1PqWpXur38t9qFzJcXUp3PJI2Saq0AFFFFABRRRQB6V8IPiN/whWtNZ37E6ResBL/0yfs4/rX1jBPDdW8dxBIssMihkdDkMD0INfAlegeA/i1rnggC1/4/tMz/AMesrH5P9w9vp0oA+v6K8r0v4/eDb6FTdtd2EuOUkiLAfitLqnx98G2MLG0e6vpccJFEVB/FqAPUJZY4InlldUjQFmZjgADuTXyv8Y/iWPF+pDSdLkP9j2j53g/69/730Hb86zfHfxd13xqr2YxYaWT/AMe0LHL/AO+3f6dK89oAKKKKACiiigAooooAKKKKACiiigAr6x+Cl4dU+H1urSLvt3MeByQK+Tq+hv2b792tdVsNo2KRJn9P60Ae4/Zf9v8ASj7V/sfrVis6gCz9q/2P1o/4+f8AZ2/jVarNr/H+FAB9l/2/0o+y/wC3+lWKKAK/2r/Y/Wj7V/sfrVaigCz/AMfP+zt/Gj7L/t/pRa/x/hVigCv9l/2/0o+1f7H61YrOoAs/av8AY/Wj/j5/2dv41Wqza/x/hQAfZf8Ab/Sj7L/t/pViigCv9q/2P1o+1f7H61WooAs/8fP+zt/Gj7L/ALf6UWv8f4VYoAr/AGX/AG/0o+1f7H61YrOoAs/av9j9aP8Aj5/2dv41Wqza/wAf4UAH2X/b/Sj7L/t/pViigCv9q/2P1o+1f7H61WooAs/8fP8As7fxo+y/7f6UWv8AH+FWKAK/2X/b/Sj7V/sfrVis6gCz9q/2P1o+1f7H61WooAKK0aKAK9r/AB/hViq91/B+NVqANGs6itGgDOqza/x/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8f4VYqvdfwfjQBYorOooAKK0aKAK9r/AB/hViq91/B+NVqANGs6itGgDOqza/x/hViq91/B+NAFiis6igAorRooAr2v8f4VgfEO/OneA9WnWQI/klVJ7k9q37r+D8a8v+Nt3Fb/AA+midiHmkUJ74oA+WWYsxY9ScmkoooAKKKKACiiigAooooAKKKKACiinJG8jbY0Zz6KM0ANorYtPCmvX2Ps+k3Tg9zGQP1rctvhZ4ouAC1tBAP+msw/pmuapjMPT+OaXzRrGhUltFnF0V6VB8GtVcDz9StI/ZAzf4VpRfBeID99rDE/7EOP5muSWc4GP2/wf+RssFXf2TyOivao/g5pC/6zULtvoFFWU+EXh1fvS3j/AFkA/pWLz/BLq/uLWXV+x4ZRXvI+E/hkDBS6Pv51OHwp8MAf6m5/7/Go/wBYcJ2f3f8ABK/s2t5HglFe9H4UeGCf9Vcj/tsajb4S+G26fa1+ktC4hwfn93/BF/ZtbyPCaK9vf4P6E2dl1er/AMCB/pVOX4M2B/1Oq3C/70YNaRz7BP7TXyZLy+uun4njlFepz/Be4H+o1iI+zxEfyNZdz8IfEUWTDLZTj2lKn9RXRDN8FPaovnp+Zm8HXX2TgKK6a7+H/iizzv0qVwO8RD/yNYdzpt9ZsRc2c8RH9+MiuuniKVT4JJ+jMZU5x+JNFWiiitiAooooAKKKKACiiigAooooAK9e/Z81EW3jSa1eUqs8JAT+8a8hrsfhdfNY/EDTHRQxeTZz70AfZ1Z1FaNAGdVm1/j/AAqxVe6/g/GgCxRWdRQAUVo0UAV7X+P8KsVXuv4PxqtQBo1nUVo0AZ1WbX+P8KsVXuv4PxoAsUVnUUAFFaNFAFe1/j/CrFV7r+D8arUAaNZ1FaNAGdVm1/j/AAqxVe6/g/GgCxRWdRQAUVo0UAV7X+P8KsVXuv4PxqtQBo1nUVo0AZ1FaNFABRVf7V/sfrR9q/2P1oALr+D8arVZ/wCPn/Z2/jR9l/2/0oArVo1X+y/7f6Ufav8AY/WgCxVe6/g/Gj7V/sfrR/x8/wCzt/GgCtRVn7L/ALf6UfZf9v8ASgCxRVf7V/sfrR9q/wBj9aAC6/g/Gq1Wf+Pn/Z2/jR9l/wBv9KAK1aNV/sv+3+lH2r/Y/WgCxVe6/g/Gj7V/sfrR/wAfP+zt/GgCtRVn7L/t/pR9l/2/0oAsUVX+1f7H60fav9j9aAC6/g/Gq1Wf+Pn/AGdv40fZf9v9KAK1aNV/sv8At/pR9q/2P1oAsVXuv4Pxo+1f7H60f8fP+zt/GgCtRVn7L/t/pR9l/wBv9KALFFV/tX+x+tH2r/Y/WgAuv4PxrxL9oK+WPQLCzKndJKXB+le2/wDHz/s7fxrwD9ouaFJtKtA+ZVUsRjtQB4PRRRQAUUUUAFFFFABRRXo3w58B2+uxHVtT+e0RykcIOPMI6k+1c+KxVPC0nVqbGlKlKrLkicXpWgaprcvl6dZSz+rKPlH1PSu90r4OXsoD6pfxwD/nnCN7fn0r122toLOBYbaFIYl4VEXAFS18lieIcRUdqS5V97PYpZbTj8epx+nfDPwzYAF7Nrtx/FcNuH5dK6W10vT7FQtrZW8IHTy4wKt0V49XFVqv8SbfzO6FKEPhVgooorAsKKKKACiiigAooooAKKKKACiiigAooooAKa8aSKVkRXB7MM06igDE1Dwf4e1MH7TpVsWP8aLsb8xXI6n8HtMnBbTrya2bssnzr/jXpNFdlHMMVR+Cb/P8zGeGpT+KJ8+6z8NfEOkK0i263cA/jtzuP4jrXIujRuUdSrA4IIwRX1hXNeJvBGk+JYHaSFYb3HyXMYwc+/qK9zCcRO6jiY/Nf5Hn1stVr0n8j5zoqzqFjLpuoXFlPjzYHKNjpkVWr6tNSV0eS1Z2YUUUUxBRRRQAVu+DLxbDxfplw6llWdeB9awqv6G6x67Yu7BVEy5J7c0AfbyNvRW9RmtKqNrCk1pDIku5GRSDjqMVN9q/2P1oAsVXuv4Pxo+1f7H60f8AHz/s7fxoArUVZ+y/7f6UfZf9v9KALFFV/tX+x+tH2r/Y/WgAuv4PxqtVn/j5/wBnb+NH2X/b/SgCtWjVf7L/ALf6Ufav9j9aALFV7r+D8aPtX+x+tH/Hz/s7fxoArUVZ+y/7f6UfZf8Ab/SgCxRVf7V/sfrR9q/2P1oALr+D8arVZ/4+f9nb+NH2X/b/AEoArVo1X+y/7f6Ufav9j9aALFV7r+D8aPtX+x+tH/Hz/s7fxoArUVZ+y/7f6UfZf9v9KALFFV/tX+x+tH2r/Y/WgAuv4PxqtVn/AI+f9nb+NH2X/b/SgCtWjVf7L/t/pR9q/wBj9aALFFV/tX+x+tH2r/Y/WgCtRRRQBZtf4/wqxVe1/j/CrFABWdWjWdQAVZtf4/wqtVm1/j/CgCxRRRQBnUUUUAWbX+P8KsVXtf4/wqxQAVnVo1nUAFWbX+P8KrVZtf4/woAsUUUUAZ1FFFAFm1/j/CrFV7X+P8KsUAFZ1aNZ1ABVm1/j/Cq1WbX+P8KALFFFFAGdRRRQBZtf4/wr5x/aM/5GjT/+vf8ArX0da/x/hXzj+0Z/yNGn/wDXv/WgDxaiiigAooooAKKKKACuw8FeO7nwrIbeVDPp0jbmjH3kPqp/pXH0VjXoU68HTqK6ZdOpKnLmi9T6e0XxBpniC18/TrpZR/EnRlPoRWnXytZX11p1ytxZ3EkEy9HjbBr0rw/8XpogsGu2/nL0+0QjDfivQ/hXyWN4fq0/ew75l26/8E9ihmMJaVNH+B6/RWbpPiDStciEmnXsU3HKg4YfUHmtKvAnCUHyyVmeipKSumFFFFSMKKKKACiiigAooooAKKKKACiiigAooooAKKKKACimySJFGZJHVEHJZjgCuK1/4n6JpAaK0f7fcjtEfkB92/wrahhqteXLSi2RUqwpq83Y7ZmVFLMwVQMkk4ArzzxZ8UbLTUktNGZbq86GXrHGf6mvNvEPjnWvEbFLi48m27W8Pyr+PrXN19RgeH4waniXd9lt8zysRmLfu0tPMluLia7uZLieQyTSMWdj1JNRUUV9KkkrI8oKKKKYBRRRQAVLbf8AH3D/AL6/zqKpbb/j7h/31/nQB906B/yL2nf9e0f/AKCKKNA/5F7Tv+vaP/0EUUAFWbX+P8KrVZtf4/woAsUUUUAZ1FFFAFm1/j/CrFV7X+P8KsUAFZ1aNZ1ABVm1/j/Cq1WbX+P8KALFFFFAGdRRRQBZtf4/wqxVe1/j/CrFABWdWjWdQAVZtf4/wqtVm1/j/CgCxRRRQBnUUUUAWbX+P8KsVXtf4/wqxQAVnVo1nUAFFFFAGjRRRQBXuv4PxqtVm6/g/Gq1ABWjWdWjQAVXuv4PxqxVe6/g/GgCtRRRQBo0UUUAV7r+D8arVZuv4PxqtQAVo1nVo0AFV7r+D8asVXuv4PxoArUUUUAaNFFFAFe6/g/Gq1Wbr+D8arUAFaNZ1aNABVe6/g/GrFV7r+D8aAK1FFFAGjRRRQBXuv4Pxr5q/aD/AORlsf8Arh/WvpW6/g/Gvmr9oP8A5GWx/wCuH9aAPHaKKKACiiigAooooAKKKKACiiigCSC4mtpRLBK8Ug6MjEEV2+ifFXXdNCxXmy/hHH73hx/wIdfxrhKKwr4WjiFarFM0p1Z03eDse9aR8UvD+pbUuZHsZT2mHy/99Cuxtry2vYhLa3EU6Ho0bhh+lfKlWLS/vLCTzLS6mgb1jcrXhYjhylLWjJr11R308zmtJq59U0V4Dp3xQ8S2GFkuY7tB2nTJ/MYNdTY/GeI4F/pLKe7QSZ/Q15FbIcZT+FKXo/8AOx2wzCjLd2PVaK4yz+KPhi6wHuZbdj/z1iOB+IrZt/F3h26/1Os2ZPoZAp/WvPngsRT+Km18mdEa9KW0kbVFVU1PT5RmO/tXH+zMp/rUv2q3/wCfiL/vsVzuElujS6JaKga9tE+9dQL9ZAP61Vm1/R7cZm1WyT6zr/jTVOctkwcordmjRXM3XxB8L2md2rRSEdogX/lWDe/GDRYci0tLq4PYkBB+tdVPLsXU+Gm/ut+ZjLE0Y7yR6JQSAMk4HrXiuo/GHV58rY2dtar2ZsyN/h+lclqXi7XtWyLvU52Q/wACttX8hXpUeHsTP+I1H8X/AF8zmnmVJfCrnvmq+L9B0YMLzUoBIP8AllG29/yFcHrPxjUbo9GsMntLcdP++RXkvU5NFezh8gwtLWpeT89vuOGpmNWWkdDY1jxRrOvSFtQvpJFPSNTtQfgOKx6KK9qFOFOPLBWXkcUpOTvJ3CiiirJCiiigAooooAKKKKACpbb/AI+ov98fzqKpbb/j6i/3x/OgD7Z0L/kAaf8A9e6f+giuhrntC/5AGn/9e6f+giuhoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKKKKAK/wBq/wBj9aPtX+x+tVqKALP/AB8/7O38aPsv+3+lFr/H+FWKAK/2X/b/AEo+1f7H61YrOoAs/av9j9aP+Pn/AGdv41Wqza/x/hQAfZf9v9KPsv8At/pViigCv9q/2P1o+1f7H61WooAs/wDHz/s7fxo+y/7f6UWv8f4VYoAr/Zf9v9KPtX+x+tWKzqALP2r/AGP1o/4+f9nb+NVqs2v8f4UAH2X/AG/0o+y/7f6VYooAr/av9j9aPtX+x+tVqKALP/Hz/s7fxo+y/wC3+lFr/H+FWKAK/wBl/wBv9KPtX+x+tWKzqALP2r/Y/Wj/AI+f9nb+NVqs2v8AH+FAB9l/2/0o+y/7f6VYooAr/av9j9aPtX+x+tVqKALP/Hz/ALO38a+c/jdZS6z4nQWW1zax7HBOMn2r3+71CPS9LuryQ4WNc/jXzxqF21/qE9055kctXPXrOna257uS5XDGOUqt+VfmeTXOnXlmcT20ie5HH51Vr1kgEYIyKpXGjafdZ821jye6jB/Sso4v+ZHfX4Ye9Gp9/wDmv8jzOiu2uPB1pISYJ5Ij6EbhWVceD76PJhkilHbnBreOIpvqeTWyTHUvsX9Nf+Cc9RV+fRdSt8+ZaSYHdRn+VUmRkOHUqfQjFaqSezPNqUalN2nFr1Q2iiimZhRRRQAUUUUAFFFFABRRRQAUUUUAKCR0OKXzH/vt+dNooAcXY9WJ/Gm0UUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFTw2V1OcRW8j/RTWlB4Y1SbrCIx6u2KlzjHdnRSwlet/Dg38jGorrLfwWeDcXeP9mNf6mta38M6Zb4JhMp9ZDmsZYmmttT1KPD+NqfElH1f+Vzz9I3lbbGjOT2UZrXsPD2pTTRyG3MaqwOZDiu8ht4bddsMSRj0UYqWsZYt/ZR61Dhimta02/TT/ADPoTwq0d94ZsJY34WJUIx3AxWz9q/2P1rzP4U62d02lSvx9+ME16HXVSnzxTPm8xwn1XESpdOnoWftX+x+tH/Hz/s7fxqtVm1/j/CtDhD7L/t/pR9l/2/0qxRQBX+1f7H60fav9j9arUUAWf+Pn/Z2/jR9l/wBv9KLX+P8ACrFAFf7L/t/pR9q/2P1qxWdQBZ+1f7H60f8AHz/s7fxqtVm1/j/CgA+y/wC3+lH2X/b/AEqxRQBX+1f7H60fav8AY/Wq1FAFn/j5/wBnb+NH2X/b/Si1/j/CrFAFf7L/ALf6Ufav9j9asVnUAWftX+x+tH/Hz/s7fxqtVm1/j/CgA+y/7f6UfZf9v9KsUUAV/tX+x+tH2r/Y/Wq1FAFn/j5/2dv40fZf9v8ASi1/j/CrFAFf7L/t/pR9q/2P1qxWdQBZ+1f7H60fav8AY/Wq1FABRWjRQBXtf4/wqxVe6/g/Gq1AGjWdRWjQBnVZtf4/wqxVe6/g/GgCxRWdRQAUVo0UAV7X+P8ACrFV7r+D8arUAaNZ1FaNAGdVm1/j/CrFV7r+D8aALFFZ1FABRWjRQBXtf4/wqxVe6/g/Gq1AGjWdRWjQBnVZtf4/wqxVe6/g/GgCxRWdRQAUVo0jMEUsTgAZNAHmnxL1j7Npaach+echmwewryat7xhqz6v4iuZS2URtiD0ArBryq0+ebZ+k5Vhfq2FjB7vV/MKKKKyPSCiiigAqOW3hmGJYkcf7Sg1JRQJpNWZmTeH9Lm+9aqp/2OKoS+DrF/8AVyzR/iDXRUVoqs1sziqZbhKnxU191vyOPl8Fyj/U3iH2ZcVSl8J6nHnascg9nrvaK0WJqI4anD2CnsmvR/53PNpNC1OL71nIfdeaqvZ3MZw9vKv1Q16nRVrFy6o458L0X8FRr1Sf+R5MQR1BFJXqzQQv9+GNvqoNV30qwk+9ZwnP+wKtYtdUc0uF6n2ai+7/AIc8xor0dvD+lt/y5oPpkVC3hfSm/wCWLD6Oar63Dsc8uGsUtpRf3/5Hn1Fd43hLTW6eav0eoz4OsD0lmH4iq+tUzJ8O41dvvOHortj4Msz0uJx+X+FNPgu17XU35Cj6zT7k/wCr+O/lX3o4uiu1/wCEMtP+fqf9P8KcPBtj3nnP4j/Cj6zTBcPY7+VfejiKK7oeD9PHV5j/AMCqVfCmlgcpIfq9L61TLXDmNe9vv/4BwFFeiJ4b0pP+XYH6sanTRNMjxtsouPUZpPFw7G0eGcS95x/H/I80p6wyP9yN2+i5r1BLK0j+5bQj6IKlVVUfKoX6DFQ8X2R0R4Xf2qv4f8E8zj0q/lxss5jn/ZIq3H4Z1WTH+j7f95gK9DoqXi5dEdUOGcOvjm39yOIi8G3rY8yeFPpk1ei8Fwj/AF127H/ZXFdTRWbxFR9Ttp5DgYfYv6tmJD4V0yI5aN5P99q0IdMsbf8A1VpCp9doJq3RWbqSe7O6lgsNS+CCXyEAwMAYpaKKg6gooooAKKKKANXw5qh0jXbW8AyEcZHtXvcEy3FvHMhBV1DDFfN9e4/DbWP7R8Oi3c/vbY7evUV2YWdm4ny3EuE5qccQumj9Do6s2v8AH+FWKr3X8H413HxpYorOooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6rNr/H+FWKr3X8H40AWKKzqKACitGigCva/x/hViq91/B+NVqANGs6itGgDOqza/wAf4VYqvdfwfjQBYorOooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6itGigAoqv9q/2P1o+1f7H60AF1/B+NVqs/8fP+zt/Gj7L/ALf6UAVq0ar/AGX/AG/0o+1f7H60AWKr3X8H40fav9j9aP8Aj5/2dv40AVqKs/Zf9v8ASj7L/t/pQBYoqv8Aav8AY/Wj7V/sfrQAXX8H41Wqz/x8/wCzt/Gj7L/t/pQBWrRqv9l/2/0o+1f7H60AWKr3X8H40fav9j9aP+Pn/Z2/jQBWoqz9l/2/0o+y/wC3+lAFiiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/wAfP+zt/Gj7L/t/pQBWrRqv9l/2/wBKPtX+x+tAFiq91/B+NH2r/Y/Wj/j5/wBnb+NAFairP2X/AG/0o+y/7f6UAWK5rx1q50jw1O6NiWX5F/Gt37V/sfrXj/xO137fqiWMTfu4B8wB43VlXnywbPTyjC/WcXGL2Wr+RwbMWYsxySck0lFFeUfpAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABXYfDnVzp3iSOE5Mdx8hHvXH1JbzvbXEc0bFXRgQRVQlyyTMMVQVejKk+qPqGq91/B+NZXh3XF1TQ7a5C5YoA3PcVq/8AHz/s7fxr107q6Py6pTlTm4S3RWoqz9l/2/0o+y/7f6UyCxRVf7V/sfrR9q/2P1oALr+D8arVZ/4+f9nb+NH2X/b/AEoArVo1X+y/7f6Ufav9j9aALFV7r+D8aPtX+x+tH/Hz/s7fxoArUVZ+y/7f6UfZf9v9KALFFV/tX+x+tH2r/Y/WgAuv4PxqtVn/AI+f9nb+NH2X/b/SgCtWjVf7L/t/pR9q/wBj9aALFV7r+D8aPtX+x+tH/Hz/ALO38aAK1FWfsv8At/pR9l/2/wBKALFFV/tX+x+tH2r/AGP1oALr+D8arVZ/4+f9nb+NH2X/AG/0oArVo1X+y/7f6Ufav9j9aALFFV/tX+x+tH2r/Y/WgCtRRRQBZtf4/wAKsVXtf4/wqxQAVnVo1nUAFWbX+P8ACq1WbX+P8KALFFFFAGdRRRQBZtf4/wAKsVXtf4/wqxQAVnVo1nUAFWbX+P8ACq1WbX+P8KALFFFFAGdRRRQBZtf4/wAKsVXtf4/wqxQAVnVo1nUAFWbX+P8ACq1WbX+P8KALFFFFAGHqV7Hp+nT3UjYCKT+NfPt9cteXs1wxyZHJr074n6sltp8GniQLJOd2CeoFeVVwYqd5cp9vw3hlCg63WX5IKKKK5D6QKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooA9K+GOscy6XIf9tK9Ttf4/wAK+dNA1D+zNctZ/M2AOATnHFfRFi6yx+YpyrAEGvRw07wt2Pg+IcMqWJ9pHaX5luiiiuk8AzqKKKALNr/H+FWKr2v8f4VYoAKzq0azqACrNr/H+FVqs2v8f4UAWKKKKAM6iiigCza/x/hViq9r/H+FWKACs6tGs6gAqza/x/hVarNr/H+FAFiiiigDOooooAs2v8f4VYqva/x/hVigArOrRrOoAKKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqDwMmisLxjrS6B4Vv8AUCwDJGQn+8elAHzx8avEn9t+OZYoJd0FoPLUqe/euGtdd1K0wI7lio/hf5h+tVLu5e8vJrmU5eVyxP1qGk4p7o1pVqlJ81OTT8mdVbeM5BxdWwb3jOP0rYtvE2mXGAZjE3pIMfrXntFYSw1N7aHrUOIMbS0k1Jea/wArHq0U8My5ilRx6q2akryhJZIjmN2U+qnFaNv4i1S3wFuS4HZwGrGWEf2WevR4npv+LBr01/yPRqK46DxnMMC4tUYdyhxWlB4t06XAkEkR91yP0rGVCouh6tLOsDV2nb10N+ipbG0utT04ahZWs9xZlivnRxMVyOozio2RkOHUqfcYrJprc9GFWFRXg0/QSiiikWFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRVm2069vHCW1nPMx7Rxlv5Vj6nrFppF3LaXjPHcwsVkiKHcp9DVKEnsjCriaNL+JNL1Zforl5/GcC5EFq7e7nFZdx4t1GXIj8uEf7K5P61rHDVH0PNrZ/gae0ub0X+djuyQBkkAe9U7jVrC1H726jB9Acn9K87n1G8uSTNcyv7FuKrVtHCfzM8mtxQ9qVP73+i/zO1ufGNomRbwySn1b5RWPc+LNRnyIikKn+6Mn8zWFRW8aFOPQ8ivnWNraOdl5af8ABJ5by5mkEks8jsDkFmzX138Ntf8A+Eg8CadOz7polMUmTzkV8e17D8B/Eb2evS6PLIfJuFyinpurZKx5kpSk7ydz6NooooJNGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACiiigCv8Aav8AY/Wj7V/sfrVaigCz/wAfP+zt/Gj7L/t/pRa/x/hVigCv9l/2/wBKPtX+x+tWKzqALP2r/Y/Wj/j5/wBnb+NVqs2v8f4UAH2X/b/Sj7L/ALf6VYooAr/av9j9aPtX+x+tVqKALP8Ax8/7O38aPsv+3+lFr/H+FWKAK/2X/b/Sj7V/sfrVis6gCz9q/wBj9aP+Pn/Z2/jVarNr/H+FAB9l/wBv9KPsv+3+lWKKAK/2r/Y/Wj7V/sfrVaigCz/x8/7O38aPsv8At/pRa/x/hVigCv8AZf8Ab/Sj7V/sfrVis6gCz9q/2P1o/wCPn/Z2/jVarNr/AB/hQAfZf9v9K8L/AGgtfFta2mhRPlpP3kmOw9K97d1jRnYgKoySewr4s+I+tPrvjjUbpn3IJCiYOQAPSgDlKKKKACiiigAooooAKKKKAPsP4N2IsfhZow24aZHmPvuY/wBMV2Fzpen3gIubK3lz/fjBqh4OtPsPgzRbbGPLs4hj/gIrbpWuVGTi7xdjj9a8CeHG067uE05IpUhZlaNiuCBkcV4SOQK+mdX/AOQLff8AXu//AKCa+Zl+6PpXDiopNWR9pw3Xq1adT2km7W3d+4tFFFch9KFFFFABRRRQAUUVa023S71S1t5M7JZVRsdcE4prUUpKKbfQq0V7M/wk0M52XV6vp86nH6VC3wh0stldRu1HoQprf6tUPEXEOBfV/ceP0V64fg/Y9tWuR/2zWk/4U9Zf9Be4/wC/S0vq1TsX/b+A/n/B/wCR5JRXrX/CnrL/AKC9x/36Wnj4P6d31S6P/AFo+rVOwv7fwH834M8ior2JPhFpAxvvrxvXG0f0qxH8KPD6ffkvH+sgH9Kf1WoQ+IsCtm38jxWivdo/hn4YjOTaSv8A70zVci8B+GYcY0mFsf3yW/mapYSfcylxNhVtGT+7/M+fKkSKSQ4SN2P+ypNfR0PhvRbfHlaVaLjp+6Bq9Ha28P8AqoIk/wB1AKpYR9Wc0+KIfZpv7/8AgHzhBoOr3X+o0u8f6QmtW38AeJrjGNMeMH/nowX+tfQFFWsJHqzlnxPXfwQS+9/5Hi1r8J9cmx589rAPdix/Stm2+D0QObrVnPtFEB+pNeoUVosNTXQ4qmf46e0reiRxdr8LvDluQZI7i4I/56S8H8Bity08K6FY4+z6XbKfUpuP61sUVoqcFsjgqY7E1fjqN/NjEjSJdsaKi+ijFfIfxqsvsfxT1UhcCfZN+aj/AAr6/r5g/aKtPJ8c2dxjHn2a8+u1iKs5Tx+iiigAooooAKKKKACtbw1qr6L4isb9WK+VKCSPTNZNFAH3bpzxalptvewSZjnjDqcetWvsv+3+ledfBHxP/bnguO0lkBuLI+WV77e1em0AV/tX+x+tH2r/AGP1qtRQBZ/4+f8AZ2/jR9l/2/0otf4/wqxQBX+y/wC3+lH2r/Y/WrFZ1AFn7V/sfrR/x8/7O38arVZtf4/woAPsv+3+lH2X/b/SrFFAFf7V/sfrR9q/2P1qtRQBZ/4+f9nb+NH2X/b/AEotf4/wqxQBX+y/7f6Ufav9j9asVnUAWftX+x+tH/Hz/s7fxqtVm1/j/CgA+y/7f6UfZf8Ab/SrFFAFf7V/sfrR9q/2P1qtRQBZ/wCPn/Z2/jR9l/2/0otf4/wqxQBX+y/7f6Ufav8AY/WrFZ1AFn7V/sfrR9q/2P1qtRQAUVo0UAV7X+P8KsVXuv4PxqtQBo1nUVo0AZ1WbX+P8KsVXuv4PxoAsUVnUUAFFaNFAFe1/j/CrFV7r+D8arUAaNZ1FaNAGdVm1/j/AAqxVe6/g/GgCxRWdRQAUVo0UAV7X+P8KsVXuv4PxqtQBo1nUVo0AZ1WbX+P8KsVXuv4PxoA5f4na6PD/gXULkNtkkTy0+pr4yd2kdnY5ZjkmvdP2gPECMbPRI+WX965B/SvCaACiiigAooooAKKKKACprVPNvII/wC9Iq/mahrS8PRef4l0uLGd93EP/HhQB9zWUXkWNvF/ciVfyFT0gGABS0AUtX/5At9/17v/AOgmvmZfuj6V9M6v/wAga+/695P/AEE18zL90fSuHGbo+x4X+Cr6r9RaKKK4z6oKKKKACiiigAq/of8AyHtP/wCvhP8A0IVQq/of/Ie0/wD6+E/9CFOO6M638OXoz6Wooor2T8oCiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAK+ef2lbfF7oNz6xyx/qDX0NXhn7SsWdF0GbHS4kX81B/pQB850UUUAFFFFABRRRQAUUUUAetfALXV03xk9hIwCXibRn17V9S18I6FqL6TrlnfRnBilVvwzX2lpl6mo6ZbXkZBWaMPn6igC3RWjRQBXtf4/wqxVe6/g/Gq1AGjWdRWjQBnVZtf4/wAKsVXuv4PxoAsUVnUUAFFaNFAFe1/j/CrFV7r+D8arUAaNZ1FaNAGdVm1/j/CrFV7r+D8aALFFZ1FABRWjRQBXtf4/wqxVe6/g/Gq1AGjWdRWjQBnUVo0UAFFV/tX+x+tH2r/Y/WgAuv4PxqtVn/j5/wBnb+NH2X/b/SgCtWjVf7L/ALf6Ufav9j9aALFV7r+D8aPtX+x+tH/Hz/s7fxoArUVZ+y/7f6UfZf8Ab/SgCxRVf7V/sfrR9q/2P1oALr+D8arVZ/4+f9nb+NH2X/b/AEoArVo1X+y/7f6Ufav9j9aALFV7r+D8aPtX+x+tH/Hz/s7fxoArUVZ+y/7f6UfZf9v9KALFFV/tX+x+tH2r/Y/WgAuv4PxqtVn/AI+f9nb+NH2X/b/SgCtWjVf7L/t/pR9q/wBj9aALFVrsgBSegzS/av8AY/WsHxlqw07wjqV8WEbRQkLnuTxQB8q/EzVv7Y8d6jOGDIj7FI9BXIVJcTNcXEkznLOxYn61HQAUUUUAFFFFABRRRQAVveCI/N8c6HH630X/AKEKwa6b4dru+ImgAf8AP7H/ADoA+2aKKKAKWr/8gW+/693/APQTXzMv3R9K+mdX/wCQNff9e7/+gmvmZfuj6Vw4zdH2PC/wVfVfqLRRRXGfVBRRRQAUUUUAFX9D/wCQ9p//AF8J/wChCqFX9D/5D2n/APXwn/oQpx3RnW/hy9GfS1FFFeyflAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABXjH7R8Ybwdpj/3b3H5of8K9nryD9ooA+ArM46Xy/wDoLUAfL9FFFABRRRQAUUUUAFFFFABX1T8Gdd/tjwRFA4xJZnyzz1FfK1exfADWWg8Sz6SzER3KZX6igD6doqv9q/2P1o+1f7H60AF1/B+NVqs/8fP+zt/Gj7L/ALf6UAVq0ar/AGX/AG/0o+1f7H60AWKr3X8H40fav9j9aP8Aj5/2dv40AVqKs/Zf9v8ASj7L/t/pQBYoqv8Aav8AY/Wj7V/sfrQAXX8H41Wqz/x8/wCzt/Gj7L/t/pQBWrRqv9l/2/0o+1f7H60AWKr3X8H40fav9j9aP+Pn/Z2/jQBWoqz9l/2/0o+y/wC3+lAFiiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/wAfP+zt/Gj7L/t/pQBWrRqv9l/2/wBKPtX+x+tAFiiq/wBq/wBj9aPtX+x+tAFaiiigCza/x/hViq9r/H+FWKACs6tGs6gAqza/x/hVarNr/H+FAFiiiigDOooooAs2v8f4VYqva/x/hVigArOrRrOoAKs2v8f4VWqza/x/hQBYooooAzqKKKALNr/H+FWKr2v8f4VYoAKzq0azqACvKfjvqy2ng+OxWUrJcyj5R3Ar1avmb47a0L/xelgh+W0TafrQB5VRRRQAUUUUAFFFFABRRRQAV1Hw4IHxG8Pk/wDP7H/OuXro/ADBPiBoDH/n+i/9CFAH25RRRQBS1f8A5At9/wBe7/8AoJr5mX7o+lfTOr/8ga+/693/APQTXzMv3R9K4cZuj7Hhf4Kvqv1FooorjPqgooooAKKKKACr+h/8h7T/APr4T/0IVQq/of8AyHtP/wCvhP8A0IU47ozrfw5ejPpaiiivZPygKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAryH9oo/8AFAWg/wCn5P8A0Fq9erx39ox9vgawX+9fL/6A1AHzFRRRQAUUUUAFFFFABRRRQAV03w+1RdH8caXduSEWYBsHHBrmafDIYp45FOCrAigD7pR1kjV1OVYAg+op1Yfg7UBqfhHTLreHZoFDEeo4rcoAs2v8f4VYqva/x/hVigArOrRrOoAKs2v8f4VWqza/x/hQBYooooAzqKKKALNr/H+FWKr2v8f4VYoAKzq0azqACrNr/H+FVqs2v8f4UAWKKKKAM6iiigCza/x/hViq9r/H+FWKACs6tGs6gAooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAa7rHGzscKoJP0r4o+IGq/2z431S8yCGmIBHcCvsLxTfjTPC+pXZcIY4GIJ9cV8OXUxuLqWZjku5Yn6mgCKiiigAooooAKKKKACiiigArZ8Iy+T4x0aTONt7Ef/HhWNVzSJfI1mxm/uXEbfkwoA+86KajBo1YHIIBp1AFLV/8AkC33/Xu//oJr5mX7o+lfTmpxvLpV3HGpZ3hdVUdyQa+c7jQdXsgBc6bdR8fxRGuLFpto+u4YqQjGom7O6/UoUUrKyHDKy/UYpM1xH1oUUUUAFFFFABV/Q/8AkPaf/wBfCf8AoQqhV/RD/wAT7T/+vhP/AEIU47ozrfw5ejPpaiiivZPygKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigArxP9pKXb4X0ePP37xjj6J/8AXr2yvBf2lp/9E0C3/wCmkr/oooA+eqKKKACiiigAooooAKKKKACiiigD6o+AesHUPBDWjMS9pJt+gNer188/s46ptvNT0xpAA6iRV7kj/Jr6GoAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAooooAr/AGr/AGP1o+1f7H61WooAs/8AHz/s7fxo+y/7f6UWv8f4VYoAr/Zf9v8ASj7V/sfrVis6gCz9q/2P1o/4+f8AZ2/jVarNr/H+FAB9l/2/0o+y/wC3+lWKKAK/2r/Y/Wj7V/sfrVaigCz/AMfP+zt/Gj7L/t/pRa/x/hVigCv9l/2/0o+1f7H61YrOoAs/av8AY/Wj/j5/2dv41Wqza/x/hQAfZf8Ab/Sj7L/t/pViigCv9q/2P1o+1f7H61WooAs/8fP+zt/Gj7L/ALf6UWv8f4VYoAr/AGX/AG/0o+1f7H61YrOoA4z4was1p8Ob/bED5uIzk9M//qr5Er6V+PtxLF4PtY0chJJ8MPXFfNVABRRRQAUUV13w88Hz+LvEcNvtP2WMh5n9vSgDrvBHw1Fx4I1nxBqsboRbN9mX2I615IwwxHoa+3LvSoP+EQvtMjHlwLalBjsADXxRdxiG8mjByFcj9aAIaKKKACnIxSRXHVSDTaKAPu/Q7kXmgadcqciW2jfP1UVoVx/wsv8A+0vhloU5bcy24ib6oSv9K7CgApCARg80tFAFabTrK4GJrSCT/ejBrOn8JeH7j/W6RaHPpGB/Ktqik4p7o1hWqQ+GTXzOYk+HvheTrpaD/dkdf5Gq7fDPwu2cWcq/Sd/6muvoqfZQ7I3WYYtbVZfezjf+FYeGf+fe4/7/AJp6fDLwuvWzlf8A3p2/oa6+il7KHYbzLGP/AJey+9nMx/D/AMLxdNKjb/fdm/ma0bXwzolkytb6XaxspyCIxkVq0VShFbIyni8RP4pt/NhRRRVHOFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAV82/tI3Yk8R6PaA/6q1ZyP8Aeb/61fSVfJnx31AXvxNuog2VtYY4vocZP86APM6KKKACiiigD0z4QeEbDxfearaXiAsLY+Ux/hb1riPEWhXXh3W7jTrpCrRsQpI6jsa9i/ZwsZDf6pfZHlhAmO+a3/jL4CbXtO/tiwj3XlsvzgfxLQB800UrKVYqwwQcEGkoAKKKKAPR/glqMlj8RLVUAImUo2fSvrD7V/sfrXxX4DnNt410uTzPLHnqCc44r7KBBAIOQaALX/Hz/s7fxo+y/wC3+lFr/H+FWKAK/wBl/wBv9KPtX+x+tWKzqALP2r/Y/Wj/AI+f9nb+NVqs2v8AH+FAB9l/2/0o+y/7f6VYooAr/av9j9aPtX+x+tVqKALP/Hz/ALO38aPsv+3+lFr/AB/hVigCv9l/2/0o+1f7H61YrOoAs/av9j9aP+Pn/Z2/jVarNr/H+FAB9l/2/wBKPsv+3+lWKKAK/wBq/wBj9aPtX+x+tVqKALP/AB8/7O38aPsv+3+lFr/H+FWKAK/2X/b/AEo+1f7H61YrOoAs/av9j9aPtX+x+tVqKACitGigCva/x/hViq91/B+NVqANGs6itGgDOqza/wAf4VYqvdfwfjQBYorOooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6rNr/H+FWKr3X8H40AWKKzqKACitGigCva/x/hViq91/B+NVqANGs6itGgD59/aHupVttKtg37pizEe9eBV9AftJddH/wB1v518/wBABRRSgFiABkngAUAWNPsJ9Tv4bO2QvLKwVQK+uPh/4Nt/B/h+O3Vc3UgDTOeufSuM+B3w7k06Jtf1a1AmkH+jq45Uete40AVIo1mhmicZV12kexzXxP4w09tL8W6laNHs2TthfQZr7buv4Pxr5W+OOkiw8bm5RQFuow/HrQB5jRRRQAUUUUAfUP7O+p/avAlzYlstZ3bYGf4WAP8APNevV80fs56x9m8U6hpLvhbu38xB6sh/wJr6XoAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigBM45PSvh7xpqn9s+NtZ1AHKzXchU/7IOB+gFfYnjTVhofgzV9RLAGG2fb/vEYH6mvh9iWYsTkk5NACUUUUAFFFORDJIqKMliABQB9Mfs8aU9r4XvL99w+0S4AI7CvU3VXQowBVhgg9xXN+ANK/sfwTptqVKt5QdgfU121AHyh8X/AUnh7WH1SziP9n3LZJA4RvSvL6+6vEWg2niTRLjTLxA0cqkAkZ2nsa+NfGPhW88I6/Pp1yjbVY+XIRwy0Ac/RRRQBe0U41uyx/z2X+dfbdt/wAesP8AuL/Kvhy0kaK8hdDhlcEH8a+5/D8rzeHdOkkYs7W6Ek9zgUAWrX+P8KsVXuv4PxqtQBo1nUVo0AZ1WbX+P8KsVXuv4PxoAsUVnUUAFFaNFAFe1/j/AAqxVe6/g/Gq1AGjWdRWjQBnVZtf4/wqxVe6/g/GgCxRWdRQAUVo0UAV7X+P8KsVXuv4PxqtQBo1nUVo0AZ1FaNFABRVf7V/sfrR9q/2P1oALr+D8arVZ/4+f9nb+NH2X/b/AEoArVo1X+y/7f6Ufav9j9aALFV7r+D8aPtX+x+tH/Hz/s7fxoArUVZ+y/7f6UfZf9v9KALFFV/tX+x+tH2r/Y/WgAuv4PxqtVn/AI+f9nb+NH2X/b/SgCtWjVf7L/t/pR9q/wBj9aALFV7r+D8aPtX+x+tH/Hz/ALO38aAK1FWfsv8At/pR9l/2/wBKALFFV/tX+x+tH2r/AGP1oALr+D8arVZ/4+f9nb+NH2X/AG/0oArVo1X+y/7f6Ufav9j9aAPCP2kuuj/7rfzr5/r6M/aItVuNE069wweOQpjtivnOgAr1X4R/DpvEN+NW1GN1sYCGQEf6w1ifDn4c3/jbVFYq0WnxnMsxHB9hX1jpmh22kadDY2uEhiUKAF60AaSIscaoihVUYAHYU6q/2r/Y/Wj7V/sfrQAXX8H414v8ePDhvtBh1iJR5lqdr8ckGvaP+Pn/AGdv41k+JfD41vw5fadv5miIX5e/agD4eoq5qunTaTqlxY3ClZIXKkGqdABRRRQB0XgTXD4d8b6Rqe4hIrhRJ7o3yt+hNfbasrorqQVYZBHcV8BV9k/CjxGPE3w9065Z91xbr9mn55DJx+owfxoA7aiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooA8c/aI10WPhCz0hGxLfz7mGefLTk/qVr5jr0b42eI/wC3/iFcxRPut9PH2aPHTI+8fz/lXnNABRRRQAV0HgnSJtb8W2FpCMkyhjn0Fc/Xvn7PnheKZLzXZh+8U+XFlf1FAHt8SCOJEAACqBxWpVf7L/t/pR9q/wBj9aALFcH8UfBMHjDQSiqFvYQWicDkn0rtPtX+x+tH/Hz/ALO38aAPhC+sbjTr2W0uomjmjYqysMVXr6e+LvwtbxDaHV9KVft0KkugXHmCvmWeCW2neGeNo5EOGVhgg0ASWMLXF/bwp955FA/OvujQ7d7XQrCCTG+OBFOPXFfFfg+zW+8W6Zbtna065x9a+2I5xHEiBOFAHWgB91/B+NVqs/8AHz/s7fxo+y/7f6UAVq0ar/Zf9v8ASj7V/sfrQBYqvdfwfjR9q/2P1o/4+f8AZ2/jQBWoqz9l/wBv9KPsv+3+lAFiiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/AMfP+zt/Gj7L/t/pQBWrRqv9l/2/0o+1f7H60AWKr3X8H40fav8AY/Wj/j5/2dv40AVqKs/Zf9v9KPsv+3+lAFiiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/x8/7O38aPsv8At/pQBWrRqv8AZf8Ab/Sj7V/sfrQBYoqv9q/2P1o+1f7H60AVqKKKALNr/H+FWKr2v8f4VYoAKzq0azqACrNr/H+FVqs2v8f4UAWKKKKAM6iiigCza/x/hViq9r/H+FWKACs6tGs6gAqza/x/hVarNr/H+FAFiiiigDOooooAs2v8f4VYqva/x/hVigArOrRrOoAwvF/huDxV4duNMmwGcZjc/wALV5B4d/Z8vZNT3azeRizQ5KxnJcV75Vm1/j/CgCvoui2OgabFYafAsUEYwAByfc1oUUUAZ1FFFAFm1/j/AAqxVe1/j/CrFAHzR8fvCY07W4tct0byrviXA4DV4vX25458MReLPC11prqPNK7oiezV8W6lp8+l6jPZXC7ZYXKsKAKtFFFABXsX7Pvir+y/FE+gzvi31Jcx5PAlUcfmM/lXjtT2N5Pp1/b3trIY54JFkjcdQwORQB98UVgeDPE1v4u8K2WrwEZlTEqD+CQfeH51v0AFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFc3488TR+EvB2oaqxHmpGUgU/xSNwv68/hXSV8yfH7xkNX8QReHrSXNrpxJmweGmPb8Bx+JoA8elleeZ5ZWLyOxZmJ5JPU0yiigAooooAt6Zp82qalb2UClpJnCgCvtbwd4eh8MeGLPTIlAKIDIfVu9eFfAHwf9u1aXX7qPMNtxFkdW9a+k6ACs6tGs6gAqza/wAf4VWqza/x/hQBYrzP4h/CLTvF0X2qwWO01EZO8DAf616ZRQB4V8Ovg9deHNdGqatNG7w/6pEOQT6mvZKKKALNr/H+FWKr2v8AH+FWKACs6tGs6gAqza/x/hVarNr/AB/hQBYooooAzqKKKALNr/H+FWKr2v8AH+FWKACs6tGs6gAqza/x/hVarNr/AB/hQBYooooAzqKKKALNr/H+FWKr2v8AH+FWKACs6tGs6gAooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK8Q+PPgM5XxLp8Ax0uQo7+te31Yv7GDUrCazuUDwzKVYEetAHwTRXa/EvwRN4L8RyQqrGymJaBz3HpXFUAFFFFAHrHwO8ef8I54h/sW+l26dqLgKWPEUvQH2B6H8K+p6+AQSrAgkEcgjtX1V8GfiMnirRF0jUJv+JvZIASx5njHRh7joaAPVKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooqvfX1tptjPe3kyw20CF5JGOAoFAHL/ABJ8aQ+CfCc97vX7dMDFaRn+JyOv0HWvjSeeW6uJLid2klkYu7sclieSa6z4j+OLjx14nkvSWSxhzHaQn+FPU+56muPoAKKKKACtjwxoFz4k1+1023RmMrgMQPur3NZMcbSyLGilnY4AHc19VfBv4fR+GdFTVLyIf2jdLnJ/gU9qAO20fQrXw5olpptogVIlwSB949zVyrN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAooooAr/av9j9aPtX+x+tVqKALP8Ax8/7O38aPsv+3+lFr/H+FWKAK/2X/b/Sj7V/sfrVis6gCz9q/wBj9aP+Pn/Z2/jVarNr/H+FAB9l/wBv9KPsv+3+lWKKAK/2r/Y/Wj7V/sfrVaigCz/x8/7O38aPsv8At/pRa/x/hVigCv8AZf8Ab/Sj7V/sfrVis6gCz9q/2P1o/wCPn/Z2/jVarNr/AB/hQAfZf9v9KPsv+3+lWKKAK/2r/Y/Wj7V/sfrVaigCz/x8/wCzt/Gj7L/t/pRa/wAf4VYoAr/Zf9v9KPtX+x+tWKzqALP2r/Y/Wj/j5/2dv41Wqza/x/hQAfZf9v8ASj7L/t/pViigCv8Aav8AY/Wj7V/sfrVaigCz/wAfP+zt/Gj7L/t/pRa/x/hVigCv9l/2/wBKPtX+x+tWKzqAMLxt4ZsvGOgzWVxAvnbSYZCeVavkPxB4fvvDeqy2F/CyOhOCRww9RX2zXFfET4dweN9IZosR6hAMxPj73saAPkairuq6VeaLqMtjfQtFPEcEEdapUAFX9G1i+0DVrfU9OmMN1buGRh/I+oNUKKAPtH4f+PLDx3oK3cDLHexALdW2eY29R6g9jXXV8MeGfE2p+E9ah1TS5zHMh+ZT92Re6sO4r658B/EHSvHelie0cRXsYH2i0Y/Mh9R6r70AddRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRTJpo7eF5ppFjiQFmdzgKB3JoAV3SNGd2CooyzE4AFfMHxk+KR8TXbaDo0x/siBv3sin/AI+HH/so/WrXxa+MLa75ug+HZmTTR8txcrwZ/ZfRf514vQAUUUUAFHWivWvhR8KZ/El1Hq2qxtFpsbBlUjBkNAGx8HPhrI1zF4h1i3HkrzBC46+9fQguQAAI8AdADVOCCO2gjghULHGoVVHYCpKALP8Ax8/7O38aPsv+3+lFr/H+FWKAK/2X/b/Sj7V/sfrVis6gCz9q/wBj9aP+Pn/Z2/jVarNr/H+FAB9l/wBv9KPsv+3+lWKKAK/2r/Y/Wj7V/sfrVaigCz/x8/7O38aPsv8At/pRa/x/hVigCv8AZf8Ab/Sj7V/sfrVis6gCz9q/2P1o/wCPn/Z2/jVarNr/AB/hQAfZf9v9KPsv+3+lWKKAK/2r/Y/Wj7V/sfrVaigCz/x8/wCzt/Gj7L/t/pRa/wAf4VYoAr/Zf9v9KPtX+x+tWKzqALP2r/Y/Wj/j5/2dv41Wqza/x/hQAfZf9v8ASj7L/t/pViigCv8Aav8AY/Wj7V/sfrVaigCz/wAfP+zt/Gj7L/t/pRa/x/hVigCv9l/2/wBKPtX+x+tWKzqALP2r/Y/Wj7V/sfrVaigAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8AH+FWKr3X8H40AWKKzqKACitGigCva/x/hViq91/B+NVqANGs6itGgDOqza/x/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8AH+FWKr3X8H40AWKKzqKACitGigCva/x/hViq91/B+NVqANGs6itGgDOqza/x/hTLrU7W0UmSVcj+EHmudvfEzynEMQUDoTXDicyw2G0qS17LU6KWFq1fhRk/E34bWPjLTmuIvLg1KMZSU8bvY18n6npl1pF9JaXkTRyoSORwfce1fVs97cXBJkkY57ZrnfEfhfTvE9kYL2PEij93MnDIfb29q8hcSU3UScHy9+v3HZ/ZkuW/NqfNFFdD4o8Hal4XuitxGZLVj+7uEHyt9fQ+1c9X0NKrCrBTpu6Z5s4Sg+WSswq/o+s6hoGpxajpl09tdRHKuh/Q+o9qoUVoSfVPw6+NOmeKEj0/WWisNWxgFjiKY/7JPQ+xr1XqMivgEEg5Bwa9R8DfG3XPC6x2WpA6npq4AWRv3sY/2W7/AENAH1dRXL+FfiD4c8YQg6XqEf2jGWtZTtlX/gJ6/UV1FABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRUF3eW1hbPcXlxFbwIMtJK4VQPcmvHvGnx/0zTBLZ+Gol1C6HH2l+IVPqO7fyoA9S8Q+JdI8L6a99q97HbxKPlBPzOfRR1Jr5f+I3xd1TxrJJY2m6y0YHiEH5pfdz/SuK1/xHq3ifUWv9XvZLmdum48KPRR0ArLoAKKKKACipIIJbmdIYI3klc4VEGST9K9c8GfC9Lcx6hr6B5R8yWnUKfVvX6Vx4zHUcJDmqP0XVm1DDzrStEi+FXwpfxDcRarrP7mwU7o4mGGl9/pX09a2sFlbR29tGscMYwqqOAK84RmjACEqB0A4rQt9ZuoMAtvUdjXjUOI6cnarG3pqd1TLJJe47nWUVXsvEdrckLJ+6b36VrpIki7kYMPUGveoYqjXV6Ukzz6lKdN2krENr/H+FWKr3X8H41WrczNGs6itGgDOqza/x/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8AH+FWKr3X8H40AWKKzqKACitGigCva/x/hViq91/B+NVqANGs6itGgDOqza/x/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqK0aKACiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/wAfP+zt/Gj7L/t/pQBWrRqv9l/2/wBKPtX+x+tAFiq91/B+NH2r/Y/Wj/j5/wBnb+NAFairP2X/AG/0o+y/7f6UAWKKr/av9j9aPtX+x+tABdfwfjVarP8Ax8/7O38aPsv+3+lAFatGq/2X/b/Sj7V/sfrQBYqvdfwfjR9q/wBj9aP+Pn/Z2/jQBWoqz9l/2/0o+y/7f6UAWKKr/av9j9aPtX+x+tABdfwfjVarP/Hz/s7fxo+y/wC3+lAFatGq/wBl/wBv9KPtX+x+tAFiq91/B+NH2r/Y/Wj/AI+f9nb+NAFairP2X/b/AEo+y/7f6UAWKKr/AGr/AGP1o+1f7H60AF1/B+NVqs/8fP8As7fxrO1a5TTrfdvzI33Ris61aFGDqTdkioQlOSjHcW5u4bVC0rAe3esW/wDEk9wGjhHlp6jrWRPcSXEheRiTUVfFY7O61duNL3Y/ie5h8BCnrPVjmdnYszEk9zTaKK8Ru+53hRRRQBFc2sF5bvb3MKSwuMMjjINeUeKvhO6b7zw+xdeptHPI/wB0/wBDXrlFdeEx1bCS5qT+XRmNbDwrK0kfKdxbT2k7QXMLxSocMjrgioq+mdd8MaT4ih2ahaq7gYWVeHX6GvKvEHwn1OwLTaTJ9ug67D8sgH8jX12DzzD17Rqe7Lz2+/8AzPHr4CpT1jqjzuipZ7ea1maK4ieKReCrqQRUVe2nfVHAPhmlt5lmhkeORDlXRsEH2Nek+Gfjj4s0AJDdSx6parxsuvvgezjn8815nRQB9TaB+0B4W1MImpRz6XMevmDemf8AeH+Fei6Z4k0TWow+m6rZ3QPQRTAn8utfClOjlkhcPG7Iw6MpwRQB9+0V8S6d8QfF2lYFp4gv1UdFaUuPybNdNZ/HjxzagB7y2uAP+etuM/pigD60or5jh/aM8TouJdN02U+u1l/rVpf2k9aA50GwJ/66PQB9JUV80yftI6+w/d6NpyH3Zz/Ws65/aE8YzZ8mPT4Af7sJYj8zQB9T1HNPFbxl5pUjQdWdgAPxNfHt98YfHV+Cra5LCp7QIqfyFcrf63quqOWv9Su7knn97MzfzNAH17rfxV8G6CGW41qGaVf+WVsfNb9OK8t8R/tHTuHh8O6SsXYXF224/UIOPzNeC0UAbfiDxfr3iicy6xqU9zzkRlsIv0UcViUUUAFFFbuh+ENa8QOPsVm/kk4M0nyoPx7/AIVFSrCnHmm7LzKjGUnaKuYVdH4b8Fav4llU28Jitc4a4lGFH09fwr07w78KtL0zZPqb/b7kc7SMRqfp3/Gu+REjQJGqqijAVRgCvnMbxDGPuYZXfd7fJHp0Mtb1q6eRz3hjwVpXhiLNunnXRHz3Eg+b8PQV0dFFfK1a1StNzqO7Z60IRguWKsgooorMoKt2mpXNk2YpDj+6elVKKunUnTlzQdmKUVJWkjrLbX47zYkw2OO/Y1oAgjIORXB9K2dI1QxSLBOx2McA9cV9PlueuTVLE/f/AJnk4rL0lz0vuOkrRqsLYEAh+D7Uv2r/AGP1r6o8ksVXuv4Pxo+1f7H60f8AHz/s7fxoArUVZ+y/7f6UfZf9v9KALFFV/tX+x+tH2r/Y/WgAuv4PxqtVn/j5/wBnb+NH2X/b/SgCtWjVf7L/ALf6Ufav9j9aALFV7r+D8aPtX+x+tH/Hz/s7fxoArUVZ+y/7f6UfZf8Ab/SgCxRVf7V/sfrR9q/2P1oALr+D8arVZ/4+f9nb+NH2X/b/AEoArVo1X+y/7f6Ufav9j9aALFV7r+D8aPtX+x+tH/Hz/s7fxoArUVZ+y/7f6UfZf9v9KALFFV/tX+x+tH2r/Y/WgAuv4PxqtVn/AI+f9nb+NH2X/b/SgCtWjVf7L/t/pR9q/wBj9aALFFV/tX+x+tH2r/Y/WgCtRRRQBZtf4/wqxVe1/j/CrFABWdWjWdQAVZtf4/wqtVm1/j/CgCxRRRQBnUUUUAWbX+P8KsVXtf4/wqxQAVnVo1nUAFWbX+P8KrVZtf4/woAsUUUUAZ1FFFAFm1/j/CrFV7X+P8KsUAFZ1aNZ1ABVm1/j/Cq1WbX+P8KALFFFFAGdRRRQBZtf4/wrk/E0jNqewnhVGK6y1/j/AArO1nRf7QIljYLKB3715WcYeriMM4UtXe514KrGnVvM4qirk+mXduxDwtgdwKqFGBwVIP0r4OdKcHaaaPoIzjJXTEopcEdaSoKCiiikAUUUUwCiiigDP1TQ9M1qLy9QsopxjAZl+YfQ9a8/1j4O2sxaTSL5oD2inG5fzHI/WvUKK68Nj8Rhv4Uml26fcY1cPTq/Gj511T4f+JNKLGTT2mjH8cB3j9Oa5qSN4nKSIyMOqsMEV9X1TvdI07UkKXtjb3A/6aRgn869uhxJNaVoX9NDhqZZF/BL7z5aor3+9+F/hi8JKWslsx/54yED8jWBd/Bi1bJs9WlQ9hLGG/livTp5/g5/E2vVf5XOSWXVltqeP0V6RcfBrWkz9nvbSUds7l/oay5/hX4pgBP2WB1HdZl/riu2GZYSe1Rfl+Zg8LWW8WcXRW5ceEdat8brQvnP+qYPjHrjOKda+C/EV5Gz2+k3LqvUiM8V2RlGSvF3MWmtGYNFav8AwjWsBip0+4BBwcxn/CtK28AeILsgRW0WTjgzqCM9MjNTUq06avN29RxhKWkVc5iiu+g+EPiWUjzDaQj/AGpSf5CtW2+C9ySPterxKO4jiJP6muKebYOG9Rfn+RvHB15bRPLKK9vs/hBocBBubm6uD6ZCj9K6Sw8F+HdNINvpNuXHR5F3n9a4avEWFj8CcvwOiGW1X8TSPnzT9C1XVWC2NhPPn+JUOPz6V2uk/CHV7va+o3MNkh6qPnf8hx+te1qqooVFCgdgMUteVX4ixE9KSUfxf+X4HXTy2nH43c5LRPhx4f0YrIbc3c6/8tLj5ufYdK6xVVFCqoVR0AGAKWivErYirWlzVZNvzO6FOEFaKsFFFFZFhRRRQAUUUUgCiilwT2NMBKAcHIqWO2mlIEcTNn0Fatj4durh1My+XH3z1rooYSvWlanFsznWpwV5M6jSpGl02BmBztxzUVXYIlggSJfuqMCqVfpFGLhTjGW6SPmJtOTaCrNr/H+FVqs2v8f4VoSWKKKKAM6iiigCza/x/hViq9r/AB/hVigArOrRrOoAKs2v8f4VWqza/wAf4UAWKKKKAM6iiigCza/x/hViq9r/AB/hVigArOrRrOoAKs2v8f4VWqza/wAf4UAWKKKKAM6iiigCza/x/hViq9r/AB/hVigArOrRrOoAKKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqAAgHqKuG2gY5MKE/wC7VOtGk4p7oabWxVfTbORtzW6E/SqN5otiWUiHb9DWxVe6/g/GsJYWhP4oJ/ItVqi2kzF/sSy/55n86iPh+2J++4rWorKWW4SW9NFrFVltJlP/AIRa0/56SUf8Itaf89JK3aKj+ysH/wA+0P63X/mOdm8NWse3Ej81D/wj9t/feuguv4PxqtR/ZWD/AOfaD63X/mMj/hH7b++9Wx4WswfvvVytGj+ysH/z7QfW6/8AMZX/AAjunf8API/nUNxoNgm3bGec9626r3X8H41r9Qwv/PtfcT9Yq/zMy10yzVQPJU/Wl/s60/54LVqitFhaC+wvuRPtan8zLYtLcAAQR4H+zQbS2IwYIz/wEVNRWns4dkTzS7lG4tbdAoWGMA5P3RUSoiAhVVQfQYq3dfwfjVartYkj8iH/AJ5J/wB8irxs7Zjk28ZP+6Kq1o0mk9xptbEP2S3/AOeEf/fIqneafaMysYEyc9q0qr3X8H41Do05aOK+4anJbMzP7OtP+eC1HJpFnIcmLH0NXqKzlhMPJWcF9yKVaotpMj/4R3Tv+eTfnTX8OaeykBGU+ua16KzeX4V/8u19xX1ir/MznZvDVrHtxI/NQ/8ACP239966C6/g/Gq1Z/2Vg/8An2ivrdf+YyP+Eftv771b/wCEWtP+eklXK0aP7Kwf/PtB9br/AMxhf8ItZ/8APSSopvDVrHtxI/NdFVe6/g/Gj+ysH/z7QfW6/wDMYaaFaKMMGb3zT/7Fsv8AnmfzrQorRZfhUrKmvuJeJrP7TJBpFgAB9mTipksrZF2rBHj6VPRW0cPSj8MUvkQ6k3u2VLiNECBEVRz0FQ1Zuv4PxqtWqSWxAVo1nVo0wCq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACiiigCv9q/2P1o+1f7H61WooAs/8fP+zt/Gj7L/ALf6UWv8f4VYoAr/AGX/AG/0o+1f7H61YrOoAs/av9j9aP8Aj5/2dv41Wqza/wAf4UAH2X/b/Sj7L/t/pViigCv9q/2P1o+1f7H61WooAs/8fP8As7fxo+y/7f6UWv8AH+FWKAK/2X/b/Sj7V/sfrVis6gCz9q/2P1o/4+f9nb+NVqs2v8f4UAH2X/b/AEo+y/7f6VYooAr/AGr/AGP1o+1f7H61WooAs/8AHz/s7fxo+y/7f6UWv8f4VYoAr/Zf9v8ASj7V/sfrVis6gCz9q/2P1o/4+f8AZ2/jVarNr/H+FAB9l/2/0o+y/wC3+lWKKAK/2r/Y/Wj7V/sfrVaigCz/AMfP+zt/Gj7L/t/pRa/x/hVigCv9l/2/0o+1f7H61YrOoAs/av8AY/Wj/j5/2dv41Wqza/x/hQAfZf8Ab/Sj7L/t/pViigCv9q/2P1o+1f7H61WooAs/8fP+zt/Gj7L/ALf6UWv8f4VYoAr/AGX/AG/0o+1f7H61YrOoAs/av9j9aP8Aj5/2dv41Wqza/wAf4UAH2X/b/Sj7L/t/pViigCv9q/2P1o+1f7H61WooAs/8fP8As7fxo+y/7f6UWv8AH+FWKAK/2X/b/Sj7V/sfrVis6gCz9q/2P1o/4+f9nb+NVqs2v8f4UAH2X/b/AEo+y/7f6VYooAr/AGr/AGP1o+1f7H61WooAs/8AHz/s7fxo+y/7f6UWv8f4VYoAr/Zf9v8ASj7V/sfrVis6gCz9q/2P1o/4+f8AZ2/jVarNr/H+FAB9l/2/0o+y/wC3+lWKKAK/2r/Y/Wj7V/sfrVaigCz/AMfP+zt/Gj7L/t/pRa/x/hVigCv9l/2/0o+1f7H61YrOoAs/av8AY/Wj/j5/2dv41Wqza/x/hQAfZf8Ab/Sj7L/t/pViigCv9q/2P1o+1f7H61WooAs/8fP+zt/Gj7L/ALf6UWv8f4VYoAr/AGX/AG/0o+1f7H61YrOoAs/av9j9aP8Aj5/2dv41Wqza/wAf4UAH2X/b/Sj7L/t/pViigCv9q/2P1o+1f7H61WooAs/8fP8As7fxo+y/7f6UWv8AH+FWKAK/2X/b/Sj7V/sfrVis6gCz9q/2P1o/4+f9nb+NVqs2v8f4UAH2X/b/AEo+y/7f6VYooAr/AGr/AGP1o+1f7H61WooAs/8AHz/s7fxo+y/7f6UWv8f4VYoAr/Zf9v8ASj7V/sfrVis6gCz9q/2P1o+1f7H61WooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6rNr/AB/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8f4VYqvdfwfjQBYorOooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6rNr/AB/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8f4VYqvdfwfjQBYorOooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6rNr/AB/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8f4VYqvdfwfjQBYorOooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6rNr/AB/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8f4VYqvdfwfjQBYorOooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6rNr/AB/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8f4VYqvdfwfjQBYorOooAKK0aKAK9r/H+FWKr3X8H41WoA0azqK0aAM6itGigAoqv9q/2P1o+1f7H60AF1/B+NVqs/8AHz/s7fxo+y/7f6UAVq0ar/Zf9v8ASj7V/sfrQBYqvdfwfjR9q/2P1o/4+f8AZ2/jQBWoqz9l/wBv9KPsv+3+lAFiiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/AMfP+zt/Gj7L/t/pQBWrRqv9l/2/0o+1f7H60AWKr3X8H40fav8AY/Wj/j5/2dv40AVqKs/Zf9v9KPsv+3+lAFiiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/x8/7O38aPsv8At/pQBWrRqv8AZf8Ab/Sj7V/sfrQBYqvdfwfjR9q/2P1o/wCPn/Z2/jQBWoqz9l/2/wBKPsv+3+lAFiiq/wBq/wBj9aPtX+x+tABdfwfjVarP/Hz/ALO38aPsv+3+lAFatGq/2X/b/Sj7V/sfrQBYqvdfwfjR9q/2P1o/4+f9nb+NAFairP2X/b/Sj7L/ALf6UAWKKr/av9j9aPtX+x+tABdfwfjVarP/AB8/7O38aPsv+3+lAFatGq/2X/b/AEo+1f7H60AWKr3X8H40fav9j9aP+Pn/AGdv40AVqKs/Zf8Ab/Sj7L/t/pQBYoqv9q/2P1o+1f7H60AF1/B+NVqs/wDHz/s7fxo+y/7f6UAVq0ar/Zf9v9KPtX+x+tAFiq91/B+NH2r/AGP1o/4+f9nb+NAFairP2X/b/Sj7L/t/pQBYoqv9q/2P1o+1f7H60AF1/B+NVqs/8fP+zt/Gj7L/ALf6UAVq0ar/AGX/AG/0o+1f7H60AWKr3X8H40fav9j9aP8Aj5/2dv40AVqKs/Zf9v8ASj7L/t/pQBYoqv8Aav8AY/Wj7V/sfrQAXX8H41Wqz/x8/wCzt/Gj7L/t/pQBWrRqv9l/2/0o+1f7H60AWKr3X8H40fav9j9aP+Pn/Z2/jQBWoqz9l/2/0o+y/wC3+lAFiiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/wAfP+zt/Gj7L/t/pQBWrRqv9l/2/wBKPtX+x+tAFiq91/B+NH2r/Y/Wj/j5/wBnb+NAFairP2X/AG/0o+y/7f6UAWKKr/av9j9aPtX+x+tABdfwfjVarP8Ax8/7O38aPsv+3+lAFatGq/2X/b/Sj7V/sfrQBYqvdfwfjR9q/wBj9aP+Pn/Z2/jQBWoqz9l/2/0o+y/7f6UAWKKr/av9j9aPtX+x+tABdfwfjVarP/Hz/s7fxo+y/wC3+lAFatGq/wBl/wBv9KPtX+x+tAFiiq/2r/Y/Wj7V/sfrQBWooooAs2v8f4VYqva/x/hVigArOrRrOoAKs2v8f4VWqza/x/hQBYooooAzqKKKALNr/H+FWKr2v8f4VYoAKzq0azqACrNr/H+FVqs2v8f4UAWKKKKAM6iiigCza/x/hViq9r/H+FWKACs6tGs6gAqza/x/hVarNr/H+FAFiiiigDOooooAs2v8f4VYqva/x/hVigArOrRrOoAKs2v8f4VWqza/x/hQBYooooAzqKK848efFnTfCqNbWRS7v+hQHhPrQB6ULq3s4JZrmZIo1wSztgVx+s/GLwho5ZTf/aJFOCsIzXzL4k8fa/4nmY3l66xHpEhwoFcwTk5NAH0TqH7R1oqOLDSXZwflMjcEVhf8ND3/AP0B4P8Avo14tHDLKwWONnJ7KM1L9gvP+fWb/vg0Ae3WX7Q7eaftukLsxx5bc11eg/Hnw1dNsvY5rRmPUjIFfMrWV0ilmt5QB3KGoCCOoxQB906P4m0bXoFl06/hmDdFDAN+Va1fBlhql9pc6zWV1LC6nIKNivZPBHx6vbaaGy8RKJoCQv2gfeX3NAHv1FVNN1Oz1eyS7sZ0mgccMpq3QBZtf4/wqxVe1/j/AAqxQAVnVo1nUAFWbX+P8KrVw3jT4q6V4Nt5IYmW61BhhY0OQp96APRpp4beMyTypGg6s7ACuI1v4u+EdEd45L/z5UOCkIz+tfNHij4jeIvFU7G8vXSHPEUZworkySxJJJJ7mgD6Av8A9oSzRZBY6W7sD8rSNwayv+Gh7/8A6A8H/fRrxZIpJWAjRmJ7AZqX7Bef8+s3/fBoA9vsP2jJ47j/AErR4/KPXYxzXV6Z+0F4buwBeW89sxbHqBXzI1ldKpZraUAdSUNQkEdRigD7k0XxboXiBA2m6jDMSM7N2G/KrNfDdjqN5ptws9ncSQyKchkbFeteDvjlf2UkVpry/aLfgecPvAUAfRVWbX+P8KyNI1ix1zT477T51lgcZBHb61r2v8f4UAWKKKKAM6iiigCza/x/hViq9r/H+FWKACs6tGs6gAqza/x/hVarNr/H+FAFiiiigDOooooAs2v8f4VYqva/x/hVigArOrRrOoAKs2v8f4VWqza/x/hQBYooooAzqKKKALNr/H+FWKr2v8f4VYoAKzq0azqACrNr/H+FVqs2v8f4UAWKKKKAM6iiigCza/x/hViq9r/H+FWKACs6tGs6gAooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKK4L4qeNF8J+HGjhb/TboFYh6DuaAMn4tfFqLQoZNF0WVXv3G2SVTxGK+aJ55bmd5pnZ5HO5mY5JNFxPLdTvPM5eRzuZmOSTXpnws+Flz4svU1DUI2i0uM55H+s9hQByvhfwJrfiu4RbK1cQE4aZhhRXtvh34E6LYKsmrSteTA52jha9Zh02z0q0htbKBIYUGAqDFOoAwtP8G+HtMCfZdKtlKdGKZNdH/Zen/wDPha/9+V/wqGtGgChPoml3ETRS6dasjdR5S81xviT4TeFNYUH7AttIQcNDxXoNV7r+D8aAPlvxh8FdX0NJbvTW+2Wi5OB94CvLpI3hkaORCjqcFWGCK+7CARgjIry/4kfCqz8RWcl9pUKQaigLYUYElAHkHw1+JV74K1JYpXaXTJDiSMn7vuK+stI1az1vTYb+xlWWCUZBB6e1fC17ZXGnXktpdRNFNE21lYdK9X+CnxCk0PVU0O/lJsLhsR5/gagD6Yuv4PxqtVi5IIQjoc1XoAK0azq5/wCJHjGLwd4XnuVkUXkg2wKepPrQBynxb+KqeGYJNH0pw2pSLh3H/LMf418w3N1PeXD3FxI0krnLMxySal1HUbrVb+W9vJWlnlbczGu7+Gnw0ufF14l7dqY9Ljb5mP8AH7CgDnPDPgrWvFc4TTrVmjzhpSMKK9r8NfAbS7Ly59ZuGupQPmiXha9U0vSbHRbJLSwt0hhUdFHX61doAoad4I8N6UqC00i2Up0Zkya1f7L0/wD58LX/AL8r/hVuigDJv9G0yaIRyafalGyCPKXn9K5PVvhf4U1ZW8zTUhYjG6LjFd1dfwfjVagD5w8XfA3UdLjmvNHlF1ApyIv4gK8luLea1maGeNo5FOGVhgivumuC+J3wrs/Fdg95p0SQanGCQVGBJ7GgDwn4c/Ee+8E6mqszS6dIcSxE9PcV9V6frVjr+mW9/YTLLDIM8Hp7GviPUNPutLvpbO8iaKeI4ZWFd/8ACTx0/hrXEsbuUnT7k7SCeEPqKAPqWimo6yRq6EFWGQR3FOoA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACiiigCv9q/2P1o+1f7H61WooAs/8fP+zt/Gj7L/ALf6UWv8f4VYoAr/AGX/AG/0o+1f7H61YrOoAs/av9j9aP8Aj5/2dv41Wqza/wAf4UAH2X/b/Sj7L/t/pViigCv9q/2P1o+1f7H61WooAs/8fP8As7fxo+y/7f6UWv8AH+FWKAK/2X/b/Sj7V/sfrVis6gCz9q/2P1o/4+f9nb+NVqs2v8f4UAH2X/b/AEo+y/7f6VYooAr/AGr/AGP1o+1f7H61WooAs/8AHz/s7fxo+y/7f6UWv8f4VYoAr/Zf9v8ASj7V/sfrVis6gCz9q/2P1o/4+f8AZ2/jVarNr/H+FAB9l/2/0o+y/wC3+lWKKAK/2r/Y/Wj7V/sfrVaigCz/AMfP+zt/Gj7L/t/pRa/x/hVigCv9l/2/0o+1f7H61YrOoAs/av8AY/Wj/j5/2dv41Wqza/x/hQAjWwVSxkwAMnivkP4reJW8QeM7oJKzW1u3lxg9OK+nfiFrv/CPeCtQvlwZPLKIM9zxXxXNK088krnLOxYn60AdH4E8MSeKvFFtYhT5IYNKR2UV9j6dDb6Xp8NlawBIYVCqBxXlPwO8Lppnhs6vKoNxefdPoter0AWf+Pn/AGdv40fZf9v9KLX+P8KsUAV/sv8At/pR9q/2P1qxWdQBZ+1f7H60f8fP+zt/Gq1WbX+P8KAD7L/t/pR9l/2/0qxRQB8+fHbwWkg/4Se0UIRhZ0Hf3rwaGV4JkmjYq6MGUjsRX29q+mQaxpVxY3KB45kK4Pr2r4y8R6RJoev3mnSrtMMhAHtQB9Z/DXxKPF/g61uHbE9uBFL3yf8AIrsPsv8At/pXzl+zxrssHiG60hmJinj3gZ4BFfStAFb7LgZL/pXyn8afFR8QeMZLeGTda2g2KAeM96+l/GmrjQvCGpX/AHSEhfqeK+I7mdrm5lnc5aRixJ96ANbwp4dufE+v2+m26k72Bcjsvevsjw/olro+i22m2iCOO3UA4H3j3P6V4/8AATwysFhca9Mv7yU+XFnsO9e6Wv8AH+FAB9l/2/0o+y/7f6VYooAr/av9j9aPtX+x+tVqKALP/Hz/ALO38aPsv+3+lFr/AB/hVigCv9l/2/0o+1f7H61YrOoA8i+N3gddX086/YQAXVuP3wX+JfWvm8EowYHDA5B9K+5ry1jvbOa1lGUlQo30Ir428ZaG3h3xTe6c3RJCV+hoA+lvg94hPibwbEs0n+k2n7p88kjsa9D+y/7f6V8w/APXX0/xmdPaTEN2hGCeM19TUAV/tX+x+tH2r/Y/Wq1FAFn/AI+f9nb+NH2X/b/Si1/j/CrFAFf7L/t/pR9q/wBj9asVnUAWftX+x+tH/Hz/ALO38arVZtf4/wAKAD7L/t/pR9l/2/0qxRQBX+1f7H60fav9j9arUUAWf+Pn/Z2/jR9l/wBv9KLX+P8ACrFAFf7L/t/pR9q/2P1qxWdQBZ+1f7H60f8AHz/s7fxqtVm1/j/CgA+y/wC3+lH2X/b/AEqxRQBX+1f7H60fav8AY/Wq1FAFn/j5/wBnb+NH2X/b/Si1/j/CrFAFf7L/ALf6Ufav9j9asVnUAWftX+x+tH/Hz/s7fxqtVm1/j/CgA+y/7f6UfZf9v9KsUUAV/tX+x+tH2r/Y/Wq1FAFn/j5/2dv40fZf9v8ASi1/j/CrFAFf7L/t/pR9q/2P1qxWdQBZ+1f7H60fav8AY/Wq1FABRWjRQBXtf4/wqxVe6/g/Gq1AGjWdRWjQBnVZtf4/wqxVe6/g/GgCxRWdRQAUVo0UAV7X+P8ACrFV7r+D8arUAaNZ1FaNAGdVm1/j/CrFV7r+D8aALFFZ1FABRWjRQBXtf4/wqxVe6/g/Gq1AGjWdRWjQBnVZtf4/wqxVe6/g/GgCxRWdRQAUVo0UAV7X+P8ACrFV7r+D8arUAaNZ1FaNAGdVm1/j/CrFV7r+D8aAPH/2idQkg8M2Nmo+SeUlj9K+brSE3F3DCP43C/ma9n/aGmk/tPTId58vyy23tnNeWeEo/N8WaYm3cDOvGM96APr/AMNWC6Z4b0+0QACOFc4HfFataCgKoUAAAYAHaloAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8f4VYqvdfwfjQBYorOooAK+Y/jrpIsfGgu1UBbqMNx3Pevq2vBP2kIIvs+kz7B5pLLu74oA8s+F2p/2V8QdLmJba0gRgvfNfZ1fB+iTyW2t2U0Rw6zKQfxr7ZtHaSygdjlmjUk++KAPP/j5q7WHgdbRCwa7l28egr5ZjQySKg6sQBXuv7Q91KG0q1DfuiC+PfNeMaFbrda9YwPna86g4+tAH134E0saR4L0212lW8oOwPqea6y1/j/CnWkK29lBApyscaoM+gGKbdfwfjQBYorOooAKK0aKAK9r/AB/hViq91/B+NVqANGs6itGgDOr5z+P+kx23iC01CNcG4jw5A4yK+na8Z/aJsGn8LWN2CAIZiCO5zigDwXwTey2HjLS7iEgOs6jJ+tfb6nKg+or4JsX8u/t33bdsinPpzX2zo8qz6LZSI4dWgQ7h34FAF2itGigCva/x/hViq91/B+NVqANGs6itGgDOqza/x/hViq91/B+NAFiis6igAorRooAr2v8AH+FWKr3X8H41WoA0azqK0aAM6rNr/H+FWKr3X8H40AWKKzqKACitGigCva/x/hViq91/B+NVqANGs6itGgDOqza/x/hViq91/B+NAFiis6igAorRooAr2v8AH+FWKr3X8H41WoA0azqK0aAM6itGigAoqv8Aav8AY/Wj7V/sfrQAXX8H41Wqz/x8/wCzt/Gj7L/t/pQBWrRqv9l/2/0o+1f7H60AWKr3X8H40fav9j9aP+Pn/Z2/jQBWoqz9l/2/0o+y/wC3+lAFiiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/wAfP+zt/Gj7L/t/pQBWrRqv9l/2/wBKPtX+x+tAFiq91/B+NH2r/Y/Wj/j5/wBnb+NAFairP2X/AG/0o+y/7f6UAWKKr/av9j9aPtX+x+tABdfwfjVarP8Ax8/7O38aPsv+3+lAFatGq/2X/b/Sj7V/sfrQBYqvdfwfjR9q/wBj9aP+Pn/Z2/jQBWoqz9l/2/0o+y/7f6UAWKKr/av9j9aPtX+x+tABdfwfjVarP/Hz/s7fxo+y/wC3+lAFatGq/wBl/wBv9KPtX+x+tAFiq91/B+NH2r/Y/Wj/AI+f9nb+NAHzj+0N/wAhrTP+uJ/ma4j4WKG+ImkhgCPN6Gu+/aLtZI9V0uXBMZiI3Y4zmvLfBcrw+MdLaNyjeeoyPrQB9w0VWF1x9z9aX7V/sfrQAXX8H41Wqz/x8/7O38aPsv8At/pQBWrRqv8AZf8Ab/Sj7V/sfrQBYqvdfwfjR9q/2P1o/wCPn/Z2/jQBWoqz9l/2/wBKPsv+3+lAFivCf2kf+QfpH++1e3fav9j9a8L/AGjLhZbLSU4DBmOM80AeDaZ/yFLX/rqv86+3LD/kH23/AFyX+Qr4l0pS+rWiqCSZV4H1r7jsbT/iX22X/wCWS9vYUAeAftEf8fuk/wDXNv5mvJfDH/Iz6b/18J/OvZ/2jNNlRdKvMgxAMn414p4fmS38QWE0hwiTqSfxoA+60/1a/QVDdfwfjUVvfLNbRSouUdAwOexFS/8AHz/s7fxoArUVZ+y/7f6UfZf9v9KALFFV/tX+x+tH2r/Y/WgAuv4PxqtVn/j5/wBnb+NH2X/b/SgCtWjVf7L/ALf6Ufav9j9aALFeUftAf8iEn/XcV6f9q/2P1ryH9oHUlXwfbWxjOZZuDn0oA+Z1++v1r7P8Ff8AIl6R/wBe618a2iCS8hRujOAfzr7g0HTY7bQNPhibCLbpgY9s0AbNFV/tX+x+tH2r/Y/WgAuv4PxqtVn/AI+f9nb+NH2X/b/SgCtWjVf7L/t/pR9q/wBj9aALFV7r+D8aPtX+x+tH/Hz/ALO38aAK1FWfsv8At/pR9l/2/wBKALFFV/tX+x+tH2r/AGP1oALr+D8arVZ/4+f9nb+NH2X/AG/0oArVo1X+y/7f6Ufav9j9aALFV7r+D8aPtX+x+tH/AB8/7O38aAK1FWfsv+3+lH2X/b/SgCxRVf7V/sfrR9q/2P1oALr+D8arVZ/4+f8AZ2/jR9l/2/0oArVo1X+y/wC3+lH2r/Y/WgCxVe6/g/Gj7V/sfrR/x8/7O38aAK1FWfsv+3+lH2X/AG/0oAsUVX+1f7H60fav9j9aAC6/g/Gq1Wf+Pn/Z2/jR9l/2/wBKAK1aNV/sv+3+lH2r/Y/WgCxRVf7V/sfrR9q/2P1oArUUUUAWbX+P8KsVXtf4/wAKsUAFZ1aNZ1ABVm1/j/Cq1WbX+P8ACgCxRRRQBnUUUUAWbX+P8KsVXtf4/wAKsUAFZ1aNZ1ABVm1/j/Cq1WbX+P8ACgCxRRRQBnUUUUAWbX+P8KsVXtf4/wAKsUAFZ1aNZ1ABVm1/j/Cq1WbX+P8ACgCxRRRQBnUUUUAWbX+P8KsVXtf4/wAKsUAFZ1aNZ1ABVm1/j/Cq1WbX+P8ACgDxr9oyzll8P6dcqv7uKUhj9a+dbC4NrqFvOCQY5FbI69a+wfitoP8Ab/gK+iVcywr5qfhXxuylWKkYIODQB9u6FeLqGhWN0nSSFT19q0K8u+CPiVdW8K/2dK6+fZnaBnkrXqNAFm1/j/CrFV7X+P8ACrFABWdWjWdQAVZtf4/wqtXgniv4zeKfD3iW9sIbaGOKN8IJI+SPWgD6Mor538JfH3U7nXoLbXIofskp2F0ULtJ719CwzRzwpLE4eNxlWU5BFAFGvmr49aot34uhs1IItogDg9zX0bfXkdhYT3cpxHChdvwr4x8U6u+u+Jb7UHYnzZSRn0oA0/hvpp1Tx7pVvnA84MTjPSvtQAAYHAr5j/Z60c3Xiu41F1Oy2i4JHGTX05QB5H+0Fp63PgmG6JO63m4A9/8A9VfL8LmOZHHVWBr7W+IGjf274J1KzUZcxF14zyOa+KZY2ileNhhlJBoA+0PCF/8A2l4S0y6ypLQKDt6AgYrpLX+P8K8Y+BHiVL3QJdGlk/f2zbkBPVa9ntf4/wAKALFFFFAGdRRRQBZtf4/wqxVa2ziTHXjFeA+MPjD4z8M+JLrTpba2jVGPl5QHK9qAPoes6vn3QP2gdafWrZNXS3+xM4EhRACB6171Y3tvqNnFd2sqyQyLuVlNAFivnz9oPVRLqlhpqSk+Um907ZNe/wA80dtbyTysFjjUsxPYCvjzx/ry+IvGN9fJ/qy5VPoKAKPhOybUPFWm2yx+ZvnXK+ozX3HDGsMEcSDCooUD0AFfKvwJ0NdU8crdSDKWaeZ+Pavq2gDOooooAs2v8f4VYqva/wAf4VYoAKzq0azqACrNr/H+FVqs2v8AH+FAFiiiigDOooooAs2v8f4VYqva/wAf4VYoAKzq0azqACrNr/H+FVqs2v8AH+FAFiiiigDOooooAs2v8f4VYqva/wAf4VYoAKzq0azqACrNr/H+FVqs2v8AH+FAFiiiigDOooooAs2v8f4VYqva/wAf4VYoAKzq0azqACiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBWooooA0aKKKAK91/B+NVqs3X8H41WoAK0azq0aACq91/B+NWKr3X8H40AVqKKKANGiiigCvdfwfjVarN1/B+NVqACtGs6tGgAqvdfwfjViq91/B+NAFaiiigDRooooAr3X8H41WqzdfwfjVagArRrOrRoAKr3X8H41YqvdfwfjQBTmiSeF4pBlHUqw9Qa+QfiN4Yk8L+Lbq22kQSMZIj6g19g15x8XfBX/AAk/h83dsv8AptoCy4HLD0oA8K+Gfi4+D/FsF2/NvJ+7lGex719j2l1DfWkV1buHhlUMrDuK+CJEeKRo3Uq6nBB7GvafhF8Wm0l4tB1uTNmx2wyk/cPoaAPoy6/g/Gq1SyzRzxRSxOrxsMqynIIqKgArRrOrRoAK8s+MvgJPEuii/soR/aNuC3yjlx6V6nVa7/g/GgD4Mlikt5milVkkQ4ZTwQa9v+DfxIELL4f1admDHFvIx6e1P+MXw1EYl8R6Wh5OZ4lH6ivDYpZIJVkjZkkQ5DA4INAH0p8cPiDDpult4esZN11cD96yn7q+lfNKq0jhVBLMcAepqW7u7i+uGnupnllbqznJr0f4P+AJfFWupf3C7bC0YMxI++fSgD2r4V+Fj4a8FWvnLi5uv3r8cgHoK7ep50WNI0UAKowAOwqCgBGUOpVhlSMEHvXyh8XfDA8N+NrlYYyttcHzYzjjmvrCuQ+LPgj/AIS/wwxtwovbbMiHHLAdqAPmn4f+KT4R8WWuotuMIbbKoPVTX2Hb6jb6tp1tfWrh4Zl3KQfpXwvcW8trcSQTIUkjYqykYINej/DL4n3Pha6j0+/dpdMdsYJ/1fuKAPqOiq9le2+o2kd1ayrLDIMqymrFAGjRRRQBXuv4Pxrzj4neA4fFuiPLbxouowDcj45YDtXo91/B+NVqAPha5tpbO5kt50KSxsVZT2Ney/Bb4mNpV2nh/VpwLKQ/uXb+BvStv4w/DVtQRte0iFRLGuZ41GNw9a+fPmjfurKfoQaAPqH41ePbbSfDjaTY3KNe3Yw2w52pXy7yT6k1JcXU93L5lxK8r4xuc5OK7T4YeDZfFfiWIyR5srdg8zEccdqAPafgt4ZbRPCf2yeMLcXh3cjkLXplRwQx28CQxKFjRQqqOwFSUAaNFFFAFe6/g/Gq1Wbr+D8arUAFaNZ1aNABVe6/g/GrFV7r+D8aAK1FFFAGjRRRQBXuv4PxqtVm6/g/Gq1ABWjWdWjQAVXuv4PxqxVe6/g/GgCtRRRQBo0UUUAV7r+D8arVZuv4PxqtQAVo1nVo0AFV7r+D8asVXuv4PxoArUUUUAaNFFFAFe6/g/Gq1Wbr+D8arUAFaNZ1aNABRRRQBX+1f7H60fav9j9arUUAWf8Aj5/2dv40fZf9v9KLX+P8KsUAV/sv+3+lH2r/AGP1qxWdQBZ+1f7H60f8fP8As7fxqtVm1/j/AAoAPsv+3+lH2X/b/SrFFAFf7V/sfrR9q/2P1qtRQBZ/4+f9nb+NH2X/AG/0otf4/wAKsUAV/sv+3+lH2r/Y/WrFZ1AFn7V/sfrR/wAfP+zt/Gq1WbX+P8KAD7L/ALf6UfZf9v8ASrFFAFf7V/sfrR9q/wBj9arUUAWf+Pn/AGdv40fZf9v9KLX+P8KsUAV/sv8At/pR9q/2P1qxWdQBZ+1f7H60f8fP+zt/Gq1WbX+P8KAD7L/t/pR9l/2/0qxRQBX+1f7H60fav9j9arUUAWf+Pn/Z2/jR9l/2/wBKLX+P8KsUAV/sv+3+lH2r/Y/WrFZ1AFn7V/sfrR/x8/7O38arVZtf4/woAPsv+3+lIbMMCC2QeCMVZooA+ePi18K9zy69oMGAfmngX+YrwghkYggqwPI7g192MqupVgCpGCD3rx3x58FYNVln1LQ3ENy3zGDHDH2oA808G/FfW/C7R28spurEHmNzkge1e7+HPiv4W8QIoa+FnOePLmGP1r5b1fw/qmhXLQahZywsDjJXg/jWYCQcg4NAH3bbT2V4itbX0Mob7uxgc/rVr7V/sfrXwvZ63qlg6ta39xEV6bXPFXv+Ez8Rf9Be6/7+GgD7Wk1CKEAylEB7s4Fc/rfjzw5pEbNfanDGyfwI24mvkK68T63eIEuNTuXUHIBkNZks0szbpZGdvVjmgD2rx18bhqFtLp2gxFYXBV5pByw+leJsxdyzdScmnRQyzuEijZ2PQKMmvUvA/wAFNW8Rp9r1PdY2mPl3D5m/CgDyoYyM9K+ufhFqmkTeB7WLS4lQxjEy553epr5l8W+Fb7wnrMtldxMEDHy5COGFW/AfjO58Ha7FdKzNascTRA8EetAH2b/x8/7O38aPsv8At/pVHw9qttrWlx39o4aGZQw56e1a1AFf7L/t/pSfav8AY/WrNZ1AHifxg+GTX8kviHRof3uMzwr39xXz+6NG5R1KsDggjkV91kBgQQCDwQa8x8dfBqx8TLLfaSFtb8D7gGFegDxbwZ8S9Z8ISLGkhns+8LnIH0r3zwx8WvDHiCJFmvBZXJ4Mco4z9a+Ztb8Lax4fupINQsZY9hxv2nafxrGBIOQcGgD7rtNesL9Q1rcwTAnHySA1c+1f7H618K2er6hYOHtbyaIjptcitD/hM/EX/QXuv+/hoA+2GZZlLOwjVOpJ4rF1fxNoGhxF7/VrePA+6CCT+Rr4/k8YeIZYmjfVroowwR5h5rJmuZ7lszTPIf8AaYmgD3Txn8dIJLeWy8Pwlt2UaaUcEe1eFTStPO8z43OxY49TTY43lcJGjOx4AUZJr0bwb8INa8Rus16jWVnjO9xyfoKAPN+9fVnwYvdBv/CUdtpaJDdQj/SFx8zH1r598deCbvwXrJtZiZIH5ilx1FReCPF934O8QQ39u7CEkCZB/EtAH2l9l/2/0o+y/wC3+lU/D+vWXiTR4NSsJA8Moz9D6VqUAV/tX+x+tH2r/Y/Wq1FAFn/j5/2dv40fZf8Ab/Si1/j/AAqxQBX+y/7f6Ufav9j9asVnUAWftX+x+tH/AB8/7O38arVZtf4/woAPsv8At/pR9l/2/wBKsUUAV/tX+x+tH2r/AGP1qtRQBZ/4+f8AZ2/jR9l/2/0otf4/wqxQBX+y/wC3+lH2r/Y/WrFZ1AFn7V/sfrR/x8/7O38arVZtf4/woAPsv+3+lH2X/b/SrFFAFf7V/sfrR9q/2P1qtRQBZ/4+f9nb+NH2X/b/AEotf4/wqxQBX+y/7f6Ufav9j9asVnUAWftX+x+tH/Hz/s7fxqtVm1/j/CgA+y/7f6UfZf8Ab/SrFFAFf7V/sfrR9q/2P1qtRQBZ/wCPn/Z2/jR9l/2/0otf4/wqxQBX+y/7f6Ufav8AY/WrFZ1AFn7V/sfrR9q/2P1qtRQAUVo0UAV7X+P8KsVXuv4PxqtQBo1nUVo0AZ1WbX+P8KsVXuv4PxoAsUVnUUAFFaNFAFe1/j/CrFV7r+D8arUAaNZ1FaNAGdVm1/j/AAqxVe6/g/GgCxRWdRQAUVo0UAV7X+P8KsVXuv4PxqtQBo1nUVo0AZ1WbX+P8KsVXuv4PxoAsUVnUUAFFaNFAFe1/j/CrFV7r+D8arUAaNZ1FaNAGdVm1/j/AAqxVe6/g/GgCxRWdRQAUVo0UAY91oema1A8Oo2UNwnH315H415vrv7P2g6hcGbT7qSz3HJTGQPpXrF1/B+NVqAPAL39nLVEeU2mpwOg+4GGCa50/Avxbn/Vwf8AfwV9Q1o0AfK1l8BfEs8pW5lt4Fxw27Ndbov7O1sxVtS1Rmx95Il/rXvlV7r+D8aAOa8NfDjw34YhC2likkveWUBjXWAADAAAHYVn0UAY3iDwtpHie3WHVbVZlU5U9CPxrm/+FOeDP+ge/wD38r06igDC8L+H9P8ADdg1lpsbRwAghWbOK3ar3X8H41WoA0azqK0aAM6rNr/H+FWKr3X8H40AMv8ATLHVLdoL21injYYIdc15jr/wE8OamzSWEkljIT0HK16RRQB89Xn7PepLJIbTU4XQfdDDBNYZ+Bfi0E4SAj/roK+sqKAPlax+Afim5uAkzW8Mfdy+cV1ukfs5IrBtV1XcAeVhHUV7pdfwfjVagDnvDnww8MeG0X7PYJNMpz5swya6AAKAAAAOgFLWjQBy+v8AhnSfE1qLfVLVZkU5B6EfjXP2/wAGfBT7t2nvxj/lp/8AWr0iq91/B+NAGf4d8M6Z4WsGstKiaKAtu2s2ea2KzqKACitGigCva/x/hViq91/B+NVqANGs6itGgDOqza/x/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqs2v8AH+FWKr3X8H40AWKKzqKACitGigCva/x/hViq91/B+NVqANGs6itGgDOqza/x/hViq91/B+NAFiis6igAorRooAr2v8f4VYqvdfwfjVagDRrOorRoAzqK0aKACiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/wAfP+zt/Gj7L/t/pQBWrRqv9l/2/wBKPtX+x+tAFiq91/B+NH2r/Y/Wj/j5/wBnb+NAFairP2X/AG/0o+y/7f6UAWKKr/av9j9aPtX+x+tABdfwfjVarP8Ax8/7O38aPsv+3+lAFatGq/2X/b/Sj7V/sfrQBYqvdfwfjR9q/wBj9aP+Pn/Z2/jQBWoqz9l/2/0o+y/7f6UAWKKr/av9j9aPtX+x+tABdfwfjVarP/Hz/s7fxo+y/wC3+lAFatGq/wBl/wBv9KPtX+x+tAFiq91/B+NH2r/Y/Wj/AI+f9nb+NAFairP2X/b/AEo+y/7f6UAWKKr/AGr/AGP1o+1f7H60AF1/B+NVqs/8fP8As7fxo+y/7f6UAVq0ar/Zf9v9KPtX+x+tAFiq91/B+NH2r/Y/Wj/j5/2dv40AVqKs/Zf9v9KPsv8At/pQBYoqv9q/2P1o+1f7H60AF1/B+NVqs/8AHz/s7fxo+y/7f6UAVq0ar/Zf9v8ASj7V/sfrQBYqvdfwfjR9q/2P1o/4+f8AZ2/jQBWoqz9l/wBv9KPsv+3+lAFiiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/AMfP+zt/Gj7L/t/pQBWrRqv9l/2/0o+1f7H60AWKr3X8H40fav8AY/Wj/j5/2dv40AVqKs/Zf9v9KPsv+3+lAFiiq/2r/Y/Wj7V/sfrQAXX8H41Wqz/x8/7O38aPsv8At/pQBWrRqv8AZf8Ab/Sj7V/sfrQBYqvdfwfjR9q/2P1o/wCPn/Z2/jQBWoqz9l/2/wBKPsv+3+lAFiiq/wBq/wBj9aPtX+x+tABdfwfjVarP/Hz/ALO38aPsv+3+lAFatGq/2X/b/Sj7V/sfrQBYqvdfwfjR9q/2P1o/4+f9nb+NAFairP2X/b/Sj7L/ALf6UAWKKr/av9j9aPtX+x+tABdfwfjVarP/AB8/7O38aPsv+3+lAFatGq/2X/b/AEo+1f7H60AWKr3X8H40fav9j9aP+Pn/AGdv40AVqKs/Zf8Ab/Sj7L/t/pQBYoqv9q/2P1o+1f7H60AF1/B+NVqs/wDHz/s7fxo+y/7f6UAVq0ar/Zf9v9KPtX+x+tAFiq91/B+NH2r/AGP1o/4+f9nb+NAFairP2X/b/Sj7L/t/pQBYoqv9q/2P1o+1f7H60AF1/B+NVqs/8fP+zt/Gj7L/ALf6UAVq0ar/AGX/AG/0o+1f7H60AWKKr/av9j9aPtX+x+tAFaiiigCza/x/hViq9r/H+FWKACs6tGs6gAqza/x/hVarNr/H+FAFiiiigDOooooAs2v8f4VYqva/x/hVigArOrRrOoAKs2v8f4VWqza/x/hQBYooooAzqKKKALNr/H+FWKr2v8f4VYoAKzq0azqACrNr/H+FVqs2v8f4UAWKKKKAM6iiigCza/x/hViq9r/H+FWKACs6tGs6gAqza/x/hVarNr/H+FAFiiiigDOooooAs2v8f4VYqva/x/hVigArOrRrOoAKs2v8f4VWqza/x/hQBYooooAzqKKKALNr/H+FWKr2v8f4VYoAKzq0azqACrNr/H+FVqs2v8f4UAWKKKKAM6iiigCza/x/hViq9r/H+FWKACs6tGs6gAqza/x/hVarNr/H+FAFiiiigDOooooAs2v8f4VYqva/x/hVigArOrRrOoAKs2v8f4VWqza/x/hQBYooooAzqKKKALNr/H+FWKr2v8f4VYoAKzq0azqACrNr/H+FVqs2v8f4UAWKKKKAM6iiigCza/x/hViq9r/H+FWKACs6tGs6gAqza/x/hVarNr/H+FAFiiiigDOooooAs2v8f4VYqva/x/hVigArOrRrOoAKKKKAP//Z";
var TEAMS = {
    content: { icon:'📝', iconBg:'#dcfce7', iconFg:'#16a34a', title:'内容创作 Agent 团队', sub:'关键词 → 选题 → 文章/脚本 · 已绑定 3 名员工',
        members:[
            {id:'zhangwei', avatar:'张', avatarBg:'#dcfce7', avatarFg:'#16a34a', name:'张伟', role:'内容策划', doing:'正在创作《秋季新款镜架上新推文》', done:'2', total:'5', recent:'最近完成：朋友圈早安海报'},
            {id:'lina', avatar:'李', avatarBg:'#bbf7d0', avatarFg:'#15803d', name:'李娜', role:'文案撰写', doing:'撰写中《护眼小贴士：秋冬镜片保养》', done:'1', total:'3', recent:'最近完成：商品详情页文案'},
            {id:'wangqiang', avatar:'王', avatarBg:'#d1fae5', avatarFg:'#0f766e', name:'王强', role:'内容编辑', doing:'待审核草稿 3 篇', done:'0', total:'2', recent:'最近完成：公众号图文排版'}
        ]},
    visual: { icon:'🎨', iconBg:'#e0e7ff', iconFg:'#4f46e5', title:'配图视频 Agent 团队', sub:'AI 配图 / 视频生成 · 已绑定 2 名员工',
        members:[
            {id:'zhaomin', avatar:'赵', avatarBg:'#e0e7ff', avatarFg:'#4f46e5', name:'赵敏', role:'视觉设计', doing:'生成中：推文配图 2 张', done:'1', total:'4', recent:'最近完成：商品主图优化'},
            {id:'qianlei', avatar:'钱', avatarBg:'#c7d2fe', avatarFg:'#3730a3', name:'钱磊', role:'视频剪辑', doing:'渲染中：新品 15s 短视频', done:'1', total:'2', recent:'最近完成：产品 360° 视频'}
        ]},
    audit: { icon:'🔍', iconBg:'#fef9c3', iconFg:'#ca8a04', title:'审核 Agent 团队', sub:'内容质检与合规审核 · 已绑定 1 名员工',
        members:[
            {id:'sunyue', avatar:'孙', avatarBg:'#fef9c3', avatarFg:'#ca8a04', name:'孙悦', role:'内容审核', doing:'待处理：3 篇内容待审核', done:'0', total:'3', recent:'最近完成：已审核 5 篇'}
        ]},
    publish: { icon:'📤', iconBg:'#dbeafe', iconFg:'#3b82f6', title:'分发 Agent 团队', sub:'多平台一键发布 · 已绑定 1 名员工 · 6 平台',
        members:[
            {id:'zhoujie', avatar:'周', avatarBg:'#dbeafe', avatarFg:'#3b82f6', name:'周杰', role:'平台分发', doing:'发布中：本周 12 篇 / 目标 15 篇', done:'12', total:'15', recent:'最近完成：抖音已发布'}
        ]},
    wechat: {icon:'wechat', title:'微信营销 Agent 团队', sub:'远程桌面 · 扫码登录 · AI 模拟人操作 · 待接入', members:[],
        workflow:['每个微信个人号接入远程桌面','手机扫码授权登录，保持在线','Agent 模拟人操作：发朋友圈/群发/回复/加好友','私聊跟进 → 引导到店/下单'], out:['私域触达','到店转化']},
    qq: {icon:'qq', title:'QQ 营销 Agent 团队', sub:'远程桌面 · 扫码登录 · AI 模拟人操作 · 待接入', members:[],
        workflow:['每个 QQ 个人号接入远程桌面','手机扫码授权登录，保持在线','Agent 模拟人操作：消息/空间/群运营','互动跟进 → 引导到店/下单'], out:['QQ 触达','互动转化']},
    tech: {icon:'⚙️', iconBg:'#f4f4f5', iconFg:'#71717a', title:'技术 Agent 团队', sub:'系统开发维护 · 二期 · 待绑定员工', members:[]},
    order: {icon:'🧾', iconBg:'#e0e7ff', iconFg:'#4f46e5', title:'开单辅助 Agent 团队', sub:'客户资料 → 预开单草稿 · 一期规划中 · 待绑定员工', members:[],
        workflow:['顾客到店 → 查询/新建客户资料','AI 生成预开单草稿（镜架/镜片/度数）','店员确认 → 生成正式订单'], out:['正式订单','客户档案']},
    goods: {icon:'📦', iconBg:'#dbeafe', iconFg:'#3b82f6', title:'商品录入 Agent 团队', sub:'图片 / Excel → 上架草稿 · 一期规划中 · 待绑定员工', members:[],
        workflow:['新品资料（图片/Excel）','AI 识别录入 → 生成上架草稿','审核 → 上架到门店商品库'], out:['上架商品','待审核草稿']},
    stock: {icon:'🏬', iconBg:'#fef3c7', iconFg:'#d97706', title:'仓管 Agent 团队', sub:'出入库 / 调拨 / 盘点草稿 · 一期规划中 · 待绑定员工', members:[],
        workflow:['进货入库 → 库存自动更新','调拨 / 定期盘点','出库扣减，全程草稿可查'], out:['库存台账','盘点报表']},
    service: {icon:'💬', iconBg:'#fee2e2', iconFg:'#ef4444', title:'业务客服 Agent 团队', sub:'咨询 / 投诉 / 退款方案 · 一期规划中 · 待绑定员工', members:[],
        workflow:['客户咨询/投诉/退款','AI 生成处理方案 → 店员确认','跟进解决 → 记录归档'], out:['处理方案','服务记录']},
    data: {icon:'📊', iconBg:'#d1fae5', iconFg:'#059669', title:'数据运营 Agent 团队', sub:'经营数据分析与运营报表 · 一期规划中 · 待绑定员工', members:[],
        workflow:['开单/商品/库存/客服/财务数据汇总','经营数据分析 → 生成报表','反馈总指挥与店主决策'], out:['经营报表','决策建议']},
    finance: {icon:'💰', iconBg:'#fce7f3', iconFg:'#db2777', title:'财务辅助 Agent 团队', sub:'财务核算与报表辅助 · 一期规划中 · 待绑定员工', members:[],
        workflow:['收银/流水数据 → 自动归集','财务核算','生成财务报表 → 供店主查看'], out:['财务报表','经营分析']}
};
var PERSONS = {
    zhangwei: { avatar:'张', avatarBg:'#dcfce7', avatarFg:'#16a34a', name:'张伟', role:'内容策划', team:'内容创作 Agent 团队', status:'在线', statusBg:'#dcfce7', statusFg:'#16a34a', done:2, total:5,
        tasks:[{name:'创作《秋季新款镜架上新推文》',pct:60,state:'进行中',stateBg:'#eef2ff',stateFg:'#4f46e5'},{name:'选题《秋冬护眼攻略》',pct:0,state:'待开始',stateBg:'#f4f4f5',stateFg:'#71717a'},{name:'复盘昨日内容数据',pct:100,state:'已完成',stateBg:'#dcfce7',stateFg:'#16a34a'}],
        recents:[{t:'今天 09:12',name:'朋友圈早安海报'},{t:'昨天 17:40',name:'商品详情页文案'},{t:'昨天 11:02',name:'公众号选题清单'}] },
    lina: { avatar:'李', avatarBg:'#bbf7d0', avatarFg:'#15803d', name:'李娜', role:'文案撰写', team:'内容创作 Agent 团队', status:'忙碌', statusBg:'#fee2e2', statusFg:'#ef4444', done:1, total:3,
        tasks:[{name:'撰写《护眼小贴士：秋冬镜片保养》',pct:40,state:'进行中',stateBg:'#eef2ff',stateFg:'#4f46e5'},{name:'改写商品详情页文案',pct:0,state:'待开始',stateBg:'#f4f4f5',stateFg:'#71717a'},{name:'校对《秋季上新推文》',pct:100,state:'已完成',stateBg:'#dcfce7',stateFg:'#16a34a'}],
        recents:[{t:'今天 10:05',name:'推文大纲'},{t:'昨天 16:20',name:'商品详情页文案'},{t:'昨天 09:30',name:'品牌故事初稿'}] },
    wangqiang: { avatar:'王', avatarBg:'#d1fae5', avatarFg:'#0f766e', name:'王强', role:'内容编辑', team:'内容创作 Agent 团队', status:'待命', statusBg:'#fef9c3', statusFg:'#ca8a04', done:0, total:2,
        tasks:[{name:'审核草稿 3 篇',pct:0,state:'待处理',stateBg:'#fee2e2',stateFg:'#ef4444'},{name:'排版《护眼小贴士》',pct:0,state:'待开始',stateBg:'#f4f4f5',stateFg:'#71717a'}],
        recents:[{t:'昨天 18:00',name:'公众号图文排版'},{t:'昨天 15:22',name:'推文错别字校对'}] },
    zhaomin: { avatar:'赵', avatarBg:'#e0e7ff', avatarFg:'#4f46e5', name:'赵敏', role:'视觉设计', team:'配图视频 Agent 团队', status:'在线', statusBg:'#dcfce7', statusFg:'#16a34a', done:1, total:4,
        tasks:[{name:'生成推文配图 2 张',pct:50,state:'进行中',stateBg:'#eef2ff',stateFg:'#4f46e5'},{name:'优化商品主图',pct:100,state:'已完成',stateBg:'#dcfce7',stateFg:'#16a34a'},{name:'设计国庆活动 Banner',pct:0,state:'待开始',stateBg:'#f4f4f5',stateFg:'#71717a'}],
        recents:[{t:'今天 11:00',name:'商品主图优化'},{t:'昨天 17:10',name:'推文头图 3 张'}] },
    qianlei: { avatar:'钱', avatarBg:'#c7d2fe', avatarFg:'#3730a3', name:'钱磊', role:'视频剪辑', team:'配图视频 Agent 团队', status:'忙碌', statusBg:'#fee2e2', statusFg:'#ef4444', done:1, total:2,
        tasks:[{name:'渲染新品 15s 短视频',pct:80,state:'进行中',stateBg:'#eef2ff',stateFg:'#4f46e5'},{name:'剪辑产品 360° 视频',pct:100,state:'已完成',stateBg:'#dcfce7',stateFg:'#16a34a'}],
        recents:[{t:'今天 10:30',name:'产品 360° 视频'},{t:'昨天 16:00',name:'品牌宣传片粗剪'}] },
    sunyue: { avatar:'孙', avatarBg:'#fef9c3', avatarFg:'#ca8a04', name:'孙悦', role:'内容审核', team:'审核 Agent 团队', status:'待命', statusBg:'#fef9c3', statusFg:'#ca8a04', done:0, total:3,
        tasks:[{name:'审核《护眼小贴士》',pct:0,state:'待处理',stateBg:'#fee2e2',stateFg:'#ef4444'},{name:'审核《秋季上新推文》',pct:0,state:'待处理',stateBg:'#fee2e2',stateFg:'#ef4444'},{name:'审核《新品上架》',pct:0,state:'待处理',stateBg:'#fee2e2',stateFg:'#ef4444'}],
        recents:[{t:'今天 08:50',name:'已审核 5 篇'},{t:'昨天 18:30',name:'合规检查清单'}] },
    zhoujie: { avatar:'周', avatarBg:'#dbeafe', avatarFg:'#3b82f6', name:'周杰', role:'平台分发', team:'分发 Agent 团队', status:'在线', statusBg:'#dcfce7', statusFg:'#16a34a', done:12, total:15,
        tasks:[{name:'发布抖音',pct:100,state:'已完成',stateBg:'#dcfce7',stateFg:'#16a34a'},{name:'发布公众号',pct:70,state:'进行中',stateBg:'#eef2ff',stateFg:'#4f46e5'},{name:'发布小红书',pct:0,state:'待开始',stateBg:'#f4f4f5',stateFg:'#71717a'}],
        recents:[{t:'今天 10:20',name:'抖音已发布'},{t:'昨天 18:40',name:'微博已发布'}] }
};
function showDetail(key){
    if(key === 'wechat' || key === 'qq'){
        var mi = document.getElementById('mIcon');
        var ih = '<img src="' + (key==='wechat'?WECHAT_LOGO:QQ_LOGO) + '" style="width:40px;height:40px;border-radius:10px;object-fit:contain;">';
        if(mi) mi.outerHTML = '<div class="team-icon" id="mIcon">' + ih + '</div>';
        document.getElementById('mTitle').textContent = TEAMS[key].title;
        document.getElementById('mSub').textContent = TEAMS[key].sub;
        var ge = document.getElementById('mEnter');
        if(ge) ge.style.display = 'none';
        showWxTeamDetail(key);
        document.getElementById('modalMask').style.display = 'flex';
        return;
    }
    var t = TEAMS[key];
    var iconHtml = (t.icon === 'wechat' || t.icon === 'qq')
        ? '<img src="' + (t.icon==='wechat'?WECHAT_LOGO:QQ_LOGO) + '" style="width:40px;height:40px;border-radius:10px;object-fit:contain;">'
        : '<div style="width:40px;height:40px;border-radius:10px;background:' + t.iconBg + ';color:' + t.iconFg + ';display:flex;align-items:center;justify-content:center;font-size:18px;">' + t.icon + '</div>';
    document.getElementById('mIcon').outerHTML = '<div class="team-icon" id="mIcon">' + iconHtml + '</div>';
    document.getElementById('mTitle').textContent = t.title;
    document.getElementById('mSub').textContent = t.sub;
    var go = document.getElementById('mEnter');
    var target = (key === 'wechat' || key === 'qq') ? 'platform'
        : (key === 'order' || key === 'goods' || key === 'stock' || key === 'service' || key === 'data' || key === 'finance') ? ''
        : 'pipeline';
    if(target){
        go.style.display = '';
        go.setAttribute('data-go', target);
        go.innerHTML = '进入工作台 ›';
    } else {
        go.style.display = 'none';
    }
    var html = '';
    if(t.members.length === 0){
        html = '<div style="text-align:center;color:#a1a1aa;padding:24px 0 6px;font-size:13px;">待绑定员工，暂无团队成员</div>';
    } else {
        for(var i=0;i<t.members.length;i++){
            var m = t.members[i];
            html += '<div class="member-row"' + (m.real ? ' onclick="enterTeamWork()"' : ' onclick="showPerson(\'' + m.id + '\')"') + '>'
                + '<div class="member-avatar" style="background:' + m.avatarBg + ';color:' + m.avatarFg + ';">' + m.avatar + '</div>'
                + '<div class="member-main">'
                +   '<div class="member-name">' + m.name + ' <span style="font-size:11px;color:#a1a1aa;font-weight:400;">' + (m.real ? '→ 点击进入工作台' : '→ 点击查看个人详情') + '</span></div>'
                +   '<div class="member-role">' + m.role + '</div>'
                +   '<div class="member-doing">⚡ ' + m.doing + '</div>'
                +   '<div class="member-recent">' + m.recent + '</div>'
                + '</div>'
                + '<div class="member-progress"><div class="prog-n">' + m.done + '/' + m.total + '</div><div class="prog-t">今日进度</div>'
                + (m.bindId ? '<button class="unbind-btn" onclick="event.stopPropagation();unbindStaff(event,' + m.bindId + ')">解除绑定</button>' : '')
                + '</div>'
                + '</div>';
        }
    }
    if(t.workflow && t.workflow.length > 0){
        html += '<div style="margin-top:14px;padding-top:12px;border-top:1px solid #f1f1f3;">'
            + '<div style="font-size:13px;font-weight:700;color:#18181b;margin-bottom:10px;">🔧 工作流（一期规划）</div>';
        for(var w=0;w<t.workflow.length;w++){
            html += '<div style="display:flex;align-items:flex-start;gap:10px;padding:7px 0;"><span style="flex-shrink:0;width:22px;height:22px;border-radius:6px;background:#f4f4f5;color:#71717a;font-size:11px;font-weight:700;display:inline-flex;align-items:center;justify-content:center;">' + (w+1) + '</span><span style="font-size:13px;color:#374151;line-height:1.5;">' + t.workflow[w] + '</span></div>';
        }
        if(t.out){
            html += '<div style="margin-top:8px;"><span style="font-size:11px;font-weight:600;color:#7c3aed;">产出：</span>';
            for(var o=0;o<t.out.length;o++){
                html += '<span style="font-size:11px;font-weight:600;background:#dcfce7;color:#16a34a;padding:2px 8px;border-radius:20px;margin-right:6px;">' + t.out[o] + '</span>';
            }
            html += '</div>';
        }
        html += '</div>';
    }
    document.getElementById('mMembers').innerHTML = html;
    document.getElementById('modalMask').style.display = 'flex';
}
function closeTeamModal(){
    var m = document.querySelector('#modalMask .modal');
    if(m) m.style.width = '';
    document.getElementById('modalMask').style.display = 'none';
}
function enterTeamWork(){
    var go = document.getElementById('mEnter');
    var t = go.getAttribute('data-go');
    closeTeamModal();
    if(t && typeof switchTab === 'function') switchTab(t);
}
function showPerson(id){
    var p = PERSONS[id];
    if(!p) return;
    var html = ''
        + '<div class="person-head">'
        +   '<div class="person-avatar" style="background:' + p.avatarBg + ';color:' + p.avatarFg + ';">' + p.avatar + '</div>'
        +   '<div><div class="person-name">' + p.name + '</div>'
        +   '<div class="person-meta">' + p.role + ' · ' + p.team + '</div></div>'
        +   '<span class="person-status" style="background:' + p.statusBg + ';color:' + p.statusFg + ';">● ' + p.status + '</span>'
        + '</div>'
        + '<div class="person-progress">'
        +   '<div><div class="pp-n">' + p.done + '/' + p.total + '</div><div class="pp-t">今日完成 / 目标</div></div>'
        +   '<div class="pp-bar"><i style="width:' + Math.round(p.done/p.total*100) + '%"></i></div>'
        +   '<button class="pp-btn" onclick="event.stopPropagation();backToTeam()">← 返回团队</button>'
        + '</div>'
        + '<div class="person-sec">📋 今日任务 <span class="badge">' + p.tasks.length + ' 项</span></div>';
    for(var i=0;i<p.tasks.length;i++){
        var t = p.tasks[i];
        html += '<div class="task-row"><span class="task-name">' + t.name + '</span>'
            + '<div class="task-bar"><i style="width:' + t.pct + '%;background:' + t.stateBg + '"></i></div>'
            + '<span class="task-pct">' + t.pct + '%</span>'
            + '<span class="task-state" style="background:' + t.stateBg + ';color:' + t.stateFg + ';">' + t.state + '</span></div>';
    }
    html += '<div class="person-sec">🕘 最近完成</div>';
    for(var j=0;j<p.recents.length;j++){
        var r = p.recents[j];
        html += '<div class="recent-row"><span class="recent-time">' + r.t + '</span><span class="recent-name">' + r.name + '</span><span class="recent-done">✓ 已完成</span></div>';
    }
    document.getElementById('pContent').innerHTML = html;
    document.getElementById('pTitle').textContent = p.name + ' · 个人详情';
    document.getElementById('personMask').style.display = 'flex';
}

/* ===== 真实数据聚合（pipeline/list + platform-accounts） ===== */
var REAL = {tasks: [], platforms: [], loaded: false};
function setN(id, n){ var el = document.getElementById(id); if(el) el.textContent = n; }
function tmRow(av, abg, afg, nm, doing, role){
    return '<div class="tm-row"><span class="tm-avatar" style="background:' + abg + ';color:' + afg + ';">' + av + '</span>'
        + '<div class="tm-info"><span class="tm-name">' + nm + '</span> <span class="tm-role">' + role + '</span></div>'
        + '<span class="tm-doing">' + doing + '</span></div>';
}
function realTaskMember(t, stLabel){
    return {real:1, avatar:'●', avatarBg:'#f4f4f5', avatarFg:'#71717a',
        name:(t.title||'').slice(0,12) + (t.title&&t.title.length>12?'…':''),
        role:stLabel,
        doing:(t.title||'').slice(0,26) + (t.title&&t.title.length>26?'…':''),
        recent:'任务号 ' + (t.taskId||''),
        done:0, total:1};
}
function loadRealtime(){
    var x1 = new XMLHttpRequest();
    x1.open('GET', '/merchant/api/ai/pipeline/list', true);
    x1.onload = function(){
        try{
            var d = JSON.parse(x1.responseText);
            if(!d || !d.data) return;
            REAL.tasks = d.data;
            var st = {};
            d.data.forEach(function(t){ st[t.status] = (st[t.status]||0) + 1; });
            var pending = st.PENDING||0, gen = st.VIDEO_GENERATING||0, rev = st.REVIEW||0, done = st.COMPLETED||0, failed = st.FAILED||0;
            setN('st-published', done);
            setN('st-active', pending + gen);
            setN('st-review', rev);
            var revTag = document.getElementById('st-rev-tag');
            if(revTag) revTag.textContent = rev + ' 篇';
            /* 内容创作卡 */
            var c = document.getElementById('card-content');
            if(c){
                var cb = document.getElementById('c-members');
                if(cb){
                    var rows = [];
                    d.data.filter(function(t){return t.status==='PENDING';}).slice(0,3).forEach(function(t){
                        rows.push(tmRow('待','#f4f4f5','#71717a','选题任务', (t.title||'').slice(0,16)+(t.title&&t.title.length>16?'…':''),'待生成'));
                    });
                    d.data.filter(function(t){return t.status==='VIDEO_GENERATING';}).slice(0,2).forEach(function(t){
                        rows.push(tmRow('🎬','#e0e7ff','#4f46e5','视频任务','生成视频中…','生成中'));
                    });
                    if(!rows.length) rows.push('<div class="tm-empty">暂无待生成任务</div>');
                    cb.innerHTML = rows.join('');
                }
                var cf = c.querySelector('.team-foot');
                if(cf) cf.innerHTML = '<span class="tm-count">待生成 ' + pending + ' · 生成中 ' + gen + '</span><span class="team-status" style="background:#dcfce7;color:#16a34a;">● 运作中</span>';
                TEAMS.content.members = d.data.filter(function(t){return t.status==='PENDING'||t.status==='VIDEO_GENERATING';}).slice(0,5).map(function(t){
                    return realTaskMember(t, t.status==='PENDING'?'待生成':'生成中');
                });
            }
            /* 配图视频卡 */
            var v = document.getElementById('card-visual');
            if(v){
                var vb = document.getElementById('v-members');
                if(vb){
                    var vrows = [];
                    d.data.filter(function(t){return t.status==='VIDEO_GENERATING';}).slice(0,3).forEach(function(t){
                        vrows.push(tmRow('🎬','#e0e7ff','#4f46e5','视频任务','生成视频中…','生成中'));
                    });
                    d.data.filter(function(t){return t.status==='PENDING' && t.videoUrl;}).slice(0,2).forEach(function(t){
                        vrows.push(tmRow('🎨','#e0e7ff','#4f46e5','配图任务','待生成配图…','待生成'));
                    });
                    if(!vrows.length) vrows.push('<div class="tm-empty">暂无视频生成任务</div>');
                    vb.innerHTML = vrows.join('');
                }
                var vf = v.querySelector('.team-foot');
                if(vf) vf.innerHTML = '<span class="tm-count">生成中 ' + gen + ' 条视频</span><span class="team-status" style="background:#e0e7ff;color:#4f46e5;">● 生成中 ' + gen + '</span>';
                TEAMS.visual.members = d.data.filter(function(t){return t.status==='VIDEO_GENERATING';}).slice(0,5).map(function(t){
                    return realTaskMember(t, '生成中');
                });
            }
            /* 审核卡 */

            var a = document.getElementById('card-audit');
            if(a){
                var ab = document.getElementById('a-members');
                if(ab){
                    var arows = [];
                    d.data.filter(function(t){return t.status==='REVIEW';}).slice(0,3).forEach(function(t){
                        arows.push(tmRow('审','#fef9c3','#ca8a04','待审核', (t.title||'').slice(0,16)+(t.title&&t.title.length>16?'…':''),'待审核'));
                    });
                    if(!arows.length) arows.push('<div class="tm-empty">暂无待审核内容</div>');
                    ab.innerHTML = arows.join('');
                }
                var af = a.querySelector('.team-foot');
                if(af) af.innerHTML = '<span class="tm-count">待审核 ' + rev + ' 篇</span><span class="team-status" style="background:#fef9c3;color:#ca8a04;">● 待审核 ' + rev + ' 篇</span>';
                TEAMS.audit.members = d.data.filter(function(t){return t.status==='REVIEW';}).slice(0,5).map(function(t){
                    return realTaskMember(t, '待审核');
                });
            }
            /* 分发卡 */
            var p = document.getElementById('card-publish');
            if(p){
                var pb = document.getElementById('p-members');
                if(pb){
                    var prows = [];
                    d.data.filter(function(t){return t.status==='COMPLETED';}).slice(0,3).forEach(function(t){
                        prows.push(tmRow('✓','#dbeafe','#3b82f6','已发布', (t.title||'').slice(0,16)+(t.title&&t.title.length>16?'…':''),'已发布'));
                    });
                    if(!prows.length) prows.push('<div class="tm-empty">暂无已发布内容</div>');
                    pb.innerHTML = prows.join('');
                }
                var pf = p.querySelector('.team-foot');
                if(pf) pf.innerHTML = '<span class="tm-count">已发布 ' + done + ' 篇</span><span class="team-status" style="background:#e0e7ff;color:#4f46e5;">● 已绑定 ' + (REAL.platformsActive||0) + ' 平台</span>';
                TEAMS.publish.members = d.data.filter(function(t){return t.status==='COMPLETED';}).slice(0,5).map(function(t){
                    return realTaskMember(t, '已发布');
                });
            }
        }catch(e){}
    };
    x1.send();
    loadWechatTeam();
    var x2 = new XMLHttpRequest();
    x2.open('GET', '/merchant/api/platform-accounts', true);
    x2.onload = function(){
        try{
            var d = JSON.parse(x2.responseText);
            if(!d || !d.list) return;
            REAL.platforms = d.list;
            var act = d.list.filter(function(x){return x.status==='ACTIVE';}).length;
            REAL.platformsActive = act;
            setN('st-platforms', act);
            var pt = document.getElementById('st-plat-tag');
            if(pt) pt.textContent = act + ' 平台';
            var pf = document.getElementById('card-publish') ? document.getElementById('card-publish').querySelector('.team-foot') : null;
            if(pf) pf.innerHTML = '<span class="tm-count">已发布 ' + (REAL.doneCount||0) + ' 篇</span><span class="team-status" style="background:#e0e7ff;color:#4f46e5;">● 已绑定 ' + act + ' 平台</span>';
        }catch(e){}
    };
    x2.send();
}

/* ===== 微信/QQ 营销 Agent 团队：真实数据（虚拟机官方扫码登录 + 批量群发） ===== */
function loadWechatTeam(){ loadWxPlatform('wechat'); loadWxPlatform('qq'); }

/* ===== 微信/QQ 营销 Agent 团队：真实数据（虚拟机官方扫码登录 + 批量群发） ===== */
var WX_PLAT = {
    wechat: {accounts: [], contacts: [], groups: [], sentSet: {}, qrTimer: null, qrAccId: null, tasks: []},
    qq:     {accounts: [], contacts: [], groups: [], sentSet: {}, qrTimer: null, qrAccId: null, tasks: []}
};
function wxApiGet(url, cb){
    var x = new XMLHttpRequest();
    x.open('GET', url, true);
    x.onload = function(){ try{ cb(JSON.parse(x.responseText)); }catch(e){ cb(null); } };
    x.onerror = function(){ cb(null); };
    x.send();
}
function wxApiPost(url, data, cb){
    var x = new XMLHttpRequest();
    x.open('POST', url, true);
    x.setRequestHeader('Content-Type', 'application/json');
    x.onload = function(){ try{ cb(JSON.parse(x.responseText)); }catch(e){ cb(null); } };
    x.onerror = function(){ cb(null); };
    x.send(data ? JSON.stringify(data) : '{}');
}
function wxApiPut(url, data, cb){
    var x = new XMLHttpRequest();
    x.open('PUT', url, true);
    x.setRequestHeader('Content-Type', 'application/json');
    x.onload = function(){ try{ cb(JSON.parse(x.responseText)); }catch(e){ cb(null); } };
    x.onerror = function(){ cb(null); };
    x.send(data ? JSON.stringify(data) : '{}');
}
function escHtml(s){
    return String(s == null ? '' : s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');
}
/* ---- 卡片 ---- */
function loadWxPlatform(platform){
    wxApiGet('/merchant/api/wx/accounts?platform=' + platform, function(d){
        var st = WX_PLAT[platform];
        st.accounts = (d && d.list) ? d.list : [];
        renderWxCard(platform);
        var t = TEAMS[platform];
        if(t){
            t.members = st.accounts.map(function(a){
                var online = a.status === 'ONLINE';
                return {real:1, id:'wxacc'+a.id, accountId:a.id, avatar:(a.name||'?').charAt(0),
                    avatarBg:'#dcfce7', avatarFg:'#16a34a', name:a.name,
                    role: online ? '在线' : (a.status === 'SCANNED' ? '待确认' : '待扫码'),
                    doing: online ? 'Agent 接管中，可群发' : '等待手机扫码授权',
                    recent:'已群发 ' + (a.sentCount||0) + ' 人', done:a.sentCount||0, total:5000, bindId:0};
            });
            t.sub = '远程桌面 · 扫码登录 · AI 模拟人操作' + (st.accounts.length ? (' · 已接入 ' + st.accounts.length + ' 个账号') : ' · 待接入');
        }
    });
}
function renderWxCard(platform){
    var body = document.getElementById(platform === 'wechat' ? 'w-members' : 'q-members');
    var foot = document.getElementById(platform === 'wechat' ? 'w-foot' : 'q-foot');
    if(!body || !foot) return;
    var list = WX_PLAT[platform].accounts;
    var online = 0;
    for(var i=0;i<list.length;i++){ if(list[i].status === 'ONLINE') online++; }
    if(!list.length){
        body.innerHTML = '<div class="tm-empty">待新建账号</div>';
        foot.innerHTML = '<span class="tm-count">未接入</span><span class="team-status" style="background:#f4f4f5;color:#71717a;">待新建</span>';
    } else {
        var rows = [];
        for(var j=0;j<Math.min(list.length,3);j++){
            var a = list[j];
            var stTxt = a.status === 'ONLINE' ? '在线' : (a.status === 'SCANNED' ? '待确认' : '待扫码');
            rows.push('<div class="tm-row"><span class="tm-avatar" style="background:#dcfce7;color:#16a34a;">' + (a.name||'?').charAt(0) + '</span>'
                + '<div class="tm-info"><span class="tm-name">' + (a.name||'') + '</span> <span class="tm-role">' + stTxt + '</span></div>'
                + '<span class="tm-doing">已发 ' + (a.sentCount||0) + ' 人</span></div>');
        }
        body.innerHTML = rows.join('');
        foot.innerHTML = '<span class="tm-count">已接入 ' + list.length + ' 个账号</span><span class="team-status" style="background:#dcfce7;color:#16a34a;">● ' + online + ' 在线</span>';
    }
}
/* ---- 新建 + 扫码 ---- */
function openWxCreate(platform){
    wxApiPost('/merchant/api/wx/accounts', {platform: platform}, function(d){
        if(!d || !d.success){ showToast((d && d.message) || '创建失败，请重试'); return; }
        WX_PLAT[platform].qrAccId = d.id;
        showWxScanMask(platform, d);
        pollWxQr(platform, d.id);
    });
}
function showWxScanMask(platform, d){
    var mask = document.getElementById('wxScanMask');
    if(!mask) return;
    var platName = platform === 'qq' ? 'QQ' : '微信';
    document.getElementById('wxScanTitle').innerHTML = '📱 新建' + platName + '账号 · 扫码登录绑定';
    document.getElementById('wxScanQr').innerHTML = '<div style="width:180px;height:180px;border:2px dashed #d4d4d8;border-radius:14px;background:#fafafa;display:flex;align-items:center;justify-content:center;color:#a1a1aa;font-size:12px;margin:0 auto;">等待虚拟机出码…</div>';
    document.getElementById('wxScanStatus').innerHTML = '<span style="color:#71717a;">● 正在唤起虚拟机 ' + platName + ' 客户端…</span>';
    document.getElementById('wxScanHint').innerHTML = '<b>绑定流程</b>：① 虚拟机内' + platName + '客户端弹出官方登录二维码 → ② 顾客手机扫码 → ③ 手机确认授权 → ④ Agent 接管虚拟机' + platName + '，开始批量群发';
    mask.style.display = 'flex';
}
function pollWxQr(platform, id){
    var st = WX_PLAT[platform];
    if(st.qrTimer) clearInterval(st.qrTimer);
    st.qrTimer = setInterval(function(){
        wxApiGet('/merchant/api/wx/accounts/' + id + '/qr', function(d){
            if(!d || !d.success) return;
            var qrEl = document.getElementById('wxScanQr');
            var stEl = document.getElementById('wxScanStatus');
            if(qrEl && d.qrUrl && d.qrUrl.length){
                qrEl.innerHTML = '<img src="' + d.qrUrl + '" style="width:180px;height:180px;object-fit:contain;border-radius:8px;">';
            }
            if(stEl){
                if(d.status === 'ONLINE'){ stEl.innerHTML = '<span style="color:#16a34a;font-weight:600;">● 绑定成功，' + (platform==='qq'?'QQ':'微信') + '已登录虚拟机</span>'; }
                else if(d.status === 'SCANNED'){ stEl.innerHTML = '<span style="color:#ca8a04;font-weight:600;">● 手机已扫码，请在手机确认授权</span>'; }
                else if(d.status === 'WAIT_SCAN'){ stEl.innerHTML = '<span style="color:#71717a;">● 等待虚拟机' + (platform==='qq'?'QQ':'微信') + '客户端出码…</span>'; }
                else { stEl.innerHTML = '<span style="color:#71717a;">● 正在建立连接…</span>'; }
            }
            if(d.status === 'ONLINE'){
                clearInterval(st.qrTimer); st.qrTimer = null;
                setTimeout(function(){
                    hideWxScanMask();
                    loadWxPlatform(platform);
                    showToast((platform==='qq'?'QQ':'微信') + '账号绑定成功');
                }, 900);
            }
        });
    }, 3000);
}
function hideWxScanMask(){
    var mask = document.getElementById('wxScanMask');
    if(mask) mask.style.display = 'none';
    for(var k in WX_PLAT){
        if(WX_PLAT[k].qrTimer){ clearInterval(WX_PLAT[k].qrTimer); WX_PLAT[k].qrTimer = null; }
    }
}
/* ---- 详情页：账号管理 ---- */
function renderWxManage(platform){
    var m = document.querySelector('#modalMask .modal');
    if(m) m.style.width = '';
    var oldBack = document.getElementById('wxBackBtn');
    if(oldBack && oldBack.parentNode) oldBack.parentNode.removeChild(oldBack);
    var mTitleEl = document.getElementById('mTitle');
    if(mTitleEl) mTitleEl.textContent = '微信营销 Agent 团队';
    var mSubEl = document.getElementById('mSub');
    if(mSubEl) mSubEl.textContent = '远程桌面 · 扫码登录 · AI 模拟人操作';
    var platName = platform === 'qq' ? 'QQ' : '微信';
    var s = '';
    s += '<div style="font-size:13px;font-weight:700;color:#18181b;margin:6px 0 10px;">📱 已接入' + platName + '账号（' + WX_PLAT[platform].accounts.length + ' 个）· 点击账号进入操作</div>';
    if(!WX_PLAT[platform].accounts.length){
        s += '<div style="text-align:center;color:#a1a1aa;padding:20px 0;font-size:13px;">暂无账号，点击下方按钮新建</div>';
    }
    for(var i=0;i<WX_PLAT[platform].accounts.length;i++){
        var a = WX_PLAT[platform].accounts[i];
        var stTxt = a.status === 'ONLINE' ? '● 在线 · Agent 接管中' : (a.status === 'SCANNED' ? '● 待手机确认' : (a.status === 'WAIT_SCAN' ? '● 待虚拟机出码' : '● 离线'));
        var stColor = a.status === 'ONLINE' ? '#16a34a' : (a.status === 'SCANNED' ? '#ca8a04' : (a.status === 'WAIT_SCAN' ? '#71717a' : '#a1a1aa'));
        var sent = a.sentCount || 0;
        s += '<div onclick="openWxAccount(\'' + platform + '\',' + a.id + ')" style="display:flex;align-items:center;gap:10px;padding:10px 12px;border:1px solid #e4e4e7;border-radius:10px;margin-bottom:8px;cursor:pointer;background:#fff;">';
        s += '<div style="width:36px;height:36px;border-radius:10px;overflow:hidden;flex-shrink:0;"><img src="' + (platform==='qq'?QQ_LOGO:WECHAT_LOGO) + '" style="width:36px;height:36px;object-fit:cover;"></div>';
        s += '<div style="flex:1;min-width:0;"><div style="font-size:13px;font-weight:700;color:#09090b;">' + a.name + '</div><div style="font-size:11px;color:#71717a;">好友池 ' + (a.contactTotal||'待同步') + ' · 已群发 ' + sent + ' 人</div></div>';
        s += '<div onclick="event.stopPropagation();toggleAutoReply(\'' + platform + '\',' + a.id + ')" title="开启后 Agent 主动监听新消息并按主人语气回复" style="display:flex;align-items:center;gap:4px;flex-shrink:0;cursor:pointer;padding:4px 10px;border-radius:999px;font-size:11px;font-weight:700;' + (a.autoReply ? 'background:#dcfce7;color:#16a34a;' : 'background:#f4f4f5;color:#71717a;border:1px solid #e4e4e7;') + '">' + (a.autoReply ? '✓ 接管中' : '接管微信') + '</div>';
        s += '<span style="font-size:11px;color:' + stColor + ';flex-shrink:0;">' + stTxt + '</span>';
        s += '<button onclick="event.stopPropagation();deleteWxAccount(\'' + platform + '\',' + a.id + ')" style="flex-shrink:0;font-size:11px;font-weight:600;color:#ef4444;background:#fee2e2;border:none;padding:4px 10px;border-radius:8px;cursor:pointer;margin-left:4px;">删除</button>';
        s += '<span style="font-size:11px;color:#7c3aed;flex-shrink:0;">进入操作 ›</span>';
        s += '</div>';
    }
    s += '<button onclick="openWxCreate(\'' + platform + '\')" style="width:100%;padding:10px;background:' + (platform==='qq' ? '#3b82f6' : '#07c160') + ';color:#fff;border:none;border-radius:10px;font-size:13px;font-weight:600;cursor:pointer;margin-top:2px;">＋ 新建' + platName + '账号（扫码登录）</button>';
    document.getElementById('mMembers').innerHTML = s;
}
/* ---- 删除微信账号（含好友池/发送记录/分组/任务，虚拟机实例由总控自动回收） ---- */
function deleteWxAccount(platform, accId){
    if(!confirm('确定删除该账号？删除后账号、好友池、发送记录将被永久清除，对应的虚拟机实例也会自动回收。')){ return; }
    wxApiPost('/merchant/api/wx/accounts/' + accId + '/delete', {}, function(d){
        if(d && d.success){
            var arr = WX_PLAT[platform].accounts;
            for(var i=0;i<arr.length;i++){ if(arr[i].id === accId){ arr.splice(i,1); break; } }
            renderWxManage(platform);
            loadWxPlatform(platform);
            showToast('账号已删除，虚拟机实例回收中');
        } else {
            showToast((d && d.message) || '删除失败，请重试');
        }
    });
}
/* ---- 接管用户微信开关：开启后 Agent 主动监听新消息并按主人语气自动回复 ---- */
function toggleAutoReply(platform, accId){
    var acc = null;
    for(var i=0;i<WX_PLAT[platform].accounts.length;i++){
        if(WX_PLAT[platform].accounts[i].id === accId){ acc = WX_PLAT[platform].accounts[i]; break; }
    }
    if(!acc){ showToast('账号不存在'); return; }
    var next = !acc.autoReply;
    wxApiPut('/merchant/api/wx/accounts/' + accId + '/auto-reply', {autoReply: next}, function(d){
        if(d && d.success){
            acc.autoReply = next;
            renderWxManage(platform);
            showToast(next ? '已开启接管：Agent 将主动监听并回复客户消息' : '已关闭接管：Agent 不再自动回复');
        } else {
            showToast((d && d.message) || '设置失败，请重试');
        }
    });
}
/* ---- 账号工作台（模拟虚拟机内客户端界面） ---- */
function openWxAccount(platform, accId){
    var acc = null;
    for(var i=0;i<WX_PLAT[platform].accounts.length;i++){
        if(WX_PLAT[platform].accounts[i].id === accId){ acc = WX_PLAT[platform].accounts[i]; break; }
    }
    if(!acc){ showToast('账号不存在'); return; }
    WX_PLAT[platform].curAcc = accId;
    var m = document.querySelector('#modalMask .modal');
    if(m) m.style.width = '1360px';
    document.getElementById('mMembers').innerHTML = '<div style="text-align:center;color:#a1a1aa;padding:30px 0;">正在加载好友池与发送记录…</div>';
    loadWxAccountData(platform, accId, function(){
        renderWxBoundHtml(platform);
        loadWxAgentLogs(platform, accId);
    });
}
/* ---- Agent 操作日志（复盘：出码/登录/群发/回复/跳过/错误）——隐藏为按钮+弹窗 ---- */
function openWxAgentLogs(platform, accId){
    var modal = document.getElementById('wxAgentLogModal');
    if(!modal){
        modal = document.createElement('div');
        modal.id = 'wxAgentLogModal';
        modal.style.cssText = 'position:fixed;left:0;top:0;right:0;bottom:0;background:rgba(0,0,0,.45);z-index:9999;display:flex;align-items:center;justify-content:center;';
        modal.innerHTML = '<div style="background:#fff;border-radius:12px;width:680px;max-width:92vw;max-height:80vh;display:flex;flex-direction:column;box-shadow:0 10px 40px rgba(0,0,0,.2);">'
            + '<div style="display:flex;align-items:center;padding:14px 18px;border-bottom:1px solid #f0f0f0;">'
            + '<span style="font-size:14px;font-weight:700;color:#09090b;">Agent 操作日志</span>'
            + '<span id="wxLogCountM" style="font-size:12px;color:#a1a1aa;margin-left:8px;"></span>'
            + '<span style="flex:1;"></span>'
            + '<button onclick="closeWxAgentLogs()" style="padding:4px 10px;background:#f1f1f3;border:none;border-radius:6px;font-size:12px;cursor:pointer;color:#52525b;">关闭</button>'
            + '</div>'
            + '<div id="wxAgentLogs" style="flex:1;overflow-y:auto;padding:12px 18px;font-size:12px;color:#52525b;line-height:1.9;"></div>'
            + '</div>';
        modal.addEventListener('click', function(e){ if(e.target === modal) closeWxAgentLogs(); });
        document.body.appendChild(modal);
    }
    modal.style.display = 'flex';
    var el = document.getElementById('wxAgentLogs');
    if(el) el.innerHTML = '加载中…';
    loadWxAgentLogs(platform, accId);
}
function closeWxAgentLogs(){
    var modal = document.getElementById('wxAgentLogModal');
    if(modal) modal.style.display = 'none';
}
function loadWxAgentLogs(platform, accId){
    wxApiGet('/merchant/api/wx/accounts/' + accId + '/logs?limit=50', function(d){
        var el = document.getElementById('wxAgentLogs');
        if(!el) return;
        var cnt = document.getElementById('wxLogCount');
        var cntm = document.getElementById('wxLogCountM');
        if(d && d.success){
            var rows = d.list || [];
            if(cnt) cnt.textContent = '（' + (d.total||0) + ' 条）';
            if(cntm) cntm.textContent = '（共 ' + (d.total||0) + ' 条）';
            if(!rows.length){ el.innerHTML = '<span style="color:#a1a1aa;">暂无操作记录，开启群发或接管后自动生成</span>'; return; }
            var arr = [];
            for(var i=0;i<rows.length;i++){
                var r = rows[i];
                var t = r.createdAt ? String(r.createdAt).replace('T',' ').substring(5,16) : '';
                arr.push('<div style="padding:3px 0;border-bottom:1px dashed #f0f0f0;">' + t + ' · <b>' + escHtml(r.action||'') + '</b> · ' + escHtml(r.detail||'') + '</div>');
            }
            el.innerHTML = arr.join('');
        } else {
            el.innerHTML = '<span style="color:#a1a1aa;">日志加载失败</span>';
        }
    });
}
function loadWxAccountData(platform, accId, cb){
    var st = WX_PLAT[platform];
    st.contacts = []; st.groups = []; st.sentSet = {};
    var off = 0;
    (function page(){
        wxApiGet('/merchant/api/wx/accounts/' + accId + '/contacts?offset=' + off + '&limit=200', function(d){
            if(d && d.success){
                if(d.groups && d.groups.length) st.groups = d.groups;
                var arr = d.list || [];
                for(var i=0;i<arr.length;i++){
                    var c = arr[i];
                    st.contacts.push(c);
                    if(c.sent) st.sentSet[c.name] = 1;
                }
                if(d.total > st.contacts.length){ off += 200; page(); return; }
            }
            wxApiGet('/merchant/api/wx/send-logs?accountId=' + accId, function(d2){
                if(d2 && d2.list){
                    for(var j=0;j<d2.list.length;j++){
                        if(d2.list[j].status === 'SENT') st.sentSet[d2.list[j].contactName] = 1;
                    }
                }
                if(cb) cb();
            });
        });
    })();
}
/* 每个账号独立虚拟机：显示映射与总控 display_for 一致（微信 id8→:99、id>=12→100+(id-12)；QQ id>=12→200+(id-12)），websockify 端口 = 6080+(display-99) */
function wxWsPath(accId, platform){
    var disp;
    if(platform === 'qq'){
        disp = 200 + (accId - 12);
        if(disp < 200) disp = 200;
    } else {
        disp = accId === 8 ? 99 : (100 + (accId - 12));
        if(disp < 99) disp = 99;
    }
    var port = 6080 + (disp - 99);
    return 'ws/' + port;
}
function renderWxBoundHtml(platform){
    var st = WX_PLAT[platform];
    var acc = null;
    for(var i=0;i<st.accounts.length;i++){ if(st.accounts[i].id === st.curAcc) { acc = st.accounts[i]; break; } }
    if(!acc){ showToast('账号不存在'); return; }
    var platName = platform === 'qq' ? 'QQ' : '微信';
    var sent = Object.keys(st.sentSet).length;
    var total = st.contacts.length;
    /* 合并弹窗头部：团队标题 + 账号状态 + 返回按钮（不再单独横幅） */
    var mTitleEl = document.getElementById('mTitle');
    if(mTitleEl) mTitleEl.textContent = '微信营销 Agent 团队';
    var mSubEl = document.getElementById('mSub');
    if(mSubEl) mSubEl.textContent = '远程桌面 · 扫码登录 · AI 模拟人操作 · 已接入 ' + st.accounts.length + ' 个账号 · ' + acc.name + '（虚拟机内' + platName + '）● ' + platName + '在线 · Agent 接管中';
    var mHead = document.querySelector('#modalMask .modal-head');
    var mClose = document.querySelector('#modalMask .modal-close');
    var oldBack = document.getElementById('wxBackBtn');
    if(oldBack && oldBack.parentNode) oldBack.parentNode.removeChild(oldBack);
    if(mHead){
        var bk = document.createElement('button');
        bk.id = 'wxBackBtn';
        bk.textContent = '← 返回' + platName + '管理';
        bk.style.cssText = 'margin-left:auto;padding:5px 10px;background:#fff;color:#4f46e5;border:1px solid #c7d2fe;border-radius:6px;font-size:11px;cursor:pointer;white-space:nowrap;';
        bk.onclick = function(){ renderWxManage(platform); };
        if(mClose) mHead.insertBefore(bk, mClose); else mHead.appendChild(bk);
        /* 操作日志按钮移到标题右侧（返回按钮左侧）；渲染前先移除旧的，避免累积多个 */
        var oldLogs = mHead.querySelectorAll('button[data-role="wx-log-btn"]');
        for(var oi=0; oi<oldLogs.length; oi++){ oldLogs[oi].parentNode.removeChild(oldLogs[oi]); }
        var logBtn = document.createElement('button');
        logBtn.setAttribute('data-role', 'wx-log-btn');
        logBtn.innerHTML = 'Agent 操作日志 <span id="wxLogCount" style="color:#a1a1aa;font-weight:400;font-size:11px;"></span>';
        logBtn.style.cssText = 'padding:5px 10px;background:#fff;color:#52525b;border:1px solid #d4d4d8;border-radius:6px;font-size:11px;cursor:pointer;white-space:nowrap;';
        logBtn.onclick = function(){ openWxAgentLogs(platform, acc.id); };
        mHead.insertBefore(logBtn, bk);
    }
    var s = '';
    s += '<div style="border:1px solid #d4d4d8;border-radius:12px;overflow:hidden;background:#f7f7f7;display:flex;flex-direction:column;width:1383px;max-width:100%;height:901px;">';
    s += '<div style="position:relative;background:#0b0b0b;overflow:hidden;flex:1 1 auto;min-height:0;">';
    s += '<iframe id="wxVncFrame" src="/novnc/vnc_lite.html?autoconnect=true&host=sj.lenscabin.com&port=443&path=' + wxWsPath(acc.id, platform) + '&resize=scale&reconnect=true&v=' + Date.now() + '" style="width:100%;height:100%;border:none;display:block;"></iframe>';
    s += '<div style="position:absolute;top:8px;left:8px;background:rgba(0,0,0,0.55);color:#fff;font-size:11px;padding:3px 8px;border-radius:6px;pointer-events:none;">虚拟机实时' + platName + '界面 · 可直接点击操作 · Agent 执行任务时请勿操作</div>';
    s += '</div>';
    s += '<div style="display:flex;align-items:center;gap:10px;margin-top:10px;padding:10px 12px;background:#faf5ff;border:1px solid #ede9fe;border-radius:10px;flex-shrink:0;">';
    s += '<div style="flex:1;font-size:12px;color:#7c3aed;"><b>Agent 操作</b>：虚拟机内' + platName + '已接入，Agent 自动逐条群发。好友 ' + (acc.contactTotal || total) + ' 人 · 群聊 ' + (acc.groupTotal || 0) + ' 个 · 标签组 ' + (st.groups && st.groups.length ? st.groups.length : 0) + ' 个 · 已群发 ' + sent + ' 人 · 未群发 ' + ((acc.contactTotal || total) - sent) + ' 人，已发送的不再发送（每日 0:00 Agent 自动验证好友/群聊统计）</div>';
    s += '<button onclick="openWxGroupSend(\'' + platform + '\')" style="padding:8px 16px;background:' + (platform==='qq'?'#3b82f6':'#07c160') + ';color:#fff;border:none;border-radius:8px;font-size:13px;font-weight:600;cursor:pointer;">好友列表</button>';
    s += '<button onclick="wxEmergency(' + acc.id + ',\'restart\')" title="重启虚拟机内' + platName + '进程（保持登录），解决卡死/弹窗" style="padding:8px 14px;background:#f59e0b;color:#fff;border:none;border-radius:8px;font-size:12px;font-weight:600;cursor:pointer;">重启' + platName + '</button>';
    s += '<button onclick="wxEmergency(' + acc.id + ',\'relogin\')" title="退出当前' + platName + '并清空登录态，重启后需扫码重新登录" style="padding:8px 14px;background:#ef4444;color:#fff;border:none;border-radius:8px;font-size:12px;font-weight:600;cursor:pointer;">退出重登</button>';
    s += '</div>';
    s += '<div style="margin-top:8px;background:#fff;border:1px solid #d4d4d8;border-radius:10px;padding:10px 12px;flex-shrink:0;display:flex;gap:14px;align-items:flex-start;">';
    s += '<div style="flex:1;min-width:0;">';
    s += '<div style="font-size:12px;font-weight:700;color:#09090b;margin-bottom:4px;">Agent 指令窗口</div>';
    s += '<div style="font-size:11px;color:#71717a;margin-bottom:8px;">给 Agent 下达任务：选择标签组或群，Agent 在虚拟机内对选中的目标执行</div>';
    s += '<div style="display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin-bottom:8px;">';
    s += '<span style="font-size:12px;color:#52525b;">按标签组：</span>';
    s += '<select id="wxSendGroupSel" onchange="wxSendGroupChange(\'' + platform + '\')" style="padding:5px 8px;border:1px solid #d4d4d8;border-radius:6px;font-size:12px;background:#fff;max-width:180px;">';
    s += '<option value="all">全部（' + total + ' 人）</option>';
    if(st.groups){
        for(var gi=0; gi<st.groups.length; gi++){
            s += '<option value="' + st.groups[gi].name + '">' + st.groups[gi].name + '（' + st.groups[gi].count + ' 人）</option>';
        }
    }
    s += '</select>';
    s += '<span id="wxSendSelCount" style="font-size:11px;color:#71717a;">已选 ' + total + ' 人</span>';
    s += '<span style="font-size:12px;color:#52525b;margin-left:6px;">或按群：</span>';
    s += '<select id="wxSendGroupChatSel" style="padding:5px 8px;border:1px solid #d4d4d8;border-radius:6px;font-size:12px;background:#fff;max-width:200px;">';
    s += '<option value="">不指定群（按左侧标签组）</option>';
    var gcs = acc.groupChats || [];
    for(var gci=0; gci<gcs.length; gci++){
        s += '<option value="' + gcs[gci].name + '">' + gcs[gci].name + (gcs[gci].memberCount ? '（' + gcs[gci].memberCount + ' 人）' : '') + '</option>';
    }
    s += '</select>';
    s += '<button onclick="wxSyncGroups(\'' + platform + '\')" style="padding:5px 10px;background:#fff;border:1px solid #d4d4d8;border-radius:6px;font-size:12px;cursor:pointer;color:#52525b;">同步群列表</button>';
    s += '<span style="font-size:12px;color:#52525b;margin-left:6px;">或指定联系人：</span>';
    s += '<input id="wxSendContactName" placeholder="输入名字搜索…" style="padding:5px 8px;border:1px solid #d4d4d8;border-radius:6px;font-size:12px;background:#fff;max-width:120px;">';
    s += '<button onclick="wxSearchContact(\'' + platform + '\')" style="padding:5px 10px;background:#fff;border:1px solid #d4d4d8;border-radius:6px;font-size:12px;cursor:pointer;color:#52525b;">搜索</button>';
    s += '</div>';
    s += '<div id="wxSendContactBox" style="display:none;margin-bottom:6px;padding:8px;background:#f8f8f8;border:1px solid #e4e4e7;border-radius:8px;max-height:150px;overflow-y:auto;">';
    s += '<div id="wxSendContactResults" style="font-size:12px;line-height:1.7;"></div>';
    s += '</div>';
    s += '<div id="wxSendContactTags" style="display:none;margin-bottom:6px;font-size:11px;color:#52525b;"></div>';
    s += '<div style="display:flex;align-items:flex-end;gap:8px;">';
    s += '<textarea id="wxSendContent" rows="4" placeholder="给 Agent 的指令 / 要发送的内容…" style="flex:1;box-sizing:border-box;padding:8px 10px;border:1px solid #d4d4d8;border-radius:8px;font-size:12px;resize:vertical;font-family:inherit;min-height:72px;"></textarea>';
    s += '<label style="font-size:11px;color:#71717a;white-space:nowrap;display:flex;align-items:center;gap:3px;"><input type="checkbox" id="wxSendForce" style="margin:0;">包含已发送</label>';
    s += '<button onclick="wxSendEmbed(\'' + platform + '\')" style="padding:8px 16px;background:' + (platform==='qq'?'#3b82f6':'#07c160') + ';color:#fff;border:none;border-radius:8px;font-size:13px;font-weight:600;cursor:pointer;white-space:nowrap;">下发给 Agent</button>';
    s += '</div>';
    s += '<div style="margin-top:6px;"><span id="wxSendResult" style="font-size:11px;color:#71717a;"></span></div>';
    s += '<div id="wxSendQrBox" style="display:none;margin-top:6px;padding:8px 10px;background:#f0fdf4;border:1px solid #dcfce7;border-radius:8px;align-items:center;gap:8px;font-size:11px;color:#16a34a;">';
    s += '<img id="wxSendQrImg" src="" title="将随话术一起发送的小程序码（点击放大）" style="width:44px;height:44px;border-radius:6px;border:1px solid #e4e4e7;background:#fff;padding:2px;cursor:pointer;flex-shrink:0;" onclick="wxZoomQr()"/>';
    s += '<span>将随话术一起发送<b>小程序码</b>（客户扫码直接进小程序试戴）</span>';
    s += '</div>';
    s += '<div style="margin-top:6px;font-size:10px;color:#a1a1aa;text-align:left;">内容由 AI 生成，请核实重要信息</div>';
    // 审核区（生成后显示，位于左栏指令窗口下方）
    s += '<div id="wxCopyAudit" style="border-top:1px dashed #c4b5fd;padding:10px 0 0;margin-top:10px;display:none;">';
    s += '<div style="display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin-bottom:6px;">';
    s += '<span class="wxCopyBadge" style="background:#f1f1f3;color:#71717a;padding:1px 8px;border-radius:999px;font-size:11px;font-weight:600;">待审核</span>';
    s += '<span style="font-size:11px;color:#71717a;">话术只生成<b>带小程序</b>的文案，审核通过后添加到上方窗口，最后统一发送</span>';
    s += '<span style="flex:1;"></span>';
    s += '<label style="font-size:11px;color:#71717a;white-space:nowrap;display:flex;align-items:center;gap:3px;"><input type="checkbox" id="wxCopyForce" style="margin:0;">包含已发送</label>';
    s += '<button onclick="wxRegenCopy(\'' + platform + '\')" style="padding:6px 12px;background:#fff;border:1px solid #d4d4d8;border-radius:8px;font-size:12px;cursor:pointer;color:#52525b;">重新生成</button>';
    s += '<button onclick="wxQueueCopy(\'' + platform + '\')" id="wxApproveBtn" style="padding:6px 14px;background:#07c160;color:#fff;border:none;border-radius:8px;font-size:12px;font-weight:600;cursor:pointer;">通过 · 添加到上方</button>';
    s += '</div>';
    s += '<textarea id="wxCopyText" rows="4" style="width:100%;box-sizing:border-box;padding:8px 10px;border:1px solid #d4d4d8;border-radius:8px;font-size:12px;resize:vertical;font-family:inherit;" placeholder="AI 生成的话术会显示在这里，可手动编辑…"></textarea>';
    s += '<div id="wxCopyQrBox" style="display:none;margin-top:8px;padding:10px;background:#faf5ff;border:1px solid #ede9fe;border-radius:8px;text-align:center;">';
    s += '<div style="font-size:11px;color:#7c3aed;margin-bottom:6px;">📱 随话术一起发送的小程序码（客户微信扫码直接进小程序试戴，点击可放大）</div>';
    s += '<img id="wxCopyQrImg" src="" title="试镜舱小程序码" style="width:120px;height:120px;border-radius:8px;border:1px solid #e4e4e7;background:#fff;padding:6px;cursor:pointer;" onclick="wxZoomQr()"/>';
    s += '</div>';
    s += '<div style="display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin-top:6px;">';
    s += '<span style="font-size:12px;color:#52525b;">特殊要求：</span>';
    s += '<input id="wxCopyExtra" type="text" placeholder="可选：语气活泼一点 / 突出节日活动 / 不提价格… 点「重新生成」按此要求再生成" style="flex:1;min-width:200px;padding:5px 8px;border:1px solid #d4d4d8;border-radius:6px;font-size:12px;"/>';
    s += '</div>';
    s += '<div style="margin-top:6px;"><span id="wxCopyResult" style="font-size:11px;color:#71717a;"></span></div>';
    s += '</div>';
    s += '</div>';
    // ===== 右栏：AI 话术（与指令窗口并排，不占下方高度） =====
    s += '<div style="width:440px;flex-shrink:0;border-left:1px solid #e4e4e7;padding-left:14px;">';
    // ===== AI 群发话术（商品+小程序链接 → Agent 生成带小程序文案 → 审核后统一发送）——已融入指令窗口 =====
    s += '<div style="padding:8px 10px;background:#faf5ff;border:1px solid #ede9fe;border-radius:8px;">';
    s += '<div style="font-size:11px;color:#7c3aed;margin-bottom:6px;"><b>AI 话术</b>：选商品 + 带小程序链接，Agent 按商品生成营销话术（含标准售价），生成后需审核才群发</div>';
    s += '<div style="display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin-bottom:8px;">';
    s += '<span style="font-size:12px;color:#52525b;">商品：</span>';
    s += '<select id="wxCopyProd" style="padding:5px 8px;border:1px solid #d4d4d8;border-radius:6px;font-size:12px;background:#fff;max-width:220px;"><option value="">加载中…</option></select>';
    s += '<button onclick="wxLoadProducts()" style="padding:5px 10px;background:#fff;border:1px solid #d4d4d8;border-radius:6px;font-size:12px;cursor:pointer;color:#52525b;">刷新商品</button>';
    s += '</div>';
    s += '<div style="display:flex;flex-wrap:nowrap;gap:8px;align-items:center;margin-bottom:8px;">';
    s += '<span style="font-size:12px;color:#52525b;">小程序：</span>';
    s += '<img id="wxMiniQr" src="https://sj.lenscabin.com/uploads/qr/mini_kiosk_qrcode.jpg" title="试镜舱小程序码：微信扫码直接打开小程序（点击放大）" style="width:56px;height:56px;border-radius:6px;border:1px solid #e4e4e7;cursor:pointer;flex-shrink:0;vertical-align:middle;" onclick="wxZoomQr()"/>';
    s += '<button onclick="wxRefreshQr()" title="重新生成小程序码" style="padding:5px 10px;background:#fff;border:1px solid #d4d4d8;border-radius:6px;font-size:12px;cursor:pointer;color:#52525b;white-space:nowrap;">刷新</button>';
    s += '<input id="wxCopyLink" type="text" value="" placeholder="（已改用小程序码，客户扫码直接进小程序；无需填链接）" style="flex:1;min-width:110px;padding:5px 8px;border:1px solid #d4d4d8;border-radius:6px;font-size:12px;"/>';
    s += '<button onclick="wxGenCopy(\'' + platform + '\')" id="wxGenCopyBtn" style="padding:6px 12px;background:#7c3aed;color:#fff;border:none;border-radius:8px;font-size:12px;font-weight:600;cursor:pointer;white-space:nowrap;">AI 生成话术</button>';
    s += '<button onclick="wxClearCopy()" style="padding:6px 10px;background:#fff;border:1px solid #d4d4d8;border-radius:8px;font-size:12px;cursor:pointer;color:#52525b;white-space:nowrap;">清空</button>';
    s += '</div>';
    s += '<div style="margin-bottom:8px;"><span id="wxCopyHint" style="font-size:11px;color:#71717a;">按商品+小程序生成带小程序文案，审核通过后添加到上方发送窗口</span></div>';
    // 审核区已移至左栏（指令窗口下方）
    s += '</div>';
    s += '</div>';
    s += '</div>';
    s += '</div>';
    document.getElementById('mMembers').innerHTML = s;
    wxLoadProducts();
    stopWxScreenPoll();
}
var _wxScreenTimer = null;
function stopWxScreenPoll(){
    if(_wxScreenTimer){ clearInterval(_wxScreenTimer); _wxScreenTimer = null; }
}
function startWxScreenPoll(){
    if(_wxScreenTimer) clearInterval(_wxScreenTimer);
    _wxScreenTimer = setInterval(function(){
        var im = document.getElementById('wxRealScreen');
        if(im) im.src = '/merchant/ai-files/wx/screen.jpg?t=' + Date.now();
    }, 3000);
}
function wxSessionListHtml(platform){
    var st = WX_PLAT[platform];
    var s = '';
    s += '<div style="width:160px;background:#f7f7f7;display:flex;flex-direction:column;flex-shrink:0;overflow-y:auto;border-right:1px solid #e6e6e6;">';
    s += '<div style="padding:8px 10px;font-size:12px;color:#666;border-bottom:1px solid #e6e6e6;">会话</div>';
    var shown = 0;
    for(var i=0;i<st.contacts.length && shown<20;i++){
        var c = st.contacts[i];
        if(!st.sentSet[c.name]) continue;
        s += '<div style="padding:7px 10px;display:flex;align-items:center;gap:8px;border-bottom:1px solid #f0f0f0;">';
        s += '<div style="width:28px;height:28px;border-radius:50%;background:' + (platform==='qq'?'#3b82f6':'#07c160') + ';color:#fff;font-size:11px;display:flex;align-items:center;justify-content:center;flex-shrink:0;">' + c.name.charAt(0) + '</div>';
        s += '<div style="flex:1;min-width:0;font-size:11px;color:#333;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">' + c.name + '</div>';
        s += '</div>';
        shown++;
    }
    if(!shown) s += '<div style="padding:12px;font-size:11px;color:#aaa;text-align:center;">暂无已发会话</div>';
    s += '</div>';
    return s;
}
function wxChatPaneHtml(platform){
    var s = '';
    s += '<div style="flex:1;background:#f0f0f0;display:flex;flex-direction:column;">';
    s += '<div style="padding:10px 14px;font-size:12px;color:#666;border-bottom:1px solid #e6e6e6;">Agent 将在虚拟机内模拟真人逐条发送，已发送的自动跳过</div>';
    s += '<div style="flex:1;display:flex;align-items:center;justify-content:center;color:#999;font-size:12px;">← 选择左侧已发会话查看聊天记录</div>';
    s += '</div>';
    return s;
}

/* ---- 群发面板（好友池 / Agent 自动逐条发送 / 已发去重 / 全选+标签组） ---- */
var WX_GS = {platform:'wechat', accId:0, sel:{}, kw:'', groupSel:null};
function openWxGroupSend(platform){
    var st = WX_PLAT[platform];
    WX_GS.platform = platform;
    WX_GS.accId = st.curAcc;
    WX_GS.sel = {};
    WX_GS.kw = '';
    WX_GS.groupSel = null;
    var platName = platform === 'qq' ? 'QQ' : '微信';
    var s = '';
    s += '<div style="display:flex;align-items:center;justify-content:space-between;padding:10px 12px;border-bottom:1px solid #e4e4e7;">';
    s += '<div style="font-size:14px;font-weight:700;color:#09090b;">批量群发 · ' + platName + '好友</div>';
    s += '<div style="display:flex;gap:6px;">';
    s += '<button onclick="wxGsImport()" style="padding:5px 12px;background:#eff6ff;color:#2563eb;border:1px solid #bfdbfe;border-radius:6px;font-size:12px;cursor:pointer;">导入好友</button>';
    s += '<button onclick="renderWxBoundHtml(\'' + platform + '\')" style="padding:5px 12px;background:#f4f4f5;color:#374151;border:none;border-radius:6px;font-size:12px;cursor:pointer;">← 返回</button>';
    s += '</div>';
    s += '</div>';
    s += '<div style="padding:12px 16px;">';
    /* 内容 */
    s += '<div style="font-size:12px;font-weight:600;color:#374151;margin-bottom:6px;">群发内容</div>';
    s += '<textarea id="wxgsContent" rows="3" style="width:100%;box-sizing:border-box;padding:10px 12px;border:1px solid #e4e4e7;border-radius:8px;font-size:13px;line-height:1.6;resize:vertical;" placeholder="请输入要群发的内容…"></textarea>';
    /* 分组 chips + 全选 */
    s += '<div style="display:flex;align-items:center;gap:6px;flex-wrap:wrap;margin-top:10px;">';
    s += '<span style="font-size:12px;font-weight:600;color:#374151;">分组：</span>';
    s += '<span id="wxgsAll" onclick="wxGsGroupSel(null)" style="padding:4px 10px;border-radius:20px;font-size:11px;cursor:pointer;border:1px solid #7c3aed;background:#f5f3ff;color:#7c3aed;font-weight:600;">全部</span>';
    for(var i=0;i<st.groups.length;i++){
        var g = st.groups[i];
        s += '<span id="wxgsg' + i + '" onclick="wxGsGroupSel(' + i + ')" style="padding:4px 10px;border-radius:20px;font-size:11px;cursor:pointer;border:1px solid #e4e4e7;background:#fff;color:#374151;">' + g.name + '（' + g.count + '）</span>';
    }
    s += '</div>';
    /* 搜索 + 统计 */
    s += '<div style="display:flex;align-items:center;gap:8px;margin-top:10px;">';
    s += '<input id="wxgsKw" oninput="wxGsRender()" placeholder="搜索好友昵称…" style="flex:1;padding:8px 12px;border:1px solid #e4e4e7;border-radius:8px;font-size:12px;">';
    s += '<span id="wxgsStat" style="font-size:11px;color:#71717a;">已选 0 人</span>';
    s += '<button onclick="wxGsSelectAll()" style="padding:7px 14px;background:#f5f3ff;color:#7c3aed;border:1px solid #ddd6fe;border-radius:8px;font-size:12px;font-weight:600;cursor:pointer;">全选</button>';
    s += '<button onclick="wxGsClear()" style="padding:7px 14px;background:#fff;color:#71717a;border:1px solid #e4e4e7;border-radius:8px;font-size:12px;cursor:pointer;">清空</button>';
    s += '</div>';
    /* 好友列表 */
    s += '<div id="wxgsList" style="max-height:260px;overflow-y:auto;border:1px solid #e4e4e7;border-radius:10px;margin-top:10px;background:#fff;">' + wxGsListHtml() + '</div>';
    /* 发送按钮 + 进度 */
    s += '<div id="wxgsProgress" style="display:none;margin-top:10px;padding:10px 12px;background:#f0fdf4;border:1px solid #bbf7d0;border-radius:8px;font-size:12px;color:#16a34a;"></div>';
    s += '<div style="display:flex;gap:8px;margin-top:12px;">';
    s += '<button onclick="renderWxBoundHtml(\'' + platform + '\')" style="flex:1;padding:10px;background:#f4f4f5;color:#374151;border:none;border-radius:10px;font-size:13px;font-weight:600;cursor:pointer;">取消</button>';
    s += '<button onclick="wxGsSend()" style="flex:2;padding:10px;background:' + (platform==='qq'?'#3b82f6':'#07c160') + ';color:#fff;border:none;border-radius:10px;font-size:13px;font-weight:700;cursor:pointer;">下发任务给 Agent</button>';
    s += '</div>';
    s += '<div style="font-size:11px;color:#a1a1aa;margin-top:8px;">已群发的好友自动排除、不再发送；Agent 在虚拟机内模拟真人逐条发送。</div>';
    s += '</div>';
    document.getElementById('mMembers').innerHTML = s;
}
function wxGsListHtml(){
    var st = WX_PLAT[WX_GS.platform];
    var kw = (document.getElementById('wxgsKw') ? document.getElementById('wxgsKw').value : '').trim().toLowerCase();
    var s = '';
    var count = 0;
    var sentCount = 0;
    for(var i=0;i<st.contacts.length;i++){
        var c = st.contacts[i];
        if(st.sentSet[c.name]) { sentCount++; continue; }
        if(WX_GS.groupSel !== null && WX_GS.groupSel !== 'all' && c.group !== WX_GS.groupSel) continue;
        if(kw && c.name.toLowerCase().indexOf(kw) < 0) continue;
        count++;
        var checked = WX_GS.sel[c.name] ? 'background:#f5f3ff;border-color:#7c3aed;' : '';
        s += '<div onclick="wxGsToggle(\'' + c.name.replace(/'/g, "\\'") + '\')" style="display:flex;align-items:center;gap:8px;padding:7px 12px;border-bottom:1px solid #f4f4f5;cursor:pointer;' + checked + '">';
        s += '<span style="width:14px;height:14px;border-radius:4px;border:1px solid ' + (WX_GS.sel[c.name] ? '#7c3aed' : '#d4d4d8') + ';background:' + (WX_GS.sel[c.name] ? '#7c3aed' : '#fff') + ';flex-shrink:0;display:inline-block;"></span>';
        s += '<span style="flex:1;font-size:12px;color:#333;min-width:0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">' + c.name + '</span>';
        s += '<span style="font-size:10px;color:#a1a1aa;background:#f4f4f5;padding:1px 8px;border-radius:10px;">' + (c.group||'默认分组') + '</span>';
        s += '</div>';
        if(count >= 300) { s += '<div style="padding:8px;font-size:11px;color:#a1a1aa;text-align:center;">仅显示前 300 人，可搜索或按分组筛选</div>'; break; }
    }
    if(!count) s = '<div style="padding:20px;text-align:center;color:#a1a1aa;font-size:12px;">' + (st.contacts.length ? '当前筛选下无可发送好友（已群发 ' + sentCount + ' 人已自动排除）' : '好友池为空，点右上角「导入好友」粘贴名单（每行一个昵称，可用 ,分组 标注）') + '</div>';
    return s;
}
function wxGsImport(){
    var platform = WX_GS.platform;
    var accId = WX_GS.accId;
    var html = '<div style="position:fixed;top:0;left:0;right:0;bottom:0;background:rgba(0,0,0,0.4);z-index:2000;display:flex;align-items:center;justify-content:center;">';
    html += '<div style="width:480px;max-width:92vw;background:#fff;border-radius:14px;padding:20px;box-shadow:0 10px 40px rgba(0,0,0,0.15);">';
    html += '<div style="font-size:15px;font-weight:700;color:#09090b;margin-bottom:4px;">导入' + (platform==='qq'?'QQ':'微信') + '好友名单</div>';
    html += '<div style="font-size:12px;color:#71717a;margin-bottom:10px;">每行一位好友昵称；可用英文逗号追加分组，如：张三,老客户。导入会覆盖原好友池并自动去重。</div>';
    html += '<textarea id="wxImportTxt" rows="10" style="width:100%;box-sizing:border-box;padding:10px 12px;border:1px solid #e4e4e7;border-radius:8px;font-size:13px;line-height:1.7;resize:vertical;" placeholder="张三,老客户&#10;李四,新客户&#10;王五"></textarea>';
    html += '<div style="display:flex;gap:8px;margin-top:12px;">';
    html += '<button onclick="document.getElementById(\'wxImportMask\').remove()" style="flex:1;padding:9px;background:#f4f4f5;color:#374151;border:none;border-radius:8px;font-size:13px;font-weight:600;cursor:pointer;">取消</button>';
    html += '<button id="wxImportOk" onclick="wxGsImportSubmit(' + accId + ',\'' + platform + '\')" style="flex:2;padding:9px;background:' + (platform==='qq'?'#3b82f6':'#07c160') + ';color:#fff;border:none;border-radius:8px;font-size:13px;font-weight:700;cursor:pointer;">导入并刷新</button>';
    html += '</div></div></div>';
    var mask = document.createElement('div');
    mask.id = 'wxImportMask';
    mask.innerHTML = html;
    document.body.appendChild(mask);
}
function wxGsImportSubmit(accId, platform){
    var ta = document.getElementById('wxImportTxt');
    if(!ta) return;
    var lines = ta.value.split(/\r?\n/).map(function(l){ return l.trim(); }).filter(Boolean);
    if(!lines.length){ showToast('请粘贴好友名单'); return; }
    var contacts = [];
    for(var i=0;i<lines.length;i++){
        var parts = lines[i].split(/[,，]/);
        var name = (parts[0]||'').trim();
        if(!name) continue;
        contacts.push({name: name, group: (parts[1]||'').trim() || '默认分组'});
    }
    if(!contacts.length){ showToast('名单格式不正确'); return; }
    var okBtn = document.getElementById('wxImportOk');
    if(okBtn){ okBtn.disabled = true; okBtn.textContent = '导入中…'; }
    wxApiPost('/merchant/api/wx/accounts/' + accId + '/contacts', {contacts: contacts}, function(d){
        if(!d || !d.success){ showToast((d && d.message) || '导入失败'); return; }
        showToast('已导入 ' + contacts.length + ' 位好友');
        var mask = document.getElementById('wxImportMask');
        if(mask) mask.remove();
        loadWxAccountData(platform, accId, function(){
            renderWxBoundHtml(platform);
        });
    });
}
function wxGsGroupSel(i){
    if(i === null){
        WX_GS.groupSel = 'all';
        document.getElementById('wxgsAll').style.borderColor = '#7c3aed';
        document.getElementById('wxgsAll').style.background = '#f5f3ff';
        document.getElementById('wxgsAll').style.color = '#7c3aed';
        document.getElementById('wxgsAll').style.fontWeight = '600';
    } else {
        WX_GS.groupSel = WX_PLAT[WX_GS.platform].groups[i].name;
    }
    var st = WX_PLAT[WX_GS.platform];
    for(var g=0;g<st.groups.length;g++){
        var el = document.getElementById('wxgsg' + g);
        if(!el) continue;
        if(st.groups[g].name === WX_GS.groupSel){
            el.style.borderColor = '#7c3aed'; el.style.background = '#f5f3ff'; el.style.color = '#7c3aed'; el.style.fontWeight = '600';
        } else {
            el.style.borderColor = '#e4e4e7'; el.style.background = '#fff'; el.style.color = '#374151'; el.style.fontWeight = '400';
        }
    }
    if(i === null){
        for(var g2=0;g2<st.groups.length;g2++){
            var el2 = document.getElementById('wxgsg' + g2);
            if(el2){ el2.style.borderColor = '#e4e4e7'; el2.style.background = '#fff'; el2.style.color = '#374151'; el2.style.fontWeight = '400'; }
        }
    }
    wxGsRender();
}
function wxGsSelectAll(){
    var st = WX_PLAT[WX_GS.platform];
    var added = 0;
    for(var i=0;i<st.contacts.length;i++){
        var c = st.contacts[i];
        if(st.sentSet[c.name]) continue;
        if(WX_GS.groupSel !== null && WX_GS.groupSel !== 'all' && c.group !== WX_GS.groupSel) continue;
        WX_GS.sel[c.name] = 1;
        added++;
    }
    wxGsRender();
}
function wxGsClear(){ WX_GS.sel = {}; wxGsRender(); }
function wxGsToggle(name){
    if(WX_GS.sel[name]){ delete WX_GS.sel[name]; } else { WX_GS.sel[name] = 1; }
    wxGsRender();
}
function wxGsRender(){
    var stat = document.getElementById('wxgsStat');
    if(stat) stat.innerHTML = '已选 ' + Object.keys(WX_GS.sel).length + ' 人';
    var list = document.getElementById('wxgsList');
    if(list) list.innerHTML = wxGsListHtml();
}
function wxSendGroupChange(platform){
    var st = WX_PLAT[platform];
    var sel = document.getElementById('wxSendGroupSel');
    var cnt = document.getElementById('wxSendSelCount');
    if(!sel || !cnt || !st) return;
    var g = sel.value;
    var n = 0;
    if(g === 'all'){
        n = st.contacts.length;
    } else if(st.groups){
        for(var i=0;i<st.groups.length;i++){
            if(st.groups[i].name === g){ n = st.groups[i].count; break; }
        }
    }
    cnt.textContent = '已选 ' + n + ' 人';
    sel.setAttribute('data-n', String(n));
}
function wxEmergency(accountId, action){
    var tip = action === 'relogin'
        ? '将退出当前微信并清空本地登录状态，微信重启后需用手机扫码重新登录（聊天记录云端保留）。确认继续？'
        : '将重启虚拟机内的微信进程（保持登录），用于解决卡死、黑屏、弹窗卡住等问题。确认继续？';
    if(!window.confirm(tip)) return;
    fetch('/merchant/api/wx/accounts/' + accountId + '/emergency', {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({action: action})
    }).then(function(r){ return r.json(); }).then(function(d){
        if(d.success){
            showToast(d.message || '操作成功');
            if(action === 'relogin'){
                setTimeout(function(){ try{ if(typeof refreshWxAccounts==='function') refreshWxAccounts(); }catch(e){} }, 12000);
            } else {
                setTimeout(function(){ try{ if(typeof refreshWxAccounts==='function') refreshWxAccounts(); }catch(e){} }, 9000);
            }
        } else {
            showToast(d.message || '操作失败');
        }
    }).catch(function(e){ showToast('请求失败: ' + e); });
}
/* 指定联系人：搜索 + 多选（从好友池按备注名搜索，勾选后一起发送） */
var WX_SEL_CONTACTS = {};
function wxSearchContact(platform){
    var st = WX_PLAT[platform];
    var kw = document.getElementById('wxSendContactName').value.trim();
    var box = document.getElementById('wxSendContactBox');
    var res = document.getElementById('wxSendContactResults');
    if(!box || !res) return;
    if(!kw){ box.style.display = 'none'; return; }
    var hits = (st.contacts || []).filter(function(c){ return String(c.name || '').indexOf(kw) >= 0; });
    var html = '';
    if(!hits.length){
        html = '<div style="color:#a1a1aa;">未找到匹配联系人（搜索词需与微信备注名一致）</div>';
    }
    for(var i=0;i<hits.length && i<50;i++){
        var c = hits[i];
        var on = WX_SEL_CONTACTS[c.name] ? 'checked' : '';
        var sentTxt = c.sent ? ' <span style="color:#f59e0b;">已发送过</span>' : '';
        html += '<label style="display:flex;align-items:center;gap:4px;padding:2px 0;cursor:pointer;"><input type="checkbox" data-name="' + String(c.name).replace(/"/g,'&quot;') + '" ' + on + ' onchange="wxToggleContact(this)">' + escHtml(String(c.name)) + (c.group ? ' <span style="color:#a1a1aa;">(' + escHtml(String(c.group)) + ')</span>' : '') + sentTxt + '</label>';
    }
    res.innerHTML = html;
    box.style.display = 'block';
}
function wxToggleContact(ck){
    var nm = ck.getAttribute('data-name');
    if(ck.checked){ WX_SEL_CONTACTS[nm] = 1; } else { delete WX_SEL_CONTACTS[nm]; }
    wxRenderContactTags();
}
function wxRenderContactTags(){
    var tagEl = document.getElementById('wxSendContactTags');
    if(!tagEl) return;
    var names = Object.keys(WX_SEL_CONTACTS);
    if(!names.length){ tagEl.style.display = 'none'; return; }
    var html = '已选 <b>' + names.length + '</b> 人：';
    for(var i=0;i<names.length;i++){
        html += '<span style="display:inline-block;background:#eef2ff;color:#4f46e5;border-radius:10px;padding:1px 8px;margin:2px 3px;font-size:11px;">' + escHtml(names[i]) + ' <a href="javascript:void(0)" onclick="wxRemoveContact(this)" data-nm="' + names[i].replace(/"/g,'&quot;') + '" style="color:#818cf8;">×</a></span>';
    }
    tagEl.innerHTML = html;
    tagEl.style.display = 'block';
}
function wxRemoveContact(a){
    var nm = a.getAttribute('data-nm');
    delete WX_SEL_CONTACTS[nm];
    wxRenderContactTags();
    var cks = document.querySelectorAll('#wxSendContactResults input[type=checkbox]');
    for(var i=0;i<cks.length;i++){ if(cks[i].getAttribute('data-name') === nm) cks[i].checked = false; }
}
function wxSendEmbed(platform){
    var st = WX_PLAT[platform];
    if(!st || !st.curAcc){ showToast('账号未就绪'); return; }
    var sel = document.getElementById('wxSendGroupSel');
    var gsel = document.getElementById('wxSendGroupChatSel');
    var selNames = Object.keys(WX_SEL_CONTACTS);
    var singleName = selNames.length ? selNames.join(',') : '';
    var content = document.getElementById('wxSendContent');
    var res = document.getElementById('wxSendResult');
    var txt = content ? content.value.trim() : '';
    if(!txt){ showToast('请输入要给 Agent 的指令/内容'); return; }
    var n = 0;
    var g = 'all';
    var isGroup = gsel && gsel.value;
    if(singleName){
        g = '@' + singleName;
        n = selNames.length;
        isGroup = false;
    } else if(isGroup){
        g = '群:' + gsel.value;
    } else if(sel){
        g = sel.value;
        n = parseInt(sel.getAttribute('data-n') || '0', 10);
    }
    if(!singleName && !isGroup && !n) n = st.contacts.length;
    if(!singleName && !isGroup && !n){ showToast('所选标签组无好友'); return; }
    var force = document.getElementById('wxSendForce') && document.getElementById('wxSendForce').checked;
    var tip = singleName ? ('指定联系人 ' + selNames.length + ' 人') : (isGroup ? '群目标' : ('共 ' + n + ' 人'));
    // 预检：非群目标、非单联系人时先确认选中对象还有未发送的，避免任务下发后 0 人可发（勾选"包含已发送"则跳过）
    var doCreate = function(){
        wxApiPost('/merchant/api/wx/send-tasks', {accountId: st.curAcc, content: txt, roundLimit: n ? n : 100, groupFilter: (force ? 'FORCE:' : '') + g}, function(d){
            if(!d || !d.success){ showToast((d && d.message) || '任务下发失败'); return; }
            showToast('指令已下发，Agent 开始执行');
            if(res){ res.textContent = '任务 #' + d.id + ' 已下发 · ' + tip + (force ? ' · 已勾选包含已发送（重新群发）' : '') + ' · Agent 正在虚拟机内执行'; }
            pollWxTask(platform, st.curAcc, d.id);
        });
    };
    if(!isGroup && !force && !singleName){
        wxApiGet('/merchant/api/wx/accounts/' + st.curAcc + '/contacts?offset=0&limit=1000', function(cd){
            if(!cd || !cd.list){ doCreate(); return; }
            var list = cd.list;
            var pending = g === 'all'
                ? list.filter(function(c){ return !c.sent; })
                : list.filter(function(c){ return (c.group || '') === g && !c.sent; });
            if(!pending.length){
                showToast((g === 'all' ? '全部好友均已发送过' : '「' + g + '」组好友均已发送过') + '，无可发送对象（已发送的不再发送）');
                return;
            }
            if(res) res.textContent = '待发送 ' + pending.length + ' 人 · 正在下发…';
            doCreate();
        });
    } else {
        doCreate();
    }
}
function wxSyncGroups(platform){
    var st = WX_PLAT[platform];
    if(!st || !st.curAcc){ showToast('账号未就绪'); return; }
    wxApiPost('/merchant/api/wx/accounts/' + st.curAcc + '/sync-groups', {}, function(d){
        if(!d || !d.success){ showToast((d && d.message) || '下发失败'); return; }
        showToast('群列表同步中，Agent 正在消息栏搜"群"采集，约 10 秒后自动刷新');
        setTimeout(function(){ loadWxPlatform(platform); }, 10000);
    });
}
/* ---- AI 群发话术：商品+小程序链接 → Agent 生成带小程序文案 → 审核通过后添加到上方发送窗口 ---- */
var WX_PRODUCTS = [];
function wxLoadProducts(){
    wxApiGet('/merchant/api/wx/products', function(d){
        if(!d || !d.success){ var sel = document.getElementById('wxCopyProd'); if(sel){ sel.innerHTML = '<option value="">加载失败</option>'; } return; }
        WX_PRODUCTS = d.list || [];
        var sel = document.getElementById('wxCopyProd');
        if(!sel) return;
        sel.innerHTML = '';
        if(!WX_PRODUCTS.length){ sel.innerHTML = '<option value="">暂无在售商品</option>'; return; }
        for(var i=0;i<WX_PRODUCTS.length;i++){
            var p = WX_PRODUCTS[i];
            sel.innerHTML += '<option value="' + escHtml(String(p.id)) + '">' + escHtml(String(p.name)) + ' ￥' + escHtml(String(p.price)) + '</option>';
        }
    });
}
function wxGenCopy(platform, extra, _attempt){
    var attempt = _attempt || 0;
    var prod = document.getElementById('wxCopyProd');
    if(!prod || !prod.value){ showToast('请先选择商品'); return; }
    var btn = document.getElementById('wxGenCopyBtn');
    if(btn){ btn.disabled = true; btn.innerText = '生成中…'; }
    var hint = document.getElementById('wxCopyHint');
    if(hint) hint.innerText = (extra ? 'Agent 正在按你的特殊要求重新生成…' : 'Agent 正在按商品生成话术…') + (attempt > 0 ? '（第 ' + (attempt + 1) + ' 次尝试）' : '');
    wxApiPost('/merchant/api/wx/gen-copy', {productId: prod.value, link: '', extra: extra || ''}, function(d){
        if(!d || !d.success){
            if(attempt < 2){ wxGenCopy(platform, extra, attempt + 1); return; }
            if(btn){ btn.disabled = false; btn.innerText = 'AI 生成话术'; }
            if(hint) hint.innerText = (d && d.message) || '生成失败';
            return;
        }
        if(btn){ btn.disabled = false; btn.innerText = 'AI 生成话术'; }
        var copy = String(d.copy || '').replace(/<think>[\s\S]*?<\/think>/g, '').trim();
        if(!copy){ copy = String(d.copy || '').trim(); }
        // 小程序码方案：微信限制实物商品类小程序 URL Link 跳转（提示"无法查看"），
        // 去掉 URL Link 链接，改为「长按识别小程序码」+ [QRCODE] 标记（Agent 发送时附发小程序码图片）
        copy = copy.replace(/https?:\/\/wxmpurl\.cn\/\S+/g, '');
        copy = copy.replace(/https?:\/\/[^\s]+/g, '');              // 兜底去掉其他外链
        copy = copy.replace(/详情可点小程序卡片或扫码进入[：:]?\s*/g, '');
        copy = copy.replace(/\n{3,}/g, '\n\n').trim();
        if(copy.indexOf('[QRCODE]') < 0){
            copy = copy + '\n\n长按识别下方小程序码，立即试戴查看～\n[QRCODE]';
        }
        var txt = document.getElementById('wxCopyText');
        if(txt) txt.value = copy;
        var qbox = document.getElementById('wxCopyQrBox');
        if(qbox) qbox.style.display = 'block';
        var qimg = document.getElementById('wxCopyQrImg');
        if(qimg) qimg.src = 'https://sj.lenscabin.com/uploads/qr/mini_kiosk_qrcode.jpg?v=' + Date.now();
        var box = document.getElementById('wxCopyAudit');
        if(box) box.style.display = 'block';
        if(hint) hint.innerText = '已生成（客户扫码直接进小程序），请审核后点「通过 · 添加到上方」填入发送窗口';
        var res = document.getElementById('wxCopyResult');
        if(res) res.innerText = '';
        var ab = document.getElementById('wxApproveBtn');
        if(ab){ ab.disabled = false; ab.innerText = '通过 · 添加到上方'; ab.style.background = '#07c160'; }
    });
}
function wxZoomQr(){
    var url = 'https://sj.lenscabin.com/uploads/qr/mini_kiosk_qrcode.jpg';
    var m = document.getElementById('wxQrZoom');
    if(!m){
        m = document.createElement('div');
        m.id = 'wxQrZoom';
        m.style.cssText = 'position:fixed;inset:0;background:rgba(0,0,0,0.7);z-index:99999;display:flex;align-items:center;justify-content:center;cursor:pointer;';
        m.onclick = function(){ m.remove(); };
        m.innerHTML = '<img src="' + url + '" style="width:280px;height:280px;border-radius:12px;background:#fff;padding:10px;"/>';
        document.body.appendChild(m);
    }
}
function wxRefreshQr(){
    wxApiGet('/merchant/api/wx/miniapp-qrcode?refresh=true', function(d){
        if(!d || !d.success){ showToast((d && d.message) || '小程序码刷新失败'); return; }
        var im = document.getElementById('wxMiniQr');
        if(im){ im.src = d.url + '?v=' + Date.now(); }
        showToast('小程序码已更新');
    });
}
function wxClearCopy(){
    var txt = document.getElementById('wxCopyText');
    if(txt) txt.value = '';
    var qbox = document.getElementById('wxCopyQrBox');
    if(qbox) qbox.style.display = 'none';
    var box = document.getElementById('wxCopyAudit');
    if(box) box.style.display = 'none';
    var hint = document.getElementById('wxCopyHint');
    if(hint) hint.innerText = '按商品+小程序生成带小程序文案，审核通过后添加到上方发送窗口';
}
function wxRegenCopy(platform){
    var ex = document.getElementById('wxCopyExtra');
    wxGenCopy(platform, ex ? ex.value : '');
}
function wxQueueCopy(platform){
    var st = WX_PLAT[platform];
    if(!st || !st.curAcc){ showToast('账号未就绪'); return; }
    var txt = document.getElementById('wxCopyText');
    var content = txt ? txt.value.trim() : '';
    if(!content){ showToast('话术为空，请先生成或填写内容'); return; }
    // 只生成带小程序的文案：审核通过前强制校验话术含小程序入口
    if(!/wxmp|lenscabin|miniapp|小程序|扫码|试镜舱/.test(content)){
        showToast('话术未包含小程序入口，请点「重新生成」生成带小程序的文案');
        return;
    }
    // 审核通过：替换填入上方发送窗口（每次保留最新一条），目标由上方窗口选择
    var send = document.getElementById('wxSendContent');
    if(!send){ showToast('未找到上方发送窗口'); return; }
    send.value = content;
    // 审核通过：发送窗口显示小程序码预览（Agent 发送时会随话术附发小程序码图片）
    var sq = document.getElementById('wxSendQrBox');
    if(sq){ sq.style.display = 'flex'; }
    var sqi = document.getElementById('wxSendQrImg');
    if(sqi){ sqi.src = 'https://sj.lenscabin.com/uploads/qr/mini_kiosk_qrcode.jpg?v=' + Date.now(); }
    // 清空审核区继续生成下一条
    var box = document.getElementById('wxCopyAudit');
    if(box) box.style.display = 'none';
    var hint = document.getElementById('wxCopyHint');
    if(hint) hint.innerText = '已添加到上方发送窗口，可继续生成下一条，全部完成后在上方选好目标点「下发给 Agent」发送';
    showToast('已添加到上方发送窗口，在上方选好目标后点「下发给 Agent」发送');
}
function wxQueueRender(platform){}
function wxGsSend(){
    var content = document.getElementById('wxgsContent');
    var txt = content ? content.value.trim() : '';
    if(!txt){ showToast('请输入群发内容'); return; }
    var n = Object.keys(WX_GS.sel).length;
    if(!n){ showToast('请先选择要群发的好友'); return; }
    wxApiPost('/merchant/api/wx/send-tasks', {accountId: WX_GS.accId, content: txt, roundLimit: n, groupFilter: WX_GS.groupSel || 'all'}, function(d){
        if(!d || !d.success){ showToast((d && d.message) || '任务下发失败'); return; }
        showToast('任务已下发，Agent 开始执行');
        var pg = document.getElementById('wxgsProgress');
        if(pg){
            pg.style.display = 'block';
            pg.innerHTML = '任务 #' + d.id + ' 已下发 · Agent 正在虚拟机内发送… <span id="wxgsPct">0/' + n + '</span>';
        }
        pollWxTask(WX_GS.platform, WX_GS.accId, d.id);
    });
}
function pollWxTask(platform, accId, taskId){
    var timer = setInterval(function(){
        wxApiGet('/merchant/api/wx/send-tasks?accountId=' + accId, function(d){
            if(!d || !d.list) return;
            for(var i=0;i<d.list.length;i++){
                var t = d.list[i];
                if(t.id !== taskId) continue;
                var pg = document.getElementById('wxgsProgress');
                var sr = document.getElementById('wxSendResult');
                if(pg){
                    var stTxt = t.status === 'DONE' ? '已完成（共 ' + t.progress + ' 人）' : (t.status === 'CANCELED' ? '已取消' : '已发送 ' + t.progress + ' 人');
                    pg.innerHTML = '任务 #' + taskId + ' · ' + stTxt;
                }
                if(sr){
                    var stTxt2 = t.status === 'DONE' ? '任务 #' + taskId + ' 已完成（共 ' + t.progress + ' 人）' : (t.status === 'CANCELED' ? '任务 #' + taskId + ' 已取消' : '任务 #' + taskId + ' · 已发送 ' + t.progress + ' 人');
                    sr.textContent = stTxt2;
                }
                if(t.status === 'DONE' || t.status === 'CANCELED'){
                    clearInterval(timer);
                    setTimeout(function(){
                        loadWxPlatform(platform);
                        loadWxAccountData(platform, accId, function(){
                            WX_GS.sel = {};
                            renderWxBoundHtml(platform);
                        });
                        showToast('任务' + (t.status === 'DONE' ? '完成' : '已取消') + '，已发送名单已更新');
                    }, 600);
                }
            }
        });
    }, 3000);
}
/* ---- 团队详情入口（wechat/qq） ---- */
function showWxTeamDetail(key){
    renderWxManage(key);
}
function backToTeam(){ document.getElementById('personMask').style.display = 'none'; }
function closePerson(){ document.getElementById('personMask').style.display = 'none'; }





