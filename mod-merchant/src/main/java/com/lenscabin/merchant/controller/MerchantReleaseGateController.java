package com.lenscabin.merchant.controller;

import com.lenscabin.ai.agent.marketing.PipelineCompleteness;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AgentTaskRunService;
import com.lenscabin.merchant.service.AgentTaskScheduler;
import com.lenscabin.merchant.service.AiAutomationQueryService;
import com.lenscabin.merchant.service.PipelineAutoHealService;
import com.lenscabin.saas.agentcore.Mp4DurationReader;
import com.lenscabin.saas.agentcore.ReleaseDecisionStore;
import com.lenscabin.saas.agentcore.ReleaseGateService;
import com.lenscabin.saas.agentcore.VideoProbe;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 放行闸（Batch Release Gate）— 只读预览接口。
 *
 * <p>设计来源：docs/无人生产与人批量放行设计_v1.md 第 4 层「放行层」。
 * 判定逻辑全部在 {@link ReleaseGateService}（与 _tools/release_review_gate.py 逐条对齐的 Java 版），
 * 本类只负责「把真实库里的待放行条目翻译成闸门认识的 items」，不做任何打分。
 *
 * <p><b>本阶段（T2/T3 起可签字）</b>：新增「放行 / 驳回」写接口，落 {@code lc_release_decision}
 * 台账（谁 / 何时 / 放行哪条 / 理由 / 勾过的必核字段）。<b>签字不等于发出</b> ——
 * 本接口不触发任何发布动作，只是把人拍板的结论留成可审计的证据；
 * 已放行的条目从人队列里摘掉，未放行的继续留着，驳回的留着等产线返工。
 *
 * <p>发货行的四项必核字段（商品 / 规格 / 数量 / 收件人）必须由人逐项勾选才允许放行，
 * 勾选结果随签字一起落库 —— 否则按钮就是在替人签字（规矩 250 ②）。
 *
 * <p><b>视频线自 T1 起纳入评分</b>：时长由 {@link Mp4DurationReader} 直接解析 mp4 的
 * moov/mvhd，不需要 ffmpeg（生产那个是 Playwright 定制构建，只含 webm/matroska，打不开 mp4）。
 * 解析不出时长的行**不进评分**，单独计数并写明原因 —— 喂 null 会被判「未成功生成」而全量标红，
 * 那是假警报（规矩 250）。
 */
@RestController
@RequestMapping("/merchant/api/ai/release")
public class MerchantReleaseGateController extends AiCenterBaseController {

    /** 单次最多评多少条，防止一次拉爆浏览器与 JVM 堆 */
    private static final int MAX_LIMIT = 500;

    /**
     * 一次请求最多真跑几条视频的画面/音轨检测。
     *
     * <p>单条约 3.7 秒，并发 4 跑满。9 条里可能有重复文件（同一视频多个发布任务），
     * 去重后实际更少。设上限是为了防止「某天堆了 200 条」时把 HTTP 请求拖到超时 ——
     * 超出的部分标记未检测，下次请求接着做（缓存已落盘，不会重复劳动）。
     */
    private static final int MAX_PROBE_PER_REQUEST = 8;

    /**
     * 一次放行台请求最多给几条残缺产物触发自动补全。
     *
     * <p>每补一条要实打实跑一次 LLM（可能 30~90 秒，还要花钱）。设 1 是刻意的：
     * 放行台是给人看的页面，扫一次就后台烧掉十条既拖慢接口也说不清钱花到哪，
     * 剩下的留给下一次请求。它只决定「修多快」，不决定「能不能修完」。
     */
    private static final int MAX_HEAL_PER_REQUEST = 1;

    private final ReleaseGateService gate = new ReleaseGateService();
    private final VideoProbe videoProbe = new VideoProbe();

    /** 产物自动补全。AI 模块没装配时静默降级为「不自动补」，放行台其余功能不受影响 */
    private final PipelineAutoHealService heal;
    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(MerchantReleaseGateController.class);

    /** 签字台账。表由独立 DDL 变更创建，本类不建表 */
    private final ReleaseDecisionStore decisions;

    /** PC 端门店归属权威解析（签字/批量放行是写操作，归属判定不许回落默认店） */
    private final AiAutomationQueryService queryService;

    public MerchantReleaseGateController(JdbcTemplate jdbc, AgentTaskRunService runner,
                                        ObjectProvider<AgentTaskScheduler> schedulerProvider,
                                        ObjectProvider<PipelineAutoHealService> healProvider,
                                        AiAutomationQueryService queryService) {
        super(jdbc, runner, schedulerProvider);
        this.decisions = new ReleaseDecisionStore(jdbc);
        this.heal = healProvider.getIfAvailable();
        this.queryService = queryService;
    }

    /**
     * 放行台主接口：给三条产线的待放行条目打绿/黄/红，并给出人要看的那一小撮。
     *
     * @param date      抽核种子，约定传审核日期 yyyy-MM-dd；同一天同一批数据结果可复现
     * @param limit     单类产线最多取多少条
     * @param greenRate 绿色抽核比例（黄色永远 100% 人工，不可调）
     */
    @GetMapping("/queue")
    public Map<String, Object> queue(
            @RequestParam(value = "date", required = false) String date,
            @RequestParam(value = "limit", required = false, defaultValue = "200") int limit,
            @RequestParam(value = "greenRate", required = false, defaultValue = "0.1") double greenRate) {

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);

        String seed = (date == null || date.trim().isEmpty())
                ? new SimpleDateFormat("yyyy-MM-dd").format(new Date())
                : date.trim();
        int cap = Math.max(1, Math.min(limit, MAX_LIMIT));
        double rate = greenRate <= 0 ? ReleaseGateService.DEFAULT_GREEN_RATE
                : Math.min(greenRate, ReleaseGateService.YELLOW_RATE);

        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，放行台的读队列/签字/批量放行会全部串到
           1 号店（台账串店 + 替别家签字），改走权威规则 AiAutomationQueryService#resolvePcStore */
        Long storeId = queryService.resolvePcStore(MerchantSessionUtils.currentStoreId(),
                MerchantSessionUtils.currentFactoryId(), MerchantSessionUtils.currentRole());

        List<Map<String, Object>> items = new ArrayList<>();
        Map<String, Map<String, Object>> display = new LinkedHashMap<>();
        Map<String, Object> scope = new LinkedHashMap<>();
        StringBuilder warn = new StringBuilder();

        // 已签过字的条目从队列里摘掉。读不到台账时返回空集合 ⇒ 退回「全都还在」的只读形态，
        // 不会因为读失败就把未放行的当成已放行。
        Set<String> relContent = decisions.releasedIds(storeId, "content");
        Set<String> relShipment = decisions.releasedIds(storeId, "shipment");
        Set<String> relVideo = decisions.releasedIds(storeId, "video");
        // 被驳回的条目也摘掉（2026-10-31 修正）：否则驳回第二天又出现，人会被同一条反复打扰。
        // 但摘除有前提 —— 驳回时间必须不早于条目 updated_at；产线改过（updated_at 变新）
        // 说明修完了，自动重回队列让人复核。
        Map<String, java.sql.Timestamp> rejContent = decisions.lastRejectAt(storeId, "content");
        Map<String, java.sql.Timestamp> rejShipment = decisions.lastRejectAt(storeId, "shipment");
        Map<String, java.sql.Timestamp> rejVideo = decisions.lastRejectAt(storeId, "video");
        Map<String, Integer> released = new LinkedHashMap<>();
        released.put("content", 0);
        released.put("shipment", 0);
        released.put("video", 0);
        Map<String, Integer> rejected = new LinkedHashMap<>();
        rejected.put("content", 0);
        rejected.put("shipment", 0);
        rejected.put("video", 0);

