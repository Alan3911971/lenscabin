package com.lenscabin.merchant.controller;

import com.lenscabin.ai.agent.marketing.ContentPipelineService;
import com.lenscabin.ai.service.VideoGenerationService;
import com.lenscabin.common.entity.ContentPipeline;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.saas.service.AiCreditService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 店主端 App — 短视频出片（2026-12-02 新建）。
 *
 * <p>补上整条链路里最后一处断点：前面「选产品 → AI 出文案与分镜」已经有了，
 * 但店主拿到分镜后没有地方点「生成视频」。这里直接复用
 * {@link ContentPipelineService} 的表与计费，不另建一套任务体系。</p>
 *
 * <p><b>计费</b>：出片按分辨率扣 {@code VIDEO_GENERATE_720P}（60 分）或
 * {@code VIDEO_GENERATE_480P}（30 分），在提交任务之前预扣；出片失败原额退回。
 * 扣分用的是店主自己门店的积分账户。</p>
 */
@Slf4j
@RestController
@RequestMapping("/merchant/api/app/ai/video")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppVideoController {

    private final ContentPipelineService pipelineService;
    private final VideoGenerationService videoGenService;
    private final AiCreditService creditService;
    private final JdbcTemplate jdbc;

    public MerchantAppVideoController(ContentPipelineService pipelineService,
                                      VideoGenerationService videoGenService,
                                      AiCreditService creditService,
                                      JdbcTemplate jdbc) {
        this.pipelineService = pipelineService;
        this.videoGenService = videoGenService;
        this.creditService = creditService;
        this.jdbc = jdbc;
    }

    private Long storeId() {
        return MerchantAppContext.currentStoreId();
    }

    private Long staffId() {
        return MerchantAppContext.currentStaffId();
    }

    private static Map<String, Object> fail(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("message", msg);
        return m;
    }

    /**
     * 出片报价：让店主在点按钮之前就看到要扣多少分、余额够不够，
     * 而不是点了之后弹一句「积分不足」。
     */
    @GetMapping("/quote")
    public Map<String, Object> quote() {
        Long storeId = storeId();
        if (storeId == null) return fail("登录已过期，请重新登录");
        String actionKey = videoGenService.creditActionKey();
        int credits = creditService.creditsOf(actionKey);
        Integer balance = creditService.readBalance(storeId);
        int bal = balance == null ? 0 : balance;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("actionKey", actionKey);
        m.put("credits", credits);
        m.put("balance", bal);
        m.put("enough", bal >= credits);
        m.put("duration", videoGenService.getDurationSeconds());
        m.put("resolution", videoGenService.getResolution());
        m.put("priceYuan", Math.round(credits * 0.0833 * 100) / 100.0);
        return m;
    }

    /**
     * 提交出片。body: {title, content, script, imageUrls?}
     * title 必填；content/script 有就写进流水线，方便 PC 后台回看。
     */
    @PostMapping("/create")
    public Map<String, Object> create(@RequestBody Map<String, Object> body) {
        Long storeId = storeId();
        if (storeId == null) return fail("登录已过期，请重新登录");

        String title = str(body.get("title"));
        if (title.isEmpty()) return fail("请先选择要出片的产品");

        int need = creditService.creditsOf(videoGenService.creditActionKey());
        Integer balance = creditService.readBalance(storeId);
        int bal = balance == null ? 0 : balance;
        // 先挡一次，避免余额不足时留下一条 FAILED 的任务记录干扰任务列表
        if (bal < need) {
            return fail("积分不足：本次出片需要 " + need + " 分，当前 " + bal + " 分，请先到「我的 → AI积分」充值");
        }

        try {
            ContentPipeline p = pipelineService.createVideoTask(
                    title, storeId, staffId(),
                    str(body.get("content")), str(body.get("script")), str(body.get("imageUrls")));

            Map<String, Object> m = new LinkedHashMap<>();
            boolean ok = "GENERATING".equals(p.getVideoStatus());
            m.put("success", ok);
            m.put("taskId", p.getTaskId());
            m.put("videoStatus", p.getVideoStatus());
            m.put("credits", p.getVideoCredits() == null ? 0 : p.getVideoCredits());
            m.put("balance", creditService.readBalance(storeId));
            if (!ok) {
                // 走到这里是扣费后提交失败（已自动退款），把真实原因带回去
                m.put("message", trimErr(p.getLastError(), "视频提交失败，积分已退回"));
            }
            return m;
        } catch (Exception e) {
            log.error("[AppVideo] 出片提交异常 storeId={}, title={}", storeId, title, e);
            return fail("出片失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    /**
     * 查进度。内部会顺带轮询方舟并把成片转存成本地永久链接，
     * 所以前端只要每 5 秒打一次这个接口即可。
     */
    @GetMapping("/job/{taskId}")
    public Map<String, Object> job(@PathVariable String taskId) {
        Long storeId = storeId();
        if (storeId == null) return fail("登录已过期，请重新登录");
        try {
            ContentPipeline p = pipelineService.pollVideoStatus(taskId);
            if (p.getStoreId() != null && !p.getStoreId().equals(storeId)) {
                return fail("任务不属于当前门店");
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("success", true);
            m.put("taskId", p.getTaskId());
            m.put("title", p.getTitle());
            m.put("videoStatus", p.getVideoStatus());
            m.put("videoUrl", p.getVideoUrl());
            m.put("credits", p.getVideoCredits() == null ? 0 : p.getVideoCredits());
            m.put("error", p.getVideoStatus() != null && "FAILED".equals(p.getVideoStatus())
                    ? trimErr(p.getLastError(), "出片失败，积分已退回") : null);
            m.put("updatedAt", p.getUpdatedAt() == null ? null : p.getUpdatedAt().toString());
            return m;
        } catch (Exception e) {
            return fail("任务不存在或已删除");
        }
    }

    /**
     * 把这条成片放进发布队列：按店主已绑定的「平台 × 账号」各建一条 PENDING 台账，
     * 交给 /opt/lenscabin-ai-publisher 串行发出去。
     *
     * <p><b>入队不消耗额度</b>。「每店每天 2 次」是**发送**时才扣的（由发布器 db.py 的
     * get_pending_tasks 把闸），所以店主可以一次把几天的片子都排好，到点按顺序自动发。</p>
     */
    @PostMapping("/{taskId}/publish")
    public Map<String, Object> publish(@PathVariable String taskId) {
        Long storeId = storeId();
        if (storeId == null) return fail("登录已过期，请重新登录");

        Map<String, Object> row;
        try {
            row = jdbc.queryForMap(
                    "SELECT store_id, video_status, video_url FROM lc_ai_content_pipeline WHERE task_id=?", taskId);
        } catch (Exception e) {
            return fail("任务不存在");
        }
        Number sid = (Number) row.get("store_id");
        if (sid == null || !storeId.equals(sid.longValue())) return fail("任务不属于当前门店");
        if (!"SUCCESS".equals(String.valueOf(row.get("video_status")))) return fail("视频还没生成好，出片完成后再发");
        Object vu = row.get("video_url");
        if (vu == null || String.valueOf(vu).isBlank()) return fail("成片地址缺失，请重新出片");

        // 已经入过队就直接回显现有队列，不重复建出双份台账（同一批发两遍）
        Integer exist = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_ai_publish_task WHERE task_id=?", Integer.class, taskId);
        if (exist != null && exist > 0) {
            Map<String, Object> r = queueResult(taskId);
            r.put("already", true);
            return r;
        }

        // 一条可用账号都没有就别调 finalApprove 了：那样会为每个平台各落一条 FAILED，
        // 队列里看着像"发失败"，实际是压根没绑/登录态过期，容易误导店主。
        List<Map<String, Object>> usable = jdbc.queryForList(
                "SELECT platform, account_key FROM lc_platform_account "
                        + "WHERE store_id=? AND status='ACTIVE' AND last_active_at IS NOT NULL "
                        + "AND last_active_at > DATE_SUB(NOW(), INTERVAL 7 DAY)", storeId);
        if (usable.isEmpty()) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("success", false);
            out.put("needBind", true);
            out.put("message", "还没有可用的发布账号：登录态为空或已超过 7 天，请先到「发布账号」页扫码绑定");
            return out;
        }

        try {
            pipelineService.finalApprove(taskId);
        } catch (Exception e) {
            log.error("[AppVideo] 入队失败 taskId={}, storeId={}", taskId, storeId, e);
            return fail("入队失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
        return queueResult(taskId);
    }

    /** 台账按平台聚合成店主看得懂的一句话 */
    private Map<String, Object> queueResult(String taskId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT platform, account_name, status, result FROM lc_ai_publish_task WHERE task_id=? ORDER BY id", taskId);

        List<Map<String, Object>> items = new ArrayList<>();
        int pending = 0, failed = 0;
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            String st = String.valueOf(r.get("status"));
            m.put("platform", r.get("platform"));
            m.put("accountName", r.get("account_name"));
            m.put("status", st);
            if ("PENDING".equals(st)) {
                pending++;
            } else if ("FAILED".equals(st) || "SKIPPED".equals(st)) {
                failed++;
                m.put("message", r.get("result"));
            }
            items.add(m);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", true);
        out.put("taskId", taskId);
        out.put("total", rows.size());
        out.put("queued", pending);
        out.put("skipped", failed);
        out.put("items", items);
        if (pending == 0) {
            out.put("message", rows.isEmpty()
                    ? "还没有绑定发布账号，先去「发布账号」扫码绑定"
                    : "该平台都没绑可用账号，一条也没排进队列");
        } else {
            out.put("message", "已排入队列 " + pending + " 条，按顺序自动发");
        }
        return out;
    }

    /** 最近出片记录：店主自己能回看，也方便重发 */
    @GetMapping("/jobs")    public Map<String, Object> jobs(@RequestParam(defaultValue = "10") int limit) {
        Long storeId = storeId();
        if (storeId == null) return fail("登录已过期，请重新登录");
        int n = Math.max(1, Math.min(limit, 30));
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT task_id, title, video_status, video_url, video_credits, last_error, created_at "
                        + "FROM lc_ai_content_pipeline "
                        + "WHERE store_id=? AND deleted=0 AND video_status IS NOT NULL "
                        + "ORDER BY id DESC LIMIT " + n, storeId);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("taskId", r.get("task_id"));
            m.put("title", r.get("title"));
            m.put("videoStatus", r.get("video_status"));
            m.put("videoUrl", r.get("video_url"));
            m.put("credits", r.get("video_credits"));
            m.put("createdAt", String.valueOf(r.get("created_at")));
            boolean failed = "FAILED".equals(String.valueOf(r.get("video_status")));
            m.put("error", failed ? trimErr((String) r.get("last_error"), "出片失败，积分已退回") : null);
            list.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", true);
        out.put("list", list);
        return out;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    /** 错误串可能带着 [VG] 之类的内部标签，给店主看的只留正文 */
    private static String trimErr(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String s = raw.replace("[VG]", "").trim();
        return s.isEmpty() ? fallback : s;
    }
}
