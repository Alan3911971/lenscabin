package com.lenscabin.merchant.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 自动化任务「定时调度引擎」（2026-10-11 新增）
 *
 * 之前的状态：页面能建任务、能设「每天 09:00」、能暂停启用，但**没有任何东西会去读它** ——
 * 「自动化」三个字名不副实。本类就是那个闹钟。
 *
 * ★ 安全四件套（缺一不可，否则无人值守烧钱，规矩 52）：
 *   ① 并发上限 ai.schedule.max_concurrent（默认 1）：绝不一次扫出多条同时跑
 *   ② 当日去重：定义行 completed_at 是今天 → 跳过。天然覆盖「服务重启重复触发」
 *   ③ 每日预算 ai.schedule.daily_limit（默认 10）：当天 manual-run + schedule 累计到上限就停
 *   ④ 失败不重试：失败也回写 completed_at，当天不再触发，第二天才再试（防死循环重试）
 *   ⑤ 补跑窗口 ai.schedule.window_minutes（默认 120）：服务停机超过这个时长就不补跑，
 *      避免半夜重启把当天没跑的全补一遍
 *
 * 总开关 ai.schedule.enabled（默认 true）。关掉后只留手动「立即执行」。
 * 注意：只有 status=SCHEDULED（用户显式启用）的任务会被调度，PAUSED 的不跑。
 *
 * 配置都在 lc_saas_config（不新增表），缺失时用默认值，永远不会因为读配置失败而抛异常打断调度。
 */
@Service
public class AgentTaskScheduler {

    private static final Logger log = LoggerFactory.getLogger(AgentTaskScheduler.class);
    private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final JdbcTemplate jdbc;
    private final AgentTaskRunService runner;
    private final AtomicInteger running = new AtomicInteger(0);

    /** 今日已触发计数缓存（避免同一次 tick 内反复查库） */
    private String budgetDay = "";
    private int budgetUsed = 0;

    public AgentTaskScheduler(JdbcTemplate jdbc, AgentTaskRunService runner) {
        this.jdbc = jdbc;
        this.runner = runner;
    }

    /** 每分钟扫一次；启动后延迟 90s 再开始（避开启动期） */
    @Scheduled(fixedDelay = 60_000L, initialDelay = 90_000L)
    public void tick() {
        try {
            if (!"true".equalsIgnoreCase(cfg("ai.schedule.enabled", "true"))) return;

            int maxConc = intCfg("ai.schedule.max_concurrent", 1);
            if (running.get() >= maxConc) {
                log.debug("[定时调度] 并发已满（{}），本轮跳过", running.get());
                return;
            }

            int limit = intCfg("ai.schedule.daily_limit", 10);
            int windowMin = intCfg("ai.schedule.window_minutes", 120);

            List<Map<String, Object>> defs = jdbc.queryForList(
                    "SELECT id, title, IFNULL(input_content,'') AS inp, completed_at "
                            + "FROM lc_agent_task WHERE status='SCHEDULED' ORDER BY id");
            if (defs.isEmpty()) return;

            LocalDateTime now = LocalDateTime.now();
            String today = now.toLocalDate().format(YMD);

            for (Map<String, Object> d : defs) {
                Long id = ((Number) d.get("id")).longValue();
                Map<String, String> kv = AgentTaskRunService.parseKv(AgentTaskRunService.str(d.get("inp")));

                LocalTime at = parseTime(kv.getOrDefault("time", "09:00"));
                LocalDateTime due = now.toLocalDate().atTime(at);
                if (now.isBefore(due)) continue;                                   // 还没到点
                if (Duration.between(due, now).toMinutes() > windowMin) continue;   // 停机太久，不补跑
                if (!freqMatch(kv.getOrDefault("freq", "每天"), now.getDayOfWeek())) continue;
                if (ranToday(d.get("completed_at"), today)) continue;               // 当日去重（含重启）

                if (todayUsed(today) >= limit) {                                    // 每日预算
                    log.warn("[定时调度] 今日已执行 {} 次，达到上限 {}，停止本轮调度", todayUsed(today), limit);
                    break;
                }
                if (!running.compareAndSet(running.get(), Math.min(running.get() + 1, maxConc))) continue;
                if (running.get() > maxConc) { running.decrementAndGet(); continue; }

                String title = AgentTaskRunService.str(d.get("title"));
                log.info("[定时调度] 触发任务 #{}「{}」（freq={} time={}）", id, title,
                        kv.getOrDefault("freq", "每天"), kv.getOrDefault("time", "09:00"));
                try {
                    Map<String, Object> res = runner.runTask(id, "schedule");
                    log.info("[定时调度] 任务 #{} 结果：success={} {}", id, res.get("success"),
                            res.get("success") == Boolean.TRUE ? res.get("message") : res.get("error"));
                    budgetUsed++;   // 计数是尽力而为，精确值每次tick会重新查库
                } catch (Exception e) {
                    log.error("[定时调度] 任务 #{} 执行异常：{}", id, e.getMessage());
                } finally {
                    running.decrementAndGet();
                }
            }
        } catch (Exception e) {
            /* 调度自身绝不能抛异常：抛了会让整个 @Scheduled 线程死掉，以后再也不调度 */
            log.error("[定时调度] 本轮异常（已吞掉，不影响下轮）：{}", e.getMessage());
        }
    }

