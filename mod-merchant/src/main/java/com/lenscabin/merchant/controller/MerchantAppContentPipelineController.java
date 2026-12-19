package com.lenscabin.merchant.controller;

import com.lenscabin.ai.agent.marketing.ContentPipelineService;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App — 内容生产流水线（P1-5，2026-11-17 新建）。
 *
 * <p><b>背景</b>：{@code lc_ai_content_pipeline} PC 端有完整链路
 * （{@code ContentPipelineController}），App 三屏 s-pipe / s-pipeone 长期
 * 零接口零脚本（预览稿摆 0/0/0，2026-11-15 从 READY 摘除）。本控制器把
 * 「看任务 + 审步骤」两件事接进手机；<b>发起新任务仍在 PC</b>（创建链要跑
 * 大模型、绑选题推荐与账号选择，属工位级操作，见清单 P1-5 的范围裁定）。
 *
 * <p><b>口径</b>：与首页「本店内容」格、PC /board/stats「内容总量」同源——
 * {@code store_id = ? AND (deleted = 0 OR deleted IS NULL)}。首页计数读的
 * 就是流水线表（清点核对过 {@code MerchantAppWriteController} 的
 * {@code storeContentTotal} SQL），补全清单里「首页读旧计数、需换口径」的说法
 * 不成立，真正缺的只是这两屏的数据。
 *
 * <p><b>status 状态机（与 mod-ai-agent {@code ContentPipelineService} 对齐）</b>：
 * PENDING（待执行/驳回后可重跑）、RUNNING（步骤生成中）、REVIEW（产出待人工审）、
 * VIDEO_GENERATING（5 步全过、视频生成中）、COMPLETED（五步完成）、FAILED。
 * 前端筛选映射：待我审=REVIEW；生成中=PENDING/RUNNING/VIDEO_GENERATING；
 * 已完成=COMPLETED；已驳回=任一 stepN_status=REJECTED（驳回后主状态回 PENDING，
 * 只有步骤位上留着 REJECTED 痕迹）。
 *
 * <p><b>鉴权</b>：整类限 {@code MANAGER}——审核步骤直接决定内容走向
 * （通过即放行下一步 / 驳回即重生成，第 5 步通过还触发视频生成），
 * 与发布监控（{@code MerchantAppAiMonitorController}）同一档。
 * 门店隔离：storeId 只从 {@link MerchantAppContext} 取（取不到直接失败，
 * 不回落默认店）；写入口先按 task_id 查归属，门店不符拒绝
 * （与 PC {@code ContentPipelineController#approve} 的 403 语义一致，
 * 但 PC 端漏了归属校验的 select/approve——App 侧不重蹈，见 {@link #review}）。
 */
@RestController
@RequestMapping("/merchant/api/app/content")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppContentPipelineController {

    private final JdbcTemplate jdbc;
    private final ContentPipelineService pipelineService;

    public MerchantAppContentPipelineController(JdbcTemplate jdbc,
                                                 ObjectProvider<ContentPipelineService> provider) {
        this.jdbc = jdbc;
        // ObjectProvider：mod-ai-agent 的 Bean 在部分测试上下文不注册（与
        // AgentTaskRunService / PipelineAutoHealService 同款容错），拿到 null 时
        // 只影响 review 写入口，列表/详情照常可用。
        this.pipelineService = provider == null ? null : provider.getIfAvailable();
    }

    /** 步骤中文名（1~5 步固定，与 PC pipeline.html 的五步一致） */
    private static final String[] STEP_NAMES = {"选题", "爆款标题", "种草正文", "视频脚本", "发布建议"};

    /* =================================================================
     * 列表 + 计数（合并成一个接口：屏上的三个计数格与列表本来就同源，
     * 分两个接口会在切筛选时出现「计数和列表对不上」的窗口期）
     * ================================================================= */
    @GetMapping("/pipeline")
    public Map<String, Object> list(@org.springframework.web.bind.annotation.RequestParam(value = "filter", required = false) String filter) {
        Map<String, Object> r = new LinkedHashMap<>();
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("success", false);
            r.put("message", "门店上下文缺失，请重新登录");
            return r;
        }

        // ---- 计数（与首页/PC 同一删除口径）----
        String base = "FROM lc_ai_content_pipeline WHERE store_id = ? AND (deleted = 0 OR deleted IS NULL)";
        Map<String, Object> counts = new LinkedHashMap<>();
        try {
            counts.put("review", count(base + " AND status = 'REVIEW'", storeId));
            counts.put("gen", count(base + " AND status IN ('PENDING','RUNNING','VIDEO_GENERATING')", storeId));
            // 2026-11-24：PUBLISHED 是五步走完并已发布的主状态（生产 store 1 有 3 条），
            // 原口径只数 COMPLETED ⇒ 计数合计 8、列表 11，永远对不上。归入「已完成」。
            counts.put("done", count(base + " AND status IN ('COMPLETED','PUBLISHED')", storeId));
            counts.put("failed", count(base + " AND status = 'FAILED'", storeId));
            counts.put("rej", count(base + " AND (step1_status = 'REJECTED' OR step2_status = 'REJECTED'"
                    + " OR step3_status = 'REJECTED' OR step4_status = 'REJECTED' OR step5_status = 'REJECTED')", storeId));
            counts.put("total", count("FROM lc_ai_content_pipeline WHERE store_id = ? AND (deleted = 0 OR deleted IS NULL)", storeId));
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "流水线计数查询失败：" + e.getMessage());
            return r;
        }

        // ---- 列表（按筛选收敛；未识别的 filter 按 all 处理，不猜）----
        String where = switch (filter == null ? "all" : filter) {
            case "review" -> base + " AND status = 'REVIEW'";
            case "gen" -> base + " AND status IN ('PENDING','RUNNING','VIDEO_GENERATING')";
            case "rej" -> base + " AND (step1_status = 'REJECTED' OR step2_status = 'REJECTED'"
                    + " OR step3_status = 'REJECTED' OR step4_status = 'REJECTED' OR step5_status = 'REJECTED')";
            case "done" -> base + " AND status IN ('COMPLETED','PUBLISHED')";
            default -> base;
        };
        List<Map<String, Object>> rows;
        try {
            rows = jdbc.queryForList(
                    "SELECT id, task_id, title, mode, status, current_step, publish_status, video_status,"
                            + " retry_count, last_error, selected_topic, created_at, updated_at,"
                            + " step1_status, step2_status, step3_status, step4_status, step5_status"
                            + " " + where + " ORDER BY created_at DESC LIMIT 100", storeId);
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "流水线列表查询失败：" + e.getMessage());
            return r;
        }

        List<Map<String, Object>> data = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", row.get("id"));
            m.put("taskId", row.get("task_id"));
            m.put("title", row.get("title"));
            m.put("mode", row.get("mode"));
            m.put("status", row.get("status"));
            m.put("currentStep", row.get("current_step"));
            m.put("publishStatus", row.get("publish_status"));
            m.put("videoStatus", row.get("video_status"));
            m.put("retryCount", row.get("retry_count"));
            String le = str(row.get("last_error"));
            m.put("lastError", le.length() > 80 ? le.substring(0, 80) + "…" : le);
            m.put("selectedTopic", row.get("selected_topic"));
            m.put("createdAt", ts(row.get("created_at")));
            m.put("updatedAt", ts(row.get("updated_at")));
            List<String> st = new ArrayList<>();
            for (int i = 1; i <= 5; i++) st.add(str(row.get("step" + i + "_status")));
            m.put("stepStatuses", st);
            data.add(m);
        }

        r.put("success", true);
        r.put("counts", counts);
        r.put("filter", filter == null ? "all" : filter);
        r.put("total", data.size());
        r.put("data", data);
        return r;
    }

    /* =================================================================
     * 详情：五步各自的产出全文 + 审核记录 + 时间戳（审核要看着正文判，
     * 摘要不够用；TEXT 列单条最大约 1k 字符量级，全量返回可承受）
     * ================================================================= */
    @GetMapping("/pipeline/{taskId}")
    public Map<String, Object> detail(@PathVariable String taskId) {
        Map<String, Object> r = new LinkedHashMap<>();
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("success", false);
            r.put("message", "门店上下文缺失，请重新登录");
            return r;
        }
        Map<String, Object> row;
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT * FROM lc_ai_content_pipeline WHERE task_id = ? LIMIT 2", taskId);
            if (rows.isEmpty()) {
                r.put("success", false);
                r.put("message", "任务不存在：" + taskId);
                return r;
            }
            row = rows.get(0);
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "流水线详情查询失败：" + e.getMessage());
            return r;
        }
        // 归属校验（IDOR）：storeId 为 NULL 的历史行按「不属于任何店」拒绝，
        // 不当成本店任务展示
        if (row.get("store_id") == null || !String.valueOf(row.get("store_id")).equals(String.valueOf(storeId))) {
            r.put("success", false);
            r.put("message", "无权查看其它门店的任务");
            return r;
        }

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("taskId", row.get("task_id"));
        m.put("title", row.get("title"));
        m.put("mode", row.get("mode"));
        m.put("status", row.get("status"));
        m.put("currentStep", row.get("current_step"));
        m.put("publishStatus", row.get("publish_status"));
        m.put("videoStatus", row.get("video_status"));
        m.put("videoUrl", row.get("video_url"));
        m.put("publishPlatforms", row.get("publish_platforms"));
        m.put("retryCount", row.get("retry_count"));
        m.put("lastError", str(row.get("last_error")));
        m.put("selectedTopic", row.get("selected_topic"));
        m.put("finalContent", row.get("final_content"));
        m.put("createdAt", ts(row.get("created_at")));
        m.put("updatedAt", ts(row.get("updated_at")));

        List<Map<String, Object>> steps = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("step", i);
            s.put("name", STEP_NAMES[i - 1]);
            s.put("status", str(row.get("step" + i + "_status")));
            s.put("output", str(row.get("step" + i + "_output")));
            s.put("note", str(row.get("step" + i + "_review_note")));
            s.put("startedAt", ts(row.get("step" + i + "_started_at")));
            s.put("completedAt", ts(row.get("step" + i + "_completed_at")));
            steps.add(s);
        }
        m.put("steps", steps);

        r.put("success", true);
        r.put("data", m);
        return r;
    }

    /* =================================================================
     * 审核（写入口）：approve / reject / select（第 1 步选选题）
     *
     * PC 端 approve / select 没做归属校验（只查 session 登录不查门店），
     * App 侧不重蹈：先查任务归属再放行进 service。
     * service 复用 mod-ai-agent 的同一套状态机（approveStep / rejectStep /
     * selectTopic），保证手机审完与电脑审完库里的状态完全一致——不复刻一套
     * SQL 改状态，那会让两条审核路径悄悄分叉。
     * ================================================================= */
    @PostMapping("/pipeline/{taskId}/review")
    public Map<String, Object> review(@PathVariable String taskId,
                                      @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("success", false);
            r.put("message", "门店上下文缺失，请重新登录");
            return r;
        }
        if (pipelineService == null) {
            r.put("success", false);
            r.put("message", "流水线服务未就绪，请在电脑端审核");
            return r;
        }
        String action = body == null ? null : str(body.get("action")).toUpperCase();
        String note = body == null ? null : str(body.get("note")).trim();

        // 归属校验（IDOR）——写入口必过
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT store_id, deleted FROM lc_ai_content_pipeline WHERE task_id = ? LIMIT 1", taskId);
            if (rows.isEmpty()) {
                r.put("success", false);
                r.put("message", "任务不存在：" + taskId);
                return r;
            }
            Map<String, Object> row = rows.get(0);
            if (row.get("store_id") == null || !String.valueOf(row.get("store_id")).equals(String.valueOf(storeId))) {
                r.put("success", false);
                r.put("message", "无权操作其它门店的任务");
                return r;
            }
            String del = str(row.get("deleted"));
            if ("1".equals(del)) {
                r.put("success", false);
                r.put("message", "该任务已删除，不能审核");
                return r;
            }
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "任务校验失败：" + e.getMessage());
            return r;
        }

        try {
            com.lenscabin.common.entity.ContentPipeline p;
            switch (action == null ? "" : action) {
                case "APPROVE" -> {
                    // 第 5 步通过会触发视频生成（service 内部逻辑），审核人须知：
                    // 通过即放行，不是暂存
                    p = pipelineService.approveStep(taskId, note.isEmpty() ? null : note);
                    r.put("message", "已通过，" + (p.getCurrentStep() != null && p.getCurrentStep() >= 6
                            ? "五步全部完成，进入视频生成/发布准备" : "进入第 " + p.getCurrentStep() + " 步"));
                }
                case "REJECT" -> {
                    if (note.isEmpty()) {
                        r.put("success", false);
                        r.put("message", "驳回必须写原因（AI 重生成要靠它对准问题）");
                        return r;
                    }
                    p = pipelineService.rejectStep(taskId, note);
                    r.put("message", "已驳回，可重新生成");
                }
                case "SELECT" -> {
                    String topic = body == null ? null : str(body.get("topic")).trim();
                    if (topic.isEmpty()) {
                        r.put("success", false);
                        r.put("message", "请选择一个选题");
                        return r;
                    }
                    p = pipelineService.selectTopic(taskId, topic);
                    r.put("message", "已选定选题，进入标题生成");
                }
                default -> {
                    r.put("success", false);
                    r.put("message", "action 只支持 APPROVE / REJECT / SELECT");
                    return r;
                }
            }
            // 回填审核后的即时状态（前端据此刷新，不猜）
            r.put("status", p.getStatus());
            r.put("currentStep", p.getCurrentStep());
            r.put("success", true);
            return r;
        } catch (RuntimeException e) {
            // service 的校验失败（如「当前没有待审核的步骤」「不在选题选择阶段」）
            // 原文透出，App 端不吞
            r.put("success", false);
            r.put("message", e.getMessage() == null ? "审核失败" : e.getMessage());
            return r;
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "审核失败：" + e.getMessage());
            return r;
        }
    }

    /* ---------- 小工具 ---------- */

    private long count(String sql, Long storeId) {
        Long v = jdbc.queryForObject("SELECT COUNT(*) " + sql, Long.class, storeId);
        return v == null ? 0L : v;
    }

    private String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    /** 时间统一成 yyyy-MM-dd HH:mm 字符串（前端不再各自解析） */
    private String ts(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v);
        // java.sql.Timestamp#toString 形如 2026-11-16 21:05:33.0 → 截掉毫秒
        return s.length() > 16 ? s.substring(0, 16) : s;
    }
}
