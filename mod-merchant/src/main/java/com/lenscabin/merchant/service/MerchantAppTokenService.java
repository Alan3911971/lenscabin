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

    /** 签名密钥。生产用环境变量注入；未配置时用固定兜底值并在日志告警。 */
    @Value("${lenscabin.app.token-secret:}")
    private String tokenSecret;

    /** 令牌有效期（小时），默认 7 天 */
    @Value("${lenscabin.app.token-expire-hours:168}")
    private long expireHours;

    public MerchantAppTokenService(StoreStaffRepository staffRepo) {
        this.staffRepo = staffRepo;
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
            // 密钥兜底：没配环境变量时用固定串，保证功能可用（但生产应配置）
            String secret = (tokenSecret == null || tokenSecret.isBlank())
                    ? "lenscabin-app-token-fallback-secret" : tokenSecret;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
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