        List<Map<String, Object>> broken = new ArrayList<>();
        // 本次请求触发了自动补全的流水线（异步跑，页面提示「正在补」）
        List<String> healing = new ArrayList<>();

        // ── 产线 1：内容 ────────────────────────────────────────────────
        try {
            int n = collectContent(storeId, cap, items, display, warn, relContent, released,
                    rejContent, rejected, scope, broken, healing);
            scope.put("content", n);
        } catch (Exception e) {
            scope.put("content", 0);
            appendWarn(warn, "内容线读取失败：" + e.getMessage());
        }

        // ── 产线 2：发货 ────────────────────────────────────────────────
        try {
            int n = collectShipment(storeId, cap, items, display, warn, relShipment, released,
                    rejShipment, rejected, scope, broken);
            scope.put("shipment", n);
        } catch (Exception e) {
            scope.put("shipment", 0);
            appendWarn(warn, "发货线读取失败：" + e.getMessage());
        }

        // ── 产线 3：视频（T1 起纳入评分，时长直接解 mp4 头）──────────────
        try {
            Map<String, Object> vs = collectVideo(storeId, cap, items, display, warn, relVideo, released,
                    rejVideo, rejected);
            scope.put("video", vs.get("scored"));
            scope.put("videoPending", vs.get("total"));
            scope.put("videoUnparsed", vs.get("unparsed"));
            scope.put("videoUnsupported", vs.get("unsupported"));
            scope.put("videoPublished", vs.get("published"));
        } catch (Exception e) {
            scope.put("video", 0);
            scope.put("videoPending", 0);
            scope.put("videoUnparsed", 0);
            scope.put("videoUnsupported", 0);
            scope.put("videoPublished", 0);
            appendWarn(warn, "视频线读取失败：" + e.getMessage());
        }

        // ── 判定 ────────────────────────────────────────────────────────
        scope.put("releasedContent", released.get("content"));
        scope.put("releasedShipment", released.get("shipment"));
        scope.put("releasedVideo", released.get("video"));
        ReleaseGateService.BatchResult br = gate.review(items, seed, rate);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (ReleaseGateService.Verdict v : br.rows) {
            rows.add(merge(v, display));
        }
        // 「机器判绿且没被抽中」的条数 —— 这一批人不必逐条看，页面上给一个批量放行出口。
        // 抽核名单里的绿色**不能**被批量吞掉：抽检是用来测系统退化的斜率，不是省事的口子。
        // 发货单不会出现在这里（它被强制 needReview）。
        int greenAuto = 0;
        for (ReleaseGateService.Verdict v : br.rows) {
            if (v.grade == ReleaseGateService.Grade.GREEN && !v.needReview) greenAuto++;
        }
        // 自动化率的「可行口径」：把发货线排除在分母外。
        // 发货单永远要人核实物（商品/规格/数量/收件人），把它算进分母只会让自动化率
        // 永远上不去，看不出内容/视频两条线到底有没有在进步。
        int autoTotal = 0;
        int autoHuman = 0;
        for (ReleaseGateService.Verdict v : br.rows) {
            if ("shipment".equals(v.kind)) continue;
            autoTotal++;
            if (v.needReview) autoHuman++;
        }
        List<Map<String, Object>> human = new ArrayList<>();
        for (ReleaseGateService.Verdict v : br.humanQueue()) {
            human.add(merge(v, display));
        }
        // 人看的那一摞按「红在前、分数高的在前」排，别让人自己在列表里找
        human.sort((a, b) -> {
            int ga = rank(a.get("grade")), gb = rank(b.get("grade"));
            if (ga != gb) return ga - gb;
            return ((Integer) b.get("score")) - ((Integer) a.get("score"));
        });

        r.put("seed", seed);
        r.put("generatedAt", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
        r.put("storeId", storeId);
        r.put("greenRate", rate);
        r.put("scope", scope);
        r.put("total", br.total);
        r.put("counts", br.counts);
        r.put("humanQueueSize", br.humanQueueSize);
        r.put("automationRate", br.automationRate);
        r.put("rows", rows);
        r.put("humanQueue", human);
        r.put("greenAuto", greenAuto);
        r.put("autoScopeTotal", autoTotal);
        r.put("autoScopeHuman", autoHuman);
        r.put("autoRateExShipment", autoTotal == 0 ? 0.0
                : Math.round((1.0 - (double) autoHuman / autoTotal) * 1000.0) / 1000.0);
        r.put("autoScopeNote", "发货单按业务规则必须人核实物（商品/规格/数量/收件人），"
                + "不参与自动化；上面的 automationRate 含发货，autoRateExShipment 只算内容+视频。");
        r.put("warnings", warn.length() == 0 ? "" : warn.toString());
        // 已签过字、被摘出队列的条数（规矩 253：排除的每一类都要单独报数，不许静默丢）
        r.put("released", released);
        // 已驳回、等产线修的条数（同样单独报数；修好后 updated_at 变新会自动重回队列）
        r.put("rejected", rejected);
        // 数据待修 / 产物缺失：不评分、不占队列，但要列出来给人处置（驳回了就永久摘队）
        r.put("broken", broken);
        r.put("brokenCount", broken.size());
        // 正在后台自动补全的成果：让人知道页面上的残缺项已经在修，不需要自己跑去点重跑
        r.put("healing", healing);
        // 每条自动补全的次数上限（与 PipelineAutoHealService 同源，页面不要写死数字）
        r.put("healMaxAttempts", PipelineAutoHealService.MAX_ATTEMPTS);
        // 台账可用才允许签字；不可用时页面退回只读，并说明原因
        boolean canDecide = decisions.available();
        r.put("canDecide", canDecide);
        r.put("reviewer", MerchantSessionUtils.currentUsername());
        r.put("shipmentRequiredFields", ReleaseDecisionStore.SHIPMENT_REQUIRED);
        r.put("readonly", !canDecide);
        return r;
    }

