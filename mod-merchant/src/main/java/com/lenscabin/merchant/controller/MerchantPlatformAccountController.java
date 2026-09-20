package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.PlatformAccount;
import com.lenscabin.common.repository.PlatformAccountRepository;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 自媒体平台账号绑定管理（数字员工中心）
 * <p>抖音/快手/小红书/B站/头条/视频号。发布流水线执行前先检测已绑定平台，只发能发的。</p>
 */
@Controller
@RequestMapping("/merchant")
public class MerchantPlatformAccountController {
    private static final Logger log = LoggerFactory.getLogger(MerchantPlatformAccountController.class);

    /** 支持的平台及展示名 */
    public static final LinkedHashMap<String, String> PLATFORMS = new LinkedHashMap<>() {{
        put("DOUYIN", "抖音");
        put("KUAISHOU", "快手");
        put("XIAOHONGSHU", "小红书");
        put("BILIBILI", "哔哩哔哩");
        put("TOUTIAO", "头条号");
        put("CHANNELS", "视频号");
    }};

    /** 平台中文名 → 编码（Python 扫码服务用中文名，Java 存编码） */
    private static final Map<String, String> NAME_TO_CODE = new HashMap<>() {{
        for (Map.Entry<String, String> e : PLATFORMS.entrySet()) put(e.getValue(), e.getKey());
    }};

    private final PlatformAccountRepository accountRepo;

    /** 登录态保鲜天数：连续 N 天未运行则标记过期，停止使用该平台登录态 */
    private static final int LOGIN_TTL_DAYS = 7;

    public MerchantPlatformAccountController(PlatformAccountRepository accountRepo) {
        this.accountRepo = accountRepo;
    }

    /** 绑定管理页面 */
    @GetMapping("/platform-accounts")
    public String page(HttpSession session, Model model) {
        Long storeId = (Long) session.getAttribute("storeId");
        if (storeId == null) storeId = 1L;
        model.addAttribute("storeId", storeId);
        model.addAttribute("platforms", PLATFORMS);
        return "platform-accounts";
    }

    /** 绑定列表 */
    @GetMapping("/api/platform-accounts")
    @ResponseBody
    public Map<String, Object> list(HttpSession session) {
        Long storeId = (Long) session.getAttribute("storeId");
        if (storeId == null) storeId = 1L;
        List<Map<String, Object>> list = new ArrayList<>();
        for (PlatformAccount a : accountRepo.findByStoreIdOrderByCreatedAtDesc(storeId)) {
            list.add(toMap(a));
        }
        return Map.of("success", true, "list", list);
    }

    /** 绑定/更新账号 */
    @PostMapping("/api/platform-accounts/bind")
    @ResponseBody
    public Map<String, Object> bind(@RequestBody Map<String, Object> body, HttpSession session) {
        Long storeId = (Long) session.getAttribute("storeId");
        if (storeId == null) storeId = 1L;
        String platform = (String) body.get("platform");
        String accountName = body.get("accountName") == null ? "" : body.get("accountName").toString().trim();
        String remark = body.get("remark") == null ? null : body.get("remark").toString().trim();
        if (platform == null || !PLATFORMS.containsKey(platform)) {
            return Map.of("success", false, "message", "不支持的平台: " + platform);
        }
        if (accountName.isEmpty()) {
            return Map.of("success", false, "message", "请填写账号名称");
        }
        PlatformAccount a = accountRepo.findByStoreIdAndPlatform(storeId, platform).orElse(null);
        if (a == null) {
            a = new PlatformAccount();
            a.setStoreId(storeId);
            a.setPlatform(platform);
            a.setBindAt(LocalDateTime.now());
        }
        a.setAccountName(accountName);
        a.setRemark(remark);
        a.setStatus("ACTIVE");
        a.setLastActiveAt(LocalDateTime.now());
        a.setBindAt(a.getBindAt() != null ? a.getBindAt() : LocalDateTime.now());
        accountRepo.save(a);
        return Map.of("success", true, "message", PLATFORMS.get(platform) + "账号已绑定");
    }

