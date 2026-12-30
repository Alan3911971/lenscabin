package com.lenscabin.merchant.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.HandlerInterceptor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.ModelAndView;

@Configuration
public class MerchantWebConfig implements WebMvcConfigurer {

    /** 店员端 App 接口前缀（走 token 鉴权，不走 session） */
    private static final String APP_API_PREFIX = "/merchant/api/app/**";

    /** App 登录接口不需要 token（本身是拿 token 的入口） */
    private static final String APP_LOGIN_PATH = "/merchant/api/app/login";

    /** 加工厂独立端前缀（走自己的 factoryId session，不走商家登录） */
    private static final String FACTORY_PREFIX = "/merchant/factory/**";

    @Autowired
    private MerchantAppAuthInterceptor appAuthInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 店员端 App 专用：token 鉴权。先注册，路径更具体优先级更高。
        // 注意 App 接口必须从下面的 session 拦截器里排除，否则会被要求同时带 session。
        registry.addInterceptor(appAuthInterceptor)
                .addPathPatterns(APP_API_PREFIX)
                .excludePathPatterns(APP_LOGIN_PATH);

        // 加工厂独立端：自己的 factoryId session 鉴权
        registry.addInterceptor(new FactoryAuthInterceptor())
                .addPathPatterns(FACTORY_PREFIX);

        registry.addInterceptor(new MerchantAuthInterceptor())
                .addPathPatterns("/merchant/**")
                .excludePathPatterns(
                "/merchant/login", "/merchant/merchant.css", "/merchant/merchant/**",
                "/merchant/css/**", "/merchant/js/**", "/merchant/img/**",
                "/merchant/wechat-pay/**",
                "/merchant/api/wx/callback",
                // 微信 Native 支付回调：微信服务器不带登录态，必须放行给回调验签/查单核实逻辑
                "/merchant/api/pay/wechat/notify",
                "/merchant/api/platform-accounts/bind-scan",
                "/merchant/ai-files/**",
                // 店员端 App 走自己的 token 鉴权，不走 session
                APP_API_PREFIX,
                // 加工厂独立端走自己的 factoryId 鉴权，不走商家 session
                FACTORY_PREFIX,
                "/static/**", "/favicon.ico");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // /merchant/merchant.css -> /static/merchant/merchant.css
        registry.addResourceHandler("/merchant/merchant.css", "/merchant/merchant/**")
                .addResourceLocations("classpath:/static/merchant/");
        registry.addResourceHandler("/merchant/css/**")
                .addResourceLocations("classpath:/static/merchant/css/");
        registry.addResourceHandler("/merchant/js/**")
                .addResourceLocations("classpath:/static/merchant/js/");
        // 补：直接放行 /static/merchant/** 静态资源，避免被 AuthInterceptor 吞掉 302
        registry.addResourceHandler("/static/merchant/**")
                .addResourceLocations("classpath:/static/merchant/");
        // vendor/css/js/images 子路径明确映射（深度防御）
        registry.addResourceHandler("/static/merchant/vendor/**")
                .addResourceLocations("classpath:/static/merchant/vendor/");
        registry.addResourceHandler("/static/merchant/css/**")
                .addResourceLocations("classpath:/static/merchant/css/");
        registry.addResourceHandler("/static/merchant/js/**")
                .addResourceLocations("classpath:/static/merchant/js/");
        registry.addResourceHandler("/static/vendor/**")
                .addResourceLocations("classpath:/static/vendor/");
        // 扫码二维码/上传文件目录（服务器磁盘）
        registry.addResourceHandler("/merchant/ai-files/**")
                .addResourceLocations("file:/opt/lenscabin/uploads/ai/");
    }
}

class MerchantAuthInterceptor implements HandlerInterceptor {

    /** 商家后台(FACTORY_ADMIN)专属路径前缀: 门店角色访问时重定向到自己的门店后台 */
    private static final String[] FACTORY_ONLY_PREFIXES = {
        "/merchant/dashboard",
        "/merchant/production",
        "/merchant/recharge",
        "/merchant/purchases",
        "/merchant/quota/",
        "/merchant/store-purchase-payments-new"
    };

    private static boolean isStoreRole(String role) {
        // OWNER（店主）2026-11-30 纳入门店角色：开店申请人自己开自己的店，
        // 不是厂商管理员，访问厂商专属页面同样要弹回自己的门店后台。
        return "MANAGER".equals(role) || "STAFF".equals(role) || "OPTICIAN".equals(role)
                || "GUIDE".equals(role) || "OWNER".equals(role) || "STORE_ADMIN".equals(role);
    }

