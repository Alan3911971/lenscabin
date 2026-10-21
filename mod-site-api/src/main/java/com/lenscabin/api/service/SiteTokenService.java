package com.lenscabin.api.service;

import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.repository.SaasConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * C 端（PC 站 / 微信小程序 / 抖音小程序）令牌服务。
 *
 * <p><b>为什么新建（2026-10-21）：</b>原 token 由前端自拼 {@code 'site_' + userId + '_' + Date.now()}，
 * 后端 {@code ApiAuthController.resolveUserId} 只 split 取 userId，不校验签名也不校验过期 ——
 * 任何登录过的人都能伪造任意 userId 冒用身份（会员余额、积分、裂变提现、订单全受影响）。
 *
 * <p><b>为什么手写 HMAC 而不引 jjwt：</b>与店员端 {@code MerchantAppTokenService} 保持同一思路
 * （见共享记忆 2026-10-17「别改回 jjwt」）—— 项目不引第三方 JWT 库，用 JDK 自带 {@link Mac} 手写，
 * 签名强度与 HS256 等价，零新增依赖。
 *
 * <p><b>令牌结构：</b>{@code site_{userId}_{ts}_{sig}}，共 4 段。
 * <ul>
 *   <li>第 4 段 {@code sig} = HEX(HmacSHA256("{userId}.{ts}", secret)) 取前 32 位</li>
 *   <li>为保持 4 段结构，hex 是纯字母数字，不会出现下划线，{@code split("_")} 安全</li>
 *   <li>过期时间 {@code ts + ttlDays}，默认 30 天</li>
 *   <li>无状态：服务端不存 token，过期靠 ts 校验</li>
 * </ul>
 *
 * <p><b>兼容期（重要）：</b>旧 3 段无签名 token 是否放行由 {@code site.token.strict} 控制，
 * 默认 {@code false}（放行 + WARN 日志），观察日志确认旧格式绝迹后再切 {@code true}。
 * 这样后端可以先上线、前端陆续改，不会打断任何存量登录。
 */
@Service
public class SiteTokenService {

    private static final Logger log = LoggerFactory.getLogger(SiteTokenService.class);

    /** 配置键：签名密钥（存 lc_saas_config，全部实例读同一份，避免多实例密钥不一致） */
    private static final String CFG_SECRET = "site.token.secret";
    /** 配置键：兼容期开关。true = 拒绝旧 3 段无签名 token */
    private static final String CFG_STRICT = "site.token.strict";
    /** 配置键：令牌有效期（天） */
    private static final String CFG_TTL_DAYS = "site.token.ttl_days";

    private static final String PREFIX = "site_";
    private static final int SIG_LEN = 32;
    private static final int DEFAULT_TTL_DAYS = 30;

    private final SaasConfigRepository saasConfigRepo;

    /** 密钥二级兜底：DB 不可用时用配置值；再不可用则启动时随机的进程内密钥（重启即失效，最安全） */
    @Value("${lenscabin.site.token-secret:}")
    private String configSecret;

    /** 进程内随机兜底密钥 —— DB 与配置文件都没有时的最后手段 */
    private final String processSecret = randomSecret();

    /** 已解析的 DB 密钥缓存（避免每次请求都查库）；带 TTL，便于改配置后不重启即可生效 */
    private volatile String cachedSecret;
    private volatile long cachedAt;
    /** 密钥缓存有效期：60 秒。改 lc_saas_config 后最多 1 分钟自动生效，不需要重启服务 */
    private static final long SECRET_CACHE_MS = 60_000L;

    public SiteTokenService(SaasConfigRepository saasConfigRepo) {
        this.saasConfigRepo = saasConfigRepo;
    }

    /**
     * 静态持有器 —— 用于让 {@code ApiAuthController.resolveUserId}（public static，12 处调用方）
     * 在不改签名、不改调用方的前提下拿到本 Bean。
     * <p>为什么这样做：改成实例方法要动 3 个 Controller 的 12 处调用 + 各自的构造注入，
     * 改动面大且容易漏；保持静态签名内部转发，改动面最小、零调用方感知。
     */
    private static final class HOLDER {
        private static volatile SiteTokenService bean;
    }

    /** 由 Spring 在依赖注入完成后回调，比在构造器里赋值更安全（代理/顺序问题） */
    @jakarta.annotation.PostConstruct
    void registerHolder() {
        HOLDER.bean = this;
    }

    /** 供静态方法取 Bean；Spring 未初始化完成时返回 null（调用方需容忍） */
    public static SiteTokenService instance() {
        return HOLDER.bean;
    }

    /**
     * 为 C 端用户签发令牌。
     * @param userId 用户 id（lc_user.id）
     * @return {@code site_{userId}_{ts}_{sig}}；userId 为空返回 null
     */
    public String issue(Long userId) {
        if (userId == null) return null;
        long ts = System.currentTimeMillis();
        String sig = sign(userId + "." + ts);
        return PREFIX + userId + "_" + ts + "_" + sig;
    }

