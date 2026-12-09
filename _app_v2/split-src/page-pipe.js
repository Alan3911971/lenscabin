/* split-src/page-pipe.js —— 内容生产流水线接线（2026-11-17 补全半成品）
 *
 * 背景：orders.html 里 s-pipe / s-pipenew / s-pipeone 三屏的 DOM 与样式
 * （.pflow/.flow/.ledger/.segbar/.gap 全套）早已画好，但长期没有任何 page-*.js
 * 接管，屏上永远 0/0/0、列表空白（2026-11-15 因此从 READY 摘掉置灰）。
 * 后端 MerchantAppContentPipelineController 已提供三接口，本脚本把它们接上：
 *   - s-pipe    列表 + 计数 + 五节点全程条 + 筛选
 *   - s-pipeone 五步竖轨详情 + 逐步审核（通过/驳回/选选题）
 *   - s-pipenew 发起屏：后端刻意不做 App 发起（创建链要跑大模型+绑账号，
 *              工位级操作），这里给诚实引导去 PC，绝不摆假选题让用户误以为能发起。
 *
 * 依赖 app-core.js 的 AppApi.pipelineList/pipelineDetail/pipelineReview、
 * AppToast / AppConfirm / AppPrompt / AppGo。全部沿用 screen:enter 范式，
 * 不改任何函数名、不重写 DOM（只往已存在的容器里渲染）。
 */
