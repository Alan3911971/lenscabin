package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.PlatformAccount;
import com.lenscabin.common.repository.PlatformAccountRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AiAutomationQueryService;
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
    static final Logger log = LoggerFactory.getLogger(MerchantPlatformAccountController.class);

    /** 扫码二维码输出目录，与 /opt/lenscabin-ai-publisher/scan_bind.py 的 QR_DIR 一致 */
    static final String QR_DIR = "/opt/lenscabin/uploads/ai/qr";

    /** 支持的平台及展示名 —— 唯一数据源：_platform_catalog.json（8 类 55 个，2026-10-10 统一）。
     *  改平台清单请改总表再生成，不要手改这里；四处（后端/绑定页/分发页/scan_bind.py）必须同步。
     *  中文名唯一（NAME_TO_CODE 依赖），新增平台编码必须是大写字母+下划线。 */
    public static final LinkedHashMap<String, String> PLATFORMS = new LinkedHashMap<>() {{
        // 短视频
        put("DOUYIN", "抖音");
        put("KUAISHOU", "快手");
        put("CHANNELS", "视频号");
        put("BILIBILI", "哔哩哔哩");
        put("XIGUA", "西瓜视频");
        put("PEARVIDEO", "梨视频");
        // 图文资讯
        put("TOUTIAO", "头条号");
        put("BAIJIAHAO", "百家号");
        put("QIEHAO", "企鹅号");
        put("DAYUHAO", "大鱼号");
        put("WANGYIHAO", "网易号");
        put("SOHUHAO", "搜狐号");
        put("WECHAT_OA", "微信公众号");
        put("JIANSHU", "简书");
        put("ZHIHU", "知乎");
        put("CSDN", "CSDN");
        put("JUEJIN", "掘金");
        put("SEGFAULT", "SegmentFault");
        put("OSCHINA", "开源中国");
        // 种草社区
        put("XIAOHONGSHU", "小红书");
        put("WEIBO", "微博");
        put("DOUBAN", "豆瓣");
        put("TIEBA", "贴吧");
        // 电商本地生活
        put("TAOBAO_LIVE", "淘宝直播");
        put("JD_LIVE", "京东直播");
        put("VIPSHOP", "唯品会");
        put("DEWU", "得物");
        put("XIANYU", "闲鱼");
        put("DIANPING", "大众点评");
        put("MEITUAN", "美团");
        // 社交
        put("MOMO", "陌陌");
        put("SOUL", "Soul");
        put("QQZONE", "QQ空间");
        // 办公协作
        put("WECOM", "企业微信");
        put("DINGTALK", "钉钉");
        put("FEISHU", "飞书");
    }};

    /** 扫码脚本 scan_bind.py 真正支持出二维码的平台（PLATFORM_PAGES 里有登录页的）。
     *  必须与 /opt/lenscabin-ai-publisher/scan_bind.py 的 PLATFORM_PAGES 保持一致：
     *  新增平台必须同时加进脚本，否则点了「绑定账号」只会得到一个永远空白的二维码框。
     *  36 个平台中剔除 6 个 PC 端拿不到二维码的，见 SCAN_BLOCKED）。 */
    public static final java.util.Set<String> SCAN_SUPPORTED = java.util.Set.of(
            "DOUYIN", "KUAISHOU", "CHANNELS", "BILIBILI", "XIGUA", "PEARVIDEO",
            "TOUTIAO", "BAIJIAHAO", "QIEHAO", "DAYUHAO", "SOHUHAO", "WECHAT_OA",
            "ZHIHU", "CSDN", "JUEJIN", "SEGFAULT", "OSCHINA", "XIAOHONGSHU",
            "WEIBO", "DOUBAN", "TIEBA", "TAOBAO_LIVE", "JD_LIVE", "VIPSHOP",
            "DEWU", "XIANYU", "DIANPING", "MEITUAN", "WECOM", "FEISHU");

    /** 探测确认 PC 端拿不到登录二维码的平台（真实浏览器实测，判据＝cv2 解码 + URL 语义）。
     *  不是代码问题：这些平台要么只有 App 端扫码、要么站点已关停、要么登录页不提供二维码。
     *  界面上按钮置灰并说明原因，避免用户点了之后对着空白框干等。 */
    public static final java.util.Set<String> SCAN_BLOCKED = java.util.Set.of(
            "DINGTALK", "JIANSHU", "MOMO", "QQZONE", "SOUL", "WANGYIHAO");

    /** 2026-10-10 新增：手机号登录模式。这些平台的登录页根本没有二维码，只有「手机号 + 短信验证码」
     *  （实测美团创作者开放平台 czz.meituan.com/new/login 无滑块风控，可全程自动化）。
     *  流程：前端先弹手机号输入窗 → 后端校验后写 phone_<slot>.txt → 脚本读取、填号、点「发送验证码」
     *  → 用户回填验证码 → 脚本提交完成登录。验证码环节复用扫码那套 sms_req / sms-code 契约。
     *  唯一数据源：前端由 /scan-platforms 的 phoneLogin 字段决定谁走这个模式，不写死。 */
    public static final java.util.Set<String> PHONE_LOGIN = java.util.Set.of(
            "MEITUAN"
        );

    /** 平台中文名 → 编码（Python 扫码服务用中文名，Java 存编码） */
    static final Map<String, String> NAME_TO_CODE = new HashMap<>() {{
        for (Map.Entry<String, String> e : PLATFORMS.entrySet()) put(e.getValue(), e.getKey());
    }};

    /** 旧编码 → 标准编码。2026-10-10 统一成 55 个平台总表后，库里可能还留着旧编码
     *  （实测有 1 条 TAOBAOLIVE，新码是 TAOBAO_LIVE），不映射会显示成 null 并让心跳失败。 */
    static final Map<String, String> CODE_ALIAS = Map.of(
            "TAOBAOLIVE", "TAOBAO_LIVE",
            "LISHIPIN", "PEARVIDEO"
    );

    /** 任意写法（标准码 / 中文名 / 旧编码）→ 标准编码；认不出来就原样返回 */
    static String normCode(String input) {
        if (input == null || input.isEmpty()) return input;
        if (PLATFORMS.containsKey(input)) return input;
        String byName = NAME_TO_CODE.get(input);
        if (byName != null) return byName;
        String byAlias = CODE_ALIAS.get(input.toUpperCase());
        return byAlias != null ? byAlias : input;
    }

    private final PlatformAccountRepository accountRepo;

    /** PC 端门店归属权威解析（bind/unbind/rename 是写操作，归属判定不许回落默认店） */
    private final AiAutomationQueryService queryService;

    /** 登录态保鲜天数：连续 N 天未运行则标记过期，停止使用该平台登录态 */
    static final int LOGIN_TTL_DAYS = 7;

    /** 主号标识：一个平台的第一个账号。历史数据该列为 NULL，读取时同样按主号处理 */
    public static final String DEFAULT_KEY = "default";

    /** 待绑定账号的备注名暂存：slot -> accountName。
     *  扫码脚本回调（bind-scan）只带平台与 accountKey，用户填的备注名由发起扫码时暂存于此，绑定时落库。 */
    static final Map<String, String> PENDING_NAMES = new java.util.concurrent.ConcurrentHashMap<>();

    /* ===== 2026-10-28 补：扫码槽位的门店归属 =====
     * 为什么需要这一层：
     *   slot 的命名规则由 Python 扫码脚本固定为 platform__accountKey（脚本侧 slot 变量与此处 slotOf 同构），
     *   脚本回调 notify_java 也只带 platform+accountKey，**不含门店**，所以 Java 侧原本无从判断一个槽位属于谁，
     *   bind-scan 只能硬编码 storeId=1L。结果是任何登录账号都能启动/查看/篡改别人的扫码槽位：
     *   A 门店发起扫码会 exec 清掉 B 门店的 state_/qr_/sms_ 标记文件，B 门店正在等的二维码直接失效。
     * 为什么不改 slot 命名（比如加 storeId 前缀）：
     *   那需要同步改服务端 /opt/lenscabin-ai-publisher/scan_bind.py 并重新部署脚本，
     *   只改 Java 不改脚本会让状态文件全部错位（Java 读新名、脚本写旧名），扫码直接不可用。
     *   这里用「登记归属」的方式，Java 与脚本的槽位名保持完全一致，零脚本改动。
     */
    /** slot -> 发起扫码的门店 ID */
    static final Map<String, Long> SLOT_OWNER = new java.util.concurrent.ConcurrentHashMap<>();
    /** slot -> 本次扫码登记的毫秒时间戳（用于活跃窗口判定与自动释放） */
    static final Map<String, Long> SLOT_START_AT = new java.util.concurrent.ConcurrentHashMap<>();
    /** 槽位活跃窗口：超时自动释放，避免一次异常退出（脚本被 kill、服务器重启前）把槽位永久占死 */
    static final long SLOT_TTL_MS = 20 * 60 * 1000L;

    /** 取槽位的归属门店；已过期则释放并返回 null */
    static Long ownerOf(String slot) {
        Long at = SLOT_START_AT.get(slot);
        if (at == null) return null;
        if (System.currentTimeMillis() - at > SLOT_TTL_MS) {
            SLOT_START_AT.remove(slot);
            Long owner = SLOT_OWNER.remove(slot);
            log.info("slot expired, released slot={} owner={}", slot, owner);
            return null;
        }
        return SLOT_OWNER.get(slot);
    }

    /** 校验当前门店是否有权操作该槽位。返回 null 表示通过，否则返回可直接给前端的错误 Map */
    static Map<String, Object> denyIfNotOwner(String slot, Long storeId) {
        Long owner = ownerOf(slot);
        if (owner == null) {
            // 槽位无归属：发生在服务重启后、或从未经过 scanStart 直接轮询。
            // 放行读取但不允许写操作由调用方区分；这里只阻止「明确属于别家」的情况。
            return null;
        }
        if (storeId != null && owner.equals(storeId)) return null;
        return Map.of("success", false, "message", "该平台正在被其它门店扫码绑定，请稍后再试");
    }

    public MerchantPlatformAccountController(PlatformAccountRepository accountRepo,
                                            AiAutomationQueryService queryService) {
        this.accountRepo = accountRepo;
        this.queryService = queryService;
    }

    /** 规范化账号标识：只允许字母数字下划线连字符（防止拼进路径造成穿越），空/非法回落到主号 */
    static String normKey(Object raw) {
        if (raw == null) return DEFAULT_KEY;
        String k = raw.toString().trim().replaceAll("[^A-Za-z0-9_-]", "_");
        if (k.isEmpty()) return DEFAULT_KEY;
        return k.length() > 40 ? k.substring(0, 40) : k;
    }

    /** 记录里的账号标识（NULL 视为主号） */
    static String keyOf(PlatformAccount a) {
        return (a.getAccountKey() == null || a.getAccountKey().trim().isEmpty()) ? DEFAULT_KEY : a.getAccountKey();
    }

    /** 扫码脚本侧的资源槽位：主号 = 平台名（沿用它已有的登录态目录），其它 = 平台名__账号标识 */
    static String slotOf(String platformName, String accountKey) {
        return DEFAULT_KEY.equals(accountKey) ? platformName : platformName + "__" + accountKey;
    }

    /** 按「门店 + 平台 + 账号标识」取记录（兼容历史 NULL 行） */
    PlatformAccount findAccount(Long storeId, String platform, String accountKey) {
        for (PlatformAccount a : accountRepo.findByStoreIdAndPlatformOrderByIdAsc(storeId, platform)) {
            if (keyOf(a).equals(accountKey)) return a;
        }
        return null;
    }

    /** 绑定管理页面 */
    @GetMapping("/platform-accounts")
    public String page(HttpSession session, Model model) {
        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，平台账号读/绑定/解绑/改名会全部串到
           1 号店（读别家登录态 + 改别家备注），改走权威规则 AiAutomationQueryService#resolvePcStore */
        Long storeId = queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
        model.addAttribute("storeId", storeId);
        model.addAttribute("platforms", PLATFORMS);
        return "platform-accounts";
    }

    /** 绑定列表 */
    @GetMapping("/api/platform-accounts")
    @ResponseBody
    public Map<String, Object> list(HttpSession session) {
        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，平台账号读/绑定/解绑/改名会全部串到
           1 号店（读别家登录态 + 改别家备注），改走权威规则 AiAutomationQueryService#resolvePcStore */
        Long storeId = queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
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
        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，平台账号读/绑定/解绑/改名会全部串到
           1 号店（读别家登录态 + 改别家备注），改走权威规则 AiAutomationQueryService#resolvePcStore */
        Long storeId = queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
        String platform = (String) body.get("platform");
        String accountName = body.get("accountName") == null ? "" : body.get("accountName").toString().trim();
        String remark = body.get("remark") == null ? null : body.get("remark").toString().trim();
        String accountKey = normKey(body.get("accountKey"));
        if (platform == null || !PLATFORMS.containsKey(platform)) {
            return Map.of("success", false, "message", "不支持的平台: " + platform);
        }
        if (accountName.isEmpty()) {
            return Map.of("success", false, "message", "请填写账号名称");
        }
        // 按「平台 + 账号标识」定位：同名平台的不同账号互不覆盖
        PlatformAccount a = findAccount(storeId, platform, accountKey);
        if (a == null) {
            a = new PlatformAccount();
            a.setStoreId(storeId);
            a.setPlatform(platform);
            a.setAccountKey(accountKey);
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
        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，平台账号读/绑定/解绑/改名会全部串到
           1 号店（读别家登录态 + 改别家备注），改走权威规则 AiAutomationQueryService#resolvePcStore */
        Long storeId = queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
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

    /** 修改账号备注名（多账户下用于区分同平台的多个账号） */
    @PostMapping("/api/platform-accounts/rename")
    @ResponseBody
    public Map<String, Object> rename(@RequestBody Map<String, Object> body, HttpSession session) {
        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，平台账号读/绑定/解绑/改名会全部串到
           1 号店（读别家登录态 + 改别家备注），改走权威规则 AiAutomationQueryService#resolvePcStore */
        Long storeId = queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
        if (body.get("id") == null) return Map.of("success", false, "message", "缺少 id");
        Long id = Long.valueOf(body.get("id").toString());
        String accountName = body.get("accountName") == null ? "" : body.get("accountName").toString().trim();
        if (accountName.isEmpty()) return Map.of("success", false, "message", "备注名不能为空");
        if (accountName.length() > 60) accountName = accountName.substring(0, 60);
        PlatformAccount a = accountRepo.findById(id).orElse(null);
        if (a == null || !storeId.equals(a.getStoreId())) {
            return Map.of("success", false, "message", "记录不存在");
        }
        a.setAccountName(accountName);
        accountRepo.save(a);
        return Map.of("success", true, "message", "备注名已更新");
    }

    /** 可用平台检测（发布流水线前置）：返回登录态有效(VALID)的平台 */
    @GetMapping("/api/platform-accounts/available")
    @ResponseBody
    public Map<String, Object> available(HttpSession session) {
        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L，平台账号读/绑定/解绑/改名会全部串到
           1 号店（读别家登录态 + 改别家备注），改走权威规则 AiAutomationQueryService#resolvePcStore */
        Long storeId = queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
        // 2026-10-10 多账户：按平台聚合该平台下全部账号，只要有一个账号登录态有效，该平台就算可用
        LocalDateTime cutoff = LocalDateTime.now().minusDays(LOGIN_TTL_DAYS);
        Map<String, List<PlatformAccount>> byPlatform = new LinkedHashMap<>();
        for (PlatformAccount a : accountRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "ACTIVE")) {
            byPlatform.computeIfAbsent(a.getPlatform(), k -> new ArrayList<>()).add(a);
        }
        List<String> available = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        List<String> expired = new ArrayList<>();
        Map<String, Object> accounts = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : PLATFORMS.entrySet()) {
            List<PlatformAccount> list = byPlatform.getOrDefault(e.getKey(), new ArrayList<>());
            List<Map<String, Object>> accList = new ArrayList<>();
            boolean anyValid = false;
            for (PlatformAccount a : list) {
                boolean valid = a.getLastActiveAt() != null && a.getLastActiveAt().isAfter(cutoff);
                Map<String, Object> m = new HashMap<>();
                m.put("id", a.getId());
                m.put("accountKey", keyOf(a));
                m.put("accountName", a.getAccountName());
                m.put("loginState", valid ? "VALID" : "EXPIRED");
                accList.add(m);
                if (valid) anyValid = true;
            }
            if (!accList.isEmpty()) accounts.put(e.getKey(), accList);
            if (anyValid) available.add(e.getKey());
            else if (!list.isEmpty()) expired.add(e.getKey());
            else missing.add(e.getKey());
        }
        Map<String, Object> r = new HashMap<>();
        r.put("success", true);
        r.put("available", available);
        r.put("missing", missing);
        r.put("expired", expired);
        r.put("accounts", accounts);
        return r;
    }

    /** 扫码绑定：启动服务端浏览器打开平台登录页，返回二维码图片URL供用户扫码 */
    @PostMapping("/api/platform-accounts/scan-start")
    @ResponseBody
    public Map<String, Object> scanStart(@RequestBody Map<String, Object> body, HttpSession session) {
        // 2026-10-28 补：原实现不读 session，任何已登录账号都能启动扫码，且槽位全局共享无归属
        Long storeId = (Long) session.getAttribute("storeId");
        if (storeId == null) {
            return Map.of("success", false, "message", "登录已过期，请重新登录");
        }
        String code = body.get("platform") == null ? "" : body.get("platform").toString();
        String name = PLATFORMS.get(code);
        if (name == null) {
            return Map.of("success", false, "message", "不支持的平台: " + code);
        }
        // 2026-10-10 新增：脚本没有该平台登录页时直接失败，不再谎报 success 给前端一个空白二维码框
        if (!SCAN_SUPPORTED.contains(code)) {
            return Map.of("success", false, "message", name + " 暂不支持扫码绑定（该平台无独立登录页）");
        }
        // 多账户：一个平台可并存多个登录态，用 slot 隔离（主号沿用平台名，不打断已有登录态）
        String accountKey = normKey(body.get("accountKey"));
        String slot = slotOf(name, accountKey);
        /* 2026-10-28 补：槽位归属登记 + 跨门店互斥。
           槽位标记文件（state_/qr_/sms_/phone_）在 /tmp/scan_bind 下是全局的，
           下面启动前会 exec 清掉这一批文件——若别家门店正在扫同一个平台同一个账号，
           本次清理会把对方的标记一并删掉，对方正在等的二维码直接失效、且无从察觉。
           因此别家门店占用中时直接拒绝，而不是「抢过来」。 */
        Long owner = ownerOf(slot);
        if (owner != null && !owner.equals(storeId)) {
            return Map.of("success", false, "message", "该平台正在被其它门店扫码绑定，请稍后再试");
        }
        SLOT_OWNER.put(slot, storeId);
        SLOT_START_AT.put(slot, System.currentTimeMillis());
        String accountName = body.get("accountName") == null ? "" : body.get("accountName").toString().trim();
        if (!accountName.isEmpty()) PENDING_NAMES.put(slot, accountName);
        /* 2026-10-10 手机号登录模式：前端先收手机号再启动脚本。
           号码写进 phone_<slot>.txt 交给脚本（脚本是独立进程，只能靠文件传参）。 */
        String phone = body.get("phone") == null ? "" : body.get("phone").toString().trim();
        if (!phone.isEmpty()) {
            if (!PHONE_LOGIN.contains(code)) {
                return Map.of("success", false, "message", name + " 不支持手机号登录");
            }
            // 只认中国大陆 11 位手机号，别让脏数据进脚本
            if (!phone.matches("1[3-9]\\d{9}")) {
                return Map.of("success", false, "message", "请填写正确的 11 位手机号");
            }
            // 2026-10-11 修：必须先删旧号、再写新号。
            // 原实现「写号」在前，而下方 rm 清理列表里又含 phone_<slot>.txt（本意是清上一次的号），
            // 于是刚写进去的号码被同一次请求删掉 → 脚本 3 分钟等不到手机号 → state=phone_required。
            // 用户实测美团两次就卡在这里（前端说提交成功，服务端却查无此文件）。
            try {
                new java.io.File("/tmp/scan_bind/phone_" + slot + ".txt").delete();
            } catch (Exception ignore) {
                // 删不掉也无所谓，下面会覆盖写
            }
            writeMark("phone_" + slot + ".txt", phone);
            log.info("scan_start {} slot={} phone mode, phone={}****{}", name, slot,
                    phone.substring(0, 3), phone.substring(7));
        }
        try {
            // 清除旧状态与旧二维码，避免把上一次的残留图当成新码展示（曾显示过 20 天前的死码）
            // prelog_/scanned_/bound_ 是 2026-10-10 新增的「这次扫码到底发生了什么」标记，
            // 不清会把上一次的结果带进本次判断（真扫码成功被判成「本来就登录着」）
            exec("rm -f /tmp/scan_bind/state_" + slot + " /tmp/scan_bind/qr_" + slot
                    + " /tmp/scan_bind/done_" + slot + " /tmp/scan_bind/err_" + slot
                    + " /tmp/scan_bind/noqr_" + slot + " /tmp/scan_bind/qrv_" + slot
                    + " /tmp/scan_bind/prelog_" + slot + " /tmp/scan_bind/scanned_" + slot
                    + " /tmp/scan_bind/bound_" + slot
                    // 2026-10-10 短信验证码：上一次残留的「等码」标记必须清掉，
                    // 否则新一次扫码还没出码，前端就先弹出上一次的验证码框；残留的验证码文件同理。
                    + " /tmp/scan_bind/sms_req_" + slot + " /tmp/scan_bind/sms_retry_" + slot
                    + " /tmp/scan_bind/sms_code_" + slot + ".txt");
            // 2026-10-11：phone_<slot>.txt 不在这里清（已改到上面「写号之前」单独删）。
            // 放这里会把刚写进去的手机号一起删掉 → 脚本等不到号 → phone_required。
            new java.io.File(QR_DIR, "scan_" + slot + ".png").delete();
            ProcessBuilder pb = new ProcessBuilder("nohup", "python3",
                    "/opt/lenscabin-ai-publisher/scan_bind.py", name, accountKey)
                    .redirectErrorStream(true)
                    .redirectOutput(new java.io.File("/tmp/scan_bind_" + slot + ".log"));
            pb.environment().put("DISPLAY", ":99");
            Process p = pb.start();
            log.info("scan_start {} slot={} key={} pid={}", name, slot, accountKey, p.pid());
            // 二维码由脚本异步生成（打开登录页最长 45s + sleep 15s），这里只回 starting，
            // 前端靠 scan-status 的 qrReady 判断何时真正可显示，避免一开始就请求一张还不存在的图
            return Map.of("success", true, "platform", code, "accountKey", accountKey,
                    "state", "starting", "qrReady", false,
                    "qrUrl", "/merchant/ai-files/qr/scan_" + slot + ".png");
        } catch (Exception e) {
            log.error("scan_start failed", e);
            return Map.of("success", false, "message", "启动扫码失败: " + e.getMessage());
        }
    }

    /** 扫码脚本支持的平台列表：前端用它决定「绑定账号」按钮是否可用，防止三处清单不同步 */
    @GetMapping("/api/platform-accounts/scan-platforms")
    @ResponseBody
    public Map<String, Object> scanPlatforms() {
        return Map.of("success", true, "platforms", new ArrayList<>(SCAN_SUPPORTED),
                "blocked", new ArrayList<>(SCAN_BLOCKED),
                // 2026-10-10 手机号登录模式平台清单，前端据此决定先弹手机号窗还是直接扫码
                "phoneLogin", new ArrayList<>(PHONE_LOGIN));
    }

    /** 扫码状态轮询：waiting_scan/done/timeout/starting */
    @GetMapping("/api/platform-accounts/scan-status")
    @ResponseBody
    public Map<String, Object> scanStatus(@RequestParam String platform,
                                          @RequestParam(required = false) String accountKey,
                                          HttpSession session) {
        String name = PLATFORMS.get(platform);
        if (name == null) return Map.of("success", false, "message", "不支持的平台");
        // 2026-10-28 补：状态里含 smsPhone（脱敏手机号）与绑定结果，只能让发起扫码的门店看到
        Long storeId = (Long) session.getAttribute("storeId");
        String key = normKey(accountKey);
        String slot = slotOf(name, key);
        Map<String, Object> denied = denyIfNotOwner(slot, storeId);
        if (denied != null) return denied;
        // 脚本以 unknown platform 退出时会留 err_ 标记，如实告诉前端，别让它继续转圈等一张不存在的图
        String err = readMark("err_" + slot);
        if (err != null) {
            Map<String, Object> m = new HashMap<>();
            m.put("success", true);
            m.put("state", "error");
            m.put("message", "该平台暂不支持扫码绑定（扫码脚本未配置登录页）");
            m.put("qrReady", false);
            return m;
        }
        String state = readMark("state_" + slot);
        // ⭐ 2026-10-10：qrReady 以脚本的「内容校验」结果为准 —— 脚本用 opencv 解码确认过图里真是二维码才写 ok，
        //   只判断文件存在会把整页截图/插画当成二维码（实测大众点评截到首页风景图也显示"已就绪"）
        boolean qrReady = "ok".equals(readMark("qrv_" + slot));
        Map<String, Object> m = new HashMap<>();
        m.put("success", true);
        m.put("accountKey", key);
        m.put("state", state == null ? "idle" : state);
        m.put("qrReady", qrReady);
        m.put("qrUrl", "/merchant/ai-files/qr/scan_" + slot + ".png");
        /* ⭐ 2026-10-10 修复「扫码成功却提示『已登录无需扫码』」：
           脚本两种情况都写 state=done + qrv=no，光看这两个没法区分，用户真扫了码也被当成"本来就登录着"。
           现在脚本额外写标记：scanned_ = 用户在本次会话里真的扫了码；prelog_ = 一打开就已经登录着。 */
        if ("done".equals(state)) {
            if ("1".equals(readMark("scanned_" + slot))) {
                m.put("justScanned", true);      // 真扫码成功 → 前端显示"扫码成功，账号已绑定"
            } else {
                m.put("alreadyLogged", true);    // 本来就登录着 → 前端显示"无需扫码"
            }
        }
        /* ⭐ 2026-10-10 短信验证码闭环：
           平台（抖音最常见）风控要求短信验证时，脚本会点「接收短信验证码」并写 sms_req_<slot>
           （内容=页面上显示的手机号，如 188****8888，抠不到就是空串），同时把 state 置成 sms_required。
           以前脚本点完就干等一个没人写的验证码文件，前端毫不知情，用户对着二维码等到超时。
           现在后端把这个状态回传，前端据此弹出「填写验证码」窗口。 */
        String smsReq = readMark("sms_req_" + slot);
        if (smsReq != null && !"done".equals(state)) {
            m.put("state", "sms_required");
            m.put("smsRequired", true);
            m.put("smsPhone", smsReq);   // "RETRY" 表示上一次填的码没通过，请重新输入
        }
        // 库里是否真的写成功了（bind-scan 回调落库后由后端写标记）
        m.put("bound", "1".equals(readMark("bound_" + slot)));
        // 页面打开了但没找到二维码元素：如实说，别让用户对着空白/风景图猜
        if ("no_qr".equals(state)) m.put("message", "已打开该平台登录页，但没找到二维码（可能需要先选「扫码登录」，或该平台只能用账号密码登录）");
        return m;
    }

    /** 扫码成功回调（Python 扫码服务调用）：写入绑定记录 */
    @PostMapping("/api/platform-accounts/bind-scan")
    @ResponseBody
    public Map<String, Object> bindScan(@RequestBody Map<String, Object> body) {
        String input = body.get("platform") == null ? "" : body.get("platform").toString();
        String code = input;
        String name = PLATFORMS.get(code);
        // Python扫码服务传过来的是中文名，需要转成英文编码
        if (name == null) {
            code = NAME_TO_CODE.get(input);
            name = PLATFORMS.get(code);
        }
        if (name == null) {
            return Map.of("success", false, "message", "不支持的平台: " + input);
        }
        // 多账户：回调携带 accountKey，按「平台 + 账号标识」写入，不会覆盖同平台的其它账号
        String accountKey = normKey(body.get("accountKey"));
        /* 2026-10-28 补：原实现硬编码 storeId=1L。
           脚本 notify_java(platform, accountKey) 回调不带门店信息，于是所有门店扫码绑定的平台账号
           一律记到门店 1 名下——既串店，也等于任何门店都能把账号挂到别人家名下。
           现在从 scanStart 登记的槽位归属回填真实门店；取不到（服务重启、脚本被直调）才回落旧行为，
           并打 warn 便于事后追查这类「无主绑定」。 */
        Long ownerStore = ownerOf(slotOf(name, accountKey));
        Long storeId = ownerStore != null ? ownerStore : 1L;
        if (ownerStore == null) {
            log.warn("bind_scan 槽位无归属，回落门店1 slot={} platform={} key={}",
                    slotOf(name, accountKey), code, accountKey);
        }
        PlatformAccount a = findAccount(storeId, code, accountKey);
        if (a == null) {
            a = new PlatformAccount();
            a.setStoreId(storeId);
            a.setPlatform(code);
            a.setAccountKey(accountKey);
            a.setBindAt(LocalDateTime.now());
        }
        String pending = PENDING_NAMES.remove(slotOf(name, accountKey));
        if (pending != null && !pending.isEmpty()) {
            a.setAccountName(pending);   // 用户在「新增账号」里填的备注名优先
        } else if (a.getAccountName() == null || a.getAccountName().trim().isEmpty()) {
            a.setAccountName(name + (DEFAULT_KEY.equals(accountKey) ? "账号" : "账号-" + accountKey));
        }
        a.setRemark("扫码授权绑定");
        a.setStatus("ACTIVE");
        a.setLastActiveAt(LocalDateTime.now());
        a.setBindAt(a.getBindAt() != null ? a.getBindAt() : LocalDateTime.now());
        accountRepo.save(a);
        // 落库成功标记：前端轮询 done 时据此显示「已绑定」，避免脚本说成功、库里其实没写成功
        writeMark("bound_" + slotOf(name, accountKey), "1");
        log.info("bind_scan ok {} key={} id={} name={}", name, accountKey, a.getId(), a.getAccountName());
        return Map.of("success", true, "accountKey", accountKey, "message", name + "账号扫码绑定成功");
    }

    /** 提交短信验证码：用户在扫码弹窗里填的码写进 /tmp/scan_bind/sms_code_<slot>.txt，
     *  扫码脚本下一次轮询（3 秒内）就会读走、填进页面并点确认，完成风控登录。
     *  2026-10-10 新增：以前这条链路根本不存在，脚本点完「接收短信验证码」后干等到超时。 */
    @PostMapping("/api/platform-accounts/sms-code")
    @ResponseBody
    public Map<String, Object> submitSmsCode(@RequestBody Map<String, Object> body, HttpSession session) {
        String input = body.get("platform") == null ? "" : body.get("platform").toString();
        String code = normCode(input);
        String name = PLATFORMS.get(code);
        if (name == null) return Map.of("success", false, "message", "不支持的平台: " + input);
        String accountKey = normKey(body.get("accountKey"));
        /* 2026-10-28 补：这是写操作——验证码会直接灌进对方正在进行的登录流程，
           填错一次就触发平台风控。因此要求槽位必须有明确归属且属于本门店，
           不像读接口那样在无归属时放行。 */
        Long storeId = (Long) session.getAttribute("storeId");
        Long owner = ownerOf(slotOf(name, accountKey));
        if (owner == null || storeId == null || !owner.equals(storeId)) {
            return Map.of("success", false, "message", "没有正在进行的扫码会话，请重新发起扫码绑定");
        }
        String sms = body.get("code") == null ? "" : body.get("code").toString().trim();
        // 只保留数字：4~8 位（各平台长度不一），长度不对直接拒收，别把脏数据写进脚本要读的文件
        String digits = sms.replaceAll("[^0-9]", "");
        if (digits.length() < 4 || digits.length() > 8) {
            return Map.of("success", false, "message", "验证码应为 4~8 位数字");
        }
        writeMark("sms_code_" + slotOf(name, accountKey) + ".txt", digits);
        log.info("sms_code submitted {} key={} len={}", name, accountKey, digits.length());
        return Map.of("success", true, "message", "验证码已提交，正在完成登录");
    }

    /** 重新发送验证码：写 sms_retry_<slot>，脚本消费后重置状态再点一次「接收短信验证码」 */
    @PostMapping("/api/platform-accounts/sms-resend")
    @ResponseBody
    public Map<String, Object> resendSmsCode(@RequestBody Map<String, Object> body, HttpSession session) {
        String input = body.get("platform") == null ? "" : body.get("platform").toString();
        String code = normCode(input);
        String name = PLATFORMS.get(code);
        if (name == null) return Map.of("success", false, "message", "不支持的平台: " + input);
        String accountKey = normKey(body.get("accountKey"));
        // 2026-10-28 补：同上，重发验证码同样是写操作，要求槽位归属明确
        Long storeId = (Long) session.getAttribute("storeId");
        Long owner = ownerOf(slotOf(name, accountKey));
        if (owner == null || storeId == null || !owner.equals(storeId)) {
            return Map.of("success", false, "message", "没有正在进行的扫码会话，请重新发起扫码绑定");
        }
        writeMark("sms_retry_" + slotOf(name, accountKey), "1");
        log.info("sms_resend requested {} key={}", name, accountKey);
        return Map.of("success", true, "message", "已请求重新发送验证码");
    }

    /** 心跳：发布流水线运行时调用，更新登录态保鲜时间（7天内有效） */
    @PostMapping("/api/platform-accounts/heartbeat")
    @ResponseBody
    public Map<String, Object> heartbeat(@RequestBody Map<String, Object> body) {
        String input = body.get("platform") == null ? "" : body.get("platform").toString();
        // Python 发布器传的是中文名，库里存编码；与 bind-scan 用同一套转换，否则心跳永远失败
        String code = normCode(input);
        /* 2026-12-02 修：原实现硬编码 findAccount(1L, ...)，只有门店 1 的账号会被保鲜。
           店主各自绑定自己的号之后，非门店 1 的记录永远刷不到 last_active_at，
           7 天后被判 EXPIRED，界面上一直是「需重新扫码」。改为先按 accountKey 全局查
           （新绑定的 key 已带门店前缀，全局唯一），查不到再回落旧行为兼容历史 default 行。 */
        String key = normKey(body.get("accountKey"));
        PlatformAccount a = null;
        for (PlatformAccount c : accountRepo.findByAccountKeyOrderByIdDesc(key)) {
            if (code.equals(normCode(c.getPlatform())) && "ACTIVE".equals(c.getStatus())) {
                a = c;
                break;
            }
        }
        if (a == null) a = findAccount(1L, code, key);
        if (a == null || !"ACTIVE".equals(a.getStatus())) {
            return Map.of("success", false, "message", "平台未绑定或已解绑: " + input + " / " + key);
        }
        a.setLastActiveAt(LocalDateTime.now());
        accountRepo.save(a);
        return Map.of("success", true, "message", "heartbeat ok");
    }

    static void writeMark(String name, String value) {
        try {
            java.io.File dir = new java.io.File("/tmp/scan_bind");
            if (!dir.exists()) dir.mkdirs();
            java.nio.file.Files.write(new java.io.File(dir, name).toPath(),
                    value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            // 标记写失败不影响主流程
        }
    }

    static String readMark(String name) {
        try {
            java.io.File f = new java.io.File("/tmp/scan_bind/" + name);
            if (!f.exists()) return null;
            return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return null;
        }
    }

    static void exec(String cmd) throws Exception {
        new ProcessBuilder("bash", "-c", cmd).redirectErrorStream(true).start();
    }

    Map<String, Object> toMap(PlatformAccount a) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", a.getId());
        m.put("platform", a.getPlatform());
        m.put("platformName", PLATFORMS.getOrDefault(normCode(a.getPlatform()), a.getPlatform()));
        m.put("accountKey", keyOf(a));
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
