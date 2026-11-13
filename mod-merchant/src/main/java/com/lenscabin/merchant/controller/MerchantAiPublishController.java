package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AgentTaskRunService;
import com.lenscabin.merchant.service.AgentTaskScheduler;
import com.lenscabin.merchant.service.AiAutomationQueryService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;

/**
 * AI 数字员工中心 — 发布任务重试接口（2026-10-21 从 MerchantAiCenterController 拆分）。
 *
 * <p>原 /merchant/api/ai/publish-tasks 系列端点，绕开 ContentPipelineController 路由通配 bug，
 * 提供发布任务列表 + 单条重试 + 批量补发。继承 AiCenterBaseController 复用 jdbc 与工具方法。
 */
@RestController
@RequestMapping("/merchant/api/ai")
public class MerchantAiPublishController extends AiCenterBaseController {

    /** PC 端门店归属权威解析（重试是写操作，归属判定不许回落默认店） */
    private final AiAutomationQueryService queryService;

    public MerchantAiPublishController(JdbcTemplate jdbc, AgentTaskRunService runner,
                                       ObjectProvider<AgentTaskScheduler> schedulerProvider,
                                       AiAutomationQueryService queryService) {
        super(jdbc, runner, schedulerProvider);
        this.queryService = queryService;
    }

    /**
     * 发布任务列表（distribute.html 调用，绕开 ContentPipelineController 路由通配 bug）
     */
    @GetMapping("/publish-tasks")
    public Map<String, Object> publishTasks(HttpServletRequest request) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，发布任务列表会列出别家任务，
               改走权威规则 AiAutomationQueryService#resolvePcStore */
            Long storeId = queryService.resolvePcStore((Long) request.getSession().getAttribute("storeId"),
                    (Long) request.getSession().getAttribute("factoryId"), MerchantSessionUtils.currentRole());
            List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, task_id, platform, title, status, result, video_url, created_at " +
                "FROM lc_ai_publish_task WHERE store_id = ? ORDER BY id DESC LIMIT 100", storeId);
            for (Map<String, Object> row : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", row.get("id"));
                m.put("taskId", row.get("task_id"));
                m.put("platform", row.get("platform"));
                m.put("title", row.get("title"));
                m.put("status", row.get("status"));
                m.put("result", row.get("result"));
                m.put("createdAt", row.get("created_at") == null ? null : row.get("created_at").toString());
                m.put("videoUrl", row.get("video_url"));
                list.add(m);
            }
        } catch (IllegalStateException e) {
            /* 2026-11-13 QA 返工：resolvePcStore 抛的门店归属拒绝必须透传，
               原实现落进下方 catch-ignore 会被吞成 {success:true,data:[]}，
               脏 session 用户看到的是「没有任务」而不是「会话异常」。 */
            r.put("success", false);
            r.put("error", e.getMessage());
            return r;
        } catch (Exception ignore) {}
        r.put("data", list);
        return r;
    }

    /**
     * 单条发布任务重试入口（2026-10-16 新增）
     * 把 status 重置回 PENDING，ai-publisher 扫描时会再次尝试发布。
     * 仅允许 FAILED / SKIPPED / UPLOADING 状态的任务重试，其他状态返错。
     */
    @PostMapping("/publish-task/{id}/retry")
    public Map<String, Object> retryPublishTask(@PathVariable Long id, HttpServletRequest request) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        try {
            /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，重试写操作会打到 1 号店的任务上
               （跨店重发别家的发布任务），改走权威规则 AiAutomationQueryService#resolvePcStore */
            Long storeId = queryService.resolvePcStore((Long) request.getSession().getAttribute("storeId"),
                    (Long) request.getSession().getAttribute("factoryId"), MerchantSessionUtils.currentRole());
            List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, status, platform, title FROM lc_ai_publish_task WHERE id=? AND store_id=?", id, storeId);
            if (rows.isEmpty()) {
                r.put("message", "任务不存在（id=" + id + "）");
                return r;
            }
            Map<String, Object> t = rows.get(0);
            String cur = str(t.get("status"));
            if (!("FAILED".equals(cur) || "SKIPPED".equals(cur) || "UPLOADING".equals(cur))) {
                r.put("message", "当前状态 " + cur + " 不允许重试（仅 FAILED/SKIPPED/UPLOADING 可重试）");
                r.put("currentStatus", cur);
                return r;
            }
            int n = jdbc.update(
                "UPDATE lc_ai_publish_task SET status='PENDING', " +
                "result=CONCAT('[重试] ', IFNULL(result,'')), updated_at=NOW() " +
                "WHERE id=? AND store_id=? AND status IN ('FAILED','SKIPPED','UPLOADING')",
                id, storeId);
            r.put("success", n > 0);
            r.put("affected", n);
            r.put("message", n > 0 ? "已加入重试队列，ai-publisher 稍后会扫描执行" : "重置失败");
            r.put("id", id);
            r.put("platform", t.get("platform"));
            r.put("title", t.get("title"));
        } catch (Exception e) {
            r.put("message", "服务器错误：" + e.getMessage());
        }
        return r;
    }

    /**
     * 一键批量补发所有 FAILED 任务（2026-10-16 新增）
     */
    @PostMapping("/publish-task/retry-failed")
    public Map<String, Object> retryAllFailedPublishTasks(HttpServletRequest request) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        try {
            /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，重试写操作会打到 1 号店的任务上
               （跨店重发别家的发布任务），改走权威规则 AiAutomationQueryService#resolvePcStore */
            Long storeId = queryService.resolvePcStore((Long) request.getSession().getAttribute("storeId"),
                    (Long) request.getSession().getAttribute("factoryId"), MerchantSessionUtils.currentRole());
            List<Long> ids = jdbc.queryForList(
                "SELECT id FROM lc_ai_publish_task WHERE store_id=? AND status='FAILED' ORDER BY id", Long.class, storeId);
            if (ids.isEmpty()) {
                r.put("success", true);
                r.put("affected", 0);
                r.put("ids", List.of());
                r.put("message", "当前 store 没有 FAILED 状态的任务，无需补发");
                return r;
            }
            int n = jdbc.update(
                "UPDATE lc_ai_publish_task SET status='PENDING', " +
                "result=CONCAT('[批量补发] ', IFNULL(result,'')), updated_at=NOW() " +
                "WHERE store_id=? AND status='FAILED'", storeId);
            r.put("success", n > 0);
            r.put("affected", n);
            r.put("ids", ids);
            r.put("message", "已批量补发 " + n + " 条 FAILED 任务，ai-publisher 稍后会扫描执行");
        } catch (Exception e) {
            r.put("message", "服务器错误：" + e.getMessage());
        }
        return r;
    }
}
