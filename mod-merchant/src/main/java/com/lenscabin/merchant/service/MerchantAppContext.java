package com.lenscabin.merchant.service;

import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.StoreStaffRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 店员端 App 请求上下文（2026-10-17 新建）
 *
 * <p>App 走 token 而不是 session，所以「当前登录人是谁」要从 token 里解出来，
 * 不能用 {@code MerchantSessionUtils}（那个读 session）。
 *
 * <p>用 ThreadLocal 存当前请求的店员信息，Controller 里直接取，
 * 避免每个方法都手动传一遍 staffId/storeId。
 */
@Service
public class MerchantAppContext {

    private final MerchantAppTokenService tokenService;
    private final StoreStaffRepository staffRepo;

    private static final ThreadLocal<Ctx> CTX = new ThreadLocal<>();

    public MerchantAppContext(MerchantAppTokenService tokenService, StoreStaffRepository staffRepo) {
        this.tokenService = tokenService;
        this.staffRepo = staffRepo;
    }

    /** 当前请求的店员上下文 */
    public static class Ctx {
        public Long staffId;
        public Long storeId;
        public String role;
        public Long guideProfileId;
        public String realName;
    }

    /** 由拦截器调用：解析 token 并写入上下文 */
    public void bind(HttpServletRequest request) {
        String token = tokenService.extract(request);
        Map<String, Object> info = tokenService.verify(token);
        if (info == null) {
            CTX.remove();
            return;
        }
        Ctx c = new Ctx();
        c.staffId = asLong(info.get("sid"));
        c.storeId = asLong(info.get("storeId"));
        c.role = info.get("role") == null ? null : info.get("role").toString();
        c.guideProfileId = asLong(info.get("gp"));
        StoreStaff st = c.staffId == null ? null : staffRepo.findById(c.staffId).orElse(null);
        if (st != null) c.realName = st.getRealName();
        CTX.set(c);
    }

    public static void clear() {
        CTX.remove();
    }

    /** 取当前店员 ID；未登录返回 null */
    public static Long currentStaffId() {
        Ctx c = CTX.get();
        return c == null ? null : c.staffId;
    }

    /** 取当前门店 ID；未登录返回 null */
    public static Long currentStoreId() {
        Ctx c = CTX.get();
        return c == null ? null : c.storeId;
    }

    /** 取当前角色；未登录返回 null */
    public static String currentRole() {
        Ctx c = CTX.get();
        return c == null ? null : c.role;
    }

    /**
     * 取当前导购档案 ID。
     * 取不到（店长/管理员没有导购档案）时返回 null —— 不能拿 staffId 顶替，
     * 两者是不同的 ID 空间（lc_store_staff.id vs lc_guide_profile.id），
     * 混用会把业绩挂到错误的档案上。
     */
    public static Long currentGuideProfileId() {
        Ctx c = CTX.get();
        return c == null ? null : c.guideProfileId;
    }

    public static String currentRealName() {
        Ctx c = CTX.get();
        return c == null ? null : c.realName;
    }

    private static Long asLong(Object o) {
        if (o == null) return null;
        try {
            return Long.parseLong(o.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
