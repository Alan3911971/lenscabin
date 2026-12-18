package com.lenscabin.admin.config;

import com.lenscabin.common.entity.SessionUser;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * 统一认证 + 角色鉴权拦截器
 *
 * <p>核心修复（2026-08-03）：原版只检查 session，不检查 role，导致 FACTORY_ADMIN/STORE_STAFF
 * 登录后能访问 SAAS_ADMIN 专属路由（如 /admin/saas/factories）。本拦截器按路径前缀 + role 白名单
 * 进行二次校验。</p>
 *
 * <p>规则表：
 * <ul>
 *   <li>公开：/admin/login, /admin/logout, /admin/css, /admin/js, /admin/admin.*</li>
 *   <li>SAAS_ADMIN：/admin/saas/*, /admin/sites/*, /admin/balance, /admin/categories, /admin/products, /admin/quota, /admin/reviews</li>
 *   <li>FACTORY_ADMIN+：/admin/dashboard, /admin/store/*（除 staff/create 由 STORE_MANAGER+）</li>
 *   <li>STORE_MANAGER+：/admin/store/staff/*（员工管理）</li>
 *   <li>STORE_STAFF/GUIDE/MANAGER 都能进门店具体业务（report/customer/members/...）</li>
 * </ul>
 * </p>
 *
 * @author Hermes
 * @since 2026-08-03
 */
@Component
public class AdminAuthInterceptor implements HandlerInterceptor {

    public static final String SESSION_KEY = "session_user";

    private static final Set<String> SAAS_ADMIN_ROLES = new HashSet<>(Arrays.asList(
            "SAAS_ADMIN", "ADMIN"  // 兼容老账号
    ));

    private static final Set<String> FACTORY_ADMIN_ROLES = new HashSet<>(Arrays.asList(
            "SAAS_ADMIN", "ADMIN", "FACTORY_ADMIN"
    ));

    // 2026-10-27 修：库里 lc_store_staff.role 的实际取值是 MANAGER / STORE_ADMIN / GUIDE / STAFF / OPTICIAN，
    // 而白名单写的是 STORE_MANAGER / STORE_STAFF（不存在这两个值），导致**所有门店账号**访问 /admin/store/**
    // 一律 403（连 /admin/store/report 都进不去），门店无法自助充值。这里补齐真实取值。
    private static final Set<String> STORE_MANAGER_ROLES = new HashSet<>(Arrays.asList(
            "SAAS_ADMIN", "ADMIN", "FACTORY_ADMIN", "STORE_MANAGER", "MANAGER", "STORE_ADMIN"
    ));

    private final UserRepository userRepository;

