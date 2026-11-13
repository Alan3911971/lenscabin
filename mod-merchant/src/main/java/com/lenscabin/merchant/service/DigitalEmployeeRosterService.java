package com.lenscabin.merchant.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数字员工名册取数服务（2026-11-13 新建，逻辑自 MerchantDigitalEmployeeController 逐字搬迁）。
 *
 * <p>为什么要抽出来：原取数逻辑全部内联在 PC 控制器的私有方法里，店员端 App
 * （走 HmacSHA256 token，不是 HttpSession）无法复用，只能复制一份口径。
 * 现在 PC（{@code MerchantDigitalEmployeeController#roster}）与 App
 * （{@code MerchantAppAiEmployeeController}）共用本服务，同一份口径。
 *
 * <p><b>搬迁纪律</b>：所有 SQL、字段名、判定阈值、注释含义与搬出前完全一致，
 * 唯一行为差异是 {@code jdbc} 由构造器注入（原来用控制器字段）。
 * PC 侧既有的「历史行 store_id 为 NULL 一并计入忙碌态」口径原样保留，
 * 不做门店隔离增强（那是另一个任务的事，不夹带）。
 */
@Service
public class DigitalEmployeeRosterService {

    private static final Logger log = LoggerFactory.getLogger(DigitalEmployeeRosterService.class);

    private final JdbcTemplate jdbc;

    public DigitalEmployeeRosterService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ══════════════════════════════════════════════════════════════════════
    //  数字员工名册：每个 Agent「到底有没有真在干活」
    //
    //  为什么要这个接口：组织面板原本把状态写死在 HTML 里 —— 没实现的 Agent 写着
    //  「规划中」，已经跑过很多次的写着「已上线」却一个真实数字都没有，甚至还会掉
    //  进 demo 期的假员工（张伟/李娜）。等于拿占位当交付。
    //
    //  这里的口径只有一条：**realized 由「这张卡能不能查到它自己的产出表」决定**，
    //  查不到的一律 realized=false，前端不许再渲染「运作中 / 已上线」。
    //  另外把「跑到一半卡住」和「跑失败」也一起吐出去 —— 这两类过去是完全隐形的。
    // ══════════════════════════════════════════════════════════════════════

    public Map<String, Object> roster(Long storeId) {
        Long sid = storeId;
        List<Map<String, Object>> agents = new ArrayList<>();
        // 总管家排在第一个：它是唯一「不自己动手」的岗位，
        // 判据也和别人不一样 —— 累计任务之外必须看**有没有子任务挂在它名下**。
        // 一次都没派出去过的总管家，任务数可以是 100，仍然等于没上线。
        agents.add(chiefAgent(sid));
        agents.add(contentAgent(sid));
        agents.add(taskAgent("MARKETING", "营销推广 Agent", sid));
        agents.add(taskAgent("OPERATIONS", "智能运营官", sid));
        agents.add(taskAgent("CONCIERGE", "会员关怀", sid));
        agents.add(geoAgent());
        // 2026-11-01：这五个过去只在组织面板上画了卡片，代码里没有任何一行产出，
        // 名册只能老老实实显示「未上线」。现在每个都绑定了真数据源 + 真产出表，
        // 判据没变 —— 仍然由「能不能查到它自己的产出」决定 realized，不是改标签。
        agents.add(draftAgent("ORDER", "开单辅助 Agent", "ai_sales_agent_order_draft", sid));
        agents.add(draftAgent("GOODS", "进销存 Agent", "ai_batch_goods_draft", sid));
        agents.add(draftAgent("SERVICE", "业务客服 Agent", "ai_refund_compensate_draft", sid));
        agents.add(taskAgent("DATA", "数据运营 Agent", sid));
        agents.add(taskAgent("TECH", "技术运维 Agent", sid));
        // 2026-11-02：通道岗进名册。微信/QQ 营销不走 agentcore，真源是
        // lc_wx_agent_account（platform 区分 wechat/qq）+ lc_wx_send_task。
        // 此前前端只能补两张写死的 NO API 卡 —— 现在给真数。
        agents.add(channelAgent("WECHAT", "微信营销", "wechat", sid));
        agents.add(channelAgent("QQ", "QQ 营销", "qq", sid));

        // 真实忙碌态：lc_agent_task 里还挂着 PROCESSING 的岗 = 此刻真有活没跑完。
        // 定时任务行的 store_id 可能为空（历史口径本就不按门店过滤），一并算进来。
        Map<String, Integer> busyMap = new HashMap<>();
        try {
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT agent_type, COUNT(*) c FROM lc_agent_task"
                            + " WHERE status = 'PROCESSING' AND (store_id = ? OR store_id IS NULL)"
                            + " GROUP BY agent_type", sid)) {
                busyMap.put(str(row.get("agent_type")), ((Number) row.get("c")).intValue());
            }
        } catch (Exception e) {
            log.warn("[数字员工名册] 忙碌态统计失败: {}", e.getMessage());
        }
        int busyTotal = 0;
        for (Map<String, Object> a : agents) {
            int bn = busyMap.getOrDefault(str(a.get("code")), 0);
            if (bn > 0) {
                a.put("busy", true);
                a.put("busyCount", bn);
                busyTotal += bn;
            }
        }

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("agents", agents);
        int realized = 0;
        int failed = 0;
        int stuck = 0;
        for (Map<String, Object> a : agents) {
            if (Boolean.TRUE.equals(a.get("realized"))) realized++;
            failed += count(a.get("failures"));
            stuck += count(a.get("stuck"));
        }
        r.put("realizedCount", realized);
        r.put("pendingCount", agents.size() - realized);
        r.put("failedCount", failed);
        r.put("stuckCount", stuck);
        r.put("busyCount", busyTotal);
        return r;
    }

    @SuppressWarnings("rawtypes")
    /**
     * 总管家：realized 的判据是「有没有真派出过子任务」。
     *
     * 为什么不能只看自己的任务数：总管家的产出就是派单。它跑一百次、
     * 每次都在总结里写「已安排同事跟进」却一条 parent_id 都没有，
     * 和别的岗写着「已上线」却查不到产出是同一回事。
     */
    private Map<String, Object> chiefAgent(Long sid) {
        Map<String, Object> a = agent("CHIEF", "总管家 Agent", true, "lc_agent_task(parent_id)");
        try {
            int runs = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_agent_task WHERE agent_type = 'CHIEF' AND store_id = ?",
                    Integer.class, sid);
            int kids = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_agent_task c JOIN lc_agent_task p ON c.parent_id = p.id"
                            + " WHERE p.agent_type = 'CHIEF' AND p.store_id = ?",
                    Integer.class, sid);
            // 最近一次派单带出去几个子任务：这条数字能直接看出「昨天那句话到底拆了几件事」
            Integer lastKids = null;
            try {
                lastKids = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM lc_agent_task c JOIN lc_agent_task p ON c.parent_id = p.id"
                                + " WHERE p.agent_type = 'CHIEF' AND p.store_id = ?"
                                + " AND p.id = (SELECT MAX(id) FROM lc_agent_task"
                                + "    WHERE agent_type = 'CHIEF' AND store_id = ?)",
                        Integer.class, sid, sid);
            } catch (Exception ignore) {
                // 子查询取不到不拖累整张卡
            }
            List<Map<String, Object>> metrics = new ArrayList<>();
            metrics.add(mv("累计任务", runs));
            metrics.add(mv("派出子任务", kids));
            if (lastKids != null) metrics.add(mv("最近一次拆单", lastKids));
            a.put("metrics", metrics);
            a.put("lastRunAt", str(jdbc.queryForObject(
                    "SELECT DATE_FORMAT(MAX(IFNULL(completed_at, started_at)),'%Y-%m-%d %H:%i')"
                            + " FROM lc_agent_task WHERE agent_type = 'CHIEF' AND store_id = ?",
                    String.class, sid)));

            List<Map<String, Object>> failures = new ArrayList<>();
            List<Map<String, Object>> bad = jdbc.queryForList(
                    "SELECT id, LEFT(IFNULL(error_message,''),90) err,"
                            + " DATE_FORMAT(created_at,'%Y-%m-%d %H:%i') at FROM lc_agent_task"
                            + " WHERE agent_type = 'CHIEF' AND store_id = ? AND status = 'FAILED'"
                            + " ORDER BY id DESC LIMIT 5", sid);
            for (Map<String, Object> b : bad) {
                Map<String, Object> f = new LinkedHashMap<>();
                f.put("id", b.get("id"));
                f.put("at", str(b.get("at")));
                f.put("error", str(b.get("err")));
                failures.add(f);
            }
            a.put("failures", failures);
            a.put("stuck", new ArrayList<>());

            if (runs == 0) {
                a.put("tone", "gray");
                a.put("statusText", "○ 还没跑过任务");
            } else if (kids == 0) {
                // 跑了却一个子任务都没派出 —— 这不是「灰」，这是红灯：
                // 意味着它在自己答题，编排层空转。
                a.put("tone", "red");
                a.put("statusText", "● 跑了 " + runs + " 次，一次都没派出子任务");
            } else {
                a.put("tone", "green");
                a.put("statusText", "● 运作中（累计派出 " + kids + " 个子任务）");
            }
        } catch (Exception e) {
            return broken(a, e);
        }
        return a;
    }

    private static int count(Object list) {
        return list instanceof List ? ((List) list).size() : 0;
    }

    private static Map<String, Object> mv(String label, Object value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("label", label);
        m.put("value", value == null ? "-" : String.valueOf(value));
        return m;
    }

    /** 内容创作 Agent：流水线是真源。这里额外做一件事 —— 找出「跑到一半卡住的」 */
    private Map<String, Object> contentAgent(Long sid) {
        Map<String, Object> a = agent("CONTENT", "内容创作 Agent", true, "lc_ai_content_pipeline");
        try {
            Map<String, Object> st = new LinkedHashMap<>();
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT status, COUNT(*) c FROM lc_ai_content_pipeline"
                            + " WHERE deleted = 0 AND store_id = ? GROUP BY status", sid);
            int total = 0;
            for (Map<String, Object> row : rows) {
                int c = ((Number) row.get("c")).intValue();
                st.put(String.valueOf(row.get("status")), c);
                total += c;
            }
            List<Map<String, Object>> metrics = new ArrayList<>();
            metrics.add(mv("任务总数", total));
            metrics.add(mv("生成中", st.getOrDefault("VIDEO_GENERATING", 0)));
            metrics.add(mv("待审核", st.getOrDefault("REVIEW", 0)));
            metrics.add(mv("已完成", st.getOrDefault("COMPLETED", 0)));
            metrics.add(mv("已发布", st.getOrDefault("PUBLISHED", 0)));
            a.put("metrics", metrics);

            // 卡住：状态停在「生成中」却好几个小时没动过。这类单子页面上永远转圈，没人知道。
            List<Map<String, Object>> stuckRows = jdbc.queryForList(
                    "SELECT id, LEFT(IFNULL(title,''),24) t, status, TIMESTAMPDIFF(HOUR, updated_at, NOW()) hrs,"
                            + " CHAR_LENGTH(IFNULL(step4_output,'')) s4len FROM lc_ai_content_pipeline"
                            + " WHERE deleted = 0 AND store_id = ? AND status IN ('VIDEO_GENERATING','GENERATING')"
                            + " AND updated_at < DATE_SUB(NOW(), INTERVAL 2 HOUR) ORDER BY updated_at ASC LIMIT 10", sid);
            List<Map<String, Object>> stuck = new ArrayList<>();
            for (Map<String, Object> row : stuckRows) {
                Map<String, Object> s = new LinkedHashMap<>();
                s.put("id", row.get("id"));
                s.put("title", str(row.get("t")));
                int hrs = row.get("hrs") == null ? 0 : ((Number) row.get("hrs")).intValue();
                s.put("hours", hrs);
                s.put("stuckText", hrs >= 24 ? (hrs / 24) + " 天" : hrs + " 小时");
                // step4 是视频脚本：缺脚本的视频永远生成不出来，要说清楚是卡在这一步
                int s4 = row.get("s4len") == null ? 0 : ((Number) row.get("s4len")).intValue();
                s.put("reason", s4 < 20 ? "视频脚本（第 4 步）残缺或为空，视频生成没有输入" : "视频正在生成，长时间未回写结果");
                stuck.add(s);
            }
            a.put("stuck", stuck);
            a.put("lastRunAt", jdbc.queryForObject(
                    "SELECT DATE_FORMAT(MAX(updated_at),'%Y-%m-%d %H:%i') FROM lc_ai_content_pipeline"
                            + " WHERE deleted = 0 AND store_id = ?", String.class, sid));
            a.put("tone", stuck.isEmpty() ? "green" : "red");
            a.put("statusText", stuck.isEmpty() ? "● 运作中" : "● 有卡住的任务");
        } catch (Exception e) {
            return broken(a, e);
        }
        return a;
    }

    /** 走 lc_agent_task 的三个数字员工：营销 / 运营官 / 会员关怀 */
    private Map<String, Object> taskAgent(String code, String label, Long sid) {
        Map<String, Object> a = agent(code, label, true, "lc_agent_task");
        try {
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT COUNT(*) total, SUM(status='COMPLETED') ok, SUM(status='FAILED') bad,"
                            + " MAX(DATE_FORMAT(IFNULL(completed_at, started_at),'%Y-%m-%d %H:%i')) lastAt,"
                            + " MAX(tokens_used) tokens FROM lc_agent_task WHERE agent_type = ? AND store_id = ?",
                    code, sid);
            int total = ((Number) row.get("total")).intValue();
            int ok = row.get("ok") == null ? 0 : ((Number) row.get("ok")).intValue();
            int bad = row.get("bad") == null ? 0 : ((Number) row.get("bad")).intValue();
            List<Map<String, Object>> metrics = new ArrayList<>();
            metrics.add(mv("累计任务", total));
            metrics.add(mv("成功", ok));
            metrics.add(mv("失败", bad));
            a.put("metrics", metrics);
            a.put("lastRunAt", str(row.get("lastAt")));

            List<Map<String, Object>> failures = new ArrayList<>();
            List<Map<String, Object>> badRows = jdbc.queryForList(
                    "SELECT id, LEFT(IFNULL(error_message,''),90) err,"
                            + " DATE_FORMAT(created_at,'%Y-%m-%d %H:%i') at FROM lc_agent_task"
                            + " WHERE agent_type = ? AND store_id = ? AND status = 'FAILED'"
                            + " ORDER BY id DESC LIMIT 5", code, sid);
            for (Map<String, Object> b : badRows) {
                Map<String, Object> f = new LinkedHashMap<>();
                f.put("id", b.get("id"));
                f.put("at", str(b.get("at")));
                f.put("error", str(b.get("err")));
                failures.add(f);
            }
            a.put("failures", failures);
            a.put("stuck", new ArrayList<>());
            if (total == 0) {
                a.put("tone", "gray");
                a.put("statusText", "○ 还没跑过任务");
            } else if (bad > 0) {
                a.put("tone", "red");
                a.put("statusText", "● 有 " + bad + " 次失败");
            } else {
                a.put("tone", "green");
                a.put("statusText", "● 运作中");
            }
        } catch (Exception e) {
            return broken(a, e);
        }
        return a;
    }

    /** GEO Agent：巡检批次 + 巡检结果是它的产出 */
    private Map<String, Object> geoAgent() {
        Map<String, Object> a = agent("GEO", "GEO Agent", true, "lc_geo_inspect_run");
        try {
            int runs = jdbc.queryForObject("SELECT COUNT(*) FROM lc_geo_inspect_run", Integer.class);
            int results = jdbc.queryForObject("SELECT COUNT(*) FROM lc_geo_inspect_result", Integer.class);
            int competitors = jdbc.queryForObject("SELECT COUNT(*) FROM lc_geo_competitor", Integer.class);
            int sources = jdbc.queryForObject("SELECT COUNT(*) FROM lc_geo_source", Integer.class);
            List<Map<String, Object>> metrics = new ArrayList<>();
            metrics.add(mv("巡检批次", runs));
            metrics.add(mv("巡检结果", results));
            metrics.add(mv("竞品名单", competitors));
            metrics.add(mv("信源", sources));
            a.put("metrics", metrics);
            a.put("lastRunAt", jdbc.queryForObject(
                    "SELECT DATE_FORMAT(MAX(created_at),'%Y-%m-%d %H:%i') FROM lc_geo_inspect_run", String.class));
            a.put("failures", new ArrayList<>());
            a.put("stuck", new ArrayList<>());
            a.put("tone", runs > 0 ? "green" : "gray");
            a.put("statusText", runs > 0 ? "● 运作中" : "○ 还没跑过巡检");
        } catch (Exception e) {
            return broken(a, e);
        }
        return a;
    }

    /**
     * 产出落在「草稿表」的三个岗位：开单 / 进销存 / 客服。
     *
     * 它们共同的特点：**不直接改真实单据**，只写 PENDING 草稿等店长审核。
     * 所以名册除了数产出，还要盯「草稿压了多久没审」——
     * 产出了但没人审，和没产出一样让客户等着，这笔账必须算进来。
     *
     * @param table 草稿表名（代码内固定常量，不接受外部输入，无注入风险）
     */
    private Map<String, Object> draftAgent(String code, String label, String table, Long sid) {
        Map<String, Object> a = agent(code, label, true, table);
        try {
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT COUNT(*) total, SUM(draft_status='PENDING') pending,"
                            + " SUM(draft_status='APPROVED') approved,"
                            + " TIMESTAMPDIFF(DAY, MIN(IF(draft_status='PENDING', created_at, NULL)), NOW()) oldestPending,"
                            + " MAX(DATE_FORMAT(created_at,'%Y-%m-%d %H:%i')) lastAt FROM " + table
                            + " WHERE store_id = ?", sid);
            int total = ((Number) row.get("total")).intValue();
            int pending = row.get("pending") == null ? 0 : ((Number) row.get("pending")).intValue();
            int approved = row.get("approved") == null ? 0 : ((Number) row.get("approved")).intValue();
            int oldest = row.get("oldestPending") == null ? 0 : ((Number) row.get("oldestPending")).intValue();

            // 累计任务也要报：只数草稿会让「跑了但本次没产出草稿」看起来像「没在干活」。
            // 实测 SERVICE 查完 8 单全是测试数据，判断无需处理、没出草稿 ——
            // 那是正确行为，不该被显示成没工作。
            int runs = 0;
            try {
                runs = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM lc_agent_task WHERE agent_type = ? AND store_id = ?",
                        Integer.class, code, sid);
            } catch (Exception ignore) {
                // 任务表查不到时不拖垮整张卡，只少一个数字
            }

            List<Map<String, Object>> metrics = new ArrayList<>();
            metrics.add(mv("累计任务", runs));
            metrics.add(mv("累计草稿", total));
            metrics.add(mv("待审核", pending));
            metrics.add(mv("已通过", approved));
            a.put("metrics", metrics);
            a.put("lastRunAt", str(row.get("lastAt")));
            a.put("failures", new ArrayList<>());

            // 积压超过 3 天要变红：草稿不审就永远不会生效，客户在等
            List<Map<String, Object>> stuck = new ArrayList<>();
            if (pending > 0 && oldest >= 3) {
                Map<String, Object> s = new LinkedHashMap<>();
                s.put("id", 0);
                s.put("title", "草稿未审核");
                s.put("hours", oldest * 24);
                s.put("stuckText", oldest + " 天");
                s.put("reason", pending + " 条草稿压着未审核，不审就不会生效");
                stuck.add(s);
            }
            a.put("stuck", stuck);

            if (total == 0 && runs == 0) {
                a.put("tone", "gray");
                a.put("statusText", "○ 还没跑过任务");
            } else if (!stuck.isEmpty()) {
                a.put("tone", "red");
                a.put("statusText", "● " + pending + " 条草稿压了 " + oldest + " 天未审");
            } else {
                a.put("tone", "green");
                a.put("statusText", "● 运作中");
            }
        } catch (Exception e) {
            return broken(a, e);
        }
        return a;
    }

    private static Map<String, Object> agent(String code, String label, boolean realized, String source) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("label", label);
        m.put("realized", realized);
        m.put("source", source == null ? "" : source);
        return m;
    }

    /**
     * 通道岗（微信营销 / QQ 营销）：不走 agentcore，远程桌面模拟人操作。
     * 真源：lc_wx_agent_account（platform 列区分 wechat / qq）+ lc_wx_send_task。
     * realized 判据与全局一致 —— 查得到自己的产出（绑过账号或有发送单）即 true。
     * 「有号但全不在线」是红灯不是灰灯：号掉线时一条也发不出去，这是业务事实。
     */
    private Map<String, Object> channelAgent(String code, String label, String platform, Long sid) {
        Map<String, Object> a = agent(code, label, false, "lc_wx_agent_account");
        try {
            Map<String, Object> acct = jdbc.queryForMap(
                    "SELECT COUNT(*) total, IFNULL(SUM(status = 'ONLINE'), 0) online,"
                            + " MAX(DATE_FORMAT(last_active_at, '%Y-%m-%d %H:%i')) lastActive"
                            + " FROM lc_wx_agent_account WHERE store_id = ? AND platform = ?", sid, platform);
            int total = ((Number) acct.get("total")).intValue();
            int online = ((Number) acct.get("online")).intValue();

            Map<String, Object> task = jdbc.queryForMap(
                    "SELECT COUNT(*) total, IFNULL(SUM(t.status = 'DONE'), 0) done,"
                            + " IFNULL(SUM(t.status = 'PROCESSING'), 0) run,"
                            + " MAX(DATE_FORMAT(t.updated_at, '%Y-%m-%d %H:%i')) lastAt"
                            + " FROM lc_wx_send_task t JOIN lc_wx_agent_account acc ON acc.id = t.account_id"
                            + " WHERE t.store_id = ? AND acc.platform = ?", sid, platform);
            int tTotal = ((Number) task.get("total")).intValue();
            int tDone = ((Number) task.get("done")).intValue();
            int tRun = ((Number) task.get("run")).intValue();

            List<Map<String, Object>> metrics = new ArrayList<>();
            metrics.add(mv("绑定账号", total));
            metrics.add(mv("在线账号", online));
            metrics.add(mv("群发单", tTotal));
            metrics.add(mv("已发送", tDone));
            a.put("metrics", metrics);

            // lastRunAt 优先看发送单，没有发送单再看账号活跃
            String lastAt = str(task.get("lastAt"));
            a.put("lastRunAt", lastAt.isEmpty() ? str(acct.get("lastActive")) : lastAt);

            if (total == 0) {
                a.put("tone", "gray");
                a.put("statusText", "○ 未绑定账号");
            } else if (online == 0) {
                // 号全掉线/待扫码 —— 发送通道是断的，必须红灯亮出来
                a.put("tone", "red");
                a.put("statusText", "● " + total + " 个号全不在线（待扫码/掉线），一条也发不出去");
            } else {
                a.put("realized", true);
                a.put("tone", "green");
                a.put("statusText", "● 运作中（在线 " + online + "/" + total + "，累计已发 " + tDone + " 单）");
            }
            if (tRun > 0) {
                a.put("busy", true);
                a.put("busyCount", tRun);
            }
        } catch (Exception e) {
            return broken(a, e);
        }
        return a;
    }

    /** 查询本身出错时：宁可显示「查不到」也不要退回写死的「运作中」 */
    private Map<String, Object> broken(Map<String, Object> a, Exception e) {
        log.warn("[数字员工名册] 统计 {} 失败: {}", a.get("code"), e.getMessage());
        a.put("realized", false);
        a.put("tone", "gray");
        a.put("statusText", "○ 状态未知");
        a.put("note", "读取运行数据失败：" + e.getMessage());
        a.put("metrics", new ArrayList<>());
        a.put("failures", new ArrayList<>());
        a.put("stuck", new ArrayList<>());
        return a;
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }
}
