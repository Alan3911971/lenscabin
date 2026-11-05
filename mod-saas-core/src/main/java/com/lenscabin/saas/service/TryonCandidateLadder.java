package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * S2 §6：智云试戴候选梯队读取器。
 *
 * <p><b>数据源</b>：{@code lc_saas_config} 单键 {@value #K_CANDIDATES}（JSON 数组，B2 键位），
 * 形如 {@code [{"order":1,"provider":"zhiyun","code":"Doubao-seedream-4.5",
 * "keyRef":"tryon.zy.cand1.key","enabled":true,"verified":true}]}；
 * 每项的 {@code keyRef} 指向同表中一把独立 key 行（值不进本 JSON，避免密钥混入结构数据）。</p>
 *
 * <p><b>口径</b>（S2 §6.3 / D5）：
 * <ul>
 *   <li>只有 {@code enabled=true && verified=true && code 非空 && keyRef 解析到非空 key} 的候选才可用；</li>
 *   <li>{@code verified=false} 的候选一律排除（对应「未实测不得进梯队」）；</li>
 *   <li>键缺失 / JSON 非法 / 数组为空 → 返回空表，调用方回落到既有单模型路径（<b>默认零行为变化</b>）；</li>
 *   <li>本类只读不发 HTTP；读取异常一律吞掉记日志，绝不阻断试戴主链。</li>
 * </ul></p>
 */
@Service
public class TryonCandidateLadder {

    private static final Logger log = LoggerFactory.getLogger(TryonCandidateLadder.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    /** B2 键位：候选梯队 JSON（结构数据，非密钥）。 */
    public static final String K_CANDIDATES = "tryon.candidates.json";

    private final SaasConfigService config;

    public TryonCandidateLadder(SaasConfigService config) {
        this.config = config;
    }

    /** 梯队候选（key 已解引用；key 值只在本进程内使用，不落日志）。 */
    public record Candidate(int order, String provider, String code, String keyRef,
                            String key, boolean enabled, boolean verified, String protocol) {

        /** ark：智云网关 OpenAI-images 同构协议（默认，兜底值）。 */
        public static final String P_ARK = "ark";
        /** qwen_chat：智云网关上 qwen-image 系列的 chat 式 input.messages 协议（异构）。 */
        public static final String P_QWEN_CHAT = "qwen_chat";
        /** volc：火山方舟直连 provider（ark.cn-beijing.volces.com，用原生模型 ID 与 ARK key）。 */
        public static final String P_VOLC = "volc";

        /** provider 是否为火山直连（volc/ark/huoshan/volcengine 视为同一家，不区分大小写）。 */
        public boolean isVolc() {
            if (provider == null) {
                return false;
            }
            String p = provider.trim().toLowerCase(java.util.Locale.ROOT);
            return P_VOLC.equals(p) || "ark".equals(p) || "huoshan".equals(p) || "volcengine".equals(p);
        }

        public Candidate {
            if (protocol == null || protocol.isBlank()) {
                protocol = P_ARK;
            }
        }
    }

    /**
     * 可用候选（enabled && verified && code 非空 && key 非空），按 order 升序。
     * 任何异常返回空表 —— 梯队永远只做增强，不做阻断。
     */
    public List<Candidate> usable() {
        try {
            String raw = config.get(K_CANDIDATES, "");
            if (raw == null || raw.isBlank()) {
                return List.of();
            }
            List<String> missingKeys = new ArrayList<>();
            List<Candidate> out = parse(raw, keyRef -> {
                String k = config.get(keyRef, "");
                if (k == null || k.isBlank()) {
                    missingKeys.add(keyRef);
                    return null;
                }
                return k;
            });
            if (!missingKeys.isEmpty()) {
                log.warn("[AI试戴梯队] keyRef 无对应 key 行，已排除候选: {}", missingKeys);
            }
            return out;
        } catch (Exception e) {
            log.warn("[AI试戴梯队] 读取失败，回落单模型路径: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * 纯解析（package-private 供单测）：JSON → 过滤 → 排序。
     *
     * @param keyResolver keyRef → key 值；返回 null/空 表示该 keyRef 无对应行，该候选被排除
     */
    static List<Candidate> parse(String raw, java.util.function.Function<String, String> keyResolver) {
        List<Candidate> out = new ArrayList<>();
        try {
            JsonNode arr = JSON.readTree(raw);
            if (!arr.isArray()) {
                return out;
            }
            for (JsonNode n : arr) {
                boolean enabled = n.path("enabled").asBoolean(false);
                boolean verified = n.path("verified").asBoolean(false);
                String code = n.path("code").asText("");
                String keyRef = n.path("keyRef").asText("");
                if (!enabled || !verified || code.isBlank() || keyRef.isBlank()) {
                    continue;
                }
                String key = keyResolver.apply(keyRef);
                if (key == null || key.isBlank()) {
                    continue;
                }
                out.add(new Candidate(n.path("order").asInt(999), n.path("provider").asText("zhiyun"),
                        code, keyRef, key, true, true,
                        n.path("protocol").asText(Candidate.P_ARK)));
            }
        } catch (Exception e) {
            log.warn("[AI试戴梯队] JSON 解析失败，按空表处理: {}", e.getMessage());
            return List.of();
        }
        out.sort(Comparator.comparingInt(Candidate::order));
        return out;
    }
}
