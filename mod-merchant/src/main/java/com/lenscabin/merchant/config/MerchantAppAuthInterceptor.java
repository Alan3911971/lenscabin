package com.lenscabin.merchant.config;

import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.merchant.service.MerchantAppTokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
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
        // 校验通过，写入当前请求上下文
        appContext.bind(request);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        // 线程池会复用线程，ThreadLocal 必须清，否则下一个请求会拿到上一个人的身份
        MerchantAppContext.clear();
    }
}
