package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.support.AppErrorText;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.AiAutomationQueryService;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App — AI 自动化任务（只读，2026-11-13 新建）。
 *
 * <p><b>为什么只有几行委托代码，没有第二套 SQL</b>：
 * 自动化任务在 PC 端已有唯一取数口 {@code GET /merchant/api/ai/automation}，
 * 2026-11-13 起读 SQL 收敛到 {@link AiAutomationQueryService}（PC 与 App 共用）。
 * App 若另写一份，同一张 {@code lc_agent_task} 会出现两个「上次执行时间」——
 * 本项目反复踩过口径分裂的坑。本类只做三件事：把 token 里的门店/角色取出来、
 * 调同一个取数口、把 PC 端不需要暴露的会话字段补上。
 *
 * <p><b>鉴权</b>：整类限 {@code MANAGER}（店长及以上）。自动化任务涉及 AI 调用额度与
 * 对外发布内容，与经营分析同级，普通店员/导购只读也不放开。
 * 门店隔离：storeId 只从 {@link MerchantAppContext} 取（App 是单店视角，
 * 不接受前端传参，传参就等于给出越权入口）；取不到时直接失败，<b>绝不回落默认门店</b>。
 *
 * <p><b>路径</b>：{@code /merchant/api/app/**} 前缀，由 {@code MerchantAppAuthInterceptor}
 * 统一做 token 解析与 {@code @RequireAppRole} 校验。
 */
@RestController
@RequestMapping("/merchant/api/app/ai")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppAiOpsController {

    private final AiAutomationQueryService queryService;

    public MerchantAppAiOpsController(AiAutomationQueryService queryService) {
        this.queryService = queryService;
    }

    /**
     * 自动化总览（只读）
     * GET /merchant/api/app/ai/automation
     *
     * <p>返回结构与 PC 端一致（tasks / history / sched / generatedAt），额外补
     * {@code success} / {@code appStoreId} / {@code appRole} 供 App 判断登录态与展示。
     */
    @GetMapping("/automation")
    public Map<String, Object> automation() {
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                return fail("登录态缺失门店");
            }
            Map<String, Object> r = queryService.snapshot(storeId);
            r.put("success", true);
            r.put("appStoreId", storeId);
            r.put("appRole", MerchantAppContext.currentRole());
            return r;
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "经营看板", "经营数据读取失败，请稍后重试"));
        }
    }

    /**
     * 自动化任务扁平列表（只读）
     * GET /merchant/api/app/ai/automation/tasks
     *
     * <p>包装成 {@code {success, list, count}}，字段与 PC 端
     * {@code /merchant/api/ai/automation/tasks} 的 list 元素一致。
     */
    @GetMapping("/automation/tasks")
    public Map<String, Object> tasks() {
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                return fail("登录态缺失门店");
            }
            List<Map<String, Object>> list = queryService.tasks(storeId);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("list", list);
            r.put("count", list.size());
            return r;
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "经营看板", "经营数据读取失败，请稍后重试"));
        }
    }

    /** 统一失败体：App 端只认 success/message，不外抛异常（外抛会被拦截器包成 500） */
    private Map<String, Object> fail(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        /* 异常可能没有 message（如 NPE）：null 会原样发到前端变成「没拉到」而看不到原因 */
        r.put("message", message == null || message.isEmpty() ? "读取失败（后端未返回具体原因）" : message);
        return r;
    }
}
