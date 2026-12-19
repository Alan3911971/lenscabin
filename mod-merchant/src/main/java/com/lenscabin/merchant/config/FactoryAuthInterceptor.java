package com.lenscabin.merchant.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 加工厂端鉴权：独立 session（factoryId），与商家后台（merchantUser）互不影响。
 * 一个浏览器可以同时登着商家后台和加工厂端，两套 session 键不冲突。
 */
class FactoryAuthInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String uri = request.getRequestURI();
        // 登录页与登录提交本身要放行
        if ("/merchant/factory/login".equals(uri) || "/merchant/factory/logout".equals(uri)) return true;

        Object fid = request.getSession().getAttribute("factoryId");
        if (fid != null) return true;

        if (uri.startsWith("/merchant/factory/api/")) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"success\":false,\"message\":\"登录已过期，请重新登录\",\"code\":401}");
            return false;
        }
        response.sendRedirect("/merchant/factory/login");
        return false;
    }
}
