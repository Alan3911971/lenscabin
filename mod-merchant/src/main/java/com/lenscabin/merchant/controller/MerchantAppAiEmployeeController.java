package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.support.AppErrorText;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.DigitalEmployeeRosterService;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 店员端 App — 数字员工名册（只读，2026-11-13 新建）。
 *
 * <p><b>数据口径</b>：与 PC 端 {@code MerchantDigitalEmployeeController#roster}
 * 完全同一份 —— {@link DigitalEmployeeRosterService}（逻辑自 PC 控制器逐字
 * 搬出，PC 委托同一 service）。App 不复制口径，避免两边各查各的。
 *
 * <p><b>为什么只读</b>：App 是店长在店里看「谁真在干活」的面板，下达任务、
 * 轮询结果仍只在 PC 工作台（那边有完整轨迹渲染与待确认动作交互），
 * App 侧不重复实现、也不放开写入口。
 *
 * <p><b>鉴权</b>：整类限 {@code MANAGER}（店长及以上）。名册含失败原因、
 * 草稿积压等经营数据，普通店员/导购不放开。
 * 门店隔离：storeId 只从 {@link MerchantAppContext} 取（App 是单店视角，
 * 不接受前端传参）；取不到 storeId 直接失败，<b>绝不回落默认门店</b>
 * （PC 侧 session 取不到会回落默认门店 ID，那是既有口径，App 不沿用也不复制）。
 *
 * <p><b>路径</b>：{@code /merchant/api/app/**} 前缀，由
 * {@code MerchantAppAuthInterceptor} 统一做 token 解析与
 * {@code @RequireAppRole} 校验。
 */
@RestController
@RequestMapping("/merchant/api/app/ai")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppAiEmployeeController {

    private final DigitalEmployeeRosterService rosterService;

    public MerchantAppAiEmployeeController(DigitalEmployeeRosterService rosterService) {
        this.rosterService = rosterService;
    }

    /**
     * 数字员工名册（只读）
     * GET /merchant/api/app/ai/roster
     *
     * <p>返回 {@code {success, agents, realizedCount, pendingCount, failedCount,
     * stuckCount, busyCount, appStoreId}}，键名与 PC 端 roster 完全一致
     * （同一 service 产出），前端可复用同一套卡片渲染口径。
     */
    @GetMapping("/roster")
    public Map<String, Object> roster() {
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                return fail("登录态缺失门店");
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.putAll(rosterService.roster(storeId));
            r.put("success", true);
            r.put("appStoreId", storeId);
            return r;
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "数字员工名册", "数字员工名册读取失败，请稍后重试"));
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