    public AdminAuthInterceptor(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    private static final Set<String> STORE_STAFF_ROLES = new HashSet<>(Arrays.asList(
            "SAAS_ADMIN", "ADMIN", "FACTORY_ADMIN", "STORE_MANAGER", "STORE_STAFF", "GUIDE",
            "MANAGER", "STORE_ADMIN"   // 库里真实取值；STAFF/OPTICIAN 维持原有拒绝，不动其权限
    ));

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String uri = request.getRequestURI();
        System.out.println("[AdminAuthInterceptor] URI: " + uri);

        // 公开路由
        if (uri.equals("/admin/login")
                || uri.equals("/admin/logout")
                || uri.startsWith("/admin/admin.")
                || uri.startsWith("/admin/css")
                || uri.startsWith("/admin/js")
                || uri.startsWith("/admin/static")
                || uri.startsWith("/admin/images")
                || uri.equals("/admin/purchase-records")
                || uri.startsWith("/admin/purchase-records/")) {
            System.out.println("[AdminAuthInterceptor] Public route, allow access");
            return true;
        }

        HttpSession session = request.getSession(false);
        Object obj = session != null ? session.getAttribute(SESSION_KEY) : null;
        if (!(obj instanceof SessionUser)) {
            response.sendRedirect("/admin/login");
            return false;
        }

        SessionUser user = (SessionUser) obj;
        String role = user.getRole();
        if (role == null || role.isEmpty()) {
            response.sendRedirect("/admin/login");
            return false;
        }

        // ===== SAAS_ADMIN 专属 =====
        if (uri.equals("/admin/purchase-records")
                || uri.startsWith("/admin/purchase-records/")
                || uri.startsWith("/admin/saas")
                || uri.startsWith("/admin/sites")
                || uri.startsWith("/admin/agent")
                || uri.startsWith("/admin/mavis")
                || uri.equals("/admin/balance")
                || uri.startsWith("/admin/balance/")
                || uri.equals("/admin/categories")
                || uri.startsWith("/admin/categories/")
                || uri.equals("/admin/products")
                || uri.startsWith("/admin/products/")
                || uri.equals("/admin/quota")
                || uri.startsWith("/admin/quota/")
                || uri.equals("/admin/reviews")
                || uri.startsWith("/admin/reviews/")
                || uri.equals("/admin/users")
                || uri.startsWith("/admin/users/")
                || uri.equals("/admin/volc-accounts")
                || uri.startsWith("/admin/volc-accounts/")
                || uri.equals("/admin/wechat-pay")
                || uri.startsWith("/admin/wechat-pay/")
                // 2026-12-18 像素君：补平台级页面白名单。
                // 这两个页面 Controller 与视图都齐备（AdminOrderController → admin/orders、
                // VoiceAdminController → admin/voice/index），2026-12-17 还做过列表标准块改造，
                // 但因为末尾是「默认拒绝」分支、侧栏也没入口，导致用户从任何路径都进不去（恒 403）。
                // 归属与 /admin/quota 同级：平台运营职能，只给 SAAS_ADMIN。
                || uri.equals("/admin/orders")
                || uri.startsWith("/admin/orders/")
                || uri.equals("/admin/voice")
                || uri.startsWith("/admin/voice/")) {
            if (!SAAS_ADMIN_ROLES.contains(role)) {
                send403(response, "此功能仅限 SAAS 管理员访问");
                return false;
            }
        }

        // ===== 商家后台 dashboard =====
        else if (uri.startsWith("/admin/dashboard")) {
            if (!FACTORY_ADMIN_ROLES.contains(role)) {
                send403(response, "此功能仅限商家管理员访问");
                return false;
            }
        }

        // ===== 员工管理（高权限） =====
        else if (uri.startsWith("/admin/store/staff")) {
            if (!STORE_MANAGER_ROLES.contains(role)) {
                send403(response, "此功能仅限店长及以上访问");
                return false;
            }
        }

        // ===== SaaS 账单/发票管理 =====
        // 2026-10-23 补：AdminBillingController 自 2026-09-08 进仓后一直没配分支，
        // 整区块 /admin/billing/** 对所有角色默认拒绝 403（含 SaaS 管理员）。
        else if (uri.equals("/admin/billing")
                || uri.startsWith("/admin/billing/")) {
            if (!SAAS_ADMIN_ROLES.contains(role)) {
                send403(response, "此功能仅限 SAAS 管理员访问");
                return false;
            }
        }

        // ===== 内容分发（门店内容多平台发布） =====
        // 2026-10-23 补：AdminPublishController 同上，/admin/publish/** 全员 403。
        else if (uri.equals("/admin/publish")
                || uri.startsWith("/admin/publish/")) {
            if (!STORE_STAFF_ROLES.contains(role)) {
                send403(response, "此功能仅限门店工作人员");
                return false;
            }
        }

        // ===== AI 积分管理（2026-11-30）=====
        // 平台方给门店充积分，店主在 APP 里只读自己的余额。
        // 放行到店长档：老板日常用门店管理员账号登录后台，只给 SAAS_ADMIN 会让页面进不去。
        else if (uri.equals("/admin/ai-credit")
                || uri.startsWith("/admin/ai-credit/")) {
            if (!STORE_MANAGER_ROLES.contains(role) && !SAAS_ADMIN_ROLES.contains(role)) {
                send403(response, "此功能仅限店长及以上访问");
                return false;
            }
        }

        // ===== 加工厂管理（2026-12-01）=====
        // 加工厂是平台级资源：一家厂同时服务多个商家的多家门店，建档与绑定放总部后台，
        // 商家自己后台只做「本店送哪家厂」的选择。故限 SAAS_ADMIN。
        else if (uri.equals("/admin/proc-factories")
                || uri.startsWith("/admin/proc-factories/")) {
            if (!SAAS_ADMIN_ROLES.contains(role)) {
                send403(response, "此功能仅限 SAAS 管理员访问");
                return false;
            }
        }

        // ===== 门店业务 =====
        else if (uri.startsWith("/admin/store")) {
            if (!STORE_STAFF_ROLES.contains(role)) {
                send403(response, "此功能仅限门店工作人员");
                return false;
            }
        }

        // ===== 默认拒绝 =====
        else {
            send403(response, "权限不足");
            return false;
        }

        // ===== 强制改密码检查 =====
        // 必须改密码的账号，除 /admin/store/staff/password 之外，全部跳改密码页
        String passwordPath = "/admin/store/staff/password";
        if (!passwordPath.equals(uri) && !uri.equals("/admin/logout")) {
            try {
                User u = userRepository.findById(user.getUserId()).orElse(null);
                if (u != null && Boolean.TRUE.equals(u.getMustChangePassword())) {
                    response.sendRedirect(passwordPath + "?reason=must_change");
                    return false;
                }
            } catch (Exception ignored) {}
        }

        return true;
    }

    private void send403(HttpServletResponse response, String msg) throws java.io.IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("text/html;charset=UTF-8");
        String html = "<!DOCTYPE html><html><head><meta charset='UTF-8'>"
                + "<title>权限不足</title><style>body{font-family:Arial;padding:40px;background:#1e293b;color:#fff}"
                + ".box{max-width:500px;margin:0 auto;background:#334155;padding:40px;border-radius:12px;text-align:center}"
                + "h1{color:#f87171}</style></head><body><div class='box'>"
                + "<h1>🚫 权限不足</h1><p>" + msg + "</p>"
                + "<p><a href='/admin/dashboard' style='color:#60a5fa'>返回首页</a></p>"
                + "</div></body></html>";
        response.getWriter().write(html);
    }
}