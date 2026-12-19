package com.lenscabin.saas.filter;

import com.lenscabin.common.entity.Site;
import com.lenscabin.common.repository.SiteRepository;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * SaaS 多租户解析器.
 *
 * 流程:
 *   1) 静态资源 + 健康检查直接 bypass
 *   2) hostname 解析 Site (ConcurrentHashMap 缓存 5min)
 *      - exact match → ACTIVE  → OK
 *      - 子域名通配 *.parentDomain → 第一条 ACTIVE
 *      - localhost / 127.0.0.1 → 任一 ACTIVE 兜底(本地/反代)
 *      - DISABLED → 503
 *      - 未匹配   → 404
 *   3) 把 Site 放到 ThreadLocal,请求结束清理
 *
 * 注意: 不要把 TenantFilter 用在 admin / merchant 入口,那俩走单独的 auth filter
 */
@Component
@Order(1)
public class TenantFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(TenantFilter.class);
    private static final ThreadLocal<Site> CURRENT_SITE = new ThreadLocal<>();
    private static final ThreadLocal<Long> CURRENT_STORE_ID = new ThreadLocal<>();
    private static final ThreadLocal<Long> CURRENT_FACTORY_ID = new ThreadLocal<>();

    /** domain → Site 缓存,5min TTL; null 表示负缓存(明确不存在) */
    private static final long CACHE_TTL_MS = TimeUnit.MINUTES.toMillis(5);
    private final ConcurrentHashMap<String, CachedSite> cache = new ConcurrentHashMap<>();

    private final SiteRepository siteRepository;

    /** 静态资源 / 健康检查 URI 前缀 - 不查 DB 不写 ThreadLocal */
    private static final String[] BYPASS_PREFIXES = {
            "/api/v1/health",
            "/static/",
            "/css/",
            "/js/",
            "/images/",
            "/favicon",
            "/robots.txt",
            "/error",
            "/actuator/"
    };

    /** admin / merchant 入口 host - 这些走独立 auth filter,不需要 TenantFilter */
    private static final String[] ADMIN_HOSTS = {
            "admin.lenscabin.com",
            "admin.local",
            "merchant.lenscabin.com",
            "merchant.local"
    };

    private record CachedSite(Site site, long expiresAt) {
        boolean expired() { return System.currentTimeMillis() > expiresAt; }
    }

    public TenantFilter(SiteRepository siteRepository) {
        this.siteRepository = siteRepository;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest req = (HttpServletRequest) request;
        HttpServletResponse res = (HttpServletResponse) response;

        String uri = req.getRequestURI();
        String serverName = req.getServerName();

        // 1) bypass: 静态资源/健康检查
        if (shouldBypass(uri)) {
            chain.doFilter(request, response);
            return;
        }

        // 2) bypass: admin/merchant 入口不需要 site 解析
        if (isAdminHost(serverName)) {
            chain.doFilter(request, response);
            return;
        }

        // 3) 解析 site
        Site site = resolveSite(serverName);

        if (site == null) {
            // 负缓存命中
            CachedSite cached = cache.get(serverName);
            if (cached != null && cached.site == null) {
                res.sendError(HttpServletResponse.SC_NOT_FOUND,
                        "站点未找到或已禁用 (domain=" + serverName + ")");
                return;
            }
            res.sendError(HttpServletResponse.SC_NOT_FOUND,
                    "站点未找到或已禁用 (domain=" + serverName + ")");
            return;
        }

        if (!"ACTIVE".equals(site.getStatus())) {
            res.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                    "站点已禁用 (domain=" + serverName + ", status=" + site.getStatus() + ")");
            return;
        }

        // 4) 写入 ThreadLocal,执行,清理
        CURRENT_SITE.set(site);
        if (site.getStoreId() != null && site.getStoreId() > 0) {
            CURRENT_STORE_ID.set(site.getStoreId());
        }
        if (site.getFactoryId() != null) {
            CURRENT_FACTORY_ID.set(site.getFactoryId());
        }

        long start = System.currentTimeMillis();
        try {
            chain.doFilter(request, response);
        } finally {
            if (log.isDebugEnabled()) {
                log.debug("site={} domain={} uri={} took={}ms",
                        site.getId(), serverName, uri, System.currentTimeMillis() - start);
            }
            CURRENT_SITE.remove();
            CURRENT_STORE_ID.remove();
            CURRENT_FACTORY_ID.remove();
        }
    }

    private boolean shouldBypass(String uri) {
        for (String prefix : BYPASS_PREFIXES) {
            if (uri.startsWith(prefix) || uri.equals(prefix)) return true;
        }
        return false;
    }

    private boolean isAdminHost(String host) {
        for (String admin : ADMIN_HOSTS) {
            if (admin.equalsIgnoreCase(host)) return true;
        }
        return false;
    }

    private Site resolveSite(String serverName) {
        if (serverName == null || serverName.isBlank()) return null;

        // 1) 查缓存
        CachedSite cached = cache.get(serverName);
        if (cached != null && !cached.expired()) {
            return cached.site; // 可能为 null (负缓存)
        }

        // 2) 查 DB
        Site site = lookup(serverName);

        // 3) 写缓存
        cache.put(serverName, new CachedSite(site, System.currentTimeMillis() + CACHE_TTL_MS));
        return site;
    }

    private Site lookup(String serverName) {
        // 优先 exact match
        Optional<Site> exact = siteRepository.findByDomain(serverName);
        if (exact.isPresent()) return exact.get();

        // 子域名通配: 提取末两段作为 parentDomain, e.g. shop.lenscabin.com → lenscabin.com
        if (serverName.contains(".")) {
            int firstDot = serverName.indexOf('.');
            String parentDomain = serverName.substring(firstDot + 1);
            List<Site> candidates = siteRepository.findByStatus("ACTIVE");
            for (Site s : candidates) {
                if (parentDomain.equalsIgnoreCase(s.getDomain())) {
                    log.info("子域名命中: subdomain={} → parent={}", serverName, s.getDomain());
                    return s;
                }
            }
        }

        // 本地回退 (dev / nginx proxy / 内网IP直连测试)
        if ("localhost".equals(serverName) || "127.0.0.1".equals(serverName) || isIpAddress(serverName)) {
            return siteRepository.findFirstByStatus("ACTIVE").orElse(null);
        }

        return null;
    }

    /** 纯 IP 访问(内网测试直连): 视同本地访问, 兜底任一 ACTIVE 站点 */
    private boolean isIpAddress(String host) {
        if (host == null || host.isEmpty()) return false;
        String h = host;
        // 剥离 :port 后缀
        int colon = h.lastIndexOf(':');
        if (colon > 0 && h.indexOf(':') == colon) {
            h = h.substring(0, colon);
        }
        // IPv4
        if (h.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return true;
        // IPv6
        if (h.matches("[0-9a-fA-F:]+") && h.contains(":")) return true;
        return false;
    }

    public static Site getCurrentSite() {
        return CURRENT_SITE.get();
    }

    public static Long getCurrentSiteId() {
        Site site = CURRENT_SITE.get();
        return site != null ? site.getId() : null;
    }

    public static Long getCurrentStoreId() {
        return CURRENT_STORE_ID.get();
    }

    public static Long getCurrentFactoryId() {
        return CURRENT_FACTORY_ID.get();
    }

    /** 测试 & 运维用: 清缓存. */
    public void clearCache() {
        cache.clear();
    }

    /** 测试 & 运维用: 看缓存命中. */
    public int cacheSize() {
        return cache.size();
    }
}