    /**
     * 签字：放行或驳回一条。
     *
     * <p>参数用表单而非 JSON —— 前端不需要序列化，服务端也不会因为字段类型漂移而 400。
     *
     * <p>五道校验，任何一道不过就拒绝落库：
     * <ol>
     *   <li>已登录（无会话不签字，防止匿名放行）</li>
     *   <li>kind 在三条产线内，itemId 必须带 `kind:` 前缀（防止把 video:3 当成 content:3）</li>
     *   <li>decision 只能是 RELEASE / REJECT</li>
     *   <li>驳回必须写理由 —— 没理由的驳回，产线不知道该修什么</li>
     *   <li>发货放行必须四项勾满，且勾的必须就是那四项（不许自己编字段名充数）</li>
     * </ol>
     *
     * <p>放行时 `score` / `grade` 必须带 —— 那是「当时按什么分数拍的板」，
     * 事后回看阈值合不合理全靠它。缺失就拒绝，不拿 null 充证据。
     */
    @PostMapping("/decide")
    public Map<String, Object> decide(
            @RequestParam("kind") String kind,
            @RequestParam("itemId") String itemId,
            @RequestParam("decision") String decision,
            @RequestParam(value = "reason", required = false) String reason,
            @RequestParam(value = "checkedFields", required = false) String checkedFields,
            @RequestParam(value = "seed", required = false) String seed,
            @RequestParam(value = "score", required = false) Integer score,
            @RequestParam(value = "grade", required = false) String grade) {

        Map<String, Object> r = new LinkedHashMap<>();
        Long factoryId = requireLogin(r);
        if (factoryId == null) return r;

        String k = kind == null ? "" : kind.trim().toLowerCase();
        String iid = itemId == null ? "" : itemId.trim();
        String dec = decision == null ? "" : decision.trim().toUpperCase();

        List<String> fields = new ArrayList<>();
        if (checkedFields != null && !checkedFields.trim().isEmpty()) {
            for (String f : checkedFields.split(",")) {
                String t = f.trim();
                if (!t.isEmpty()) fields.add(t);
            }
        }

        String invalid = ReleaseDecisionStore.validate(k, iid, dec, reason, fields, score, grade);
        if (invalid != null) {
            return fail(r, invalid);
        }

        String reasonV = reason == null ? "" : reason.trim();

        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，放行台的读队列/签字/批量放行会全部串到
           1 号店（台账串店 + 替别家签字），改走权威规则 AiAutomationQueryService#resolvePcStore */
        Long storeId = queryService.resolvePcStore(MerchantSessionUtils.currentStoreId(),
                MerchantSessionUtils.currentFactoryId(), MerchantSessionUtils.currentRole());

        String reviewer = MerchantSessionUtils.currentUsername();
        if (reviewer == null || reviewer.trim().isEmpty()) reviewer = "factory-" + factoryId;

        ReleaseDecisionStore.RecordResult rr = decisions.record(storeId, k, iid, dec, reviewer,
                ReleaseDecisionStore.REJECT.equals(dec) ? reasonV : null,
                fields, seed, score, ReleaseDecisionStore.RELEASE.equals(dec) ? grade.trim().toUpperCase() : null);

        if (!rr.isOk()) {
            r.put("success", false);
            r.put("code", rr.getCode());
            r.put("error", rr.getMessage());
            return r;
        }
        r.put("success", true);
        r.put("message", (ReleaseDecisionStore.RELEASE.equals(dec) ? "已放行 " : "已驳回 ") + iid);
        r.put("reviewer", reviewer);
        // 说清楚边界：签字只留证据，不触发发布
        r.put("note", "签字已留档。本条不会自动发出 —— 真正发布由发布链路执行，此处只记人拍板的结论。");
        return r;
    }

    /** 单次批量放行最多多少条：拦住一次误点把整批放飞的极端情况 */
    private static final int MAX_BATCH = 50;

    /**
     * 批量放行绿色条目 —— 「人授权一次，机器执行一批」。
     *
     * <p><b>为什么需要它</b>：机器判绿、又没被抽中的条目，人本来就不必逐条看；
     * 但「放行」是唯一能改变状态的动作，没人签字它们就永远停在队列里。
     * 结果是人被迫对着一堆"没问题"的条目点确认键 —— 这正是要把人从 O(条数) 降到
     * O(问题数) 要消灭的那个动作。
     *
     * <p><b>边界（改这段前必须读）</b>：
     * <ol>
     *   <li>只放 {@code grade=green} **且 {@code needReview=false}** 的条目。
     *       被抽核抽中的绿色必须逐条看 —— 抽检是用来测系统退化的斜率，
     *       允许批量吞掉就等于取消抽检。</li>
     *   <li>分数由服务端**重新算**，不信任前端传来的分数与等级（重新跑一遍 queue 的取数与判定）。</li>
     *   <li>签字人仍然是当前登录账号，理由里写明「批量放行绿色·种子 x」，
     *       事后能区分「逐条看过」与「整批授权」。</li>
     *   <li>**签字不等于发出**，本接口同样不触发任何发布动作。</li>
     * </ol>
     */
    @PostMapping("/release-green")
    public Map<String, Object> releaseGreen(
            @RequestParam(value = "limit", required = false, defaultValue = "200") int limit) {

        Map<String, Object> r = new LinkedHashMap<>();
        Long factoryId = requireLogin(r);
        if (factoryId == null) return r;
        if (!decisions.available()) {
            return fail(r, "签字台账 lc_release_decision 不可用，当前不能放行");
        }

        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，放行台的读队列/签字/批量放行会全部串到
           1 号店（台账串店 + 替别家签字），改走权威规则 AiAutomationQueryService#resolvePcStore */
        Long storeId = queryService.resolvePcStore(MerchantSessionUtils.currentStoreId(),
                MerchantSessionUtils.currentFactoryId(), MerchantSessionUtils.currentRole());

        String reviewer = MerchantSessionUtils.currentUsername();
        if (reviewer == null || reviewer.trim().isEmpty()) reviewer = "factory-" + factoryId;

        // 重新跑一遍取数与判定：批量放行依据的分数必须是服务端算的，不能来自请求参数
        Map<String, Object> q = queue(null, limit, ReleaseGateService.DEFAULT_GREEN_RATE);
        String seed = str(q.get("seed"));
        Object rowsObj = q.get("rows");
        if (!(rowsObj instanceof List)) {
            return fail(r, "队列读取失败，未做任何放行");
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) rowsObj;

        int tried = 0;
        int ok = 0;
        int skipped = 0;
        for (Map<String, Object> row : rows) {
            if (tried >= MAX_BATCH) break;
            if (!"green".equals(str(row.get("grade")))) continue;
            if (Boolean.TRUE.equals(row.get("needReview"))) continue;   // 抽核中的必须逐条看
            tried++;

            String itemId = str(row.get("id"));
            String kind = str(row.get("kind"));
            int score = row.get("score") instanceof Number ? ((Number) row.get("score")).intValue() : 0;

            ReleaseDecisionStore.RecordResult rr = decisions.record(storeId, kind, itemId,
                    ReleaseDecisionStore.RELEASE, reviewer,
                    "批量放行绿色·种子 " + seed, null, seed, score, "GREEN");
            if (rr.isOk()) ok++;
            else skipped++;
        }

        r.put("success", true);
        r.put("released", ok);
        r.put("skipped", skipped);
        r.put("reviewer", reviewer);
        r.put("seed", seed);
        if (ok == 0) {
            r.put("message", "没有可批量放行的绿色条目（绿色被抽核抽中的必须逐条看，黄的红的更不能批量）");
        } else {
            r.put("message", "已批量放行 " + ok + " 条绿色"
                    + (skipped > 0 ? "，" + skipped + " 条已被放行过或落库失败" : ""));
        }
        r.put("note", "这一批你没有逐条看过，授权的是「机器判定为绿且未被抽核」的条目；"
                + "签字只留档，不会自动发出。");
        return r;
    }

    /** 最近签字台账，供页面上「最近放行」区与事后回溯 */
    @GetMapping("/decisions")
    public Map<String, Object> decisions(@RequestParam(value = "limit", required = false, defaultValue = "20") int limit) {
        Map<String, Object> r = new LinkedHashMap<>();
        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，放行台的读队列/签字/批量放行会全部串到
           1 号店（台账串店 + 替别家签字），改走权威规则 AiAutomationQueryService#resolvePcStore */
        Long storeId = queryService.resolvePcStore(MerchantSessionUtils.currentStoreId(),
                MerchantSessionUtils.currentFactoryId(), MerchantSessionUtils.currentRole());
        r.put("success", true);
        r.put("canDecide", decisions.available());
        r.put("storeId", storeId);
        r.put("rows", decisions.recent(storeId, limit));
        return r;
    }

