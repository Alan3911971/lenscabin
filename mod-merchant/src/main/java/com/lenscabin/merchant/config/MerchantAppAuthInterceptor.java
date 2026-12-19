package com.lenscabin.merchant.config;

import com.lenscabin.merchant.security.AppRoleGuard;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.merchant.service.MerchantAppTokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;

/**
 * 店员端 App 鉴权拦截器（2026-10-17 新建）
 *
 * <p>只管 {@code /merchant/api/app/**} 这一个前缀，**不碰任何现有路由**。
 *
 * <p>为什么需要独立拦截器：
 * 现有 {@code MerchantAuthInterceptor} 认的是 session（merchantUser），
 * 而 App 走 token（header Authorization），两者不通。
 * 现有拦截器对 {@code /merchant/api/**} 未登录时返回 401 JSON，
 * 这个行为对 App 也适用（App 收到 401 就跳登录），但 App 还需要
 * 「校验通过后把 token 里的店员信息放进上下文」这一步。
 */
@Component
public class MerchantAppAuthInterceptor implements HandlerInterceptor {

    private final MerchantAppTokenService tokenService;
    private final MerchantAppContext appContext;

    public MerchantAppAuthInterceptor(MerchantAppTokenService tokenService,
                                      MerchantAppContext appContext) {
        this.tokenService = tokenService;
        this.appContext = appContext;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        String token = tokenService.extract(request);
        Map<String, Object> info = tokenService.verify(token);
        if (info == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(
                    "{\"success\":false,\"code\":401,\"message\":\"登录已过期，请重新登录\"}");
            return false;
        }

        // 角色闸门（2026-11-09 新增）：接口上标了 @RequireAppRole 就在此处统一拦截
        Denied deny = checkRole(handler, info);
        if (deny != null) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(
                    "{\"success\":false,\"code\":403,\"message\":\"" + deny.message + "\"}");
            return false;
        }

        // 校验通过，写入当前请求上下文
        appContext.bind(request);
        return true;
    }

    /**
     * 角色校验。返回 null 表示放行。
     *
     * <p>为什么在这里而不是 Controller 里：拦截器是 {@code /merchant/api/app/**} 的
     * 唯一入口，无论将来加多少 Controller 都绕不过去；写在方法里的 if 只要漏一处就是静默放开。
     *
     * <p>为什么注解优先于路径匹配：路径匹配对尾斜杠、路径变量、编码差异都敏感，
     * 匹配不上的后果是「静默放行」——安全闸门不能有这种失败模式。
     */
    private Denied checkRole(Object handler, Map<String, Object> info) {
        if (!(handler instanceof HandlerMethod hm)) return null;
        RequireAppRole need = hm.getMethodAnnotation(RequireAppRole.class);
        if (need == null) need = hm.getBeanType().getAnnotation(RequireAppRole.class);
        if (need == null) return null;

        Object roleObj = info.get("role");
        String role = roleObj == null ? null : roleObj.toString();
        if (AppRoleGuard.allows(need.value(), role)) return null;
        return new Denied(AppRoleGuard.denyMessage(need.value()));
    }

    private static final class Denied {
        final String message;

        Denied(String message) {
            this.message = message;
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        // 线程池会复用线程，ThreadLocal 必须清，否则下一个请求会拿到上一个人的身份
        MerchantAppContext.clear();
    }
}