    /**
     * 校验新格式令牌（4 段带签名）。
     * @return 校验通过返回 userId；签名不符 / 超期 / 格式错误一律 null
     */
    public Long verify(String token) {
        if (token == null || token.isBlank()) return null;
        String t = stripBearer(token);
        if (!t.startsWith(PREFIX)) return null;
        String[] parts = t.split("_");
        // 新格式必须恰好 4 段：["site","<userId>","<ts>","<sig>"]
        // 注意 split 后 parts[0] 是 "site"（不是空串），userId 在 parts[1]
        if (parts.length != 4) return null;          // 不是新格式
        Long userId;
        long ts;
        try {
            userId = Long.valueOf(parts[1]);
            ts = Long.parseLong(parts[2]);
        } catch (NumberFormatException e) {
            return null;
        }
        // 1) 签名比对（常数时间，防时序侧信道）
        String expect = sign(userId + "." + ts);
        if (!MessageDigest.isEqual(expect.getBytes(StandardCharsets.UTF_8),
                                   parts[3].getBytes(StandardCharsets.UTF_8))) {
            log.warn("site token 签名校验失败 userId={} ts={} —— 疑似伪造或密钥变更", userId, ts);
            return null;
        }
        // 2) 过期校验
        if (System.currentTimeMillis() > ts + ttlDays() * 86_400_000L) {
            log.debug("site token 已过期 userId={} ts={}", userId, ts);
            return null;
        }
        return userId;
    }

    /**
     * 判断 token 是否为新格式（4 段带签名）。供兼容期分支使用。
     * <p>除段数外还校验前两段可解析为数字、签名段长度正确，
     * 避免把形如 {@code site_a_b_c} 的脏 token 误判成新格式去走验签。
     */
    public boolean isSignedFormat(String token) {
        if (token == null) return false;
        String t = stripBearer(token);
        if (!t.startsWith(PREFIX)) return false;
        String[] parts = t.split("_");
        if (parts.length != 4) return false;
        try {
            Long.parseLong(parts[1]);
            Long.parseLong(parts[2]);
            return parts[3].length() == SIG_LEN;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * 兼容期开关。true = 拒绝旧 3 段无签名 token。
     * 读不到配置时返回 false（宁可放行也不误杀全线登录）。
     */
    public boolean isStrict() {
        return "true".equalsIgnoreCase(readConfig(CFG_STRICT, "false").trim());
    }

    /**
     * 记录旧格式 token 的使用（兼容期观测用，方便确认何时可以切 strict）。
     * <p>按 userId 去重 + 每 5 分钟最多打一次，避免存量客户端每请求刷一条 WARN 打爆日志。
     */
    public void warnLegacy(String token, Long userId) {
        long now = System.currentTimeMillis();
        Long last = legacyWarnedAt.get(userId);
        if (last != null && now - last < LEGACY_WARN_INTERVAL_MS) return;
        legacyWarnedAt.put(userId, now);
        log.warn("site token 使用旧格式（无签名）userId={} —— 兼容期放行，切换 site.token.strict=true 后将拒绝；"
                 + "请确认该端已升级到新 token。token 前 24 字符={}", userId, preview(token));
    }

    /** 旧格式告警去重：userId -> 上次告警时间 */
    private static final java.util.concurrent.ConcurrentHashMap<Long, Long> legacyWarnedAt
            = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long LEGACY_WARN_INTERVAL_MS = 5 * 60_000L;

    // ---------- 内部 ----------

    /** 取签名密钥：DB > 配置文件 > 进程随机（结果缓存 60 秒，改配置后无需重启） */
    private String secret() {
        long now = System.currentTimeMillis();
        String s = cachedSecret;
        if (s != null && now - cachedAt < SECRET_CACHE_MS) return s;
        synchronized (this) {
            if (cachedSecret != null && System.currentTimeMillis() - cachedAt < SECRET_CACHE_MS) {
                return cachedSecret;
            }
            String fromDb = readConfig(CFG_SECRET, null);
            if (fromDb != null && !fromDb.isBlank()) {
                cachedSecret = fromDb.trim();
            } else if (configSecret != null && !configSecret.isBlank()) {
                cachedSecret = configSecret.trim();
                log.info("site token 密钥来自配置文件（建议迁到 lc_saas_config.{}）", CFG_SECRET);
            } else {
                cachedSecret = processSecret;
                log.error("★★ site token 密钥未配置！正在使用进程内随机密钥 —— 服务重启后所有已签发 token 失效。"
                          + "请在生产执行：INSERT INTO lc_saas_config(config_key,config_value,description) "
                          + "VALUES('{}','<随机串>','C端token签名密钥');", CFG_SECRET);
            }
            cachedAt = System.currentTimeMillis();
            return cachedSecret;
        }
    }

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(raw.length * 2);
            for (byte b : raw) hex.append(String.format("%02x", b));
            return hex.substring(0, SIG_LEN);
        } catch (Exception e) {
            throw new IllegalStateException("site token HMAC 计算失败", e);
        }
    }

    private long ttlDays() {
        try {
            return Long.parseLong(readConfig(CFG_TTL_DAYS, String.valueOf(DEFAULT_TTL_DAYS)).trim());
        } catch (NumberFormatException e) {
            return DEFAULT_TTL_DAYS;
        }
    }

    /** 读 lc_saas_config；查不到或出错返回 def（不抛异常，配置缺失不能拖垮登录） */
    private String readConfig(String key, String def) {
        try {
            return saasConfigRepo.findByConfigKey(key)
                    .map(SaasConfig::getConfigValue)
                    .orElse(def);
        } catch (Exception e) {
            log.warn("读取 lc_saas_config.{} 失败，使用默认值 {}: {}", key, def, e.getMessage());
            return def;
        }
    }

    private String stripBearer(String token) {
        String t = token.trim();
        return t.startsWith("Bearer ") ? t.substring(7).trim() : t;
    }

    private String preview(String token) {
        if (token == null) return "null";
        return token.length() <= 24 ? token : token.substring(0, 24) + "...";
    }

    private static String randomSecret() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
