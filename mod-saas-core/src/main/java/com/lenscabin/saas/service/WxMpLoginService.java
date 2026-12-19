package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import com.lenscabin.common.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 公众号验证码登录（2026-11-09）。
 *
 * <p>背景：原来 C 端登录走 {@code /api/v1/auth/sms/*}，代码里写死 {@code 123456}，
 * 短信服务商从未接入。现按「由门店自己的公众号推送登录码」重做，短信通道停用。</p>
 *
 * <p>两条路径：</p>
 * <ol>
 *   <li><b>已关注</b>：lc_mp_binding 里查得到该门店的 openid → 直接推模板消息（主路径）</li>
 *   <li><b>未关注</b>：生成带参二维码 → 用户扫码关注 → 回调里拿到 openid 与 scene
 *       → 自动绑定手机号 → 立刻推码。微信只允许给已关注用户发消息，这条路是新用户唯一的入口。</li>
 * </ol>
 *
 * <p>为什么不建 JPA 实体：本服务的两张表由 {@code db/migration_mp_login_20261109.sql}
 * 显式建，走 JdbcTemplate，避免 ddl-auto=update 反向改生产表结构。</p>
 */
@Service
public class WxMpLoginService {
    private static final Logger log = LoggerFactory.getLogger(WxMpLoginService.class);

    private static final String WX_API = "https://api.weixin.qq.com";
    private static final int CODE_TTL_SEC = 300;        // 验证码 5 分钟
    private static final int QR_TTL_SEC = 600;          // 二维码 10 分钟
    private static final int MAX_TRIES = 5;             // 最多错 5 次
    private static final int RESEND_GAP_SEC = 60;       // 同号 60 秒内不许重发
    private static final int HOURLY_CAP = 10;           // 同号每小时最多 10 条
    private static final String PHONE_RE = "^1[3-9]\\d{9}$";
    /** 登录页常驻关注二维码的固定 scene（永久码，只引导关注，不承担手机号绑定） */
    private static final String SUBSCRIBE_SCENE = "subscribe";

    private final JdbcTemplate jdbc;
    private final StoreWechatConfigRepository wechatConfigRepo;
    private final UserRepository userRepo;
    private final RestTemplate rest = new RestTemplate();
    private final ObjectMapper mapper = new ObjectMapper();
    private final SecureRandom rnd = new SecureRandom();

    /** storeId -> access_token（与 merchant 的 MerchantWxMpService 各自缓存；微信允许 5 分钟双活） */
    private final ConcurrentHashMap<Long, TokenCache> tokenCache = new ConcurrentHashMap<>();

    public WxMpLoginService(JdbcTemplate jdbc,
                            StoreWechatConfigRepository wechatConfigRepo,
                            UserRepository userRepo) {
        this.jdbc = jdbc;
        this.wechatConfigRepo = wechatConfigRepo;
        this.userRepo = userRepo;
    }

    private static class TokenCache {
        String token;
        long expiresAt;
    }

    /** 模板消息字段配置 */
    private static class TplCfg {
        String id = "";
        String codeKey = "code";
        String timeKey = "time";
        boolean usable() { return id != null && !id.isEmpty(); }
    }

    /* ============================================================
     * 1. 发码
     * ============================================================ */

    /**
     * 请求登录码。
     *
     * @param storeId 门店ID，可空；空则按手机号在 lc_user 的归属门店兜底
     * @param phone   手机号
     * @param ip      请求方 IP，用于频控留痕
     */
    public Map<String, Object> send(Long storeId, String phone, String ip) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (phone == null || !phone.matches(PHONE_RE)) {
            return fail(r, "请输入正确的手机号");
        }
        Long sid = resolveStore(storeId, phone);
        if (sid == null) {
            r.put("success", false);
            r.put("needStore", true);
            r.put("message", "这个手机号还没在系统里归属任何门店，请先选择门店再获取验证码");
            return r;
        }

        StoreWechatConfig cfg = wechatConfigRepo.findByStoreId(sid).orElse(null);
        if (cfg == null || isBlank(cfg.getMpAppId()) || isBlank(cfg.getMpAppSecret())) {
            return fail(r, "该门店还没有配置公众号（appid / appsecret），收不到验证码，请让门店管理员在后台补配置");
        }

        // 频控：60 秒间隔 + 每小时上限
        Integer recent = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_mp_login_code WHERE phone = ? AND created_at > DATE_SUB(NOW(), INTERVAL ? SECOND)",
                Integer.class, phone, RESEND_GAP_SEC);
        if (recent != null && recent > 0) {
            return fail(r, RESEND_GAP_SEC + " 秒内已经发过一条，请稍后再试");
        }
        Integer hourly = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_mp_login_code WHERE phone = ? AND created_at > DATE_SUB(NOW(), INTERVAL 1 HOUR)",
                Integer.class, phone);
        if (hourly != null && hourly >= HOURLY_CAP) {
            return fail(r, "这个手机号一小时内获取太多次了，请过一会儿再试");
        }

        Map<String, Object> binding = bindingOf(sid, phone);
        boolean subscribed = binding != null && toBool(binding.get("subscribed"));
        String openid = binding == null ? null : str(binding.get("openid"));

        if (subscribed && openid != null) {
            String code = newCode();
            long id = insertCode(sid, phone, code, null, "SENT", null, ip, CODE_TTL_SEC);
            String channel = push(sid, cfg, openid, code);
            if ("NONE".equals(channel)) {
                // 推不出去（模板没配 + 客服消息超出 48 小时窗口）→ 改走扫码关注
                jdbc.update("UPDATE lc_mp_login_code SET status = 'EXPIRED' WHERE id = ?", id);
                markUnsubscribed(sid, openid);
                binding = null;
            } else {
                jdbc.update("UPDATE lc_mp_login_code SET channel = ? WHERE id = ?", channel, id);
                touchBinding(sid, openid);
                r.put("success", true);
                r.put("needQr", false);
                r.put("channel", channel);
                r.put("expireSeconds", CODE_TTL_SEC);
                r.put("message", "TEMPLATE".equals(channel)
                        ? "验证码已发到微信服务号，去公众号消息里看"
                        : "验证码已发到公众号会话（48 小时内互动过才收得到），没收到请点「扫码关注」");
                r.put("hint", cfg.getMpName());
                return r;
            }
        }

        // 未关注 / 推不出去 → 出带参二维码
        String scene = "lg" + sid + rand(12);
        insertCode(sid, phone, null, scene, "WAIT_SUBSCRIBE", "NONE", ip, QR_TTL_SEC);
        String ticket = createQrTicket(cfg, scene, QR_TTL_SEC);
        if (ticket == null) {
            return fail(r, "生成关注二维码失败，可能是公众号 access_token 拿不到，请检查 appid / appsecret 与 IP 白名单");
        }
        r.put("success", true);
        r.put("needQr", true);
        r.put("scene", scene);
        r.put("qrUrl", qrUrl(ticket));
        r.put("expireSeconds", QR_TTL_SEC);
        r.put("mpName", cfg.getMpName());
        r.put("message", "用微信扫一扫关注「" + (isBlank(cfg.getMpName()) ? "门店服务号" : cfg.getMpName())
                + "」，关注后验证码会直接发到公众号，不用再点发送");
        return r;
    }

    /* ============================================================
     * 2. 校验并登录取 userId
     * ============================================================ */

    /** 校验验证码，成功返回 userId；失败 message 直接可展示 */
    public Map<String, Object> verify(Long storeId, String phone, String code) {
        Map<String, Object> r = new LinkedHashMap<>();
        Map<String, Object> ck = checkCode(storeId, phone, code);
        if (!Boolean.TRUE.equals(ck.get("success"))) return ck;

        Long sid = (Long) ck.get("storeId");
        User user = userRepo.findByPhone(phone).orElse(null);
        if (user == null) {
            user = createUser(phone);
        }
        r.put("success", true);
        r.put("message", "登录成功");
        r.put("userId", user.getId());
        r.put("storeId", sid);
        return r;
    }

    /**
     * 只校验并消费验证码，不碰用户 —— 给「重置密码」这类已确定用户身份的场景用。
     * 避免为改密码顺手注册出一个新账号。
     */
    public Map<String, Object> verifyOnly(Long storeId, String phone, String code) {
        return checkCode(storeId, phone, code);
    }

    /** 校验 + 置为已用。成功后返回 storeId */
    private Map<String, Object> checkCode(Long storeId, String phone, String code) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (phone == null || !phone.matches(PHONE_RE)) return fail(r, "请输入正确的手机号");
        if (isBlank(code)) return fail(r, "请输入验证码");

        Long sid = resolveStore(storeId, phone);
        if (sid == null) return fail(r, "找不到这个手机号的归属门店");

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, code, status, tries, expire_at FROM lc_mp_login_code " +
                        "WHERE store_id = ? AND phone = ? AND status = 'SENT' ORDER BY id DESC LIMIT 1", sid, phone);
        if (rows.isEmpty()) {
            return fail(r, "还没有可用的验证码，请先获取");
        }
        Map<String, Object> row = rows.get(0);
        long id = ((Number) row.get("id")).longValue();
        int tries = row.get("tries") == null ? 0 : ((Number) row.get("tries")).intValue();

        if (tries >= MAX_TRIES) {
            jdbc.update("UPDATE lc_mp_login_code SET status = 'LOCKED' WHERE id = ?", id);
            return fail(r, "错误次数太多，这条验证码已作废，请重新获取");
        }
        if (expired(row.get("expire_at"))) {
            jdbc.update("UPDATE lc_mp_login_code SET status = 'EXPIRED' WHERE id = ?", id);
            return fail(r, "验证码已过期，请重新获取");
        }
        // 2026-11-09（P2-5）：码比较改恒定时间（MessageDigest.isEqual），避免逐字节短路泄漏比较位置。
        if (!MessageDigest.isEqual(code.trim().getBytes(StandardCharsets.UTF_8),
                str(row.get("code")).getBytes(StandardCharsets.UTF_8))) {
            jdbc.update("UPDATE lc_mp_login_code SET tries = tries + 1 WHERE id = ?", id);
            int left = MAX_TRIES - (tries + 1);
            return fail(r, "验证码不对" + (left > 0 ? "，还能再试 " + left + " 次" : "，这条已作废"));
        }

        jdbc.update("UPDATE lc_mp_login_code SET status = 'USED', used_at = NOW() WHERE id = ?", id);
        r.put("success", true);
        r.put("storeId", sid);
        return r;
    }

    /* ============================================================
     * 3. 扫码关注回调：绑定 openid 并立刻推码
     * ============================================================ */

    /**
     * 处理扫码事件。
     *
     * @param scene   带参二维码 scene（订阅事件里带 qrscene_ 前缀，这里已剥掉）
     * @param openid  扫码人的 openid
     * @param unionid 可能为空
     * @param scanOnly true=已关注用户直接扫码（SCAN 事件），false=新关注（subscribe 事件，带 EventKey）
     * @return 是否成功绑上并推了码
     */
    public boolean onScan(Long storeId, String scene, String openid, String unionid, boolean scanOnly) {
        if (storeId == null || isBlank(openid)) return false;

        Map<String, Object> pend = null;
        if (!isBlank(scene)) {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, phone, expire_at, status FROM lc_mp_login_code " +
                            "WHERE store_id = ? AND scene = ? ORDER BY id DESC LIMIT 1", storeId, scene);
            if (!rows.isEmpty()) pend = rows.get(0);
        }

        // 没有可用 scene（例如直接在微信里搜号关注了门店号，不是扫登录码进来的）。
        //
        // 2026-11-09（P1-5，方案②：不改 DDL）：这里原来会 INSERT 一条 phone='' 的 binding 记录来「登记 openid」，
        // 但 lc_mp_binding 上有 uk_store_phone(store_id, phone)，空串会互相撞键——同一门店
        // 第二个「直接搜号关注」的用户 openid 根本登记不上，虽然不报错，但行为静默失真。
        // 现改为只 UPDATE 已有记录，影响 0 行就放弃。
        //
        // 副作用（必须让后来者知道）：非扫码关注不再登记 openid。该用户下次点「获取验证码」
        // 仍会走扫码路径（路径 B），扫一次码即完成 openid ↔ 手机号绑定，之后就走已关注路径。
        if (pend == null) {
            int updated = jdbc.update(
                    "UPDATE lc_mp_binding SET subscribed = 1, unionid = COALESCE(?, unionid), unbound_at = NULL " +
                            "WHERE store_id = ? AND openid = ?",
                    unionid, storeId, openid);
            if (updated == 0) {
                log.info("非扫码关注：该 openid 尚无绑定记录，跳过登记（用户下次发码仍走扫码）storeId={} openid={}",
                        storeId, openid);
            }
            return false;
        }

        long codeId = ((Number) pend.get("id")).longValue();
        String phone = str(pend.get("phone"));
        if (expired(pend.get("expire_at"))) {
            jdbc.update("UPDATE lc_mp_login_code SET status = 'EXPIRED' WHERE id = ?", codeId);
            return false;
        }

        /* 绑定：先按 openid 查有没有旧手机号，有就换绑；再按手机号查有没有旧 openid（用户换了微信） */
        jdbc.update("DELETE FROM lc_mp_binding WHERE store_id = ? AND phone = ? AND openid <> ?",
                storeId, phone, openid);
        jdbc.update("INSERT INTO lc_mp_binding(store_id, openid, unionid, phone, subscribed, bound_at) " +
                        "VALUES(?,?,?,?,1,NOW()) " +
                        "ON DUPLICATE KEY UPDATE phone = VALUES(phone), unionid = VALUES(unionid), subscribed = 1, bound_at = NOW()",
                storeId, openid, unionid, phone);

        String code = newCode();
        StoreWechatConfig cfg = wechatConfigRepo.findByStoreId(storeId).orElse(null);
        String channel = cfg == null ? "NONE" : push(storeId, cfg, openid, code);
        if ("NONE".equals(channel)) {
            log.warn("扫码后推码失败 storeId={} openid={}（模板未配且超出客服消息窗口）", storeId, openid);
            return false;
        }
        jdbc.update("UPDATE lc_mp_login_code SET code = ?, status = 'SENT', channel = ?, " +
                        "expire_at = DATE_ADD(NOW(), INTERVAL ? SECOND) WHERE id = ?",
                code, channel, CODE_TTL_SEC, codeId);
        log.info("扫码关注自动发码 storeId={} phone={} channel={}", storeId, maskPhone(phone), channel);
        return true;
    }

    /** 用户取关：标记 subscribed=0，下次发码自动改走扫码路径 */
    public void onUnsubscribe(Long storeId, String openid) {
        if (storeId == null || isBlank(openid)) return;
        jdbc.update("UPDATE lc_mp_binding SET subscribed = 0, unbound_at = NOW() " +
                "WHERE store_id = ? AND openid = ?", storeId, openid);
        log.info("用户取关 storeId={} openid={}", storeId, openid);
    }

    /* ============================================================
     * 4. 查询扫码进度（前端轮询）
     * ============================================================ */
    public Map<String, Object> poll(Long storeId, String phone, String scene) {
        Map<String, Object> r = new LinkedHashMap<>();
        Long sid = resolveStore(storeId, phone);
        if (sid == null) return fail(r, "找不到门店");

        String sql = isBlank(scene)
                ? "SELECT status, channel, expire_at FROM lc_mp_login_code WHERE store_id = ? AND phone = ? ORDER BY id DESC LIMIT 1"
                : "SELECT status, channel, expire_at FROM lc_mp_login_code WHERE store_id = ? AND scene = ? ORDER BY id DESC LIMIT 1";
        List<Map<String, Object>> rows = isBlank(scene)
                ? jdbc.queryForList(sql, sid, phone)
                : jdbc.queryForList(sql, sid, scene);
        if (rows.isEmpty()) return fail(r, "没有待处理的登录请求");

        Map<String, Object> row = rows.get(0);
        String status = str(row.get("status"));
        r.put("success", true);
        r.put("status", status);
        r.put("channel", row.get("channel"));
        r.put("bound", "SENT".equals(status));   // 前端看到 bound=true 就切到「输验证码」
        r.put("message", "SENT".equals(status) ? "已关注并发送，去公众号看验证码"
                : ("WAIT_SUBSCRIBE".equals(status) ? "还没扫，等扫码关注" : "这条请求已失效，重新获取"));
        return r;
    }

    /* ============================================================
     * 5. 登录页常驻关注二维码
     * ============================================================ */

    /**
     * 门店公众号的关注二维码，供登录页常驻展示（长按识别 / 扫码关注）。
     *
     * <p>优先取后台已配置的 {@code mp_qrcode}；为空则实时生成永久带参码并回写该字段，下次直接命中。</p>
     *
     * <p>注意分工：这张码<b>只负责引导关注</b>，不带手机号、不建立绑定。真正的
     * openid ↔ 手机号绑定仍由 {@link #send} 下发的 10 分钟临时带参码完成——
     * 因为 web 页面在展示二维码时并不知道扫码人是谁，绑定必须由「手机号 + 一次性 scene」共同确定。</p>
     */
    public Map<String, Object> subscribeQrcode(Long storeId) {
        Map<String, Object> r = new LinkedHashMap<>();
        Long sid = (storeId != null && storeId > 0) ? storeId : defaultMpStore();
        if (sid == null) {
            return fail(r, "还没有门店配置公众号");
        }
        StoreWechatConfig cfg = wechatConfigRepo.findByStoreId(sid).orElse(null);
        if (cfg == null || isBlank(cfg.getMpAppId())) {
            return fail(r, "该门店还没有配置公众号（appid）");
        }

        String url = cfg.getMpQrcode();
        if (isBlank(url)) {
            String ticket = createLimitQrTicket(cfg, SUBSCRIBE_SCENE);
            if (ticket == null) {
                return fail(r, "二维码生成失败，请检查公众号 appid / appsecret 与 IP 白名单");
            }
            url = qrUrl(ticket);
            try {
                jdbc.update("UPDATE lc_store_wechat_config SET mp_qrcode = ? WHERE store_id = ?", url, sid);
            } catch (Exception e) {
                // 回写失败不影响本次返回，下次再生成一次即可
                log.warn("回写 mp_qrcode 失败 storeId={} {}", sid, e.getMessage());
            }
        }

        String name = isBlank(cfg.getMpName()) ? "门店服务号" : cfg.getMpName();
        r.put("success", true);
        r.put("storeId", sid);
        r.put("mpName", name);
        r.put("qrUrl", url == null ? "" : url);
        r.put("scene", SUBSCRIBE_SCENE);
        r.put("message", "扫码关注「" + name + "」，关注后回本页输入手机号获取验证码");
        return r;
    }

    /** 没传 storeId 时的兜底：取第一个配了公众号且在用的门店 */
    private Long defaultMpStore() {
        List<Long> ids = jdbc.queryForList(
                "SELECT store_id FROM lc_store_wechat_config " +
                        "WHERE mp_app_id IS NOT NULL AND mp_app_id <> '' AND status = 'ACTIVE' " +
                        "ORDER BY store_id LIMIT 1", Long.class);
        return ids.isEmpty() ? null : ids.get(0);
    }

    /* ============================================================
     * 内部：微信 API
     * ============================================================ */

    private String accessToken(StoreWechatConfig cfg) {
        Long sid = cfg.getStoreId();
        TokenCache c = tokenCache.get(sid);
        if (c != null && c.expiresAt > System.currentTimeMillis() + 60_000) return c.token;
        String url = WX_API + "/cgi-bin/token?grant_type=client_credential&appid=" + cfg.getMpAppId()
                + "&secret=" + cfg.getMpAppSecret();
        try {
            JsonNode n = mapper.readTree(rest.getForEntity(url, String.class).getBody());
            if (n.has("access_token")) {
                TokenCache t = new TokenCache();
                t.token = n.get("access_token").asText();
                t.expiresAt = System.currentTimeMillis()
                        + (n.has("expires_in") ? n.get("expires_in").asLong() : 7200) * 1000;
                tokenCache.put(sid, t);
                return t.token;
            }
            log.warn("取 access_token 失败 storeId={} {}", sid, n.path("errmsg").asText());
        } catch (Exception e) {
            log.error("取 access_token 异常 storeId=" + sid, e);
        }
        return null;
    }

    /** 推码：模板消息优先，失败降级客服消息，都不行返回 NONE */
    private String push(Long storeId, StoreWechatConfig cfg, String openid, String code) {
        String token = accessToken(cfg);
        if (token == null) return "NONE";
        TplCfg tpl = tplCfg(cfg);
        if (tpl.usable() && sendTemplate(token, openid, tpl, code)) return "TEMPLATE";
        if (sendCustom(token, openid, code)) return "CUSTOM";
        return "NONE";
    }

    private boolean sendTemplate(String token, String openid, TplCfg tpl, String code) {
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("touser", openid);
            body.put("template_id", tpl.id);
            ObjectNode data = body.putObject("data");
            data.putObject(tpl.codeKey).put("value", code);
            data.putObject(tpl.timeKey).put("value", String.valueOf(CODE_TTL_SEC / 60));
            ResponseEntity<String> resp = rest.postForEntity(
                    WX_API + "/cgi-bin/message/template/send?access_token=" + token, json(body), String.class);
            JsonNode n = mapper.readTree(resp.getBody());
            if (n.path("errcode").asInt(0) == 0) return true;
            log.warn("模板消息失败 errcode={} {}", n.path("errcode").asInt(),
                    n.path("errmsg").asText());
            return false;
        } catch (Exception e) {
            log.error("模板消息异常", e);
            return false;
        }
    }

    private boolean sendCustom(String token, String openid, String code) {
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("touser", openid);
            body.put("msgtype", "text");
            body.putObject("text").put("content",
                    "【登录验证码】" + code + "，" + (CODE_TTL_SEC / 60) + " 分钟内有效。"
                            + "不是本人操作请忽略，客服不会向你要验证码。");
            ResponseEntity<String> resp = rest.postForEntity(
                    WX_API + "/cgi-bin/message/custom/send?access_token=" + token, json(body), String.class);
            JsonNode n = mapper.readTree(resp.getBody());
            if (n.path("errcode").asInt(0) == 0) return true;
            log.warn("客服消息失败 errcode={} {}", n.path("errcode").asInt(), n.path("errmsg").asText());
            return false;
        } catch (Exception e) {
            log.error("客服消息异常", e);
            return false;
        }
    }

    private String createQrTicket(StoreWechatConfig cfg, String scene, int expireSeconds) {
        String token = accessToken(cfg);
        if (token == null) return null;
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("expire_seconds", expireSeconds);
            body.put("action_name", "QR_STR_SCENE");
            body.putObject("action_info").putObject("scene").put("scene_str", scene);
            ResponseEntity<String> resp = rest.postForEntity(
                    WX_API + "/cgi-bin/qrcode/create?access_token=" + token, json(body), String.class);
            JsonNode n = mapper.readTree(resp.getBody());
            if (n.has("ticket")) return n.get("ticket").asText();
            log.warn("生成二维码失败 {}", n.path("errmsg").asText());
        } catch (Exception e) {
            log.error("生成二维码异常", e);
        }
        return null;
    }

    /**
     * 永久关注二维码（{@code QR_LIMIT_STR_SCENE}，无过期）。
     *
     * <p>与 {@link #createQrTicket} 的区别：那张是 10 分钟临时码、scene 逐次随机、承担 openid↔手机号绑定；
     * 这张 scene 固定为 {@link #SUBSCRIBE_SCENE}，只用于登录页常驻展示「扫码关注」。</p>
     */
    private String createLimitQrTicket(StoreWechatConfig cfg, String scene) {
        String token = accessToken(cfg);
        if (token == null) return null;
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("action_name", "QR_LIMIT_STR_SCENE");
            body.putObject("action_info").putObject("scene").put("scene_str", scene);
            ResponseEntity<String> resp = rest.postForEntity(
                    WX_API + "/cgi-bin/qrcode/create?access_token=" + token, json(body), String.class);
            JsonNode n = mapper.readTree(resp.getBody());
            if (n.has("ticket")) return n.get("ticket").asText();
            log.warn("生成永久关注二维码失败 {}", n.path("errmsg").asText());
        } catch (Exception e) {
            log.error("生成永久关注二维码异常", e);
        }
        return null;
    }

    private String qrUrl(String ticket) {
        try {
            return "https://mp.weixin.qq.com/cgi-bin/showqrcode?ticket="
                    + URLEncoder.encode(ticket, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 回调验签：SHA1(sort(token, timestamp, nonce))。没配 mpToken 时一律拒绝，不再用 appId 顶替。
     *
     * <p>2026-11-09：<b>当前无调用方</b>（site-api 那份重复的 {@code WxMpCallbackController} 已删除，
     * 生产回调统一走 merchant）。保留给未来独立回调与单测用。
     * 注意：与 merchant 的 {@code MerchantWxMpService#checkSignature} 策略不同——
     * 那边 mp_token 为空时会退回 mp_app_id 做向后兼容，这里直接拒绝。两者切勿合并。</p>
     */
    public boolean checkSignature(Long storeId, String signature, String timestamp, String nonce) {
        StoreWechatConfig cfg = wechatConfigRepo.findByStoreId(storeId).orElse(null);
        String token = cfg == null ? null : cfg.getMpToken();
        if (isBlank(token)) {
            log.warn("门店 {} 没配 mp_token，公众号回调验签跳过（拒绝）。请在后台补 Token", storeId);
            return false;
        }
        try {
            String[] arr = {token, timestamp, nonce};
            Arrays.sort(arr);
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest((arr[0] + arr[1] + arr[2]).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : d) hex.append(String.format("%02x", b));
            return hex.toString().equalsIgnoreCase(signature);
        } catch (Exception e) {
            return false;
        }
    }

    private HttpEntity<String> json(Object body) {
        try {
            HttpHeaders h = new HttpHeaders();
            h.setContentType(MediaType.APPLICATION_JSON);
            return new HttpEntity<>(mapper.writeValueAsString(body), h);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /* ============================================================
     * 内部：库与配置
     * ============================================================ */

    /** 模板消息字段配置，读 template_msg_config 里的 loginCode 节点 */
    private TplCfg tplCfg(StoreWechatConfig cfg) {
        TplCfg t = new TplCfg();
        String raw = cfg.getTemplateMsgConfig();
        if (isBlank(raw)) return t;
        try {
            JsonNode root = mapper.readTree(raw);
            JsonNode n = root.path("loginCode");
            if (!n.isMissingNode() && !n.isNull()) {
                t.id = n.path("templateId").asText("");
                t.codeKey = n.path("codeKey").asText("code");
                t.timeKey = n.path("timeKey").asText("time");
            }
            if (t.id.isEmpty()) t.id = root.path("loginCodeTemplateId").asText("");
        } catch (Exception e) {
            log.warn("template_msg_config 不是合法 JSON，按未配置处理：{}", e.getMessage());
        }
        return t;
    }

    /**
     * storeId 没传时，按手机号在 lc_user 的归属门店兜底。
     *
     * <p>2026-11-09（P1-1）：{@code site_id=0} 属于「没有归属门店」，必须返回 null 让调用方
     * 走 {@code needStore} 引导文案；原实现会把 0 原样返回，用户看到的是
     * 「该门店还没有配置公众号」，误导排查方向。</p>
     */
    private Long resolveStore(Long storeId, String phone) {
        if (storeId != null && storeId > 0) return storeId;
        if (isBlank(phone)) return null;
        Long siteId = userRepo.findByPhone(phone).map(User::getSiteId).orElse(null);
        return siteId != null && siteId > 0 ? siteId : null;
    }

    private Map<String, Object> bindingOf(Long storeId, String phone) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT openid, subscribed, unionid FROM lc_mp_binding " +
                        "WHERE store_id = ? AND phone = ? AND unbound_at IS NULL LIMIT 1", storeId, phone);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void markUnsubscribed(Long storeId, String openid) {
        jdbc.update("UPDATE lc_mp_binding SET subscribed = 0 WHERE store_id = ? AND openid = ?", storeId, openid);
    }

    private void touchBinding(Long storeId, String openid) {
        jdbc.update("UPDATE lc_mp_binding SET last_msg_at = NOW() WHERE store_id = ? AND openid = ?", storeId, openid);
    }

    private long insertCode(Long storeId, String phone, String code, String scene, String status,
                            String channel, String ip, int ttlSec) {
        jdbc.update("INSERT INTO lc_mp_login_code(store_id, phone, code, scene, status, channel, tries, ip, expire_at) " +
                        "VALUES(?,?,?,?,?,?,0,?, DATE_ADD(NOW(), INTERVAL ? SECOND))",
                storeId, phone, code, scene, status, channel, ip, ttlSec);
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        return id == null ? 0L : id;
    }

    private User createUser(String phone) {
        User u = new User();
        u.setPhone(phone);
        u.setNickname("用户" + phone.substring(phone.length() - 4));
        u.setRole("CUSTOMER");
        u.setStatus("ACTIVE");
        u.setMemberLevel("NORMAL");
        u.setPoints(0);
        // 与 PhoneAuthController 同一占位散列，用户没有可用密码，只能走验证码
        u.setPassword("$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy");
        u.setCreatedAt(LocalDateTime.now());
        u.setUpdatedAt(LocalDateTime.now());
        return userRepo.save(u);
    }

    /* ============================================================
     * 内部：小工具
     * ============================================================ */

    private String newCode() {
        return String.format("%06d", rnd.nextInt(1_000_000));
    }

    private String rand(int len) {
        String cs = "abcdefghijkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) sb.append(cs.charAt(rnd.nextInt(cs.length())));
        return sb.toString();
    }

    private boolean expired(Object expireAt) {
        if (expireAt == null) return true;
        try {
            LocalDateTime t = (expireAt instanceof java.sql.Timestamp ts)
                    ? ts.toLocalDateTime()
                    : LocalDateTime.parse(String.valueOf(expireAt).replace(' ', 'T'));
            return LocalDateTime.now().isAfter(t);
        } catch (Exception e) {
            return false;
        }
    }

    private static Map<String, Object> fail(Map<String, Object> r, String msg) {
        r.put("success", false);
        r.put("message", msg);
        return r;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static boolean toBool(Object o) {
        if (o == null) return false;
        if (o instanceof Boolean b) return b;
        if (o instanceof Number n) return n.intValue() != 0;
        return "1".equals(String.valueOf(o)) || "true".equalsIgnoreCase(String.valueOf(o));
    }

    private static String maskPhone(String p) {
        return p == null || p.length() < 7 ? p : p.substring(0, 3) + "****" + p.substring(p.length() - 4);
    }
}