    /**
     * 一线角色（店员/验光师/导购）：后台菜单全部隐藏，且不允许直连后台页面。
     * 2026-12-02 店主口径：PC 后台只服务店主(OWNER)/店长(MANAGER)/门店管理员(STORE_ADMIN)，
     * 一线账号统一走门店 App，避免他们看到经营、财务、商品等后台数据。
     */
    private static boolean isFrontlineRole(String role) {
        return "STAFF".equals(role) || "OPTICIAN".equals(role) || "GUIDE".equals(role);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String uri = request.getRequestURI();
        if (uri.equals("/merchant/login")) return true;
        // 静态资源/favicon 直接放行（防御性，与 addResourceHandlers 双重保险）
        if (uri.startsWith("/static/") || uri.startsWith("/favicon.ico")
                || uri.startsWith("/merchant/ai-files/")) return true;
        // 已迁移路由 → 导到新位置（2026-12-20 经营分析并入大屏「交易履约」tab）
        // 老链接不该让人撞一堵墙, 直接送到功能的新家。
        // 注意必须放在登录校验之后：未登录用户若先跳大屏, 会被大屏的登录拦截再弹回,
        // 形成「跳来跳去」的循环。
        if (uri.equals("/merchant/analytics")
                && request.getSession().getAttribute("merchantUser") != null) {
            response.sendRedirect("/merchant/board/fullscreen");
            return false;
        }
        // 已迁移路由 → 导到新位置（2026-12-21 门店业绩排行彻底并入大屏「门店组织」tab）
        // 独立页已删除；按角色送到对应大屏（厂商管理员 → 商家数据大屏；门店账号 → 本店运营大屏），
        // 带 ?tab=guide&focus=ranking，大屏打开后自动切到「门店组织」并滚动高亮排行面板。
        // 一线角色（STAFF/OPTICIAN/GUIDE）不在此放行，交由下方角色隔离继续拦截。
        if (uri.equals("/merchant/store-ranking")
                && request.getSession().getAttribute("merchantUser") != null) {
            Object rkObj = request.getSession().getAttribute("merchantRole");
            String rk = rkObj != null ? rkObj.toString() : "";
            if ("FACTORY_ADMIN".equals(rk) || "OWNER".equals(rk)
                    || "MANAGER".equals(rk) || "STORE_ADMIN".equals(rk)) {
                Object sidObj = request.getSession().getAttribute("storeId");
                String base;
                if ("FACTORY_ADMIN".equals(rk) || sidObj == null) {
                    base = "/merchant/board/fullscreen";
                } else {
                    base = "/merchant/stores/" + sidObj + "/fullscreen";
                }
                response.sendRedirect(base + "?tab=guide&focus=ranking");
                return false;
            }
        }
        // 已迁移路由 → 导到新位置（2026-12-26 二级店分成并入商家数据大屏「财务结算」tab）
        // 仅 FACTORY_ADMIN / 无 storeId 的商家视角跳转；POST 表单提交照常放行给
        // MerchantStoreShareController，提交后 redirect 回本路径再由这里 302 回大屏面板。
        // 门店/母店账号（OWNER 等）仍可直达独立页，避免断掉他们自己的分成入口。
        if (uri.equals("/merchant/store-share")
                && "GET".equalsIgnoreCase(request.getMethod())
                && request.getSession().getAttribute("merchantUser") != null) {
            Object rkObj = request.getSession().getAttribute("merchantRole");
            String rk = rkObj != null ? rkObj.toString() : "";
            Object sidObj = request.getSession().getAttribute("storeId");
            if ("FACTORY_ADMIN".equals(rk) || sidObj == null) {
                response.sendRedirect("/merchant/board/fullscreen?tab=finance&focus=share");
                return false;
            }
        }
        Object user = request.getSession().getAttribute("merchantUser");
        if (user == null) {
            // 接口请求不能 302 到登录页：前端 fetch 会拿到登录页 HTML，
            // r.json() 直接抛 "Unexpected token '<', \"<!DOCTYPE \"... is not valid JSON"。
            // 这里对 /merchant/api/** 返回 401 JSON，让前端能识别并引导重新登录。
            if (uri.startsWith("/merchant/api/")) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"success\":false,\"message\":\"登录已过期，请重新登录\",\"code\":401}");
                return false;
            }
            response.sendRedirect("/merchant/login");
            return false;
        }
        // 角色路由隔离: 门店角色访问商家后台专属页面 -> 回到自己的门店后台
        Object roleObj = request.getSession().getAttribute("merchantRole");
        String role = roleObj != null ? roleObj.toString() : "";
        // 一线角色（店员/验光师/导购）没有后台权限：菜单已隐藏，这里挡住直连 URL
        // 退出登录必须放行，否则这类账号被挡后无法登出
        if (isFrontlineRole(role) && !uri.equals("/merchant/logout")) {
            if (uri.startsWith("/merchant/api/")) {
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"success\":false,\"message\":\"当前账号无后台权限，请使用门店 App\",\"code\":403}");
                return false;
            }
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("text/html;charset=UTF-8");
            response.getWriter().write("<meta charset=\"utf-8\"><div style=\"font-family:system-ui;padding:48px;text-align:center\">"
                    + "<h3>当前账号无后台权限</h3><p style=\"color:#888\">店员、验光师、导购请使用门店 App 或收银台。</p></div>");
            return false;
        }
        if (isStoreRole(role)) {
            // /merchant/stores 精确匹配 → **放行给店长**（2026-10-18 改）
            //
            // 为什么改：门店管理页和员工管理已合并，这一页现在是店长的日常工作台
            // （管本店员工 + 看本店消费流水）。原来把它算作 factoryOnly，
            // 店长一访问就被弹回自己的门店后台，合并就没意义了。
            // 越权风险已由页面内口径挡住：
            //   · 员工列表 —— 店长只查本店（MerchantStoreController 里按 storeId 过滤）；
            //   · 消费流水 —— 按本店 siteId 取；
            //   · 门店列表 —— 店长看自己的那几行（下面的 controller 按 factoryId 查，
            //     店长没有 factoryId 时会拿到空列表，不会看到别家店）。
            boolean factoryOnly = false;
            for (String prefix : FACTORY_ONLY_PREFIXES) {
                if (prefix.endsWith("/")) {
                    if (uri.startsWith(prefix)) { factoryOnly = true; break; }
                } else if (uri.startsWith(prefix)) {
                    factoryOnly = true; break;
                }
            }
            if (factoryOnly) {
                Object storeIdObj = request.getSession().getAttribute("storeId");
                if (storeIdObj != null) {
                    response.sendRedirect("/merchant/stores/" + storeIdObj);
                } else {
                    response.sendRedirect("/merchant/login");
                }
                return false;
            }
        }
        return true;
    }
}