    /** 解绑 */
    @PostMapping("/api/platform-accounts/unbind")
    @ResponseBody
    public Map<String, Object> unbind(@RequestBody Map<String, Object> body, HttpSession session) {
        Long storeId = (Long) session.getAttribute("storeId");
        if (storeId == null) storeId = 1L;
        Long id = Long.valueOf(body.get("id").toString());
        PlatformAccount a = accountRepo.findById(id).orElse(null);
        if (a == null || !storeId.equals(a.getStoreId())) {
            return Map.of("success", false, "message", "记录不存在");
        }
        a.setStatus("UNBOUND");
        a.setUnbindAt(LocalDateTime.now());
        accountRepo.save(a);
        // 关闭浏览器进程，退出 noVNC 里的登录状态
        try {
            String pkillPath = "/usr/bin/pkill";
            Runtime.getRuntime().exec(new String[]{pkillPath, "-f", "chrome"});
            log.info("已关闭浏览器进程");
        } catch (Exception e) {
            log.warn("关闭浏览器进程失败: " + e.getMessage());
        }
        return Map.of("success", true, "message", "已解绑");
    }

    /** 可用平台检测（发布流水线前置）：返回登录态有效(VALID)的平台 */
    @GetMapping("/api/platform-accounts/available")
    @ResponseBody
    public Map<String, Object> available(HttpSession session) {
        Long storeId = (Long) session.getAttribute("storeId");
        if (storeId == null) storeId = 1L;
        List<String> available = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        List<String> expired = new ArrayList<>();
        Map<String, PlatformAccount> actives = new HashMap<>();
        for (PlatformAccount a : accountRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "ACTIVE")) {
            actives.put(a.getPlatform(), a);
        }
        for (Map.Entry<String, String> e : PLATFORMS.entrySet()) {
            PlatformAccount a = actives.get(e.getKey());
            if (a != null && a.getLastActiveAt() != null
                    && a.getLastActiveAt().isAfter(LocalDateTime.now().minusDays(LOGIN_TTL_DAYS))) {
                available.add(e.getKey());
            } else if (a != null) {
                expired.add(e.getKey());
            } else {
                missing.add(e.getKey());
            }
        }
        return Map.of("success", true, "available", available, "missing", missing, "expired", expired);
    }

    /** 扫码绑定：启动服务端浏览器打开平台登录页，返回二维码图片URL供用户扫码 */
    @PostMapping("/api/platform-accounts/scan-start")
    @ResponseBody
    public Map<String, Object> scanStart(@RequestBody Map<String, Object> body) {
        String code = body.get("platform") == null ? "" : body.get("platform").toString();
        String name = PLATFORMS.get(code);
        if (name == null) {
            return Map.of("success", false, "message", "不支持的平台: " + code);
        }
        try {
            // 清除旧状态，启动扫码进程
            exec("rm -f /tmp/scan_bind/state_" + name + " /tmp/scan_bind/qr_" + name + " /tmp/scan_bind/done_" + name);
            ProcessBuilder pb = new ProcessBuilder("nohup", "python3",
                    "/opt/lenscabin-ai-publisher/scan_bind.py", name)
                    .redirectErrorStream(true)
                    .redirectOutput(new java.io.File("/tmp/scan_bind_" + name + ".log"));
            pb.environment().put("DISPLAY", ":99");
            Process p = pb.start();
            log.info("scan_start {} pid={}", name, p.pid());
            return Map.of("success", true, "platform", code,
                    "qrUrl", "/merchant/ai-files/qr/scan_" + name + ".png");
        } catch (Exception e) {
            log.error("scan_start failed", e);
            return Map.of("success", false, "message", "启动扫码失败: " + e.getMessage());
        }
    }

    /** 扫码状态轮询：waiting_scan/done/timeout/starting */
    @GetMapping("/api/platform-accounts/scan-status")
    @ResponseBody
    public Map<String, Object> scanStatus(@RequestParam String platform) {
        String name = PLATFORMS.get(platform);
        if (name == null) return Map.of("success", false, "message", "不支持的平台");
        String state = readMark("state_" + name);
        String qr = readMark("qr_" + name);
        return Map.of("success", true, "state", state == null ? "idle" : state,
                "qrUrl", qr == null ? "/merchant/ai-files/qr/scan_" + name + ".png" : qr);
    }

    /** 扫码成功回调（Python 扫码服务调用）：写入绑定记录 */
    @PostMapping("/api/platform-accounts/bind-scan")
    @ResponseBody
    public Map<String, Object> bindScan(@RequestBody Map<String, Object> body) {
        String code = body.get("platform") == null ? "" : body.get("platform").toString();
        String name = PLATFORMS.get(code);
        if (name == null) {
            return Map.of("success", false, "message", "不支持的平台: " + code);
        }
        Long storeId = 1L; // 扫码服务本地回调，默认门店1
        PlatformAccount a = accountRepo.findByStoreIdAndPlatform(storeId, code).orElse(null);
        if (a == null) {
            a = new PlatformAccount();
            a.setStoreId(storeId);
            a.setPlatform(code);
            a.setBindAt(LocalDateTime.now());
        }
        a.setAccountName(name + "账号");
        a.setRemark("扫码授权绑定");
        a.setStatus("ACTIVE");
        a.setLastActiveAt(LocalDateTime.now());
        a.setBindAt(a.getBindAt() != null ? a.getBindAt() : LocalDateTime.now());
        accountRepo.save(a);
        return Map.of("success", true, "message", name + "账号扫码绑定成功");
    }

    /** 心跳：发布流水线运行时调用，更新登录态保鲜时间（7天内有效） */
    @PostMapping("/api/platform-accounts/heartbeat")
    @ResponseBody
    public Map<String, Object> heartbeat(@RequestBody Map<String, Object> body) {
        String code = body.get("platform") == null ? "" : body.get("platform").toString();
        PlatformAccount a = accountRepo.findByStoreIdAndPlatform(1L, code).orElse(null);
        if (a == null || !"ACTIVE".equals(a.getStatus())) {
            return Map.of("success", false, "message", "平台未绑定或已解绑");
        }
        a.setLastActiveAt(LocalDateTime.now());
        accountRepo.save(a);
        return Map.of("success", true, "message", "heartbeat ok");
    }

    private static String readMark(String name) {
        try {
            java.io.File f = new java.io.File("/tmp/scan_bind/" + name);
            if (!f.exists()) return null;
            return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return null;
        }
    }

    private static void exec(String cmd) throws Exception {
        new ProcessBuilder("bash", "-c", cmd).redirectErrorStream(true).start();
    }

    private Map<String, Object> toMap(PlatformAccount a) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", a.getId());
        m.put("platform", a.getPlatform());
        m.put("platformName", PLATFORMS.getOrDefault(a.getPlatform(), a.getPlatform()));
        m.put("accountName", a.getAccountName());
        m.put("status", a.getStatus());
        m.put("remark", a.getRemark());
        m.put("bindAt", a.getBindAt());
        m.put("unbindAt", a.getUnbindAt());
        // 登录态保鲜判断：ACTIVE 且 7 天内运行过 -> VALID（已登录保持中）；否则 EXPIRED（需重新扫码）
        if (!"ACTIVE".equals(a.getStatus())) {
            m.put("loginState", "UNBOUND");
        } else if (a.getLastActiveAt() != null
                && a.getLastActiveAt().isAfter(LocalDateTime.now().minusDays(LOGIN_TTL_DAYS))) {
            m.put("loginState", "VALID");
        } else {
            m.put("loginState", "EXPIRED");
        }
        m.put("lastActiveAt", a.getLastActiveAt());
        return m;
    }
}