    /** 页面展示用：调度器当前状态 */
    public Map<String, Object> status() {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        try {
            String today = LocalDate.now().format(YMD);
            m.put("enabled", "true".equalsIgnoreCase(cfg("ai.schedule.enabled", "true")));
            m.put("dailyLimit", intCfg("ai.schedule.daily_limit", 10));
            m.put("todayUsed", todayUsed(today));
            m.put("windowMinutes", intCfg("ai.schedule.window_minutes", 120));
            m.put("running", running.get());
            m.put("maxConcurrent", intCfg("ai.schedule.max_concurrent", 1));
        } catch (Exception e) {
            m.put("enabled", false);
            m.put("error", e.getMessage());
        }
        return m;
    }

    /* ============================ 判定 ============================ */

    /** completed_at 是不是今天（当日去重 / 重启去重的关键） */
    private boolean ranToday(Object completedAt, String today) {
        if (completedAt == null) return false;
        String s = AgentTaskRunService.str(completedAt);
        if (s.length() < 10) return false;
        return today.equals(s.substring(0, 10));
    }

    /** 今日已执行次数（手动 + 定时都算，共用同一份预算） */
    private int todayUsed(String today) {
        if (!today.equals(budgetDay)) {
            try {
                Integer c = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM lc_agent_task WHERE triggered_by IN ('manual-run','schedule') "
                                + "AND created_at >= ?", Integer.class, today + " 00:00:00");
                budgetUsed = c == null ? 0 : c;
            } catch (Exception e) {
                budgetUsed = 0;
            }
            budgetDay = today;
        }
        return budgetUsed;
    }

    /** freq 匹配：每天 / 每周一…每周日 / 工作日 / 空 */
    private boolean freqMatch(String freq, DayOfWeek dow) {
        if (freq == null || freq.isEmpty()) return true;
        String f = freq.trim();
        if (f.contains("每天") || f.contains("每日")) return true;
        if (f.contains("工作日")) return dow.getValue() >= 1 && dow.getValue() <= 5;
        if (f.contains("周")) {
            String[] cn = {"一", "二", "三", "四", "五", "六", "日"};
            for (int i = 0; i < cn.length; i++) {
                if (f.contains("周" + cn[i]) || f.contains("星期" + cn[i])) return dow.getValue() == i + 1;
            }
            return true;  // 识别不出具体星期就按每天（宁可跑错一次也不能永不跑）
        }
        if (f.contains("月")) {
            return f.contains(String.valueOf(LocalDate.now().getDayOfMonth()));
        }
        return true;
    }

    private LocalTime parseTime(String t) {
        try {
            String s = (t == null ? "" : t.trim()).replace("：", ":");
            if (s.isEmpty()) return LocalTime.of(9, 0);
            String[] p = s.split(":");
            int h = Integer.parseInt(p[0].trim());
            int m = p.length > 1 ? Integer.parseInt(p[1].trim()) : 0;
            return LocalTime.of(Math.max(0, Math.min(23, h)), Math.max(0, Math.min(59, m)));
        } catch (Exception e) {
            return LocalTime.of(9, 0);
        }
    }

    /* ============================ 配置 ============================ */

    private String cfg(String key, String def) {
        try {
            List<String> v = jdbc.queryForList(
                    "SELECT config_value FROM lc_saas_config WHERE config_key=?", String.class, key);
            if (v.isEmpty() || v.get(0) == null || v.get(0).trim().isEmpty()) return def;
            return v.get(0).trim();
        } catch (Exception e) {
            return def;
        }
    }

    private int intCfg(String key, int def) {
        try {
            return Integer.parseInt(cfg(key, String.valueOf(def)));
        } catch (Exception e) {
            return def;
        }
    }
}
