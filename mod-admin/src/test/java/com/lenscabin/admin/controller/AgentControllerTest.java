package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.SessionUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// 原 @WebMvcTest 切片无法加载：AdminApplication 类级 @EnableJpaRepositories 在切片里仍生效，
// 会为所有 JPA Repository 建 bean→缺 entityManagerFactory；逐个 @MockBean 堵不完。
// 改用本模块其它 Controller 测试一致的 @SpringBootTest + H2 内存库模式；TenantFilter 与
// 域名租户解析无关，addFilters=false 让请求直达 Controller（同 site-api A 类修法）。
@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("dev")
class AgentControllerTest {

    @Autowired private MockMvc mockMvc;

    private MockHttpSession storeSession() {
        MockHttpSession s = new MockHttpSession();
        // 拦截器判断 `!(obj instanceof SessionUser)` 即重定向；原用例放 Map 会被当成未登录。
        // of(userId, username, role, factoryId, storeId)：STORE_ADMIN 在门店角色白名单内。
        s.setAttribute("session_user", SessionUser.of(1L, "u", "STORE_ADMIN", 1L, 1L));
        return s;
    }

    @Test void agentList_withoutAuth_shouldRedirect() throws Exception {
        mockMvc.perform(get("/admin/store/agent")).andExpect(status().is3xxRedirection());
    }
    @Test void agentList_withAuth_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/agent").session(storeSession())).andExpect(status().isOk());
    }
    @Test void executeAgent_shouldRedirect() throws Exception {
        mockMvc.perform(post("/admin/store/agent/execute").session(storeSession())
            .param("agentType","MAVIS").param("title","t").param("inputContent","c").param("estimatedTokens","100"))
            .andExpect(status().is3xxRedirection());
    }
    @Test void mavisOffice_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/mavis").session(storeSession())).andExpect(status().isOk());
    }
}
