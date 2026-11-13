package com.lenscabin.merchant.config;

import java.util.Set;

/**
 * 商家后台 — 员工角色白名单（2026-11-13 QA 返工新增）。
 *
 * <p><b>为什么必须有这套白名单</b>：身份判定已完全信任 session 的 {@code merchantRole}
 * （resolvePcStore 一族——厂商管理员 session storeId 是被写成 factoryId 的假门店，
 * 身份只有角色说得准）。凡是 <b>role 来自请求参数</b> 的员工写入口，若不设白名单，
 * 就等于给入口开了「自造 FACTORY_ADMIN」的口子：特权角色一旦落库，
 * 登录后即被当作厂商管理员信任，绕过全部门店归属校验。
 *
 * <p><b>共用约定</b>：以下入口的 role 一律以此常量为闸，<b>改这里，别改调用点</b>：
 * <ul>
 *   <li>{@code MerchantAiMemberController#memberSave}（/merchant/api/ai/member/save）</li>
 *   <li>{@code MerchantStaffController#update}（/merchant/staff/update/{id}）</li>
 *   <li>{@code MerchantStaffController#save}（/merchant/staff/save，role 经 @ModelAttribute 绑定）</li>
 *   <li>{@code MerchantStoreStaffController#saveStoreStaff}（/merchant/stores/{id}/staff/save）</li>
 * </ul>
 * 白名单是<b>下限</b>不是替换：调用点可以叠加更严的约束
 * （如 MerchantStoreStaffController 的「非 FACTORY_ADMIN 不可传 MANAGER」），
 * 但任何入口都不许接受白名单之外的角色（含 FACTORY_ADMIN/ADMIN/OWNER 等特权角色）。
 */
public final class MerchantRoles {

    private MerchantRoles() {
    }

    /** 门店员工角色白名单：只允许普通门店员工角色，特权角色一律由更高权限体系授予，不经业务入口自造 */
    public static final Set<String> STORE_ROLES =
            Set.of("MANAGER", "STORE_ADMIN", "GUIDE", "OPTICIAN", "STAFF");
}
