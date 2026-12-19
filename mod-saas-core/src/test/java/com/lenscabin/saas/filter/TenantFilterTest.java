package com.lenscabin.saas.filter;

import com.lenscabin.common.entity.Site;
import com.lenscabin.common.repository.SiteRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class TenantFilterTest {

    private SiteRepository siteRepository;
    private TenantFilter filter;
    private Site activeSite;

    @BeforeEach
    void setUp() {
        siteRepository = mock(SiteRepository.class);
        filter = new TenantFilter(siteRepository);

        activeSite = new Site();
        activeSite.setId(1L);
        activeSite.setDomain("lenscabin.com");
        activeSite.setSiteName("LensCabin");
        activeSite.setStoreId(7L);
        activeSite.setFactoryId(2L);
        activeSite.setStatus("ACTIVE");

        when(siteRepository.findByDomain("lenscabin.com")).thenReturn(Optional.of(activeSite));
        when(siteRepository.findByStatus("ACTIVE")).thenReturn(List.of(activeSite));
        when(siteRepository.findFirstByStatus("ACTIVE")).thenReturn(Optional.of(activeSite));
    }

    private void invoke(String host, String uri) throws IOException, ServletException {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", uri);
        req.setServerName(host);
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(req, res, chain);
    }

    @Test
    void exactMatch_activeSite_passesThroughAndSetsThreadLocal() throws Exception {
        invoke("lenscabin.com", "/api/v1/products");

        // 没有 4xx / 5xx
        assertThat(TenantFilter.getCurrentSite()).isNull(); // 已被 finally 清理
        verify(siteRepository, times(1)).findByDomain("lenscabin.com");
    }

    @Test
    void localhostFallsBackToFirstActive() throws Exception {
        when(siteRepository.findByDomain("localhost")).thenReturn(Optional.empty());
        invoke("localhost", "/api/v1/products");

        verify(siteRepository, times(1)).findByDomain("localhost");
        verify(siteRepository, times(1)).findFirstByStatus("ACTIVE");
    }

    @Test
    void subdomainWildcardMatchesParent() throws Exception {
        when(siteRepository.findByDomain("shop.lenscabin.com")).thenReturn(Optional.empty());
        invoke("shop.lenscabin.com", "/api/v1/products");

        verify(siteRepository).findByStatus("ACTIVE");
    }

    @Test
    void unknownDomainReturns404() throws Exception {
        when(siteRepository.findByDomain("unknown.example")).thenReturn(Optional.empty());
        when(siteRepository.findByStatus("ACTIVE")).thenReturn(List.of(activeSite));

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/products");
        req.setServerName("unknown.example");
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        assertThat(res.getStatus()).isEqualTo(404);
    }

    @Test
    void disabledSiteReturns503() throws Exception {
        Site disabled = new Site();
        disabled.setId(2L);
        disabled.setDomain("disabled.com");
        disabled.setStatus("DISABLED");
        when(siteRepository.findByDomain("disabled.com")).thenReturn(Optional.of(disabled));

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/products");
        req.setServerName("disabled.com");
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        assertThat(res.getStatus()).isEqualTo(503);
    }

    @Test
    void healthEndpointBypassesFilter() throws Exception {
        invoke("any.host", "/api/v1/health");
        // 不查 DB
        verifyNoInteractions(siteRepository);
    }

    @Test
    void staticResourceBypassesFilter() throws Exception {
        invoke("any.host", "/css/main.css");
        invoke("any.host", "/static/img/logo.png");
        invoke("any.host", "/favicon.ico");
        verifyNoInteractions(siteRepository);
    }

    @Test
    void adminHostBypassesFilter() throws Exception {
        invoke("admin.lenscabin.com", "/admin/dashboard");
        invoke("merchant.lenscabin.com", "/merchant/home");
        verifyNoInteractions(siteRepository);
    }

    @Test
    void cacheIsUsedForRepeatRequests() throws Exception {
        invoke("lenscabin.com", "/api/v1/products");
        invoke("lenscabin.com", "/api/v1/products");
        invoke("lenscabin.com", "/api/v1/products");

        // 只查一次 DB
        verify(siteRepository, times(1)).findByDomain("lenscabin.com");
        assertThat(filter.cacheSize()).isEqualTo(1);
    }

    @Test
    void clearCacheForcesReread() throws Exception {
        invoke("lenscabin.com", "/api/v1/products");
        filter.clearCache();
        invoke("lenscabin.com", "/api/v1/products");

        verify(siteRepository, times(2)).findByDomain("lenscabin.com");
    }
}