package com.lenscabin.admin.controller;

import com.lenscabin.common.repository.*;
import com.lenscabin.saas.service.AiAgentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AgentController.class)
@ActiveProfiles("dev")
class AgentControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockBean private AgentTaskRepository taskRepo;
    @MockBean private StoreQuotaModelRepository quotaRepo;
    @MockBean private QuotaConsumptionRepository consumptionRepo;
    @MockBean private AiAgentService aiAgentService;
    @MockBean private SaasConfigRepository configRepo;

    private MockHttpSession storeSession() {
        MockHttpSession s = new MockHttpSession();
        s.setAttribute("session_user", Map.of("id",1L,"role","STORE_ADMIN","storeId",1L,"factoryId",1L));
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
