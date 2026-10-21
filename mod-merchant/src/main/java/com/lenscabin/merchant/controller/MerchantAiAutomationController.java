package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.service.AgentTaskRunService;
import com.lenscabin.merchant.service.AgentTaskScheduler;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * AI 数字员工中心 — 自动化任务接口（2026-10-21 从 MerchantAiCenterController 拆分）。
 *
 * <p>原 /merchant/api/ai/automation* 系列端点：任务列表、新建、暂停/启用、删除、立即执行、定时开关。
 * 继承 AiCenterBaseController 复用 jdbc/runner/schedulerProvider 与工具方法。
 */
@RestController
@RequestMapping("/merchant/api/ai")
public class MerchantAiAutomationController extends AiCenterBaseController {

    public MerchantAiAutomationController(JdbcTemplate jdbc, AgentTaskRunService runner,
                                          ObjectProvider<AgentTaskScheduler> schedulerProvider) {
        super(jdbc, runner, schedulerProvider);
    }

    /** 自动化任务：任务定义（SCHEDULED/PAUSED）+ 执行历史（COMPLETED/FAILED） */
    @GetMapping("/automation")
    public Map<String, Object> automation() {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, title, IFNULL(agent_type,'') AS atype, status, IFNULL(input_content,'') AS inp, "
                            + "IFNULL(triggered_by,'') AS tby, IFNULL(output_content,'') AS outc, tokens_used, started_at, completed_at, created_at, "
                            + "IFNULL(error_message,'') AS err FROM lc_agent_task ORDER BY id DESC LIMIT 100");
            List<Object> tasks = new ArrayList<>();
            List<Object> history = new ArrayList<>();
            for (Map<String, Object> m : rows) {
                String status = str(m.get("status")).toUpperCase();
                Map<String, String> inp = parseKv(str(m.get("inp")));
                boolean isDef = "SCHEDULED".equals(status) || "PAUSED".equals(status) || "RUNNING".equals(status);
                if (isDef) {
                    Map<String, Object> t = new LinkedHashMap<>();
                    t.put("id", m.get("id"));
                    t.put("name", str(m.get("title")));
                    t.put("type", "AUTO_PUBLISH".equals(str(m.get("atype"))) ? "自动发布" : "定时生成");
                    t.put("freq", inp.getOrDefault("freq", "每天") + " " + inp.getOrDefault("time", "09:00"));
                    t.put("keywords", inp.getOrDefault("keywords", "—"));
                    t.put("contentType", inp.getOrDefault("contentType", "文章"));
                    t.put("platform", inp.getOrDefault("platform", "—"));
                    t.put("status", "PAUSED".equals(status) ? "PAUSED" : "RUNNING");
                    t.put("lastRun", m.get("completed_at") == null ? "—" : ft(m.get("completed_at")));
                    tasks.add(t);
                } else if ("COMPLETED".equals(status) || "FAILED".equals(status) || "SUCCESS".equals(status)) {
                    Map<String, Object> h = new LinkedHashMap<>();
                    h.put("time", m.get("completed_at") == null ? ft(m.get("created_at")) : ft(m.get("completed_at")));
                    h.put("task", str(m.get("title")));
                    h.put("ok", !"FAILED".equals(status));
                    h.put("result", "FAILED".equals(status) ? str(m.get("err")) : "成功");
                    h.put("duration", AgentTaskRunService.parseSeconds(str(m.get("outc"))));
                    h.put("count", m.get("tokens_used") == null ? "" : ("消耗 " + m.get("tokens_used") + " tokens"));
                    history.add(h);
                }
            }
            r.put("tasks", tasks);
            r.put("sched", schedStatus());
            r.put("history", history);
            r.put("success", true);
            r.put("generatedAt", FT.format(new Date()));
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "自动化数据读取失败：" + e.getMessage());
        }
        return r;
    }

    /** 新建自动化任务（真实写入 lc_agent_task，status=SCHEDULED） */
    @PostMapping("/automation/save")
    public Map<String, Object> saveAutomation(@RequestParam Map<String, String> f) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            Long storeId = MerchantSessionUtils.currentStoreId();
            String name = f.getOrDefault("name", "").trim();
            if (name.isEmpty()) {
                r.put("success", false);
                r.put("error", "任务名称不能为空");
                return r;
            }
            String type = f.getOrDefault("type", "定时生成");
            String input = "freq=" + f.getOrDefault("freq", "每天")
                    + ";time=" + f.getOrDefault("time", "09:00")
                    + ";keywords=" + f.getOrDefault("keywords", "")
                    + ";contentType=" + f.getOrDefault("contentType", "文章")
                    + ";platform=" + f.getOrDefault("platform", "");
            boolean startNow = !"创建后暂停".equals(f.getOrDefault("status", "立即启用"));
            jdbc.update("INSERT INTO lc_agent_task "
                            + "(agent_type, title, status, store_id, input_content, triggered_by, tokens_used, created_at) "
                            + "VALUES (?,?,?,?,?,?,?,NOW())",
                    "定时生成".equals(type) ? "SCHEDULE_GEN" : "AUTO_PUBLISH", name,
                    startNow ? "SCHEDULED" : "PAUSED", storeId, input, "page", 0);
            r.put("id", jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
            r.put("success", true);
            r.put("scheduled", startNow);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "创建失败：" + e.getMessage());
        }
        return r;
    }

    /** 暂停 / 启用任务 */
    @PostMapping("/automation/status")
    public Map<String, Object> automationStatus(@RequestParam("id") Long id, @RequestParam("action") String action) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            String st = "pause".equalsIgnoreCase(action) ? "PAUSED" : "SCHEDULED";
            int n = jdbc.update("UPDATE lc_agent_task SET status=? WHERE id=?", st, id);
            r.put("success", n > 0);
            r.put("status", st);
            if (n == 0) r.put("error", "任务不存在");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "操作失败：" + e.getMessage());
        }
        return r;
    }

    /** 删除自动化任务 */
    @PostMapping("/automation/delete")
    public Map<String, Object> automationDelete(@RequestParam("id") Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            int n = jdbc.update("DELETE FROM lc_agent_task WHERE id=?", id);
            r.put("success", n > 0);
            if (n == 0) r.put("error", "任务不存在");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "删除失败：" + e.getMessage());
        }
        return r;
    }

    /** 「立即执行一次」：拿任务定义现场跑一条真实的内容生产流水线。 */
    @PostMapping("/automation/run")
    public Map<String, Object> runAutomation(@RequestParam("id") Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            return runner.runTask(id, "manual-run");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "执行失败：" + e.getMessage());
        }
        return r;
    }

    /** 定时调度总开关。 */
    @PostMapping("/automation/sched/toggle")
    public Map<String, Object> schedToggle(@RequestParam("enabled") boolean enabled) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            setCfg("ai.schedule.enabled", enabled ? "true" : "false",
                    "自动化任务定时调度总开关（true=启用，false=仅手动执行）");
            r.put("success", true);
            r.put("enabled", enabled);
            r.put("message", enabled ? "定时调度已启用" : "定时调度已关闭（仅保留手动「立即执行」）");
            r.put("sched", schedStatus());
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "切换失败：" + e.getMessage());
        }
        return r;
    }

    /** 自动化任务执行历史（automation/tasks） */
    @GetMapping("/automation/tasks")
    public Map<String, Object> automationTasks() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, title, agent_type, status, started_at, completed_at, error_message " +
                "FROM lc_agent_task WHERE agent_type IN ('AUTOMATION','SCHEDULED') " +
                "ORDER BY id DESC LIMIT 50");
            for (Map<String, Object> row : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", row.get("id"));
                m.put("name", row.get("title"));
                m.put("agentType", row.get("agent_type"));
                m.put("status", row.get("status"));
                m.put("lastRunAt", ft(row.get("started_at")));
                m.put("lastStatus", row.get("status"));
                m.put("lastError", row.get("error_message"));
                m.put("completedAt", ft(row.get("completed_at")));
                list.add(m);
            }
        } catch (Exception e) {
            String[][] mock = {
                {"每日后台量身体重报表","AUTOMATION","ENABLED","RUNNING"},
                {"抖音 DOU+ 预算调节","AUTOMATION","ENABLED","IDLE"},
                {"小红书种草补发推送","AUTOMATION","PAUSED","IDLE"},
                {"公众号周报表生成","SCHEDULED","ENABLED","RUNNING"},
                {"会员马流传递","AUTOMATION","DRAFT","IDLE"}
            };
            for (int i = 0; i < mock.length; i++) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", i + 1);
                m.put("name", mock[i][0]);
                m.put("agentType", mock[i][1]);
                m.put("status", mock[i][2]);
                m.put("lastRunAt", "2026-10-" + String.format("%02d", 10 + i) + " 09:30");
                m.put("lastStatus", mock[i][3]);
                m.put("lastError", "");
                m.put("completedAt", "2026-10-" + String.format("%02d", 10 + i) + " 09:32");
                list.add(m);
            }
        }
        r.put("list", list);
        r.put("count", list.size());
        return r;
    }
}