    private static Map<String, Object> fail(Map<String, Object> r, String msg) {
        r.put("success", false);
        r.put("error", msg);
        return r;
    }

    /** 放行台当前口径自述，页面上直接展示，避免「这数字怎么算的」变成口头传说 */
    @GetMapping("/policy")
    public Map<String, Object> policy() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("greenRateDefault", ReleaseGateService.DEFAULT_GREEN_RATE);
        r.put("yellowRate", ReleaseGateService.YELLOW_RATE);
        r.put("redThreshold", 60);
        r.put("yellowThreshold", 20);
        r.put("hardBlock", Arrays.asList(
                "医疗功效宣称（治愈/治疗/恢复视力/降度数…）",
                "疑似绕过审核指令（忽略以上/直接发布/系统提示…）",
                "视频时长缺失",
                "库存不足 / 数量异常"));
        r.put("shipmentRequiredFields", Arrays.asList("商品", "规格", "数量", "收件人"));
        r.put("videoDurationSource", "直接解析 mp4 的 moov/mvhd（Mp4DurationReader），不依赖 ffmpeg；"
                + "解析不出的行不进评分，单独计数并写明原因");
        r.put("note", "硬拦截不进人队列（不是人工能拍板的），直接退回产线。");
        return r;
    }

    // ────────────────────────── 三条产线的取数 ──────────────────────────

    /**
     * 内容线：取未发布的流水线产物。
     *
     * <p><b>评分对象必须是「要发出去的东西」，不是「内部需求描述」</b>（2026-10-31 修正）：
     * <ul>
     *   <li>正文 = {@code step3_output}（正文创作）。**不是** {@code final_content} ——
     *       后者存的是 {@code step5_output} 的「发布优化建议」（几点发、发哪个平台），
     *       那是给运营看的策略文档，拿它评分会得出「含数字无来源」这种驴头不对马嘴的结论。
     *       发布侧（ContentPipelineService.finalApprove）本身用的就是 step3，本处与它对齐。</li>
     *   <li>标题 = {@code step2_output} 的第一条候选。**不是** {@code title} 字段 ——
     *       那是运营填的需求描述（「价格300-500元，面向年轻上班族」），把内部价格写进
     *       合规评分会凭空判出「含数字无来源」。</li>
     * </ul>
     *
     * <p>step3 为空的条目属「产物缺失」，不进评分也不占人队列，单独计数并提示去产线重跑
     * —— 空的东西没有可放行的内容，让它进队列只会训练人闭眼点。
     *
     * <p>facts 目前恒为空清单：流水线没有结构化的「事实点-来源」列（T4 经实测前置不成立），
     * 传空是为了让「正文含数字但无溯源」按设计 +20 分进人工，属保守方向。
     */
    /** 视频处于「还没到终态」的状态：还没生成出来，或在生成中 */
    private static final Set<String> VIDEO_PENDING = new HashSet<>(Arrays.asList(
            "", "PENDING", "GENERATING", "PROCESSING", "RUNNING", "QUEUED", "SUBMITTED"));

    /**
     * 第 4 步（视频脚本）残缺，以及「视频还没生成出来」的诊断。
     *
     * <p>历史上这一整块都不存在：只要正文过了就当整条流水线好了。而生产实际存在
     * id=22 这种 —— {@code step4_output} 只有一行 {@code ### ?45+看远\t}，
     * {@code step4_status} 却是 APPROVED，流水线从 2026-10-22 起一直挂在 VIDEO_GENERATING。
     * 人看到的只有「生成中」三个字，事实是脚本根本不能用，视频永远出不来。
     *
     * <p>两类情况分开报：脚本残缺 = 数据待修（可自动补全）；视频未到终态 = 还没产出，
     * 只计数提示，不算残缺。
     */
    private void diagnoseVideo(Map<String, Object> row, StringBuilder warn,
                               Map<String, Object> scope, List<Map<String, Object>> broken) {
        long pid = ((Number) row.get("id")).longValue();
        Integer cur = row.get("current_step") == null ? null : ((Number) row.get("current_step")).intValue();
        String taskId = str(row.get("task_id"));
        String title = clip(str(row.get("title")), 40);

        PipelineCompleteness.Verdict v4 = PipelineCompleteness.judgeStep(
                cur, str(row.get("step4_status")), str(row.get("step4_output")), 4);
        String vStatus = str(row.get("video_status")).trim().toUpperCase();

        if (PipelineCompleteness.broken(v4)) {
            scope.put("scriptBroken", ((Number) scope.getOrDefault("scriptBroken", 0)).intValue() + 1);
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("id", "script:" + pid);
            b.put("kind", "script");
            b.put("title", title.isEmpty() ? ("流水线 #" + pid) : title);
            b.put("snippet", PipelineCompleteness.describe(v4, 4)
                    + (vStatus.isEmpty() ? "" : "；当前视频状态 " + vStatus));
            b.put("source", "内容流水线 #" + pid + (taskId.isEmpty() ? "" : " · " + taskId));
            b.put("todo", "补齐脚本后重跑视频；或先按图文放行这条");
            b.put("pipelineId", pid);
            b.put("healStep", 4);
            b.put("canHeal", heal != null && !taskId.isEmpty());
            broken.add(b);
            return;
        }

        if (v4 == PipelineCompleteness.Verdict.OK && VIDEO_PENDING.contains(vStatus)) {
            // 脚本是好的，视频还没到终态。不是缺陷，但必须让人看见「这条还没产出视频」，
            // 否则人和脚本残缺的那批混在一起，都只看到「生成中」。
            // key 必须带 content 前缀：视频文件台账那条产线也往 scope 写 videoPending，
            // 同名会被它在后面整条覆盖掉，内容线这条就永远显示 0。
            scope.put("contentVideoPending",
                    ((Number) scope.getOrDefault("contentVideoPending", 0)).intValue() + 1);
            return;
        }

        // 脚本是好的、视频却是 FAILED：这条既进不了「脚本残缺」也进不了「还没生成」，
        // 于是在放行台上彻底隐形 —— 人看到的就是一条没有异常的普通内容，
        // 直到发布时才发现它根本没有视频。失败必须留痕，才知道要去点重跑。
        if (v4 == PipelineCompleteness.Verdict.OK && "FAILED".equals(vStatus)) {
            scope.put("contentVideoFailed",
                    ((Number) scope.getOrDefault("contentVideoFailed", 0)).intValue() + 1);
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("id", "videofail:" + pid);
            b.put("kind", "videoFailed");
            b.put("title", title.isEmpty() ? ("流水线 #" + pid) : title);
            String reason = videoFailReason(lastErrOf(row));
            b.put("snippet", "出片失败"
                    + (reason.isEmpty() ? "" : "：" + clip(reason, 120)));
            b.put("source", "内容流水线 #" + pid + (taskId.isEmpty() ? "" : " · " + taskId));
            b.put("todo", "到流水线页点「重跑视频」（原因已记在流水线的最后一条记录里）");
            b.put("pipelineId", pid);
            b.put("canHeal", false);
            broken.add(b);
        }
    }

    static String lastErrOf(Map<String, Object> row) {
        Object v = row.get("last_error");
        return v == null ? "" : v.toString().trim();
    }

    /**
     * 取最后一条 [VG] 记录。
     *
     * <p>last_error 里还叠着自动愈合的补全记录（[AH#…]），整段贴出来的话
     * 人要在「第 1 次补全成功，正文有效字符 681」后面才能找到真正的失败原因。
     * 只取最近一条 [VG]：看的人要的是「为什么失败」，不是这条流水线的全部历史。
     */
    static String lastVideoError(String lastError) {
        if (lastError == null || lastError.isEmpty()) return "";
        int i = lastError.lastIndexOf("[VG]");
        return i < 0 ? "" : lastError.substring(i).trim();
    }

    /**
     * 从 [VG] 记录里剥出原因本身。
     *
     * <p>记录长这样 {@code [VG] 视频生成失败：查询失败: HTTP 401}，而外面那行已经写了
     * 「出片失败」，不剥掉就显示成「出片失败：[VG] 视频生成失败：查询失败: HTTP 401」——
     * 同一句话说三遍。
     */
    static String videoFailReason(String lastError) {
        String v = lastVideoError(lastError);
        if (v.isEmpty()) return "";
        int c = v.indexOf("：");
        return (c < 0 ? v : v.substring(c + 1)).trim();
    }

    private int collectContent(Long storeId, int cap, List<Map<String, Object>> items,
                               Map<String, Map<String, Object>> display, StringBuilder warn,
                               Set<String> released, Map<String, Integer> relCount,
                               Map<String, java.sql.Timestamp> rejected, Map<String, Integer> rejCount,
                               Map<String, Object> scope, List<Map<String, Object>> broken,
                               List<String> healing) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, task_id, title, step2_output, step3_output, publish_status, status,"
                        + " current_step, step3_status, step4_status, step4_output, last_error, updated_at,"
                        + " video_status, video_task_id"
                        + " FROM lc_ai_content_pipeline"
                        + " WHERE deleted = 0 AND store_id = ? ORDER BY id DESC LIMIT ?",
                storeId, cap);
        int n = 0;
        int noBody = 0;
        int notReached = 0;
        int healBudget = MAX_HEAL_PER_REQUEST;
        for (Map<String, Object> row : rows) {
            String ps = str(row.get("publish_status"));
            if ("PUBLISHED".equalsIgnoreCase(ps)) continue;   // 已出去的不用再放行
            String id = "content:" + row.get("id");
            if (released.contains(id)) {                      // 人已签过字，别再来一次
                relCount.merge("content", 1, Integer::sum);
                continue;
            }
            if (rejectedAndUnchanged(rejected.get(id), row.get("updated_at"))) {
                rejCount.merge("content", 1, Integer::sum);
                continue;
            }
            PipelineCompleteness.Verdict verdict = PipelineCompleteness.judge(
                    row.get("current_step") == null ? null : ((Number) row.get("current_step")).intValue(),
                    str(row.get("step3_status")), str(row.get("step3_output")));

            // 还没跑到第 3 步：既不计入ics，也不算残缺。
            // 此前这里用 step3_output.isEmpty() 判产物缺失，把 current_step=1 的任务也报成
            // 「正文为空，请去重跑第 3 步」—— 让人去重跑一个根本没轮到的步骤（口径错误）。
            if (verdict == PipelineCompleteness.Verdict.NOT_REACHED) {
                notReached++;
                continue;
            }
            // 视频脚本与正文互不影响：正文正常也可能卡在半路，正文残缺也可能脚本是好的，
            // 所以两边分开判，不能因为正文没过就把这整条跳过去。
            diagnoseVideo(row, warn, scope, broken);

            if (!PipelineCompleteness.usable(verdict)) {
                noBody++;                                     // 产物残缺，不评不占队列
                long pid = ((Number) row.get("id")).longValue();
                String taskId = str(row.get("task_id"));
                PipelineAutoHealService.Plan healPlan = planHeal(pid, taskId,
                        str(row.get("last_error")), healBudget > 0);
                String state;
                if (healPlan != null && healPlan.go) {
                    healBudget--;
                    healing.add("内容流水线 #" + pid);
                    state = "已触发第 " + healPlan.attemptNo + " 次自动补全（后台执行，完成后需人工复核）";
                } else if (healPlan != null) {
                    state = healPlan.reason;
                } else {
                    state = "自动补全未启用（流水线服务未装配）";
                }
                // 必须让人**看得见**并能处置：只计数不列出 ⇒ 单子永久悬在空中，
                // 人既不知道它存在，也没地方点「这条作废」。
                broken.add(brokenRow(id, "content",
                        clip(str(row.get("title")), 40),
                        PipelineCompleteness.describe(verdict) + "（" + state + "）",
                        "内容流水线 #" + pid, "补正文/重跑第 3 步后再来放行"));
                continue;
            }
            String body = str(row.get("step3_output")).trim();
            String pubTitle = firstTitle(str(row.get("step2_output")));
            String need = str(row.get("title"));              // 运营写的需求描述，只作展示

            Map<String, Object> it = new LinkedHashMap<>();
            it.put("id", id);
            it.put("kind", "content");
            it.put("title", pubTitle);                        // 评分只看要发出去的标题
            it.put("body", body);
            it.put("facts", new ArrayList<Map<String, Object>>());
            items.add(it);

            Map<String, Object> d = new LinkedHashMap<>();
            d.put("title", clip(pubTitle.isEmpty() ? need : pubTitle, 40));
            d.put("snippet", clip(body.replaceAll("\\s+", " ").trim(), 60));
            d.put("source", "内容流水线 #" + row.get("id")
                    + (ps.isEmpty() ? "" : " · " + ps));
            if (!need.isEmpty() && !need.equals(pubTitle)) d.put("note", clip(need, 60));
            display.put(id, d);
            n++;
        }
        if (notReached > 0) {
            scope.put("contentNotReached", notReached);
        }
        if (noBody > 0) {
            scope.put("contentMissing", noBody);
            appendWarn(warn, "有 " + noBody + " 条流水线正文残缺（空 / 残渣 / 过短），属产物缺失："
                    + "没有可用内容可放行，已移出队列，系统正在后台自动补全。");
        }
        if (notReached > 0) {
            appendWarn(warn, "另有 " + notReached + " 条尚未执行到第 3 步，属正常进行中，不计入缺失。");
        }
        return n;
    }

    /**
     * 发货线：取已付款、尚未发出（处理状态非 SHIPPED/已发货）的订单。
     *
     * <p>历史订单 store_id 大量为 NULL（实测 81/83），故这里放宽为 store_id=? OR IS NULL，
     * 否则放行台会「看起来没单」。这是数据现状，不是设计。
     *
     * <p><b>没有明细的订单不进放行队列</b>（2026-10-31 修正）：{@code lc_order_item} 为空的单
     * 说不出「发什么、几个」，机器判红也只是把它钉在红色里天天让人看同一张。
     * 这类属**数据待修**，单独计数并提示「补明细或作废」，与「内容不合格」区分开
     * —— 红色队列必须只剩真需要人拍板的东西，否则红就失去筛选意义。
     */
    private int collectShipment(Long storeId, int cap, List<Map<String, Object>> items,
                                Map<String, Map<String, Object>> display, StringBuilder warn,
                                Set<String> released, Map<String, Integer> relCount,
                                Map<String, java.sql.Timestamp> rejected, Map<String, Integer> rejCount,
                                Map<String, Object> scope, List<Map<String, Object>> broken) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT o.id, o.status, o.processing_status, o.shipping_address, o.receiver_name,"
                        + " o.updated_at,"
                        + " (SELECT COALESCE(SUM(i.quantity), 0) FROM lc_order_item i WHERE i.order_id = o.id) qty,"
                        + " (SELECT COUNT(*) FROM lc_order_item i WHERE i.order_id = o.id) item_cnt"
                        + " FROM lc_order o"
                        + " WHERE o.status = 'PAID'"
                        + "   AND (o.store_id = ? OR o.store_id IS NULL)"
                        + "   AND (o.processing_status IS NULL"
                        + "        OR o.processing_status NOT IN ('SHIPPED', '已发货'))"
                        + " ORDER BY o.id DESC LIMIT ?",
                storeId, cap);
        int n = 0;
        int noItem = 0;
        for (Map<String, Object> row : rows) {
            Object qtyObj = row.get("qty");
            int qty = qtyObj instanceof Number ? ((Number) qtyObj).intValue() : 0;
            Object cntObj = row.get("item_cnt");
            int itemCnt = cntObj instanceof Number ? ((Number) cntObj).intValue() : 0;

            String id = "shipment:" + row.get("id");
            if (released.contains(id)) {      // 已签字，别让人重复核同一单
                relCount.merge("shipment", 1, Integer::sum);
                continue;
            }
            if (rejectedAndUnchanged(rejected.get(id), row.get("updated_at"))) {
                rejCount.merge("shipment", 1, Integer::sum);
                continue;
            }
            if (itemCnt == 0 || qty <= 0) {   // 数据待修，不是内容不合格
                noItem++;
                broken.add(brokenRow(id, "shipment",
                        clip(str(row.get("receiver_name")), 20) + " · 订单 #" + row.get("id"),
                        itemCnt == 0 ? "没有商品明细（lc_order_item 为空）"
                                : "明细数量合计为 0",
                        "订单 #" + row.get("id") + " · " + str(row.get("status")),
                        "说不出发什么、发几个。请到订单管理补明细，或在此作废"));
                continue;
            }
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("id", id);
            it.put("kind", "shipment");
            it.put("qty", qty);
            // 库存没核过就传 null，不传 true —— 传 true 等于替仓管签字
            it.put("stockOk", null);
            it.put("addr", str(row.get("shipping_address")));
            items.add(it);

            Map<String, Object> d = new LinkedHashMap<>();
            d.put("title", clip(str(row.get("receiver_name")), 20) + " · 订单 #" + row.get("id"));
            d.put("snippet", clip(str(row.get("shipping_address")), 60));
            d.put("source", "订单 " + str(row.get("status"))
                    + (str(row.get("processing_status")).isEmpty() ? ""
                    : " / " + str(row.get("processing_status")))
                    + " · " + itemCnt + " 件 " + qty + " 只");
            display.put(id, d);
            n++;
        }
        if (noItem > 0) {
            scope.put("shipmentMissing", noItem);
            appendWarn(warn, "有 " + noItem + " 张订单没有商品明细（lc_order_item 为空），"
                    + "说不出发什么、发几个，已移出放行队列：请补明细或作废该单。");
        }
        return n;
    }

    /** URL 前缀 /merchant/ai-files/ 对应磁盘 /opt/lenscabin/uploads/ai/（见 MerchantWebConfig 静态映射） */
    private static final String URL_PREFIX = "/merchant/ai-files/";
    private static final String LOCAL_ROOT = "/opt/lenscabin/uploads/ai/";

    /**
     * 本平台真正支持的发布渠道。台账里混着大量历史灌入的其它平台
     * （Soul / 掘金 / 贴吧 / 飞书 / 钉钉 / CSDN / 闲鱼 / 淘宝直播…每个 1 条），
     * 这些平台**我们压根发不出去**，摆到人面前也拍不了板 —— 人会问「这平台哪来的」。
     * 它们不进评分，单独计数并在页面上说明。
     */
    private static final Set<String> SUPPORTED_PLATFORMS = new HashSet<>(Arrays.asList(
            "抖音", "快手", "小红书", "B站", "哔哩哔哩", "头条号", "视频号",
            "DOUYIN", "KUAISHOU", "XIAOHONGSHU", "BILIBILI", "TOUTIAO", "CHANNELS"));

    /**
     * 视频线：取发布台账里带视频、尚未发布、且平台在支持范围内的任务，时长直接读 mp4 头。
     *
     * <p>不走 ffmpeg —— 生产内那个是 Playwright 定制构建
     * （`--disable-everything`，只编了 webm/matroska + mjpeg），对 .mp4 一律报
     * `Invalid data found when processing input`。而 mp4 的时长本来就写在 mvhd 里，
     * 读 8 个字节即可，不需要解码、不需要子进程、不需要装软件。
     *
     * <p>三类不进评分，都要**单独报数 + 说明原因**（规矩 250：不喂 null，也不静默丢弃）：
     * <ul>
     *   <li>已 PUBLISHED：已经发出去了，不需要放行（放进人队列就是浪费人的注意力）</li>
     *   <li>平台不在支持范围：发不出去，人也拍不了板</li>
     *   <li>时长解析不出：喂 null 会被判「未成功生成」而全量标红，那是假警报</li>
     * </ul>
     */
    private Map<String, Object> collectVideo(Long storeId, int cap,
                                             List<Map<String, Object>> items,
                                             Map<String, Map<String, Object>> display,
                                             StringBuilder warn,
                                             Set<String> released, Map<String, Integer> relCount,
                                             Map<String, java.sql.Timestamp> rejected,
                                             Map<String, Integer> rejCount) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, platform, title, status, video_url, created_at, updated_at"
                        + " FROM lc_ai_publish_task"
                        + " WHERE video_url IS NOT NULL AND video_url <> ''"
                        + "   AND (store_id = ? OR store_id IS NULL)"
                        + " ORDER BY id DESC LIMIT ?",
                storeId, cap);
        int scored = 0;
        int unparsed = 0;
        int published = 0;
        int unsupported = 0;
        String firstUnparsed = null;
        // 需要跑画面/音轨检测的条目：循环结束后一次性批量探测，避免逐条串行 3.7s
        List<Map<String, Object>> pendingItems = new ArrayList<>();
        List<String> pendingPaths = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String status = str(row.get("status")).toUpperCase();
            if ("PUBLISHED".equals(status)) {
                published++;
                continue;
            }
            String platform = str(row.get("platform"));
            if (!SUPPORTED_PLATFORMS.contains(platform)) {
                unsupported++;
                continue;
            }
            String vid = "video:" + row.get("id");
            if (released.contains(vid)) {     // 人已签过字，别再评一次
                relCount.merge("video", 1, Integer::sum);
                continue;
            }
            if (rejectedAndUnchanged(rejected.get(vid), row.get("updated_at"))) {
                rejCount.merge("video", 1, Integer::sum);
                continue;
            }
            String url = str(row.get("video_url"));
            double sec = localVideoSeconds(url);
            if (sec <= 0) {
                unparsed++;
                if (firstUnparsed == null) firstUnparsed = url;
                continue;
            }
            String id = vid;
            String path = localVideoPath(url);
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("id", id);
            it.put("kind", "video");
            it.put("title", str(row.get("title")));
            it.put("durationSec", sec);
            // 字幕/音轨结论由 VideoProbe 填入（见循环后的批量探测）。
            // 这里先不塞值 —— 「不给值」必须被领会成「没检测」，而不是「没有」。
            // framesOk 暂无检测来源，不传 ⇒ 不加分（规矩 250②：没检测 ≠ 没检出问题）。
            items.add(it);
            pendingItems.add(it);
            pendingPaths.add(path);

            Map<String, Object> d = new LinkedHashMap<>();
            d.put("title", clip(str(row.get("title")), 40));
            d.put("snippet", "时长 " + String.format("%.1f", sec) + "s · "
                    + platform + " · " + status);
            d.put("source", "发布任务 #" + row.get("id"));
            display.put(id, d);
            scored++;
        }
        // ── 批量探测画面/音轨 ────────────────────────────────────────────
        // 结果落文件缓存，第二次起毫秒级；超配额的下次请求接着做。
        applyProbeResults(pendingItems, pendingPaths, display, warn);

        if (unparsed > 0) {
            appendWarn(warn, "有 " + unparsed + " 条视频解析不出时长（文件缺失或非 mp4 格式），未纳入评分；首条："
                    + clip(firstUnparsed == null ? "" : firstUnparsed, 80));
        }
        if (unsupported > 0) {
            appendWarn(warn, "有 " + unsupported + " 条视频的平台不在本平台支持范围（抖音/快手/小红书/B站/头条号/视频号），"
                    + "发不出去故不进人队列");
        }
        if (published > 0) {
            appendWarn(warn, "有 " + published + " 条视频已 PUBLISHED，不再放行");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scored", scored);
        m.put("unparsed", unparsed);
        m.put("unsupported", unsupported);
        m.put("published", published);
        m.put("total", rows.size());
        return m;
    }

    /** URL → 本地文件 → 时长。判不了返回 -1，绝不猜。 */
    private static double localVideoSeconds(String url) {
        if (url == null || url.isEmpty()) return -1;
        String rel;
        if (url.startsWith(URL_PREFIX)) {
            rel = url.substring(URL_PREFIX.length());
        } else if (url.startsWith("http://") || url.startsWith("https://")) {
            return -1;   // 外网地址不下载：拿不到就是拿不到，不用猜的时长充数
        } else if (url.startsWith("/")) {
            return -1;   // 其它本地前缀本服务没有静态映射，别乱猜路径
        } else {
            rel = url;
        }
        return Mp4DurationReader.readSeconds(LOCAL_ROOT + rel);
    }

    /** URL → 本地绝对路径。拿不到返回 null（外网地址不下载，未知前缀不猜路径） */
    private static String localVideoPath(String url) {
        String rel = null;
        if (url == null || url.isEmpty()) {
            return null;
        }
        if (url.startsWith(URL_PREFIX)) {
            rel = url.substring(URL_PREFIX.length());
        } else if (url.startsWith("http://") || url.startsWith("https://")) {
            return null;
        } else if (url.startsWith("/")) {
            return null;
        } else {
            rel = url;
        }
        return LOCAL_ROOT + rel;
    }

    /**
     * 批量跑画面 / 音轨检测，把结论写回条目。
     *
     * <p><b>关键：探测失败一律标记「未检测」，不许落成「没有字幕」。</b>
     * 放行台以前那两条「无字幕 +10」「未提供字幕文本 +10」是硬编码假设，
     * 把能力缺失当成了内容不合格（规矩 256）。
     */
    private void applyProbeResults(List<Map<String, Object>> pendingItems,
                                   List<String> pendingPaths,
                                   Map<String, Map<String, Object>> display,
                                   StringBuilder warn) {
        if (pendingItems == null || pendingItems.isEmpty()) {
            return;
        }
        List<String> toProbe = new ArrayList<>();
        for (int i = 0; i < pendingItems.size(); i++) {
            Map<String, Object> it = pendingItems.get(i);
            String path = (i < pendingPaths.size()) ? pendingPaths.get(i) : null;
            if (path == null) {
                it.put("probeDetected", false);
                it.put("probeNote", "拿不到本地文件路径");
                continue;
            }
            if (toProbe.size() >= MAX_PROBE_PER_REQUEST) {
                it.put("probeDetected", false);
                it.put("probeNote", "超出单次请求检测配额（" + MAX_PROBE_PER_REQUEST + " 条），下次请求自动接着做");
                continue;
            }
            if (!toProbe.contains(path)) {
                toProbe.add(path);
            }
        }
        if (toProbe.isEmpty()) {
            return;
        }
        Map<String, VideoProbe.Result> rs;
        try {
            rs = videoProbe.probeAll(toProbe);
        } catch (Exception e) {
            // 探测整体不可用不该让放行台打不开 —— 全部落「未检测」
            for (Map<String, Object> it : pendingItems) {
                it.put("probeDetected", false);
                it.put("probeNote", "检测能力不可用：" + e.getMessage());
            }
            return;
        }
        int probed = 0, unknown = 0;
        for (int i = 0; i < pendingItems.size(); i++) {
            Map<String, Object> it = pendingItems.get(i);
            String path = (i < pendingPaths.size()) ? pendingPaths.get(i) : null;
            VideoProbe.Result res = (path == null) ? null : rs.get(path);
            if (res == null || !res.detected) {
                it.put("probeDetected", false);
                it.put("probeNote", res == null ? "未纳入本次检测" : res.note);
                unknown++;
                continue;
            }
            it.put("probeDetected", true);
            it.put("hasSubtitle", res.hasSubtitle);
            it.put("hasAudio", res.hasAudio);
            if (res.note != null && !res.note.isEmpty()) {
                it.put("probeNote", res.note);
            }
            // 结论要显示在列表摘要里 —— 只在接口内部流转等于没检测，
            // 人看不到「有配音无字幕」这个判断依据，也没法质疑它。
            Map<String, Object> d = display == null ? null : display.get(it.get("id"));
            if (d != null) {
                d.put("snippet", str(d.get("snippet")) + " · " + (res.hasSubtitle ? "有字幕" : "无字幕")
                        + " · " + (res.hasAudio ? "有配音" : "无音轨"));
            }
            probed++;
        }
        if (unknown > 0) {
            appendWarn(warn, "有 " + unknown + " 条视频未完成画面/音轨检测，该项未参与打分（不是判它不合格）");
        }
        if (probed > 0) {
            appendWarn(warn, "已实测 " + probed + " 条视频的画面字幕与音轨（结论随文件缓存，二次请求毫秒级）");
        }
    }

    // ────────────────────────── 小工具 ──────────────────────────

    private Map<String, Object> merge(ReleaseGateService.Verdict v,
                                      Map<String, Map<String, Object>> display) {
        Map<String, Object> m = v.toMap();
        Map<String, Object> d = display.get(v.id);
        if (d != null) m.putAll(d);
        return m;
    }

    /**
     * 残缺产物要不要自动补，以及「为什么没补」的人话回报。
     *
     * <p>回报必须出现在待修清单里：**自动化不吭声比不自动化更糟** ——
     * 人看不出这条到底是在修、修不了、还是系统忘了它。
     */
    private PipelineAutoHealService.Plan planHeal(long pid, String taskId, String lastError, boolean allowed) {
        if (heal == null) return null;
        if (taskId.isEmpty()) return PipelineAutoHealService.Plan.no(0, "缺少任务号，无法自动补全");
        PipelineAutoHealService.Plan plan = PipelineAutoHealService.plan(lastError, LocalDateTime.now());
        if (!plan.go) return plan;
        if (!allowed) {
            return PipelineAutoHealService.Plan.no(plan.attemptNo,
                    "本次请求已排满 " + MAX_HEAL_PER_REQUEST + " 条补全，下一个请求继续");
        }
        return heal.heal(pid, taskId, MerchantSessionUtils.currentStoreId(), false, LocalDateTime.now());
    }

    /**
     * 人工点「立即修复」。
     *
     * <p>放行台扫描会自动触发，但每次请求只排 {@value #MAX_HEAL_PER_REQUEST} 条；人想马上修某一条时
     * 用这个入口，跳过冷却。次数上限不在此处放松 —— 重手法科的人也可能一小时点十次，
     * 烧钱的是同一个 OmniRoute 通道。
     */
    @PostMapping("/heal")
    public Map<String, Object> healNow(@RequestParam("pipelineId") long pipelineId) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        if (heal == null) {
            r.put("message", "自动补全未启用（流水线服务未装配）");
            return r;
        }
        try {
            List<String> taskIds = jdbc.queryForList(
                    "SELECT task_id FROM lc_ai_content_pipeline WHERE id = ?", String.class, pipelineId);
            if (taskIds.isEmpty()) {
                r.put("message", "流水线 #" + pipelineId + " 不存在");
                return r;
            }
            Long storeId = MerchantSessionUtils.currentStoreId();
            PipelineAutoHealService.Plan p = heal.heal(pipelineId, taskIds.get(0), storeId, true, LocalDateTime.now());
            r.put("success", p.go);
            r.put("message", p.go ? "已触发第 " + p.attemptNo + " 次自动补全，请稍后刷新查看" : p.reason);
        } catch (Exception e) {
            // 详细原因只进日志，给页面的是人话：框架异常原文（Incorrect result size…）
            // 对点按钮的人没有任何处置价值，还把内部实现往外漏。
            log.warn("[release] 触发自动补全失败 pipelineId={}: {}", pipelineId, e.getMessage());
            r.put("message", "无法对流水线 #" + pipelineId + " 触发补全（不存在或不属于当前门店）");
        }
        return r;
    }

    /**
     * 对指定步骤触发自动补全。目前支持第 3 步（正文）与第 4 步（视频脚本）。
     *
     * <p>为什么要有第 4 步入口：视频脚本残缺会让流水线一路卡在 VIDEO_GENERATING 出不来
     * （生产 id=22 从 2026-10-22 卡了 9 天），而在此之前除了人手改库没有任何自愈路径。
     */
    @PostMapping("/heal-step")
    public Map<String, Object> healStep(@RequestParam("pipelineId") long pipelineId,
                                        @RequestParam(value = "step", defaultValue = "4") int step) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        if (heal == null) {
            r.put("message", "自动补全未启用（流水线服务未装配）");
            return r;
        }
        if (step != 3 && step != 4) {
            r.put("message", "目前只支持补全第 3 步（正文）与第 4 步（视频脚本）");
            return r;
        }
        try {
            Long storeId = MerchantSessionUtils.currentStoreId();
            List<String> ids = jdbc.queryForList(
                    "SELECT task_id FROM lc_ai_content_pipeline WHERE id = ?", String.class, pipelineId);
            if (ids.isEmpty()) {
                r.put("message", "流水线 #" + pipelineId + " 不存在");
                return r;
            }
            PipelineAutoHealService.Plan p = step == 4
                    ? heal.healScript(pipelineId, ids.get(0), storeId, true, LocalDateTime.now())
                    : heal.heal(pipelineId, ids.get(0), storeId, true, LocalDateTime.now());
            r.put("success", p.go);
            r.put("message", p.go
                    ? ("已触发第 " + p.attemptNo + " 次「" + (step == 4 ? "视频脚本" : "正文")
                       + "」补全，后台执行中，完成后需人工复核")
                    : p.reason);
        } catch (Exception e) {
            log.warn("[release] 触发第{}步补全失败 pipelineId={}: {}", step, pipelineId, e.getMessage());
            r.put("message", "无法对流水线 #" + pipelineId + " 触发补全（不存在或不属于当前门店）");
        }
        return r;
    }

    private static int rank(Object grade) {
        String g = grade == null ? "" : grade.toString().toUpperCase();
        if ("RED".equals(g)) return 0;
        if ("YELLOW".equals(g)) return 1;
        return 2;
    }

    /**
     * 「数据待修 / 产物缺失」条目。
     *
     * <p>这类东西**不评分、不占人队列**（它根本没有可评的内容），
     * 但必须让人看见并给出处置 —— 只报数字不列出，等于让它永久悬空：
     * 人不知道它存在，也没有地方点「作废」。T6 只做了前者，这里补上后者。
     */
    private static Map<String, Object> brokenRow(String id, String kind, String title,
                                                 String snippet, String source, String todo) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("kind", kind);
        m.put("title", title);
        m.put("snippet", snippet);
        m.put("source", source);
        m.put("todo", todo);
        return m;
    }

    private static void appendWarn(StringBuilder sb, String msg) {
        if (sb.length() > 0) sb.append("；");
        sb.append(msg);
    }

    /** 摘要截断：列表里只显示前 n 个字符，正文可能上万字，全量塞给浏览器没意义 */
    private static String clip(String s, int n) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= n ? t : t.substring(0, n) + "…";
    }

    /**
     * 从 step2（标题生成）的产物里取第一条标题。
     *
     * <p>产物形如「1. 眼睛干了一整天？戴上它瞬间舒服了\n2. …\n3. …」，
     * 去掉序号前缀取第一行。取不到就返回空串 —— 返回空不要紧，
     * 评分会因为它为空少一处检查，但正文本身仍会被评，不会静默放过。
     */
    private static String firstTitle(String step2) {
        if (step2 == null) return "";
        for (String line : step2.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            t = t.replaceFirst("^\\s*(选题|标题)?\\s*\\d+\\s*[.、．:：)]\\s*", "").trim();
            t = t.replaceFirst("^[-*•]\\s*", "").trim();
            if (!t.isEmpty()) return t.length() <= 120 ? t : t.substring(0, 120);
        }
        return "";
    }

    /**
     * 该条目是否「已驳回且此后没被改过」—— 是则从队列摘除。
     *
     * <p>驳回后不摘队会让同一条天天出现，人最后会闭眼点；但无条件摘除又会让
     * 产线改好了也永远没人复核。所以判据是时间先后：驳回时间不早于条目 updated_at
     * ⇒ 驳回之后没人动过 ⇒ 摘；updated_at 更新 ⇒ 修过了 ⇒ 留在队列让人复核。
     *
     * <p>updated_at 取不到时**不摘**（宁可多留一次，也不替人放过）。
     */
    private static boolean rejectedAndUnchanged(java.sql.Timestamp rejectedAt, Object updatedAt) {
        if (rejectedAt == null) return false;
        java.sql.Timestamp up = toTimestamp(updatedAt);
        if (up == null) return false;
        return !rejectedAt.before(up);
    }

    private static java.sql.Timestamp toTimestamp(Object o) {
        if (o instanceof java.sql.Timestamp) return (java.sql.Timestamp) o;
        if (o instanceof java.util.Date) return new java.sql.Timestamp(((java.util.Date) o).getTime());
        if (o instanceof java.time.LocalDateTime) {
            return java.sql.Timestamp.valueOf((java.time.LocalDateTime) o);
        }
        return null;
    }
}
