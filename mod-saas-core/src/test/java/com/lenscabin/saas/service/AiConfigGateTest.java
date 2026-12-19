package com.lenscabin.saas.service;

import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.repository.SaasConfigRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * 2026-11-05 未配置门禁（规矩：没配置不许直接调用模型网关）。
 *
 * <p>旧行为：{@code ModelRouterService} 库无配置时静默回落硬编码
 * {@code lingdie.com:20128 + 占位 key "omniroute"}；{@code AiAgentService} 更回落到
 * 局域网 dev 地址 {@code 192.168.31.228:20128}。本组用例锁定新行为：
 * <b>api_url / api_key 任一未配置 → 入口即拒绝，绝不带着硬编码值出网。</b></p>
 */
class AiConfigGateTest {

    private SaasConfigRepository repoWith(String url, String key) {
        SaasConfigRepository repo = Mockito.mock(SaasConfigRepository.class);
        when(repo.findByConfigKey("ai.omniroute.api_url")).thenReturn(cfg("ai.omniroute.api_url", url));
        when(repo.findByConfigKey("ai.omniroute.api_key")).thenReturn(cfg("ai.omniroute.api_key", key));
        when(repo.findByConfigKey("ai.api_url")).thenReturn(cfg("ai.api_url", url));
        when(repo.findByConfigKey("ai.api_key")).thenReturn(cfg("ai.api_key", key));
        return repo;
    }

    private Optional<SaasConfig> cfg(String k, String v) {
        if (v == null || v.isEmpty()) {
            return Optional.empty();
        }
        SaasConfig c = new SaasConfig();
        c.setConfigKey(k);
        c.setConfigValue(v);
        return Optional.of(c);
    }

    private ModelRouterService router(SaasConfigRepository repo) {
        return new ModelRouterService(
                Mockito.mock(com.lenscabin.common.repository.StoreQuotaModelRepository.class),
                Mockito.mock(com.lenscabin.common.repository.QuotaConsumptionRepository.class),
                Mockito.mock(AiCallLogWriter.class),
                repo,
                Mockito.mock(AiCreditService.class));
    }

    // ===== ModelRouterService（文本主线） =====

    @Test
    void router_noConfigAtAll_mustRefuseNotFallbackToHardcoded() {
        ModelRouterService svc = router(null);
        Exception ex = assertThrows(Exception.class, () ->
                svc.chatCompletionNoQuota("sys", "hi", List.of(), 16));
        assertTrue(ex instanceof ModelRouterService.AiNotConfiguredException,
                "无任何配置必须抛 AiNotConfiguredException，而不是回落硬编码直连，实际: " + ex);
        assertTrue(ex.getMessage().contains("未配置"), "错误信息要能指引到后台配置位: " + ex.getMessage());
    }

    @Test
    void router_urlConfiguredButKeyMissing_mustRefuse() {
        ModelRouterService svc = router(repoWith("http://127.0.0.1:1/v1/chat/completions", null));
        Exception ex = assertThrows(Exception.class, () ->
                svc.chatCompletionNoQuota("sys", "hi", List.of(), 16));
        assertTrue(ex instanceof ModelRouterService.AiNotConfiguredException, "缺 key 必须拒绝: " + ex);
    }

    @Test
    void router_keyConfiguredButUrlMissing_mustRefuse() {
        ModelRouterService svc = router(repoWith(null, "sk-some-key"));
        Exception ex = assertThrows(Exception.class, () ->
                svc.chatCompletionNoQuota("sys", "hi", List.of(), 16));
        assertTrue(ex instanceof ModelRouterService.AiNotConfiguredException, "缺 url 必须拒绝: " + ex);
    }

    @Test
    void router_fullyConfigured_gatePasses_failsOnlyOnConnection() {
        // 127.0.0.1:1 立即拒绝连接：证明门禁已放行、卡点在网络而非配置
        ModelRouterService svc = router(repoWith("http://127.0.0.1:1/v1/chat/completions", "sk-some-key"));
        Exception ex = assertThrows(Exception.class, () ->
                svc.chatCompletionNoQuota("sys", "hi", List.of(), 16));
        assertFalse(ex instanceof ModelRouterService.AiNotConfiguredException,
                "配置齐全时门禁必须放行（后续失败只能是网络层）: " + ex);
    }

    // ===== AiAgentService（数字员工等 9 Agent） =====

    @Test
    void agent_noConfig_mustReturnClearErrorNotPlaceholderCall() {
        AiAgentService svc = new AiAgentService(1);
        svc.setConfigRepo(null);
        AiAgentService.AgentResult r = svc.call("ORDER_PARSE", "张三 右275", 100);
        // 注意：若本机设置了 OPENAI_API_KEY/AI_API_KEY 环境变量，getApiKey 会取到 env 值，
        // 该用例退化为「url 缺失拒绝」，断言仍成立（url=null 同样拦截）。
        assertNotNull(r);
        assertFalse(r.isSuccess(), "未配置必须失败");
        assertTrue(r.getError().contains("未配置"), "错误必须明确指向后台配置位: " + r.getError());
        assertNull(r.getContent());
        assertEquals(0L, r.getTokensUsed(), "未配置调用不得产生 token 计量");
    }

    @Test
    void agent_configured_gatePasses_failsOnlyOnConnection() {
        AiAgentService svc = new AiAgentService(1);
        svc.setConfigRepo(repoWith("http://127.0.0.1:1/v1/chat/completions", "sk-some-key"));
        AiAgentService.AgentResult r = svc.call("ORDER_PARSE", "张三 右275", 100);
        assertNotNull(r);
        assertFalse(r.isSuccess(), "连不上网关应失败");
        assertFalse(r.getError().contains("未配置"),
                "配置齐全时不得报「未配置」（门禁已放行，失败在网络层）: " + r.getError());
    }

    @Test
    void agent_urlMissingEvenWithKey_mustRefuse() {
        AiAgentService svc = new AiAgentService(1);
        // 只配 key、不配 url：旧行为会静默连 192.168.31.228 dev 地址，必须拦截
        svc.setConfigRepo(repoWith(null, "sk-some-key"));
        AiAgentService.AgentResult r = svc.call("ORDER_PARSE", "张三 右275", 100);
        assertFalse(r.isSuccess());
        assertTrue(r.getError().contains("未配置"), "url 缺失必须拒绝（不许静默连 dev 地址）: " + r.getError());
    }
}
