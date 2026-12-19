package com.lenscabin.merchant.service;

import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.StoreStaffRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 店员端 App 令牌服务（2026-10-17 新建）
 *
 * <p>为什么不用 session cookie：
 * 店员端 App 后续要套壳（WebView），跨端 cookie 限制多、过期行为不可控。
 * 走 header 里的 token 更稳（原生 App / H5 / 小程序都能带）。
 *
 * <p>为什么不用 jjwt 依赖：
 * 项目里没有 JWT 库，引第三方依赖要过供应链审查。这里用 JDK 自带的
 * {@link Mac} (HmacSHA256) 手写，零新增依赖，签名强度与 HS256 JWT 等价。
 *
 * <p>令牌结构：{@code base64(payloadJson) + "." + base64(hmacSha256(payload))}
 * <ul>
 *   <li>payload 含 staffId / storeId / role / guideProfileId / 签发时间 / 过期时间</li>
 *   <li>过期时间默认 7 天，可配置</li>
 *   <li>服务端不存 token（无状态），员工被停用/改权限后由校验层复查 DB</li>
 * </ul>
 */
@Service
public class MerchantAppTokenService {

    private final StoreStaffRepository staffRepo;

    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger(MerchantAppTokenService.class);

    /**
     * 签名密钥。**生产必须由外部配置注入**（≥32 字符）。
     *
     * <p>2026-11-09 改动：删除了原先的固定兜底串 {@code lenscabin-app-token-fallback-secret}。
     * 那段代码让任何拿到仓库的人都能在本地算出一个 HMAC，当店长调生产接口——
     * 叠加写接口原本零角色校验，等于直接能提现打款。属于 P0。
     */
    @Value("${lenscabin.app.token-secret:}")
    private String tokenSecret;

    /** 当前激活的 profile，用于判断是否生产环境（生产缺密钥必须拒绝启动） */
    @Value("${spring.profiles.active:}")
    private String activeProfiles;

    /** 令牌有效期（小时），默认 7 天 */
    @Value("${lenscabin.app.token-expire-hours:168}")
    private long expireHours;

    /** 密钥最小长度：32 字符（HmacSHA256 的块长是 64 字节，但 32 字符已远超暴力破解成本） */
    private static final int MIN_SECRET_LEN = 32;

    /** 历史上用过的那条兜底串——即便有人把它写进配置也一律拒绝 */
    private static final String LEGACY_FALLBACK = "lenscabin-app-token-fallback-secret";

    public MerchantAppTokenService(StoreStaffRepository staffRepo) {
        this.staffRepo = staffRepo;
    }

    /**
     * 启动即校验密钥，缺失/过短直接让 Spring 启动失败（fail-closed）。
     *
     * <p>为什么不在 {@code hmac()} 里做兜底：兜底会让「忘配密钥」变成静默的降级，
     * 而这里的降级等价于「全世界都能签发店长令牌」。宁可起不来，也不能带病运行。
     *
     * <p>非生产 profile（本地开发/单测）允许缺省：生成进程内随机密钥并告警。
     * 副作用是重启后本地已签发的令牌全部失效——这在开发环境是可接受的，
     * 反而是安全的默认值（而不是所有人共用一个写死在仓库里的串）。
     */
    @jakarta.annotation.PostConstruct
    void initSecret() {
        if (tokenSecret != null) tokenSecret = tokenSecret.trim();
        boolean prod = isProdProfile();

        if (tokenSecret == null || tokenSecret.isEmpty()) {
            if (prod) {
                throw new IllegalStateException(
                        "缺少配置 lenscabin.app.token-secret：店员端 App 令牌签名密钥未注入。"
                                + "生产环境禁止使用任何内置/兜底密钥（否则任何人可伪造店长令牌）。"
                                + "请在外部配置（application-factory-prod.yml）加入 32 字符以上随机串后重启："
                                + "openssl rand -base64 32");
            }
            tokenSecret = randomSecret();
            LOG.warn("未配置 lenscabin.app.token-secret，非生产环境（profiles={}）已生成进程内随机密钥；"
                    + "重启后已签发的 App 令牌全部失效。", activeProfiles);
            return;
        }

        if (LEGACY_FALLBACK.equals(tokenSecret)) {
            throw new IllegalStateException(
                    "lenscabin.app.token-secret 仍在使用历史兜底串，该值已公开在仓库历史里，必须更换为随机串");
        }
        if (tokenSecret.length() < MIN_SECRET_LEN) {
            throw new IllegalStateException(
                    "lenscabin.app.token-secret 长度不足 " + MIN_SECRET_LEN + " 字符（当前 " + tokenSecret.length()
                            + "），随机性不足，请用 openssl rand -base64 32 重新生成");
        }
        LOG.info("App 令牌签名密钥已加载（来源：外部配置，长度 {}）", tokenSecret.length());
    }

    private boolean isProdProfile() {
        if (activeProfiles == null) return false;
        for (String p : activeProfiles.split(",")) {
            String s = p.trim().toLowerCase();
            if (s.equals("prod") || s.startsWith("prod-") || s.endsWith("-prod")) return true;
        }
        return false;
    }

    private static String randomSecret() {
        byte[] b = new byte[32];
        new java.security.SecureRandom().nextBytes(b);
        return Base64.getEncoder().encodeToString(b);
    }

