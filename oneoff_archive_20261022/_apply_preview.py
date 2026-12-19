# -*- coding: utf-8 -*-
import io, sys

SRC = r'D:\workspace-java\lenscabin-platform\_preview_src.html'
MOD = r'D:\workspace-java\lenscabin-platform\_pl_module.js'

s = io.open(SRC, encoding='utf-8').read()
mod = io.open(MOD, encoding='utf-8').read()

# 1) 模块插到 <script> 开头（保证 var 先初始化，顶部 IIFE 调 switchTab 时不炸）
anchor = "<script>\nfunction openModal(id)"
if anchor not in s:
    print("FAIL: script anchor not found"); sys.exit(1)
s = s.replace(anchor, "<script>\n" + mod + "\nfunction openModal(id)", 1)

# 2) switchTab 末尾挂载加载
old = "    if (tab === 'workbench' && typeof loadRealtime === 'function') loadRealtime();\n}"
new = ("    if (tab === 'workbench' && typeof loadRealtime === 'function') loadRealtime();\n"
       "    if ((tab === 'pipeline' || tab === 'drafts') && typeof loadPipeline === 'function') loadPipeline();\n"
       "    if (tab === 'platform' && typeof loadPlatforms === 'function') loadPlatforms();\n}")
if old not in s:
    print("FAIL: switchTab anchor not found"); sys.exit(1)
s = s.replace(old, new, 1)

# 3) 6 个 stub 换成真实调用
stubs = """function topicGenSubmit() {
    closeModal('topicGenModal');
    showToast('选题生成中，预计 30 秒（演示数据，已生成「近视镜选购全攻略」类选题）');
}
function contentGenSubmit() {
    closeModal('contentGenModal');
    showToast('内容生成中，预计 60 秒（演示数据，已生成 1 篇文章）');
}
function contentEditSave() {
    closeModal('contentEditModal');
    showToast('内容已保存（演示数据）');
}"""

real = """function topicGenSubmit() {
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
}"""
if stubs not in s:
    print("FAIL: stubs block not found"); sys.exit(1)
s = s.replace(stubs, real, 1)

old_media = s[s.index("function genMedia(type) {"):s.index("addKwdRule();")]
new_media = """function genMedia(type) {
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
function auditContent(action) {
    if (!PL_TASK) { showToast('请先选择一个任务'); return; }
    var tid = PL_TASK.taskId;
    if (action === 'approve') {
        if (plTaskState(PL_TASK) === 'COMPLETED') {
            plApi('POST', PL_API + '/' + tid + '/publish', null, function () {
                showToast('已审核通过并进入发布流程');
                loadPipeline();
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
"""
s = s.replace(old_media, new_media, 1)

# 4) 预览页：用 mock 数据替换真实接口（本地静态预览用）
mock = """
/* ===== 本地静态预览：mock 后端返回（同步到正式模板时不要带这段） ===== */
(function () {
    var MOCK = [
        { taskId: 'CP20261008A', title: '门店新款防蓝光眼镜小红书种草', currentStep: 3, status: 'REVIEW',
          step1Output: '选题1：**防蓝光眼镜是不是智商税**——从验光师视角讲清楚适用人群\\n选题2：**长时间看屏幕的人该怎么挑镜片**\\n选题3：**200-500 元预算防蓝光镜片横评**\\n选题4：**孩子上网课要不要配防蓝光**\\n选题5：**一副眼镜戴三年：镜片更换的信号**',
          step1Status: 'APPROVED', step2Output: '标题1：戴了三年眼镜才发现，镜片选错了真的很伤眼\\n标题2：验光师不会主动告诉你的 5 个镜片真相\\n标题3：防蓝光到底有没有用？我把门店 200 副镜片测了一遍',
          step2Status: 'APPROVED', step3Output: '很多人配眼镜只看度数，其实镜片才是决定体验的关键。\\n\\n**一、先搞清楚你每天面对什么**\\n如果你一天有 8 小时以上盯着屏幕，防蓝光底色的镜片确实能减轻一部分疲劳感，但它不是万能的。\\n\\n**二、预算怎么分配**\\n镜架可以省，镜片别省。',
          step3Status: 'REVIEW', step4Status: 'PENDING', step5Status: 'PENDING',
          selectedTopic: '防蓝光眼镜是不是智商税——从验光师视角讲清楚适用人群',
          videoStatus: 'NONE', retryCount: 0, createdAt: '2026-10-08T09:12:00' },
        { taskId: 'CP20261007B', title: '开学季学生配镜优惠活动推文', currentStep: 5, status: 'COMPLETED',
          step1Output: '选题1：**开学季配镜省钱攻略**\\n选题2：**学生镜片怎么选才不踩坑**',
          step1Status: 'APPROVED', step2Output: '标题1：开学季配镜，这样买能省一半', step2Status: 'APPROVED',
          step3Output: '开学季到了，门店学生配镜迎来高峰。', step3Status: 'APPROVED',
          step4Output: '0-5s：门店全景 + 学生试戴\\n5-20s：镜片对比特写\\n20-45s：优惠信息口播', step4Status: 'APPROVED',
          step5Output: '1. 发布时间：工作日晚 19:00-21:00\\n2. 优先小红书 + 抖音\\n3. 话题：#开学季配镜 #学生眼镜', step5Status: 'APPROVED',
          videoStatus: 'SUCCESS', videoUrl: 'https://example.com/v/abc', retryCount: 0, createdAt: '2026-10-07T15:30:00' },
        { taskId: 'CP20261008C', title: '高度近视薄镜片定制文案', currentStep: 2, status: 'FAILED',
          step1Output: '选题1：**800 度也能戴得很薄**\\n选题2：**高度近视镜片定制全流程**', step1Status: 'APPROVED',
          step2Status: 'FAILED', lastError: 'AI 网关超时（OmniRoute 504），已重试 2 次', retryCount: 2,
          videoStatus: 'NONE', createdAt: '2026-10-08T10:41:00' }
    ];
    window.__PL_MOCK__ = MOCK;
    var realFetch = window.fetch;
    window.fetch = function (url, opts) {
        if (String(url).indexOf('/merchant/api/ai/pipeline') === 0) {
            return Promise.resolve({
                json: function () {
                    if (String(url).indexOf('/list') > 0) return Promise.resolve({ success: true, data: MOCK, total: MOCK.length });
                    if (String(url).indexOf('/publish-config') > 0) return Promise.resolve({ success: true, data: { apiKeyMasked: 'yx****8f2', accounts: { '抖音': 'dy_01', '快手': 'ks_02', '小红书': 'xhs_03', 'B站': 'bili_04', '视频号': 'wx_05', '头条号': 'tt_06' } } });
                    if (String(url).indexOf('/publish-kit') > 0) return Promise.resolve({ success: true, data: { copyText: '【预览】发布素材包内容', title: '预览标题' } });
                    return Promise.resolve({ success: true, data: (window.PL_TASK || MOCK[0]) });
                }
            });
        }
        return realFetch(url, opts);
    };
})();
"""
s = s.replace("<script>\n" + mod, "<script>\n" + mod + mock, 1)

io.open(SRC, 'w', encoding='utf-8').write(s)
print('APPLIED, lines=', s.count('\n'))
