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
 *   <li>只有 {@code enabled=true && verified=true && code 非空} 的候选才可用；</li>
 *   <li>{@code keyRef} <b>可缺省</b>：缺省表示「按该 provider 的后台配置放行」，
 *       由调用方从 {@code geo.provider.list}（智云）/ {@code huoshan.ark_api_key}（火山）取凭证；</li>
 *   <li>{@code keyRef} 写了却解不到 key → 视为配置错，排除该候选（不静默换 key）；</li>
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

    /** 后台供应商模型清单（含各模型 apiKey）：{@code [{"key":"model_seller","models":[{"code","apiKey"}]}]}。 */
    public static final String K_PROVIDER_LIST = "geo.provider.list";

    /** 智云（聚合）在该清单里的 provider key。 */
    public static final String PK_ZY = "model_seller";
    /** 火山在该清单里的 provider key。 */
    public static final String PK_VOLC = "volc";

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

        /** provider 是否显式标注过；未标注 = 跟随 SaaS 后台的默认供应商（互斥二选一）。 */
        public boolean hasProvider() {
            return provider != null && !provider.isBlank();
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
     * @param keyResolver keyRef → key 值；返回 null/空 表示该 keyRef 无对应行，该候选被排除。
     *                    <b>keyRef 缺省时不调用</b>（key 置空串，交由调用方按 provider 配置放行）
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
                if (!enabled || !verified || code.isBlank()) {
                    continue;
                }
                String key = "";
                if (!keyRef.isBlank()) {
                    key = keyResolver.apply(keyRef);
                    if (key == null || key.isBlank()) {
                        continue;
                    }
                }
                out.add(new Candidate(n.path("order").asInt(999), n.path("provider").asText(""),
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

    /**
     * 后台「供应商配置」里该模型的凭证（{@code geo.provider.list} → providerKey → models[code].apiKey）。
     *
     * <p>这就是「默认智云的全部按智云配置放行 / 默认火山按火山配置放行」的取数口：
     * 运营在 SaaS 后台给某模型配了 key，梯队就按这把 key 调用，无需再往候选条目里塞独立 key。
     * 未登记该模型 / 无 key → 返回空串（由调用方逐级回落）。</p>
     *
     * @param providerKey {@link #PK_ZY} / {@link #PK_VOLC}
     * @param code        模型编码（大小写不敏感比对）
     */
    public String configuredKey(String providerKey, String code) {
        if (providerKey == null || code == null || code.isBlank()) {
            return "";
        }
        try {
            String raw = config.get(K_PROVIDER_LIST, "");
            if (raw == null || raw.isBlank()) {
                return "";
            }
            JsonNode arr = JSON.readTree(raw);
            if (!arr.isArray()) {
                return "";
            }
            for (JsonNode p : arr) {
                if (!providerKey.equalsIgnoreCase(p.path("key").asText(""))) {
                    continue;
                }
                for (JsonNode m : p.path("models")) {
                    if (code.trim().equalsIgnoreCase(m.path("code").asText("").trim())) {
                        String k = m.path("apiKey").asText("");
                        return k == null ? "" : k.trim();
                    }
                }
                return ""; // 该供应商已找到，但没有这个模型的配置
            }
        } catch (Exception e) {
            log.warn("[AI试戴梯队] 读取供应商配置失败（provider={} code={}）: {}", providerKey, code, e.getMessage());
        }
        return "";
    }

    /**
     * 当前默认供应商（{@code geo.provider.active}）：{@code model_seller}=智云，其余=火山；未配置返回空串。
     * <p>这是「默认智云 / 默认火山」的唯一配置真源，业务侧不得自行猜。</p>
     */
    public String activeProvider() {
        try {
            String v = config.get("geo.provider.active", "");
            return v == null ? "" : v.trim();
        } catch (Exception e) {
            log.warn("[AI试戴梯队] 读取 geo.provider.active 失败: {}", e.getMessage());
            return "";
        }
    }

    /** 后台供应商配置里登记且带 key 的模型编码集合（诊断用，不参与放行判定）。 */    public List<String> configuredCodes(String providerKey) {
        List<String> out = new ArrayList<>();
        try {
            String raw = config.get(K_PROVIDER_LIST, "");
            if (raw == null || raw.isBlank()) {
                return out;
            }
            JsonNode arr = JSON.readTree(raw);
            if (!arr.isArray()) {
                return out;
            }
            for (JsonNode p : arr) {
                if (!providerKey.equalsIgnoreCase(p.path("key").asText(""))) {
                    continue;
                }
                for (JsonNode m : p.path("models")) {
                    String code = m.path("code").asText("");
                    String k = m.path("apiKey").asText("");
                    if (!code.isBlank() && !k.isBlank()) {
                        out.add(code);
                    }
                }
                return out;
            }
        } catch (Exception e) {
            log.warn("[AI试戴梯队] 读取供应商模型清单失败（provider={}）: {}", providerKey, e.getMessage());
        }
        return out;
    }
}