    /**
     * 为门店员工签发令牌。
     * @return token 字符串；staff 为 null 时返回 null
     */
    public String issue(StoreStaff staff) {
        if (staff == null) return null;
        long now = System.currentTimeMillis();
        long exp = now + expireHours * 3600_000L;

        StringBuilder sb = new StringBuilder();
        sb.append("{\"sid\":").append(staff.getId())
          .append(",\"storeId\":").append(staff.getStoreId() == null ? "null" : staff.getStoreId())
          .append(",\"role\":\"").append(escape(staff.getRole())).append("\"")
          .append(",\"gp\":").append(staff.getGuideProfileId() == null ? "null" : staff.getGuideProfileId())
          .append(",\"iat\":").append(now)
          .append(",\"exp\":").append(exp)
          .append("}");

        String payload = base64Url(sb.toString().getBytes(StandardCharsets.UTF_8));
        String sig = base64Url(hmac(payload.getBytes(StandardCharsets.UTF_8)));
        return payload + "." + sig;
    }

    /**
     * 校验令牌并返回其中的信息。
     * @return 校验通过返回 payload 字段；失败返回 null
     */
    public Map<String, Object> verify(String token) {
        if (token == null || token.isBlank()) return null;
        String t = token.startsWith("Bearer ") ? token.substring(7).trim() : token.trim();
        int dot = t.indexOf('.');
        if (dot <= 0 || dot >= t.length() - 1) return null;

        String payload = t.substring(0, dot);
        String sig = t.substring(dot + 1);

        // 1) 签名必须匹配（防篡改）
        String expect = base64Url(hmac(payload.getBytes(StandardCharsets.UTF_8)));
        if (!MessageDigest.isEqual(expect.getBytes(StandardCharsets.UTF_8),
                                  sig.getBytes(StandardCharsets.UTF_8))) {
            return null;
        }

        // 2) 解析 payload
        Map<String, Object> map;
        try {
            String json = new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8);
            map = parseFlatJson(json);
        } catch (Exception e) {
            return null;
        }

        // 3) 过期检查
        Object expObj = map.get("exp");
        if (expObj == null) return null;
        long exp;
        try {
            exp = Long.parseLong(expObj.toString());
        } catch (NumberFormatException e) {
            return null;
        }
        if (System.currentTimeMillis() > exp) return null;

        // 4) 复查员工状态：无状态令牌的代价 —— 员工被停用后要立即失效
        Object sidObj = map.get("sid");
        if (sidObj == null) return null;
        Long staffId;
        try {
            staffId = Long.parseLong(sidObj.toString());
        } catch (NumberFormatException e) {
            return null;
        }
        StoreStaff staff = staffRepo.findById(staffId).orElse(null);
        if (staff == null || !"ACTIVE".equals(staff.getStatus())) return null;

        // 5) 权限以 DB 为准（防止令牌签发后权限被改）
        map.put("role", staff.getRole());
        map.put("storeId", staff.getStoreId());
        map.put("gp", staff.getGuideProfileId());
        return map;
    }

    /** 从请求头 Authorization 或 query token 参数里取令牌 */
    public String extract(jakarta.servlet.http.HttpServletRequest request) {
        String h = request.getHeader("Authorization");
        if (h != null && !h.isBlank()) return h.startsWith("Bearer ") ? h.substring(7).trim() : h.trim();
        String q = request.getParameter("token");
        return (q == null || q.isBlank()) ? null : q.trim();
    }

    // ---------- 内部工具 ----------

    private byte[] hmac(byte[] data) {
        try {
            // 密钥由 initSecret() 保证非空；这里不再接受任何兜底值（原兜底串已删除，属 P0 缺陷）
            if (tokenSecret == null || tokenSecret.isBlank()) {
                throw new IllegalStateException("App 令牌签名密钥未初始化");
            }
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(tokenSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(data);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC 计算失败", e);
        }
    }

    private String base64Url(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /**
     * 极简扁平 JSON 解析（payload 结构是固定的单层 key:value，全是数字/字符串）。
     * 特意不引 JSON 库：这里的格式是我们自己生成的，格式可控。
     */
    private Map<String, Object> parseFlatJson(String json) {
        Map<String, Object> out = new LinkedHashMap<>();
        String body = json.trim();
        if (body.startsWith("{")) body = body.substring(1);
        if (body.endsWith("}")) body = body.substring(0, body.length() - 1);
        int i = 0;
        while (i < body.length()) {
            int k1 = body.indexOf('"', i);
            if (k1 < 0) break;
            int k2 = body.indexOf('"', k1 + 1);
            if (k2 < 0) break;
            String key = body.substring(k1 + 1, k2);
            int colon = body.indexOf(':', k2);
            if (colon < 0) break;
            int p = colon + 1;
            while (p < body.length() && body.charAt(p) == ' ') p++;
            if (p >= body.length()) break;
            if (body.charAt(p) == '"') {
                int v1 = body.indexOf('"', p + 1);
                if (v1 < 0) break;
                out.put(key, body.substring(p + 1, v1));
                i = v1 + 1;
            } else {
                int v2 = body.indexOf(',', p);
                if (v2 < 0) v2 = body.length();
                String val = body.substring(p, v2).trim();
                if ("null".equals(val)) out.put(key, null);
                else out.put(key, val);
                i = v2;
            }
            int next = body.indexOf(',', i);
            if (next < 0) break;
            i = next + 1;
        }
        return out;
    }
}
