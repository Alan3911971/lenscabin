package com.lenscabin.api.controller;

import com.lenscabin.api.SiteApiApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.lenscabin.saas.service.SiteProductService;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.SaasConfigRepository;
import com.lenscabin.common.repository.StoreQuotaModelRepository;
import com.lenscabin.common.repository.StoreQuotaTryonRepository;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 消费者API Controller 测试。
 * 原 @WebMvcTest 切片无法加载：SiteApiApplication 既有显式 @ComponentScan（覆盖切片过滤，
 * 把 AftersaleController 等全扫进来）又有 @EnableJpaRepositories（切片里建 JPA bean→缺
 * entityManagerFactory）。改用本模块其它 Controller 测试一致的 @SpringBootTest + H2 模式；
 * TenantFilter 与被测业务无关，addFilters=false 让请求直达 Controller。@MockBean 保留。
 */
@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("dev")
class SiteApiControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private SiteProductService productService;

    @MockBean
    private MerchantProductRepository frameRepository;

    @MockBean
    private SaasConfigRepository saasConfigRepository;

    @MockBean
    private StoreQuotaTryonRepository quotaTryonRepository;

    @MockBean
    private StoreQuotaModelRepository quotaModelRepository;

    @Test
    void getProducts_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/api/v1/products"))
                .andExpect(status().isOk());
    }

    @Test
    void getCategories_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk());
    }

    @Test
    void search_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/api/v1/search").param("keyword", "眼镜"))
                .andExpect(status().isOk());
    }

    @Test
    void bestsellers_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/api/v1/bestsellers"))
                .andExpect(status().isOk());
    }

    @Test
    void storeFrames_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/api/v1/store/1/frames"))
                .andExpect(status().isOk());
    }

    @Test
    void siteConfig_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/api/v1/site-config"))
                .andExpect(status().isOk());
    }

    @Test
    void quotaBalance_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/api/v1/quota/balance?siteId=1"))
                .andExpect(status().isOk());
    }
}