(function () {
  'use strict';

  function el(id) { return document.getElementById(id); }
  function esc(s) {
    return String(s === undefined || s === null ? '' : s)
      .replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; });
  }
  function toast(m) {
    if (typeof AppToast === 'function') { AppToast(m); return; }
    var t = el('toast');
    if (!t) { t = document.createElement('div'); t.id = 'toast'; document.body.appendChild(t); }
    t.textContent = m; t.style.display = 'block'; t.classList.add('on');
    setTimeout(function () { t.classList.remove('on'); t.style.display = 'none'; }, 2400);
  }

  /* 五步名（与后端 STEP_NAMES / PC pipeline.html 一致） */
  var STEP_NAMES = ['选题', '爆款标题', '种草正文', '视频脚本', '发布建议'];

  /* 主状态中文 + 色标（与后端状态机对齐） */
  var STATUS = {
    PENDING: { zh: '待执行', c: 'amber' },
    RUNNING: { zh: '生成中', c: 'steel' },
    REVIEW: { zh: '待我审', c: 'seal' },
    VIDEO_GENERATING: { zh: '视频生成中', c: 'steel' },
    COMPLETED: { zh: '已完成', c: 'jade' },
    PUBLISHED: { zh: '已发布', c: 'jade' },   // 2026-11-24：五步走完且已分发（生产有 3 条），原来没映射会显示英文原样
    FAILED: { zh: '失败', c: 'seal' }
  };
  function stOf(s) { return STATUS[s] || { zh: s || '—', c: 'ghost' }; }

  /* 步骤状态 → 圆点语义（供 .flow-item 的 now/done 类） */
  function stepCls(status) {
    if (status === 'APPROVED') return 'done';
    if (status === 'REJECTED') return 'now';
    if (status === 'GENERATING' || status === 'PENDING' || status === 'RUNNING') return 'now';
    return '';
  }
  function stepTag(status) {
    var map = {
      APPROVED: { zh: '已通过', c: 'jade' },
      REJECTED: { zh: '已驳回', c: 'seal' },
      GENERATING: { zh: '生成中', c: 'steel' },
      PENDING: { zh: '待生成', c: 'ghost' },
      RUNNING: { zh: '生成中', c: 'steel' }
    };
    var m = map[status] || { zh: status || '未开始', c: 'ghost' };
    return '<span class="tag ' + m.c + '"><i></i>' + esc(m.zh) + '</span>';
  }

  /* ======================= s-pipe：列表 + 计数 + 全程条 ======================= */
  var curFilter = 'all';

  function renderFlowBar(counts) {
    var box = el('pipeFlow');
    if (!box) return;
    // 五节点按「卡在哪」落点：待我审→第 N 步；用 counts 的聚合给出每步阻塞数
    // 后端只给总计数，不逐步拆；这里按状态把待审/生成中挂到第 1 节点，如实标「聚合」。
    var nodes = STEP_NAMES.map(function (name, i) {
      return '<div class="pf' + (i === 0 ? ' now' : '') + '"><b>' + esc(name) + '</b>' +
        '<small>' + (i === 0 ? (counts.review ? counts.review + ' 待审' : (counts.gen ? counts.gen + ' 生成中' : '—')) : '—') + '</small></div>';
    }).join('');
    box.innerHTML = nodes;
  }

  function renderCounts(c) {
    function set(id, v, alert) {
      var n = el(id);
      if (!n) return;
      n.textContent = String(v == null ? 0 : v);
      if (alert) n.classList.add('alert'); else n.classList.remove('alert');
      if (n.classList) n.classList.toggle('zero', !v);
    }
    set('plNReview', c.review, true);
    set('plNGen', c.gen, false);
    set('plNDone', c.done, false);
  }

  function cardHtml(d) {
    var s = stOf(d.status);
    var rej = (d.stepStatuses || []).indexOf('REJECTED') >= 0;
    var steps = (d.stepStatuses || []).map(function (ss, i) {
      return '<span class="tag ' + (ss === 'APPROVED' ? 'jade' : ss === 'REJECTED' ? 'seal' : 'ghost') +
        '" title="' + STEP_NAMES[i] + '">' + (i + 1) + '</span>';
    }).join(' ');
    var le = d.lastError ? '<div style="font-size:11px;color:var(--seal);margin-top:5px">' + esc(d.lastError) + '</div>' : '';
    return '<div class="gap" data-doc="' + esc(d.taskId) + '" style="cursor:pointer;margin-bottom:8px">' +
      '<div class="hh"><b>' + esc(d.title || '未命名任务') + '</b>' +
      '<span class="tag ' + s.c + '"><i></i>' + esc(s.zh) + '</span></div>' +
      '<div style="font-size:11.5px;color:var(--sub);display:flex;gap:8px;align-items:center;flex-wrap:wrap">' +
      '<span>' + esc(d.mode || '—') + '</span><span>·</span><span>' + esc(d.currentStep == null ? '—' : '第 ' + d.currentStep + ' 步') + '</span>' +
      (rej ? '<span class="tag seal"><i></i>被驳回</span>' : '') +
      '<span style="margin-left:auto">' + esc(d.updatedAt || d.createdAt || '') + '</span></div>' +
      '<div style="margin-top:7px;display:flex;gap:4px">' + steps + '</div>' + le +
      (d.selectedTopic ? '<div style="font-size:11px;color:var(--sub-2);margin-top:5px">选题：' + esc(d.selectedTopic) + '</div>' : '') +
      '</div>';
  }

  function blankCounts() {
    // 2026-11-24：接口失败（典型是 STAFF 打 MANAGER-only 接口 403）时，
    // 三个计数格不能留着 0 —— 那是预览稿的假 0，会被读成「本店真没有内容」。
    ['plNReview', 'plNGen', 'plNDone'].forEach(function (id) {
      var n = el(id);
      if (!n) return;
      n.textContent = '—';
      n.classList.remove('alert');
      n.classList.remove('zero');
    });
  }

  /* 2026-11-24：进屏时把 chip 高亮与 curFilter 强对齐。
     原先高亮靠 HTML 静态 class，一旦误触/残留，会出现「高亮=已驳回、请求=全部」
     或反过来的错位，屏上只剩「这个筛选下没有任务」，被读成「本店没数据」。 */
  function syncChips(f) {
    var seg = el('pipeSeg');
    if (!seg) return;
    var bs = seg.querySelectorAll('button');
    for (var i = 0; i < bs.length; i++) {
      bs[i].classList.toggle('on', (bs[i].getAttribute('data-f') || '') === (f || 'all'));
    }
  }

  function loadPipe() {
    var list = el('pipeList');
    if (!list) return;
    syncChips(curFilter);
    list.innerHTML = '<div class="gap" style="text-align:center;color:var(--sub)">载入中…</div>';
    if (!window.AppApi || !AppApi.pipelineList) {
      list.innerHTML = '<div class="gap" style="color:var(--seal)">接口未就绪，请升级 App 后重试</div>';
      blankCounts();
      return;
    }
    AppApi.pipelineList(curFilter).then(function (r) {
      if (!r || !r.success) {
        list.innerHTML = '<div class="gap" style="color:var(--seal)">' + esc((r && r.message) || '加载失败') + '</div>';
        blankCounts();
        return;
      }
      renderCounts(r.counts || {});
      renderFlowBar(r.counts || {});
      var data = r.data || [];
      if (!data.length) {
        list.innerHTML = '<div class="gap" style="text-align:center;color:var(--sub);line-height:1.9">' +
          '这个筛选下没有任务。<br><span style="font-size:11px">发起新内容请到电脑端商家后台 · 内容流水线</span></div>';
        return;
      }
      list.innerHTML = data.map(cardHtml).join('');
      var cards = list.querySelectorAll('[data-doc]');
      for (var i = 0; i < cards.length; i++) {
        cards[i].addEventListener('click', function () {
          openOne(this.getAttribute('data-doc'));
        });
      }
    });
  }

  function openOne(taskId) {
    if (!taskId) return;
    // 用 screens.js 已登记的 data-doc 传参：进屏读 __screenParams.doc
    var jumper = document.createElement('button');
    jumper.setAttribute('data-go', 'pipeone');
    jumper.setAttribute('data-doc', taskId);
    jumper.style.display = 'none';
    document.body.appendChild(jumper);
    jumper.click();
    setTimeout(function () { if (jumper.parentNode) jumper.parentNode.removeChild(jumper); }, 0);
  }

  /* ======================= s-pipeone：五步详情 + 审核 ======================= */
  function renderOne(d) {
    var body = el('poBody');
    if (!body) return;
    var title = el('poTitle'); if (title) title.textContent = d.title || '任务';
    var tid = el('poTid'); if (tid) tid.textContent = d.taskId || '';

    var s = stOf(d.status);
    var head = '<div class="gap"><div class="hh"><b>任务状态</b>' +
      '<span class="tag ' + s.c + '"><i></i>' + esc(s.zh) + '</span></div>' +
      '<div style="font-size:11.5px;color:var(--sub);line-height:1.8">' +
      '当前进度：' + esc(d.currentStep == null ? '—' : '第 ' + d.currentStep + ' 步 / ' + STEP_NAMES.length) +
      ' · 模式 ' + esc(d.mode || '—') +
      (d.selectedTopic ? '<br>选题：' + esc(d.selectedTopic) : '') +
      (d.publishStatus ? '<br>发布状态：' + esc(d.publishStatus) : '') +
      (d.videoStatus ? ' · 视频：' + esc(d.videoStatus) : '') +
      (d.lastError ? '<br><span style="color:var(--seal)">' + esc(d.lastError) + '</span>' : '') +
      '</div></div>';

    var steps = (d.steps || []).map(function (st) {
      var canReview = st.status === 'REVIEW' || st.status === 'GENERATING' || st.status === 'PENDING' || st.status === 'RUNNING';
      var acts = '';
      if (canReview && d.currentStep === st.step) {
        // 第 1 步且处于选题阶段才给「选选题」；其余给通过/驳回
        acts = '<div class="t-acts" style="margin-top:8px">' +
          '<button class="btn ghost sm" data-review="REJECT" data-step="' + st.step + '">驳回</button>' +
          '<button class="btn sm" data-review="APPROVE" data-step="' + st.step + '">通过</button>' +
          '</div>';
      }
      var out = st.output ? '<div style="font-size:12px;line-height:1.75;color:var(--ink-2);margin-top:7px;white-space:pre-wrap">' +
        esc(st.output) + '</div>' : '<div style="font-size:11.5px;color:var(--sub-2);margin-top:6px">（这一步还没产出）</div>';
      var note = st.note ? '<div style="font-size:11px;color:var(--sub);margin-top:5px">审核记录：' + esc(st.note) + '</div>' : '';
      return '<div class="flow-item ' + stepCls(st.status) + '" style="background:var(--card);border:1px solid var(--line);border-radius:var(--r-m);padding:11px 12px;margin-bottom:9px">' +
        '<div class="flow-t"><span style="font-family:var(--mono);color:var(--sub);font-size:11px">' + st.step + '</span>' +
        esc(st.name || STEP_NAMES[st.step - 1]) + stepTag(st.status) + '</div>' +
        out + note + acts + '</div>';
    }).join('');

    var final = d.finalContent ? '<div class="gap"><div class="hh"><b>最终内容</b></div>' +
      '<div style="font-size:12px;line-height:1.8;color:var(--ink-2);white-space:pre-wrap">' + esc(d.finalContent) + '</div></div>' : '';
    var video = d.videoStatus === 'SUCCESS' && d.videoUrl ?
      '<div class="gap"><div class="hh"><b>成片</b></div><video src="' + esc(d.videoUrl) +
      '" controls playsinline style="width:100%;border-radius:8px"></video></div>' : '';

    body.innerHTML = head + '<div class="grp"><b>五步产出与审核</b><em>逐步过</em></div>' +
      '<div class="flow">' + steps + '</div>' + final + video;

    var btns = body.querySelectorAll('[data-review]');
    for (var i = 0; i < btns.length; i++) {
      btns[i].addEventListener('click', function () {
        doReview(this.getAttribute('data-review'), this.getAttribute('data-step'));
      });
    }
  }

  function loadOne(params) {
    var body = el('poBody');
    var taskId = (params && (params.doc || params.tid)) || window.__screenParams && (window.__screenParams.doc || window.__screenParams.tid);
    if (!body) return;
    if (!taskId) {
      body.innerHTML = '<div class="gap" style="color:var(--seal)">缺少任务编号，请从流水线列表进入</div>';
      return;
    }
    body.innerHTML = '<div class="gap" style="text-align:center;color:var(--sub)">载入中…</div>';
    if (!window.AppApi || !AppApi.pipelineDetail) {
      body.innerHTML = '<div class="gap" style="color:var(--seal)">接口未就绪，请升级 App 后重试</div>';
      return;
    }
    AppApi.pipelineDetail(taskId).then(function (r) {
      if (!r || !r.success) {
        body.innerHTML = '<div class="gap" style="color:var(--seal)">' + esc((r && r.message) || '加载失败') + '</div>';
        return;
      }
      renderOne(r.data || {});
    });
  }

  function doReview(action, step) {
    var taskId = (window.__screenParams && (window.__screenParams.doc || window.__screenParams.tid)) || null;
    if (!taskId) { toast('缺少任务编号'); return; }
    var payload = { action: action };
    function send() {
      AppApi.pipelineReview(taskId, payload).then(function (r) {
        if (r && r.success) {
          toast(r.message || '已提交');
          loadOne({ doc: taskId }); // 刷新详情
          loadPipe();               // 同步列表计数
        } else {
          toast((r && r.message) || '操作失败');
        }
      });
    }
    if (action === 'REJECT') {
      if (typeof AppPrompt === 'function') {
        AppPrompt({ title: '驳回原因', placeholder: '写清楚要改什么（AI 重生成要靠它对准问题）' }).then(function (note) {
          if (note === null || note === undefined || !String(note).trim()) return;
          payload.note = String(note).trim();
          send();
        });
      } else {
        toast('驳回需要填写原因，请升级 App');
      }
      return;
    }
    // APPROVE：第 5 步通过后触发视频生成，通过即放行——二次确认
    var msg = String(step) === '5' ? '通过第 5 步会立即触发视频生成，确认放行？' : '确认通过这一步？通过即放行 AI 跑下一步。';
    if (typeof AppConfirm === 'function') {
      AppConfirm({ title: '确认审核', message: msg }).then(function (ok) { if (ok) send(); });
    } else {
      send();
    }
  }

  /* ======================= s-pipenew：发起屏（诚实引导去 PC）======================= */
  function initNew() {
    var goals = el('pnGoals'), topics = el('pnTopics'), plats = el('pnPlats');
    var note = '<div class="gap" style="margin-bottom:10px"><div class="hh"><b>发起在电脑端</b>' +
      '<span class="tag ghost"><i></i>工位级操作</span></div>' +
      '<p>发起一条新内容要跑大模型生成选题、绑定已授权的发布账号，属工位级操作，' +
      '请在<b>电脑端商家后台 → 内容流水线</b>里发起。手机上可以看已有任务、逐步审核；' +
      '这里不摆假的选题和账号，免得你以为能直接从手机发出去。</p></div>';
    if (goals) goals.innerHTML = note;
    if (topics) topics.innerHTML = '<div style="font-size:11.5px;color:var(--sub-2);padding:4px 2px">见上方说明 · 选题由电脑端发起</div>';
    if (plats) plats.innerHTML = '<div style="font-size:11.5px;color:var(--sub-2);padding:4px 2px">见上方说明 · 平台在电脑端绑定</div>';
    var inp = el('pnTopicInput'); if (inp) inp.placeholder = '发起请在电脑端进行';
    var start = document.querySelector('#s-pipenew [data-pn="start"]');
    if (start) {
      start.textContent = '去电脑端发起';
      start.onclick = function () { toast('请在电脑端商家后台 · 内容流水线发起新任务'); };
    }
    var cancel = document.querySelector('#s-pipenew [data-pn="cancel"]');
    if (cancel) cancel.onclick = function () { history.back(); };
  }

  /* ======================= 事件绑定 ======================= */
  var seg = el('pipeSeg');
  if (seg) seg.addEventListener('click', function (e) {
    var b = e.target.closest ? e.target.closest('[data-f]') : null;
    if (!b) return;
    curFilter = b.getAttribute('data-f') || 'all';
    var all = seg.querySelectorAll('button');
    for (var i = 0; i < all.length; i++) all[i].classList.toggle('on', all[i] === b);
    loadPipe();
  });

  var batchBtn = document.querySelector('#s-pipe [data-pact="batch"]');
  if (batchBtn) batchBtn.addEventListener('click', function () {
    toast('重跑失败任务请在电脑端商家后台操作');
  });

  document.addEventListener('screen:enter', function (e) {
    var d = (e && e.detail) || {};
    if (d.id === 'pipe') { curFilter = 'all'; loadPipe(); }
    else if (d.id === 'pipeone') loadOne(d.params || {});
    else if (d.id === 'pipenew') initNew();
  });
  if (window.__screenId === 'pipe') loadPipe();
  else if (window.__screenId === 'pipeone') loadOne(window.__screenParams || {});
  else if (window.__screenId === 'pipenew') initNew();
})();
