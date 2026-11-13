package com.lenscabin.merchant.service;

import com.lenscabin.ai.agent.marketing.ContentPipelineService;
import com.lenscabin.common.entity.ContentPipeline;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.text.SimpleDateFormat;
import java.util.*;

/**
 * 自动化任务「执行器」（2026-10-11 新增）
 *
 * 抽出本类的原因：手动点「立即执行一次」与定时调度引擎调用的是**同一套执行逻辑**，
 * 不能写两份，否则两边行为会漂移（一边改边界另一边没改 = 定时悄悄跑全流程烧钱）。
 *
 * 边界（★ 不可擅自放宽，规矩 52）：
 *   · 只跑 STEP_REVIEW 的第 1 步「选题策划」，一次执行 = 一次大模型调用
 *   · 不出视频、不自动发布，产出后必须人工到内容生产流水线页审核
 *
 * 落库约定：
 *   · 定义行 status ∈ SCHEDULED/PAUSED，只回写 completed_at 作为「上次执行」
 *   · 执行行 status ∈ COMPLETED/FAILED，title 前缀「[立即执行]」，triggered_by = manual-run / schedule
 *   · 成功失败**都回写 completed_at**：既是「上次执行时间」，也是调度器的当日去重依据
 *     （不回写会导致失败任务每分钟被重试一次 = 死循环烧钱）
 */
@Service
public class AgentTaskRunService {

    private final JdbcTemplate jdbc;
    private final ContentPipelineService pipelineService;
    private final AiAutomationQueryService queryService;

    private static final SimpleDateFormat FT = new SimpleDateFormat("yyyy-MM-dd HH:mm");

    public AgentTaskRunService(JdbcTemplate jdbc, ObjectProvider<ContentPipelineService> provider,
                               AiAutomationQueryService queryService) {
        this.jdbc = jdbc;
        this.pipelineService = provider == null ? null : provider.getIfAvailable();
        this.queryService = queryService;
    }

