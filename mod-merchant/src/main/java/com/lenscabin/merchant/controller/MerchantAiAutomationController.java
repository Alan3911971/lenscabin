package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.service.AgentTaskRunService;
import com.lenscabin.merchant.service.AgentTaskScheduler;
import com.lenscabin.merchant.service.AiAutomationQueryService;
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

    /** 2026-11-13：读 SQL 收敛到唯一取数口（PC 与 App 共用，全部带 store_id 过滤） */
    private final AiAutomationQueryService queryService;

    public MerchantAiAutomationController(JdbcTemplate jdbc, AgentTaskRunService runner,
                                          ObjectProvider<AgentTaskScheduler> schedulerProvider,
                                          AiAutomationQueryService queryService) {
        super(jdbc, runner, schedulerProvider);
        this.queryService = queryService;
    }

    /** 自动化任务：任务定义（SCHEDULED/PAUSED）+ 执行历史（COMPLETED/FAILED） */
    @GetMapping("/automation")
    public Map<String, Object> automation() {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            /* 厂商管理员登录时 session storeId 实际等于 factoryId（MerchantAuthController:139），
               身份只能看 session 角色；storeId/factoryId 都取不到才拒绝，且绝不查全表 */
            Long storeId = MerchantSessionUtils.currentStoreId();
            Long factoryId = MerchantSessionUtils.currentFactoryId();
            String role = MerchantSessionUtils.currentRole();
            if (storeId == null && factoryId == null) {
                r.put("success", false);
                /* PC 页读 j.error、App 读 message：两个键都给，别让用户看到「接口异常」而不是真实原因 */
                r.put("error", "未取到门店/商家归属");
                r.put("message", "未取到门店/商家归属");
                return r;
            }
            r.putAll(queryService.snapshot(storeId, factoryId, role));
            r.put("success", true);
            return r;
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
            String role = MerchantSessionUtils.currentRole();
            String name = f.getOrDefault("name", "").trim();
            if (name.isEmpty()) {
                r.put("success", false);
                r.put("error", "任务名称不能为空");
                return r;
            }
            /* 任务必须落到具体门店：厂商管理员身份下 session storeId 是 factoryId（不是门店），
               会展开成整厂商门店集合；集合不唯一时就没人能承接这条任务。绝不猜一个门店插进去
               —— 猜错的代价是把 A 店的任务写进 B 店，且原实现会把 store_id 写成 factoryId 造成孤儿数据。 */
            List<Long> scope = queryService.scopeStores(storeId, factoryId, role);
            Long targetStoreId;
            if (scope.size() == 1) {
                targetStoreId = scope.get(0);
            } else {
                /* 多店账号：允许调用方显式指定 storeId（必须落在自己可见范围内），否则拒绝并说明原因 */
                String pick = f.getOrDefault("storeId", "").trim();
                Long pickId = null;
                if (!pick.isEmpty()) {
                    try {
                        pickId = Long.valueOf(pick);
                    } catch (NumberFormatException ignore) {
                        pickId = null;
                    }
                }
                if (pickId == null || !scope.contains(pickId)) {
                    r.put("success", false);
                    r.put("error", "当前账号管理 " + scope.size() + " 家门店，任务必须指定具体门店"
                            + "（本账号不是门店账号，无法自动归属）；请用门店账号创建，或指定 storeId");
                    return r;
                }
                targetStoreId = pickId;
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
                    startNow ? "SCHEDULED" : "PAUSED", targetStoreId, input, "page", 0);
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
            Long storeId = MerchantSessionUtils.currentStoreId();
            List<Long> scope = queryService.scopeStores(storeId, factoryId, MerchantSessionUtils.currentRole());
            String st = "pause".equalsIgnoreCase(action) ? "PAUSED" : "SCHEDULED";
            List<Object> args = new ArrayList<>();
            args.add(st);
            args.add(id);
            args.addAll(scope);
            int n = jdbc.update("UPDATE lc_agent_task SET status=? WHERE id=? AND store_id IN ("
                    + placeholders(scope.size()) + ")", args.toArray());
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
            Long storeId = MerchantSessionUtils.currentStoreId();
            List<Long> scope = queryService.scopeStores(storeId, factoryId, MerchantSessionUtils.currentRole());
            List<Object> args = new ArrayList<>();
            args.add(id);
            args.addAll(scope);
            int n = jdbc.update("DELETE FROM lc_agent_task WHERE id=? AND store_id IN ("
                    + placeholders(scope.size()) + ")", args.toArray());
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
            Long storeId = MerchantSessionUtils.currentStoreId();
            List<Long> scope = queryService.scopeStores(storeId, factoryId, MerchantSessionUtils.currentRole());
            /* 执行前先按「id + 允许的门店集合」确认归属：runner.runTask 只按 id 取定义，不校验门店 */
            List<Object> args = new ArrayList<>();
            args.add(id);
            args.addAll(scope);
            Integer owned = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_agent_task WHERE id=? AND store_id IN ("
                            + placeholders(scope.size()) + ")", Integer.class, args.toArray());
            if (owned == null || owned == 0) {
                r.put("success", false);
                r.put("error", "任务不存在");
                return r;
            }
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
        List<Map<String, Object>> list;
        try {
            Long storeId = MerchantSessionUtils.currentStoreId();
            Long factoryId = MerchantSessionUtils.currentFactoryId();
            /* 同 automation()：身份看 session 角色（厂商管理员 storeId 实为 factoryId） */
            if (storeId == null && factoryId == null) {
                r.put("ok", false);
                r.put("error", "未取到门店/商家归属");
                r.put("list", new ArrayList<>());
                r.put("count", 0);
                return r;
            }
            list = queryService.tasks(storeId, factoryId, MerchantSessionUtils.currentRole());
        } catch (Exception e) {
            /* 2026-11-02：原来这里失败会吐 5 条编出来的任务（每日后台量身体重报表等）当真实任务列表，
               页面看起来「有任务在跑」其实是假的。现在只报错、列表为空。 */
            r.put("ok", false);
            r.put("error", e.getMessage());
            list = new ArrayList<>();
        }
        r.put("list", list);
        r.put("count", list.size());
        return r;
    }

    /** 生成 n 个逗号分隔的「?」占位符；门店 id 只走参数绑定，绝不拼进 SQL */
    private static String placeholders(int n) {
        return String.join(",", Collections.nCopies(n, "?"));
    }
}
