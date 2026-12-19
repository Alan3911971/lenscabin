package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 店主端 App — 发布队列（2026-12-02 新建）。
 *
 * <p><b>口径</b>（店主 2026-12-02 定）：
 * <ul>
 *   <li>1 个「批次」= 1 条流水线 {@code task_id} 下的全部台账，正常是 1 个视频 × 六平台 = 6 条；</li>
 *   <li>每个店主每天最多 2 个批次，全平台共用一个执行队列，串行发；</li>
 *   <li>执行端一次只跑 1 个批次、最多 6 条（{@code db.get_pending_tasks} 里已强制）；</li>
 *   <li>超出的留在 PENDING 排队，第二天自动放行；排队中可以整批撤销或重新排队。</li>
 * </ul>
 *
 * <p><b>为什么按批次而不是按单条</b>：一个视频要发六个平台，单条取消会留下半批残局
 * （发出去三个、撤销三个），店主看到的是一半内容在外一半没发，且流水线状态判成 PARTIAL。
 * 所以对外只暴露批次级操作。
 */
@RestController
@RequestMapping("/merchant/api/app/ai/publish")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppPublishQueueController {

    /** 与 /opt/lenscabin-ai-publisher/db.py 的 DAILY_BATCH_LIMIT 保持一致 */
    private static final int DAILY_BATCH_LIMIT = 2;

    /** 还能取消的状态：已经开始上传的不能撤（内容可能已进平台后台） */
    private static final List<String> CANCELABLE = List.of("PENDING", "FAILED", "SKIPPED");

    /** 能重新排队的终态 */
    private static final List<String> RETRYABLE = List.of("FAILED", "SKIPPED");

    private final JdbcTemplate jdbc;

    public MerchantAppPublishQueueController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private Long storeId() {
        return MerchantAppContext.currentStoreId();
    }

    /** 今日额度：用了几个批次、还剩几个 */
    @GetMapping("/quota")
    public Map<String, Object> quota() {
        Long storeId = storeId();
        if (storeId == null) return Map.of("success", false, "message", "登录已过期，请重新登录");
        Integer used = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT task_id) FROM lc_ai_publish_task "
                        + "WHERE store_id=? AND DATE(updated_at)=CURDATE() "
                        + "AND status IN ('PUBLISHED','PUBLISHING','CONFIRMED',"
                        + "'AWAIT_CONFIRM','UPLOADED','UPLOADING')",
                Integer.class, storeId);
        int u = used == null ? 0 : used;
        // 本店还在排队的批次（不占额度，只是还没轮到）
        Integer mineQueued = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT task_id) FROM lc_ai_publish_task "
                        + "WHERE store_id=? AND status='PENDING'",
                Integer.class, storeId);
        // 全平台排队中的批次（执行端串行，所以前面有多少批决定要等多久）
        Integer ahead = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT task_id) FROM lc_ai_publish_task WHERE status='PENDING'",
                Integer.class);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("dailyLimit", DAILY_BATCH_LIMIT);
        r.put("usedToday", u);
        r.put("leftToday", Math.max(0, DAILY_BATCH_LIMIT - u));
        r.put("queueTotal", ahead == null ? 0 : ahead);
        r.put("myQueued", mineQueued == null ? 0 : mineQueued);
        r.put("batchSize", 6);
        return r;
    }

    /** 本店发布队列：按批次聚合，一条视频一组 */
    @GetMapping("/batches")
    public Map<String, Object> batches() {
        Long storeId = storeId();
        if (storeId == null) return Map.of("success", false, "message", "登录已过期，请重新登录");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, task_id, platform, title, status, result, video_url, created_at "
                        + "FROM lc_ai_publish_task WHERE store_id=? ORDER BY id DESC LIMIT 200", storeId);

        // 队列顺序：PENDING 批次按最早一条的 id 排
        List<Map<String, Object>> pendingRows = jdbc.queryForList(
                "SELECT task_id, MIN(id) AS first_id FROM lc_ai_publish_task "
                        + "WHERE status='PENDING' GROUP BY task_id ORDER BY first_id");
        Map<String, Integer> queuePos = new HashMap<>();
        int pos = 1;
        for (Map<String, Object> p : pendingRows) {
            queuePos.put(String.valueOf(p.get("task_id")), pos++);
        }

        Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String tid = String.valueOf(row.get("task_id"));
            Map<String, Object> b = grouped.get(tid);
            if (b == null) {
                b = new LinkedHashMap<>();
                b.put("taskId", tid);
                b.put("title", row.get("title"));
                b.put("createdAt", row.get("created_at") == null ? null : row.get("created_at").toString());
                b.put("items", new ArrayList<Map<String, Object>>());
                grouped.put(tid, b);
            }
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("id", row.get("id"));
            it.put("platform", row.get("platform"));
            it.put("status", row.get("status"));
            it.put("result", row.get("result"));
            ((List<Map<String, Object>>) b.get("items")).add(it);
        }

        List<Map<String, Object>> out = new ArrayList<>(grouped.values());
        for (Map<String, Object> b : out) {
            List<Map<String, Object>> items = (List<Map<String, Object>>) b.get("items");
            List<String> sts = new ArrayList<>();
            for (Map<String, Object> it : items) sts.add(String.valueOf(it.get("status")));
            boolean anyPending = sts.stream().anyMatch(s -> "PENDING".equals(s));
            boolean anyRunning = sts.stream().anyMatch(s ->
                    s.equals("UPLOADING") || s.equals("UPLOADED") || s.equals("AWAIT_CONFIRM")
                            || s.equals("CONFIRMED") || s.equals("PUBLISHING"));
            long published = sts.stream().filter(s -> "PUBLISHED".equals(s)).count();
            boolean anyRetryable = sts.stream().anyMatch(RETRYABLE::contains);

            String state;
            if (anyRunning) state = "RUNNING";
            else if (anyPending) state = "QUEUED";
            else if (published == sts.size()) state = "DONE";
            else if (published > 0) state = "PARTIAL";
            else state = "FAILED";

            b.put("state", state);
            b.put("stateText", stateText(state));
            b.put("total", sts.size());
            b.put("published", (int) published);
            b.put("canCancel", anyPending);
            b.put("canRetry", !anyRunning && anyRetryable);
            b.put("queuePos", queuePos.get(b.get("taskId")));
        }
        return Map.of("success", true, "batches", out);
    }

    private static String stateText(String s) {
        switch (s) {
            case "QUEUED": return "排队中";
            case "RUNNING": return "正在发";
            case "DONE": return "已发布";
            case "PARTIAL": return "部分成功";
            default: return "发布失败";
        }
    }

    /** 整批撤销：把这一批还没跑的条目置 SKIPPED，已发出去的不动 */
    @PostMapping("/batch/{taskId}/cancel")
    public Map<String, Object> cancelBatch(@PathVariable String taskId) {
        Long storeId = storeId();
        if (storeId == null) return Map.of("success", false, "message", "登录已过期，请重新登录");
        int n = jdbc.update(
                "UPDATE lc_ai_publish_task SET status='SKIPPED', "
                        + "result=CONCAT('[店主撤销] ', IFNULL(result,'')), updated_at=NOW() "
                        + "WHERE task_id=? AND store_id=? AND status='PENDING'", taskId, storeId);
        if (n == 0) {
            return Map.of("success", false, "message", "这一批没有可撤销的条目（可能已经在发了）");
        }
        return Map.of("success", true, "affected", n, "message", "已撤销 " + n + " 条，额度已释放");
    }

    /** 整批重新排队：失败/撤销的条目回 PENDING，占用当天新的一次额度 */
    @PostMapping("/batch/{taskId}/retry")
    public Map<String, Object> retryBatch(@PathVariable String taskId) {
        Long storeId = storeId();
        if (storeId == null) return Map.of("success", false, "message", "登录已过期，请重新登录");
        // 额度闸门：重排等于再发一次；口径与发布器一致（只算已发/在发的，排队中的不占）
        Integer used = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT task_id) FROM lc_ai_publish_task "
                        + "WHERE store_id=? AND DATE(updated_at)=CURDATE() AND task_id<>? "
                        + "AND status IN ('PUBLISHED','PUBLISHING','CONFIRMED',"
                        + "'AWAIT_CONFIRM','UPLOADED','UPLOADING')",
                Integer.class, storeId, taskId);
        if (used != null && used >= DAILY_BATCH_LIMIT) {
            return Map.of("success", false,
                    "message", "今天额度已用完（" + DAILY_BATCH_LIMIT + " 次），这一批会在明天自动发出");
        }
        int n = jdbc.update(
                "UPDATE lc_ai_publish_task SET status='PENDING', "
                        + "result=CONCAT('[重新排队] ', IFNULL(result,'')), updated_at=NOW() "
                        + "WHERE task_id=? AND store_id=? AND status IN ('FAILED','SKIPPED')", taskId, storeId);
        if (n == 0) {
            return Map.of("success", false, "message", "这一批没有可重发的条目");
        }
        return Map.of("success", true, "affected", n, "message", "已重新排队，前面有任务时会等着");
    }
}
