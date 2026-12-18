package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.PlatformAccount;
import com.lenscabin.common.repository.PlatformAccountRepository;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 店主端 App — 平台账号扫码绑定（2026-12-02 新建）。
 *
 * <p><b>背景</b>：PC 商家后台（{@link MerchantPlatformAccountController}）有完整的扫码绑定链路，
 * 但那是 session 鉴权、只有一个「门店上下文」，App 端（token 鉴权）此前<b>一个接口都没有</b>，
 * 店主在小程序里既看不到自己绑了哪些号，也没法给自己的视频号/抖音扫码。
 *
 * <p><b>多店主隔离（本轮最关键的一点）</b>：PC 端「主号」的槽位是裸平台名（如 {@code 视频号}），
 * 登录态目录是 {@code profiles/channels_userdata}。这个目录是 2026-09 为本店自用建的单例目录，
 * 一旦两个店主都绑「主号」，两个店的登录态会写进同一个 Chromium profile、互相覆盖。
 * 因此本控制器<b>永不使用 default 槽位</b>：每次绑定都生成
 * {@code s<storeId>_<平台小写>_<时间戳36进制>} 作为 accountKey，
 * 脚本侧槽位随之变成 {@code 视频号__s1_channels_xxx}，
 * 登录态落在 {@code profiles/channels_userdata__s1_channels_xxx}，跨店天然隔离。
 *
 * <p><b>扫码回调</b>：脚本 {@code scan_bind.py} 登录成功后回调 PC 的 {@code bind-scan}，
 * 该接口按「槽位归属」决定写到哪个门店。所以这里必须把 {@code SLOT_OWNER} 登记成
 * 同一个静态表（{@link MerchantPlatformAccountController#SLOT_OWNER}），
 * 否则回调会因查不到归属而回落到门店 1，把别家店主的号绑到自己名下。
 */
@RestController
@RequestMapping("/merchant/api/app/platform-accounts")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppPlatformAccountController {

    private static final Logger log = LoggerFactory.getLogger(MerchantAppPlatformAccountController.class);

    /** 本链路负责的六平台，与发布器 SUPPORTED_PLATFORMS 一一对应 */
    private static final List<String> SIX = List.of(
            "DOUYIN", "KUAISHOU", "CHANNELS", "XIAOHONGSHU", "BILIBILI", "TOUTIAO");

    /** 单平台账号上限：防止误点「新增账号」堆一堆死号 */
    private static final int MAX_ACCOUNTS_PER_PLATFORM = 3;

    private final PlatformAccountRepository accountRepo;
    /** 复用 PC 侧的实例方法（findAccount / toMap），保证两端展示与判定完全一致 */
    private final MerchantPlatformAccountController pc;

    public MerchantAppPlatformAccountController(PlatformAccountRepository accountRepo,
                                                MerchantPlatformAccountController pc) {
        this.accountRepo = accountRepo;
        this.pc = pc;
    }

    private Long storeId() {
        Long id = MerchantAppContext.currentStoreId();
        return id;
    }

    /** 本店六平台已绑账号（含未绑平台占位，前端直接渲染九宫格） */
    @GetMapping
    public Map<String, Object> list() {
        Long storeId = storeId();
        if (storeId == null) return Map.of("success", false, "message", "登录已过期，请重新登录");
        List<Map<String, Object>> platforms = new ArrayList<>();
        for (String code : SIX) {
            String name = MerchantPlatformAccountController.PLATFORMS.get(code);
            List<Map<String, Object>> accounts = new ArrayList<>();
            for (PlatformAccount a : accountRepo.findByStoreIdAndPlatformOrderByIdAsc(storeId, code)) {
                /* 老单例号一律不展示：2026-09 建店时每个平台插了一条 key=default 的占位记录，
                   后来 PC 侧又沿用了 default。这类号全部落在 profiles/<平台>_userdata 这一个
                   共享目录上，两个店主绑了会静默互相覆盖登录态 —— 所以「店主自己的号」只认
                   小程序扫码生成的那种 accountKey（s<storeId>_<平台>_<36进制时间戳>）。 */
                boolean shell = MerchantPlatformAccountController.DEFAULT_KEY
                        .equals(MerchantPlatformAccountController.keyOf(a));
                if (shell) continue;
                Map<String, Object> m = pc.toMap(a);
                // LocalDateTime 默认被 Jackson 序列化成数组，手机端要的是可读文本
                m.put("lastActiveAt", fmt(a.getLastActiveAt()));
                m.put("bindAt", fmt(a.getBindAt()));
                accounts.add(m);
            }
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("platform", code);
            p.put("platformName", name);
            p.put("scannable", MerchantPlatformAccountController.SCAN_SUPPORTED.contains(code));
            p.put("accounts", accounts);
            p.put("bound", !accounts.isEmpty());
            p.put("hasValid", accounts.stream().anyMatch(m -> "VALID".equals(m.get("loginState"))));
            platforms.add(p);
        }
        return Map.of("success", true, "platforms", platforms);
    }

    private static String fmt(LocalDateTime t) {
        return t == null ? null : t.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    /** 启动扫码：生成门店唯一的 accountKey，登记槽位归属，起脚本 */
    @PostMapping("/scan-start")
    public Map<String, Object> scanStart(@RequestBody Map<String, Object> body) {
        Long storeId = storeId();
        if (storeId == null) return Map.of("success", false, "message", "登录已过期，请重新登录");

        String code = body.get("platform") == null ? "" : body.get("platform").toString();
        code = MerchantPlatformAccountController.normCode(code);
        String name = MerchantPlatformAccountController.PLATFORMS.get(code);
        if (name == null) return Map.of("success", false, "message", "不支持的平台: " + code);
        if (!SIX.contains(code)) return Map.of("success", false, "message", name + " 暂不支持发布，未开放绑定");
        if (!MerchantPlatformAccountController.SCAN_SUPPORTED.contains(code)) {
            return Map.of("success", false, "message", name + " 暂不支持扫码绑定");
        }

        // 绑定数量闸门
        List<PlatformAccount> exists = accountRepo.findByStoreIdAndPlatformOrderByIdAsc(storeId, code);
        long active = exists.stream().filter(a -> "ACTIVE".equals(a.getStatus())).count();
        if (active >= MAX_ACCOUNTS_PER_PLATFORM) {
            return Map.of("success", false, "message", name + " 最多绑定 " + MAX_ACCOUNTS_PER_PLATFORM + " 个账号，请先解绑不用的");
        }

        /* 跨店互斥：同一 slot 若别的门店正在扫，直接拒绝而不是抢过来。
           slot 由唯一 accountKey 决定，正常情况下不会撞，这里兜住并发与重放。 */
        String accountKey = newKey(storeId, code);
        String slot = MerchantPlatformAccountController.slotOf(name, accountKey);
        Long owner = MerchantPlatformAccountController.ownerOf(slot);
        if (owner != null && !owner.equals(storeId)) {
            return Map.of("success", false, "message", "该平台正在被其它门店扫码绑定，请稍后再试");
        }
        MerchantPlatformAccountController.SLOT_OWNER.put(slot, storeId);
        MerchantPlatformAccountController.SLOT_START_AT.put(slot, System.currentTimeMillis());

        String accountName = body.get("accountName") == null ? "" : body.get("accountName").toString().trim();
        if (!accountName.isEmpty()) MerchantPlatformAccountController.PENDING_NAMES.put(slot, accountName);

        try {
            MerchantPlatformAccountController.exec(
                    "rm -f /tmp/scan_bind/state_" + slot + " /tmp/scan_bind/qr_" + slot
                            + " /tmp/scan_bind/done_" + slot + " /tmp/scan_bind/err_" + slot
                            + " /tmp/scan_bind/noqr_" + slot + " /tmp/scan_bind/qrv_" + slot
                            + " /tmp/scan_bind/prelog_" + slot + " /tmp/scan_bind/scanned_" + slot
                            + " /tmp/scan_bind/bound_" + slot
                            + " /tmp/scan_bind/sms_req_" + slot + " /tmp/scan_bind/sms_retry_" + slot
                            + " /tmp/scan_bind/sms_code_" + slot + ".txt");
            new java.io.File(MerchantPlatformAccountController.QR_DIR, "scan_" + slot + ".png").delete();

            ProcessBuilder pb = new ProcessBuilder("nohup", "python3",
                    "/opt/lenscabin-ai-publisher/scan_bind.py", name, accountKey)
                    .redirectErrorStream(true)
                    .redirectOutput(new java.io.File("/tmp/scan_bind_" + slot + ".log"));
            pb.environment().put("DISPLAY", ":99");
            Process p = pb.start();
            log.info("app scan_start store={} {} slot={} key={} pid={}", storeId, name, slot, accountKey, p.pid());

            return Map.of("success", true, "platform", code, "platformName", name,
                    "accountKey", accountKey, "slot", slot,
                    "state", "starting", "qrReady", false,
                    "qrUrl", qrUrl(slot));
        } catch (Exception e) {
            log.error("app scan_start failed", e);
            return Map.of("success", false, "message", "启动扫码失败: " + e.getMessage());
        }
    }

    /** 轮询扫码状态 */
    @GetMapping("/scan-status")
    public Map<String, Object> scanStatus(@RequestParam String platform,
                                          @RequestParam(required = false) String accountKey) {
        Long storeId = storeId();
        if (storeId == null) return Map.of("success", false, "message", "登录已过期，请重新登录");
        String code = MerchantPlatformAccountController.normCode(platform);
        String name = MerchantPlatformAccountController.PLATFORMS.get(code);
        if (name == null) return Map.of("success", false, "message", "不支持的平台");
        String key = MerchantPlatformAccountController.normKey(accountKey);
        String slot = MerchantPlatformAccountController.slotOf(name, key);

        Long owner = MerchantPlatformAccountController.ownerOf(slot);
        if (owner != null && !owner.equals(storeId)) {
            return Map.of("success", false, "message", "该平台正在被其它门店扫码绑定，请稍后再试");
        }

        String err = MerchantPlatformAccountController.readMark("err_" + slot);
        if (err != null) {
            Map<String, Object> m = new HashMap<>();
            m.put("success", true);
            m.put("state", "error");
            m.put("qrReady", false);
            m.put("message", name + " 暂不支持扫码绑定（扫码脚本未配置登录页）");
            return m;
        }
        String state = MerchantPlatformAccountController.readMark("state_" + slot);
        boolean qrReady = "ok".equals(MerchantPlatformAccountController.readMark("qrv_" + slot));

        Map<String, Object> m = new HashMap<>();
        m.put("success", true);
        m.put("platform", code);
        m.put("accountKey", key);
        m.put("state", state == null ? "idle" : state);
        m.put("qrReady", qrReady);
        m.put("qrUrl", qrUrl(slot));
        if ("done".equals(state)) {
            m.put("justScanned", "1".equals(MerchantPlatformAccountController.readMark("scanned_" + slot)));
            m.put("alreadyLogged", !"1".equals(MerchantPlatformAccountController.readMark("scanned_" + slot)));
        }
        m.put("bound", "1".equals(MerchantPlatformAccountController.readMark("bound_" + slot)));

        String smsReq = MerchantPlatformAccountController.readMark("sms_req_" + slot);
        if (smsReq != null && !"done".equals(state)) {
            m.put("state", "sms_required");
            m.put("smsRequired", true);
            m.put("smsPhone", smsReq);
        }
        if ("no_qr".equals(state)) {
            m.put("message", "已打开登录页，但没找到二维码，可能需要先切换「扫码登录」");
        }
        return m;
    }

    /** 提交短信验证码（抖音等风控要求时用） */
    @PostMapping("/sms-code")
    public Map<String, Object> smsCode(@RequestBody Map<String, Object> body) {
        Long storeId = storeId();
        if (storeId == null) return Map.of("success", false, "message", "登录已过期，请重新登录");
        String code = MerchantPlatformAccountController.normCode(
                body.get("platform") == null ? "" : body.get("platform").toString());
        String name = MerchantPlatformAccountController.PLATFORMS.get(code);
        if (name == null) return Map.of("success", false, "message", "不支持的平台");
        String key = MerchantPlatformAccountController.normKey(body.get("accountKey"));
        String slot = MerchantPlatformAccountController.slotOf(name, key);
        Long owner = MerchantPlatformAccountController.ownerOf(slot);
        if (owner == null || !owner.equals(storeId)) {
            return Map.of("success", false, "message", "没有正在进行的扫码会话，请重新发起绑定");
        }
        String digits = (body.get("code") == null ? "" : body.get("code").toString()).replaceAll("[^0-9]", "");
        if (digits.length() < 4 || digits.length() > 8) {
            return Map.of("success", false, "message", "验证码应为 4~8 位数字");
        }
        MerchantPlatformAccountController.writeMark("sms_code_" + slot + ".txt", digits);
        return Map.of("success", true, "message", "验证码已提交，正在完成登录");
    }

    /** 解绑（登录态目录保留，重新扫码会覆盖） */
    @PostMapping("/unbind")
    public Map<String, Object> unbind(@RequestBody Map<String, Object> body) {
        Long storeId = storeId();
        if (storeId == null) return Map.of("success", false, "message", "登录已过期，请重新登录");
        String code = MerchantPlatformAccountController.normCode(
                body.get("platform") == null ? "" : body.get("platform").toString());
        String key = MerchantPlatformAccountController.normKey(body.get("accountKey"));
        PlatformAccount a = pc.findAccount(storeId, code, key);
        if (a == null) return Map.of("success", false, "message", "账号不存在");
        a.setStatus("UNBOUND");
        a.setUnbindAt(LocalDateTime.now());
        accountRepo.save(a);
        log.info("app unbind store={} {} key={}", storeId, code, key);
        return Map.of("success", true, "message", "已解绑");
    }

    /**
     * 门店唯一账号标识：s&lt;storeId&gt;_&lt;平台小写&gt;_&lt;时间戳36进制&gt;
     * 不使用 default —— default 会落到裸平台名槽位，与其它门店共用同一个登录态目录。
     */
    private static String newKey(Long storeId, String code) {
        String k = "s" + storeId + "_" + code.toLowerCase() + "_"
                + Long.toString(System.currentTimeMillis(), 36);
        return k.length() > 60 ? k.substring(0, 60) : k;
    }

    /** 二维码图片地址（slot 含中文，必须编码，否则小程序 image 取不到） */
    private static String qrUrl(String slot) {
        try {
            return "/merchant/ai-files/qr/scan_"
                    + java.net.URLEncoder.encode(slot, java.nio.charset.StandardCharsets.UTF_8) + ".png";
        } catch (Exception e) {
            return "/merchant/ai-files/qr/scan_" + slot + ".png";
        }
    }
}