    /**
     * 执行一次任务定义（第 1 步选题）。成功失败都落执行记录。
     *
     * @param id          任务定义行 id
     * @param triggeredBy manual-run（人点按钮） / schedule（定时引擎）
     */
    public Map<String, Object> runTask(Long id, String triggeredBy) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (pipelineService == null) {
            r.put("success", false);
            r.put("error", "内容生产流水线服务不可用（AI 模块未加载），无法执行");
            return r;
        }

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, title, IFNULL(agent_type,'') AS atype, status, IFNULL(input_content,'') AS inp, store_id "
                        + "FROM lc_agent_task WHERE id=?", id);
        if (rows.isEmpty()) {
            r.put("success", false);
            r.put("error", "任务不存在（id=" + id + "）");
            return r;
        }
        Map<String, Object> def = rows.get(0);
        String status = str(def.get("status")).toUpperCase();
        if (!("SCHEDULED".equals(status) || "PAUSED".equals(status) || "RUNNING".equals(status))) {
            r.put("success", false);
            r.put("error", "这是执行历史记录，不是任务定义，不能执行");
            return r;
        }

        String title = str(def.get("title"));
        String atype = str(def.get("atype"));
        String inp = str(def.get("inp"));
        Map<String, String> kv = parseKv(inp);
        String keywords = kv.getOrDefault("keywords", "");
        String contentType = kv.getOrDefault("contentType", "文章");
        String platform = kv.getOrDefault("platform", "");

        Long storeId = def.get("store_id") == null ? null : ((Number) def.get("store_id")).longValue();
        if (storeId == null) {
            /* 2026-11-13-05 同族收口：任务定义行 store_id 为空时，原先回落 session storeId →
               再回落全库第一家店（SELECT id FROM lc_store ORDER BY id LIMIT 1），无主任务会被
               静默写到别家门店名下执行大模型调用（跨商家错店写），该回落已删除。
               现改走权威解析 AiAutomationQueryService#resolvePcStore（身份看角色，不看 id 撞号）。
               与前 7 处叶子控制器不同：本方法签名返回 Map（JSON 接口），解析失败优雅拒绝
               （success=false + 中文原因），不让 IllegalStateException 外抛成 500。 */
            try {
                storeId = queryService.resolvePcStore(MerchantSessionUtils.currentStoreId(),
                        MerchantSessionUtils.currentFactoryId(), MerchantSessionUtils.currentRole());
            } catch (IllegalStateException e) {
                /* 门店解析失败也必须回写 completed_at：AgentTaskScheduler.ranToday 靠该列做当日去重，
                   不写的话无主 SCHEDULED 任务会在 120 分钟窗口内每个 tick 都重试这条失败分支。
                   注意：这只代表「本轮已尝试过」，不是执行成功，不写执行记录。 */
                try {
                    jdbc.update("UPDATE lc_agent_task SET completed_at=NOW() WHERE id=?", id);
                } catch (Exception ignore) {
                    /* 与末尾正常路径同一容错口径：回写失败不阻断拒绝返回 */
                }
                r.put("success", false);
                r.put("error", e.getMessage());
                return r;
            }
        }
        Long userId = MerchantSessionUtils.currentUserId();

        String demand = title
                + (keywords.isEmpty() ? "" : "｜关键词：" + keywords)
                + "｜内容类型：" + contentType
                + (platform.isEmpty() ? "" : "｜目标平台：" + platform);

        String pid = null;
        String stepOut = "";
        long t0 = System.currentTimeMillis();
        boolean ok = false;
        String err = "";
        try {
            ContentPipeline p = pipelineService.createTask(demand, "STEP_REVIEW", storeId, userId);
            ContentPipeline done = pipelineService.start(p.getTaskId());
            pid = done.getTaskId();
            stepOut = cleanText(done.getStep1Output());
            ok = true;
        } catch (Exception ex) {
            err = ex.getMessage() == null ? ex.toString() : ex.getMessage();
        }
        long sec = Math.max(1, (System.currentTimeMillis() - t0) / 1000);

        logRun(atype, title, storeId, inp, pid, ok, ok ? sec : 0, err, ok ? stepOut : "", triggeredBy);
        /* ★ 成功失败都回写 completed_at：调度器靠它做当日去重，失败任务不会每分钟重试 */
        try {
            jdbc.update("UPDATE lc_agent_task SET completed_at=NOW() WHERE id=?", id);
        } catch (Exception ignore) {
        }

        if (ok) {
            r.put("success", true);
            r.put("pipelineId", pid);
            r.put("seconds", sec);
            r.put("preview", cut(stepOut, 200));
            r.put("message", "已真实生成选题（流水线号 " + pid + "，耗时 " + sec + "s），去「内容生产流水线」页继续审核");
        } else {
            r.put("success", false);
            r.put("error", "AI 执行失败：" + err);
        }
        return r;
    }

    /** 写一条执行记录（成功/失败都写，执行历史才有真数据） */
    private void logRun(String atype, String title, Long storeId, String input, String pipelineId,
                        boolean ok, long sec, String err, String output, String triggeredBy) {
        try {
            String out = "流水线号：" + (pipelineId == null ? "—" : pipelineId)
                    + (ok ? "｜已完成第 1 步（选题策划），等待人工审核" : "｜执行失败")
                    + (sec > 0 ? "｜耗时 " + sec + "s" : "")
                    + (output == null || output.isEmpty() ? "" : "\n" + cut(output, 800));
            jdbc.update("INSERT INTO lc_agent_task (agent_type, title, status, store_id, input_content, "
                            + "output_content, triggered_by, tokens_used, error_message, started_at, completed_at, created_at) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,NOW(),NOW(),NOW())",
                    atype.isEmpty() ? "SCHEDULE_GEN" : atype,
                    cut("[立即执行] " + title, 190),
                    ok ? "COMPLETED" : "FAILED",
                    storeId, cut(input, 900), out, triggeredBy, 0,
                    ok ? null : cut(err, 450));
        } catch (Exception ignore) {
            /* 记录失败不影响主流程返回 */
        }
    }

    /* ============================ 工具 ============================ */

    /** 从 output_content 里解析「耗时 Xs」（执行历史展示用，避免显示无意义的 "0 tokens"） */
    public static int parseSeconds(String out) {
        if (out == null || out.isEmpty()) return 0;
        int i = out.indexOf("耗时 ");
        if (i < 0) return 0;
        int j = i + 3;
        int k = j;
        while (k < out.length() && Character.isDigit(out.charAt(k))) k++;
        if (k == j) return 0;
        try {
            return Integer.parseInt(out.substring(j, k));
        } catch (Exception e) {
            return 0;
        }
    }

    public static Map<String, String> parseKv(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        if (s == null || s.isEmpty()) return m;
        for (String seg : s.split("[;；]")) {
            int p = seg.indexOf('=');
            if (p > 0) m.put(seg.substring(0, p).trim(), seg.substring(p + 1).trim());
        }
        return m;
    }

    public static String cut(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(0, n);
    }

    /** 去掉大模型 <think> 之类残留 */
    public static String cleanText(String s) {
        if (s == null) return "";
        String t = s.replaceAll("(?s)<think>.*?</think>", "").trim();
        return t.isEmpty() ? s.trim() : t;
    }

    public static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    public static String ft(Object o) {
        if (o == null) return "";
        try {
            return FT.format(o instanceof java.util.Date ? o : java.sql.Timestamp.valueOf(String.valueOf(o).replace('T', ' ').substring(0, 19)));
        } catch (Exception e) {
            return String.valueOf(o).replace('T', ' ');
        }
    }
}
