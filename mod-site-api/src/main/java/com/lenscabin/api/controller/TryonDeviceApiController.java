package com.lenscabin.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.saas.service.FaceAnalyzerService;
import com.lenscabin.saas.service.FrameRecommenderService;
import com.lenscabin.saas.service.HuoshanTryonService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/device")
public class TryonDeviceApiController {

    private final TryonDeviceRepository deviceRepo;
    private final TryonRecordRepository recordRepo;
    private final UserRepository customerRepo;
    private final StoreRepository storeRepo;
    private final StoreQuotaTryonRepository tryonQuotaRepo;
    private final QuotaConsumptionRepository consumptionRepo;
    private final FaceAnalyzerService faceAnalyzer;
    private final FrameRecommenderService frameRecommender;
    private final MerchantProductRepository productRepo;
    private final HuoshanTryonService huoshanTryon;
    private final StoreMemberRepository storeMemberRepo;
    private final com.lenscabin.saas.service.QuotaLedgerService quotaLedger;
    private final SaasConfigRepository configRepo;

    /** 单次/单次上限，防止测试接口被用来无限刷额度 */
    private static final int MAX_AMOUNT = 1000;

    /** 解析商品 spec_json（补位推荐取真实形状/颜色，不再编造） */
    private static final ObjectMapper SPEC_OM = new ObjectMapper();

    @org.springframework.beans.factory.annotation.Value("${app.upload.dir:/data/lenscabin/uploads}")
    private String uploadDir;

    public TryonDeviceApiController(TryonDeviceRepository deviceRepo,
                                     TryonRecordRepository recordRepo,
                                     UserRepository customerRepo,
                                     StoreRepository storeRepo,
                                     StoreQuotaTryonRepository tryonQuotaRepo,
                                     QuotaConsumptionRepository consumptionRepo,
                                     FaceAnalyzerService faceAnalyzer,
                                     FrameRecommenderService frameRecommender,
                                     MerchantProductRepository productRepo,
                                     HuoshanTryonService huoshanTryon,
                                     StoreMemberRepository storeMemberRepo,
                                     com.lenscabin.saas.service.QuotaLedgerService quotaLedger,
                                     SaasConfigRepository configRepo) {
        this.deviceRepo = deviceRepo;
        this.recordRepo = recordRepo;
        this.customerRepo = customerRepo;
        this.storeRepo = storeRepo;
        this.tryonQuotaRepo = tryonQuotaRepo;
        this.consumptionRepo = consumptionRepo;
        this.faceAnalyzer = faceAnalyzer;
        this.frameRecommender = frameRecommender;
        this.productRepo = productRepo;
        this.huoshanTryon = huoshanTryon;
        this.storeMemberRepo = storeMemberRepo;
        this.quotaLedger = quotaLedger;
        this.configRepo = configRepo;
    }

    @PostMapping("/activate")
    public ResponseEntity<Map<String, Object>> activate(@RequestBody Map<String, String> body) {
        String deviceSn = body.get("deviceSn");
        String deviceKey = body.get("deviceKey");
        if (deviceSn == null || deviceKey == null)
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "params missing"));
        TryonDevice device = deviceRepo.findByDeviceSn(deviceSn).orElse(null);
        if (device == null) return ResponseEntity.status(404).body(Map.of("success", false, "message", "device not found"));
        if (!device.getDeviceKey().equals(deviceKey))
            return ResponseEntity.status(403).body(Map.of("success", false, "message", "invalid key"));
        device.setStatus("ONLINE");
        device.setLastHeartbeat(LocalDateTime.now());
        deviceRepo.save(device);
        Store store = storeRepo.findById(device.getStoreId()).orElse(null);
        StoreQuotaTryon quota = tryonQuotaRepo.findByStoreId(device.getStoreId()).orElse(null);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true); r.put("message", "activated");
        r.put("storeId", device.getStoreId());
        r.put("storeName", store != null ? store.getStoreName() : "");
        r.put("tryonQuota", quota != null ? quota.getBalance() : 0);
        r.put("deviceName", device.getDeviceName());
        return ResponseEntity.ok(r);
    }

    @PostMapping("/heartbeat")
    public ResponseEntity<Map<String, Object>> heartbeat(@RequestBody Map<String, String> body) {
        String deviceSn = body.get("deviceSn");
        if (deviceSn == null) return ResponseEntity.badRequest().body(Map.of("success", false, "message", "missing deviceSn"));
        TryonDevice device = deviceRepo.findByDeviceSn(deviceSn).orElse(null);
        
        // 如果设备不存在，自动创建设备
        if (device == null) {
            device = new TryonDevice();
            device.setDeviceSn(deviceSn);
            device.setStoreId(1L); // 默认门店
            device.setStatus("ONLINE");
            device.setTotalTryonCount(0);
            
            String deviceName = body.get("deviceName");
            if (deviceName != null && !deviceName.isBlank()) {
                device.setDeviceName(deviceName);
            } else {
                device.setDeviceName("自动注册设备-" + deviceSn);
            }
        }
        
        device.setLastHeartbeat(LocalDateTime.now());
        if (!"ONLINE".equals(device.getStatus())) device.setStatus("ONLINE");
        
        // 自动上报和更新设备型号、硬件版本、软件版本等信息
        String model = body.get("model");
        if (model != null && !model.isBlank()) {
            device.setModel(model);
        }
        String hardwareVersion = body.get("hardwareVersion");
        if (hardwareVersion != null && !hardwareVersion.isBlank()) {
            device.setHardwareVersion(hardwareVersion);
        }
        String softwareVersion = body.get("softwareVersion");
        if (softwareVersion != null && !softwareVersion.isBlank()) {
            device.setSoftwareVersion(softwareVersion);
        }
        String deviceName = body.get("deviceName");
        if (deviceName != null && !deviceName.isBlank() && (device.getDeviceName() == null || device.getDeviceName().isBlank())) {
            device.setDeviceName(deviceName);
        }
        
        deviceRepo.save(device);
        return ResponseEntity.ok(Map.of("success", true, "serverTime", LocalDateTime.now().toString()));
    }

    @PostMapping("/bind")
    public ResponseEntity<Map<String, Object>> bind(@RequestBody Map<String, String> body) {
        String deviceSn = body.get("deviceSn");
        String openid = body.get("openid");
        String unionId = body.get("unionId");
        if (deviceSn == null || openid == null) return ResponseEntity.badRequest().body(Map.of("success", false, "message", "params missing"));
        TryonDevice device = deviceRepo.findByDeviceSn(deviceSn).orElse(null);
        if (device == null) return ResponseEntity.status(404).body(Map.of("success", false, "message", "device not found"));
        User customer = null;
        if (unionId != null) customer = customerRepo.findByUnionId(unionId).orElse(null);
        if (customer == null) customer = customerRepo.findByOpenid(openid).orElse(null);
        if (customer == null) {
            customer = new User();
            customer.setOpenid(openid);
            customer.setUnionId(unionId);
            customer.setRole("CUSTOMER");
            customer.setStatus("ACTIVE");
            customer.setPassword("$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy");
            customer.setLastVisitAt(LocalDateTime.now());
            customer = customerRepo.save(customer);
        }
        customer.setLastVisitAt(LocalDateTime.now());
        customerRepo.save(customer);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true); r.put("customerId", customer.getId());
        r.put("storeId", device.getStoreId()); r.put("deviceSn", deviceSn);
        return ResponseEntity.ok(r);
    }

    @PostMapping("/tryon")
    public ResponseEntity<Map<String, Object>> reportTryon(@RequestBody Map<String, Object> body,
                                                           jakarta.servlet.http.HttpServletRequest request) {
        String deviceSn = (String) body.get("deviceSn");
        Number fidNum = body.get("frameId") instanceof Number ? (Number) body.get("frameId") : null;
        Long frameId = fidNum != null ? fidNum.longValue() : null;
        String frameName = (String) body.get("frameName");
        String frameImage = (String) body.get("frameImage");
        String userPhoto = (String) body.get("userPhoto");
        String faceData = (String) body.get("faceData");
        Number cidNum = body.get("customerId") instanceof Number ? (Number) body.get("customerId") : null;
        Long customerId = cidNum != null ? cidNum.longValue() : null;

        // 2026-11-17（LC-MP-COUNTER-1117）：小程序登录态下带 token，试戴记录归属到会员（customerId = lc_user.id），
        // 否则「我的」页试戴次数永远是 0。customerId 语义与 /bind 一致（User.id）。
        if (customerId == null) {
            try {
                Long tokenUserId = ApiAuthController.resolveUserId(request);
                if (tokenUserId != null) customerId = tokenUserId;
            } catch (Exception ignored) {
                // token 解析失败按未登录处理，不阻塞试戴主流程
            }
        }

        if (deviceSn == null || userPhoto == null)
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "missing deviceSn or userPhoto"));

        TryonDevice device = deviceRepo.findByDeviceSn(deviceSn).orElse(null);
        // 如果设备不存在，自动创建设备（小程序任何人都可以使用）
        if (device == null) {
            device = new TryonDevice();
            device.setDeviceSn(deviceSn);
            device.setStoreId(1L); // 默认门店
            device.setStatus("ONLINE");
            device.setTotalTryonCount(0);
            device.setDeviceName("小程序用户-" + deviceSn);
            device.setDeviceKey("auto-generated");
            deviceRepo.save(device);
        }
        // 设备状态校验: 故障/维护中拒绝上报
        if ("ERROR".equals(device.getStatus()) || "MAINTENANCE".equals(device.getStatus())) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message",
                "device " + deviceSn + " status is " + device.getStatus() + ", cannot report tryon"));
        }

        // 获取镜架图片和详情（与 studio/generate 相同的图片路径处理：相对路径转本地base64或完整URL）
        String frameImageUrl = null;
        String frameImageBase64 = null;
        String frameColor = null;
        String frameMaterial = null;
        com.lenscabin.common.entity.MerchantProduct product = frameId != null ? productRepo.findById(frameId).orElse(null) : null;
        if (product != null) {
            if (frameName == null) frameName = product.getName();
            // 颜色/材质从 spec_json 解析
            if (product.getSpecJson() != null && !product.getSpecJson().isBlank()) {
                try {
                    com.fasterxml.jackson.databind.JsonNode spec = new com.fasterxml.jackson.databind.ObjectMapper().readTree(product.getSpecJson());
                    if (spec.has("color")) frameColor = spec.get("color").asText();
                    if (spec.has("material")) frameMaterial = spec.get("material").asText();
                } catch (Exception ignored) {
                }
            }
            // 2026-10-22：材质加 DB material 列兜底。lc_merchant_product 有独立 material 列且多数
            // 有值（钛金属/板材/金属/树脂），但多数门店商品 spec_json 为空，原逻辑只读 spec_json
            // 会丢材质。颜色无 frame_color 列可兜底，仍只能来自 spec_json。
            // 口径同 PublicProductController.toProductMap()：material 列优先，spec_json 仅兜底。
            if (product.getMaterial() != null && !product.getMaterial().isBlank()) {
                frameMaterial = product.getMaterial();
            }
            String frameImg = frameImage != null && !frameImage.isEmpty() ? frameImage : product.getMainImage();
            if (frameImg != null && !frameImg.isBlank()) {
                if (frameImg.startsWith("/uploads/")) {
                    String filePath = uploadDir + frameImg.substring("/uploads".length());
                    try {
                        byte[] imgBytes = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(filePath));
                        String b64 = java.util.Base64.getEncoder().encodeToString(imgBytes);
                        frameImageBase64 = "data:image/jpeg;base64," + b64;
                    } catch (Exception e) {
                        frameImageUrl = "https://lenscabin.com" + frameImg;
                    }
                } else if (frameImg.startsWith("http")) {
                    frameImageUrl = frameImg;
                } else {
                    frameImageUrl = "https://lenscabin.com/uploads/" + frameImg;
                }
            }
        } else if (frameImage != null && !frameImage.isBlank()) {
            frameImageUrl = frameImage.startsWith("http") ? frameImage : "https://lenscabin.com" + frameImage;
        }

        // 前置余额检查（门店余额）——P0-2 修复：只检查不扣费，扣费统一由 HuoshanTryonService 成功后执行一次
        // （原实现这里先扣 1 次 DEVICE，火山服务成功后内部再扣 1 次 STORE_TRYON → 双扣；失败也不返还）
        // balance 列可为 NULL，quota.getBalance() < 1 会拆箱 NPE，必须先判空
        Long tryonBalance = tryonQuotaRepo.readBalance(device.getStoreId());
        int remaining = tryonBalance == null ? 0 : tryonBalance.intValue();
        if (remaining < 1) {
            return ResponseEntity.ok(Map.of("success", false, "message", "门店余额不足，请联系商家充值",
                    "quotaRemaining", remaining));
        }

        // 调用火山 SeedEdit 3.0（异步：提交→轮询）
        HuoshanTryonService.HuoshanResult result = huoshanTryon.tryOn(
                userPhoto, frameImageUrl, frameImageBase64, device.getStoreId(),
                frameName, frameColor, frameMaterial);

        if (!result.isSuccess()) {
            return ResponseEntity.ok(Map.of("success", false,
                    "message", result.getError() != null ? result.getError() : "试戴生成失败"));
        }
        device.setTotalTryonCount(device.getTotalTryonCount() + 1);
        device.setLastHeartbeat(LocalDateTime.now());
        device.setStatus("ONLINE");
        deviceRepo.save(device);

        TryonRecord record = new TryonRecord();
        record.setCustomerId(customerId); record.setStoreId(device.getStoreId());
        record.setSource("DEVICE"); record.setDeviceSn(deviceSn);
        record.setFrameId(frameId); record.setFrameName(frameName);
        record.setResultImage(result.getResultImage());
        record.setFaceData(faceData);
        recordRepo.save(record);
        // MEMBER-FULL-001: upsert 门店会员 (channel=TRYON)
        try {
            if (customerId != null && device.getStoreId() != null) {
                StoreMember sm = storeMemberRepo.findByStoreIdAndUserId(device.getStoreId(), customerId).orElse(null);
                if (sm == null) {
                    sm = new StoreMember();
                    sm.setStoreId(device.getStoreId());
                    sm.setUserId(customerId);
                    sm.setChannel("TRYON");
                    sm.setStatus("ACTIVE");
                    sm.setLastVisitAt(LocalDateTime.now());
                    storeMemberRepo.save(sm);
                } else {
                    sm.setLastVisitAt(LocalDateTime.now());
                    storeMemberRepo.save(sm);
                }
            }
        } catch (Exception ignored) {
            // upsert 失败不影响试戴主流程
        }

        if (customerId != null) {
            User cp = customerRepo.findById(customerId).orElse(null);
            if (cp != null) {
                cp.setTotalTryonCount(cp.getTotalTryonCount() + 1);
                cp.setLastTryonAt(LocalDateTime.now());
                customerRepo.save(cp);
            }
        }

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true); r.put("recordId", record.getId());
        r.put("resultImage", fullUrl(result.getResultImage()));
        // 扣费已由 HuoshanTryonService 内部原子扣过，这里重读才是扣后的真实余量
        Long after = tryonQuotaRepo.readBalance(device.getStoreId());
        r.put("quotaRemaining", after != null ? after.intValue() : 0);
        r.put("frameName", frameName);
        return ResponseEntity.ok(r);
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus(@RequestParam String deviceSn) {
        TryonDevice device = deviceRepo.findByDeviceSn(deviceSn).orElse(null);
        if (device == null) return ResponseEntity.status(404).body(Map.of("success", false, "message", "not found"));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true); r.put("deviceSn", device.getDeviceSn());
        r.put("status", device.getStatus()); r.put("totalTryonCount", device.getTotalTryonCount());
        r.put("lastHeartbeat", device.getLastHeartbeat() != null ? device.getLastHeartbeat().toString() : null);
        r.put("online", device.getLastHeartbeat() != null && device.getLastHeartbeat().isAfter(LocalDateTime.now().minusMinutes(2)));
        // 返回当前额度
        StoreQuotaTryon quota = tryonQuotaRepo.findByStoreId(device.getStoreId()).orElse(null);
        r.put("tryonQuota", quota != null ? quota.getBalance() : 0);
        return ResponseEntity.ok(r);
    }

    /**
     * 试戴记录列表（仅本人可见）
     * GET /api/v1/device/records?limit=50（需 Authorization: Bearer &lt;token&gt;）
     * 2026-11-24：无 token 一律 401；storeId/deviceSn 参数保留兼容但不再参与取数。
     * 门店后台看全店记录走 /admin/store/tryon/records。
     */
    @GetMapping("/records")
    public ResponseEntity<Map<String, Object>> getRecords(@RequestParam(required = false) String deviceSn,
                                                          @RequestParam(required = false) Long storeId,
                                                          @RequestParam(defaultValue = "50") int limit,
                                                          jakarta.servlet.http.HttpServletRequest request) {
        limit = Math.min(Math.max(limit, 1), 100);
        List<TryonRecord> records;
        String scope;
        // 2026-11-17：带 token 时优先按会员查（customerId = lc_user.id），小程序「试戴记录」只看自己的
        Long tokenUserId = null;
        try { tokenUserId = ApiAuthController.resolveUserId(request); } catch (Exception ignored) {}
        // 2026-11-24 收紧：/records 只对本人开放。原来的无 token 分支按 storeId 返回全店记录、
        // 还把 store_id 为 null 的 web 试戴记录一并并入，deviceSn 分支（TC-MINIAPP 是小程序公用 SN）
        // 同样返回所有人照片 —— 公网无鉴权可拉。现在无身份一律 401，storeId/deviceSn 只保留兼容参数，不参与取数。
        // 门店后台看全店走 /admin/store/tryon/records，本接口不再承担。
        if (tokenUserId == null) {
            return ResponseEntity.status(401).body(Map.of(
                    "success", false,
                    "needLogin", true,
                    "message", "请先登录后查看试戴记录（历史记录仅本人可见）"));
        }
        scope = "mine:" + tokenUserId;
        records = new ArrayList<>(recordRepo.findByCustomerIdOrderByCreatedAtDesc(tokenUserId));
        int total = records.size();
        if (records.size() > limit) records = records.subList(0, limit);

        List<Map<String, Object>> list = records.stream().map(rec -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rec.getId());
            m.put("frameId", rec.getFrameId());
            m.put("frameName", rec.getFrameName());
            m.put("resultImage", fullUrl(rec.getResultImage()));
            m.put("snapshotUrl", fullUrl(rec.getSnapshotUrl()));
            m.put("faceData", rec.getFaceData());
            m.put("createTime", rec.getCreatedAt() != null ? rec.getCreatedAt().toString() : null);
            return m;
        }).collect(Collectors.toList());

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("scope", scope);
        r.put("total", total);
        r.put("records", list);
        return ResponseEntity.ok(r);
    }

    /**
     * 充值测试额度（默认关闭，仅供联调环境使用）
     * POST /api/v1/device/recharge
     * { deviceSn, amount: 100 }
     *
     * 安全整改（2026-10-27）：原实现是公网无鉴权接口，任何人知道 deviceSn 就能给门店无限加额度，
     * 这是「账上有钱、没有任何凭证」的最大来源之一。现在改为：
     *   1. 由 lc_saas_config 的 quota.device.recharge.enabled 控制，默认关闭；
     *   2. 单次上限 MAX_AMOUNT，超出拒绝；
     *   3. 入账走 QuotaLedgerService，台账 lc_quota_topup 必留凭证。
     */
    @PostMapping("/recharge")
    public ResponseEntity<Map<String, Object>> recharge(@RequestBody Map<String, Object> body) {
        String deviceSn = (String) body.get("deviceSn");
        int amount = body.get("amount") instanceof Number ? ((Number) body.get("amount")).intValue() : 100;
        if (deviceSn == null) return ResponseEntity.badRequest().body(Map.of("success", false, "message", "missing deviceSn"));

        boolean enabled = Boolean.parseBoolean(
                configRepo.findByConfigKey("quota.device.recharge.enabled")
                        .map(SaasConfig::getConfigValue).orElse("false"));
        if (!enabled) {
            return ResponseEntity.status(403).body(Map.of(
                    "success", false,
                    "message", "设备自充值接口已停用，请通过 SaaS 后台为门店充值"));
        }
        if (amount <= 0 || amount > MAX_AMOUNT) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false, "message", "amount 需在 1~" + MAX_AMOUNT + " 之间"));
        }

        TryonDevice device = deviceRepo.findByDeviceSn(deviceSn).orElse(null);
        if (device == null) return ResponseEntity.status(404).body(Map.of("success", false, "message", "device not found"));

        com.lenscabin.saas.service.QuotaLedgerService.CreditResult r;
        try {
            r = quotaLedger.creditStore(device.getStoreId(), "TRYON", amount, "PROMO", null,
                    null, null, null, "设备调试接口",
                    "设备 ${deviceSn} 自充值 ${amount} 次（测试额度，受 quota.device.recharge.enabled 控制）"
                            .replace("${deviceSn}", deviceSn).replace("${amount}", String.valueOf(amount)));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", ex.getMessage()));
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("storeId", device.getStoreId());
        res.put("deviceSn", deviceSn);
        res.put("amount", amount);
        res.put("balance", r.getBalanceAfter());
        res.put("topupId", r.getTopupId());
        return ResponseEntity.ok(res);
    }

    /**
     * 脸型分析 + 镜框推荐
     * POST /api/v1/device/analyze
     *
     * 请求: { deviceSn, photoBase64(用户拍照), limit(返回数量, 默认10) }
     * 响应: { success, faceShape, faceName, advice, confidence, recommendations[] }
     */
    @PostMapping("/analyze")
    public ResponseEntity<Map<String, Object>> analyzeFace(@RequestBody Map<String, Object> body) {
        String deviceSn = (String) body.get("deviceSn");
        String photoBase64 = (String) body.get("photoBase64");
        int limit = body.get("limit") instanceof Number ? ((Number) body.get("limit")).intValue() : 10;
        // 2026-12-13：接收试戴参数弹窗里用户已选的人群/镜种/性别，用于推荐硬过滤。
        // 老版本客户端不传，则按不限处理，保持兼容。
        String age = firstNonBlank(body.get("age"), body.get("ageGroup"));
        String glassesType = firstNonBlank(body.get("type"), body.get("glassesType"));
        String gender = firstNonBlank(body.get("gender"));

        if (deviceSn == null || photoBase64 == null)
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "params missing: deviceSn, photoBase64"));

        // 验证设备：不存在则自动创建设备（小程序任何人都可以使用）
        TryonDevice device = deviceRepo.findByDeviceSn(deviceSn).orElse(null);
        if (device == null) {
            device = new TryonDevice();
            device.setDeviceSn(deviceSn);
            device.setStoreId(1L); // 默认门店
            device.setStatus("ONLINE");
            device.setTotalTryonCount(0);
            device.setDeviceName("小程序用户-" + deviceSn);
            device.setDeviceKey("auto-generated");
            deviceRepo.save(device);
        }

        // 1. 分析脸型
        Map<String, Object> analysis = faceAnalyzer.analyze(photoBase64);
        String faceShape = (String) analysis.get("faceShape");

        // 2. 获取推荐镜框（按已选人群/镜种硬过滤）
        Store store = storeRepo.findById(device.getStoreId()).orElse(null);
        Long factoryId = store != null ? store.getFactoryId() : null;
        String ageKey = FrameRecommenderService.normalizeAge(age);
        String typeKey = FrameRecommenderService.normalizeType(glassesType);
        List<Map<String, Object>> recommendations = new ArrayList<>();
        if (factoryId != null) {
            recommendations = frameRecommender.recommend(faceShape, factoryId, limit, ageKey, typeKey);
        }
        // 推荐不足 5 款时，只在「同一商家 + 同一人群/镜种」池内补位。
        // 2026-12-13 修复：原实现 productRepo.findAll() 跨商家取全库，且完全不判品类，
        // 选墨镜时会把镜片、近视成镜、礼盒商品补进列表（"选墨镜却推近视镜"的直接来源）。
        if (recommendations.size() < 5 && factoryId != null) {
            List<com.lenscabin.common.entity.MerchantProduct> sameShop =
                productRepo.findByFactoryIdAndStatus(factoryId, "ACTIVE");
            if (sameShop == null) sameShop = List.of();

            java.util.Set<Object> existingIds = recommendations.stream()
                .map(x -> x.get("frameId"))
                .collect(java.util.stream.Collectors.toSet());
            java.util.Set<String> usedMaterials = recommendations.stream()
                .map(x -> x.get("frameMaterial"))
                .filter(java.util.Objects::nonNull)
                .map(String::valueOf)
                .collect(java.util.stream.Collectors.toSet());

            // 第一轮：材质未出现过、且不重复的商品
            for (com.lenscabin.common.entity.MerchantProduct p : sameShop) {
                if (recommendations.size() >= 5) break;
                if (existingIds.contains(p.getId())) continue;
                if (!frameRecommender.accepts(p, ageKey, typeKey)) continue;
                String mat = p.getMaterial() != null ? p.getMaterial() : "其他";
                if (usedMaterials.contains(mat)) continue;
                recommendations.add(buildSupplementRec(p, mat, faceShape));
                existingIds.add(p.getId());
                usedMaterials.add(mat);
            }
            // 第二轮：仍不足5款，忽略材质差异补齐（仍限同一商家、同一人群/镜种）
            for (com.lenscabin.common.entity.MerchantProduct p : sameShop) {
                if (recommendations.size() >= 5) break;
                if (existingIds.contains(p.getId())) continue;
                if (!frameRecommender.accepts(p, ageKey, typeKey)) continue;
                recommendations.add(buildSupplementRec(p,
                        p.getMaterial() != null ? p.getMaterial() : "", faceShape));
                existingIds.add(p.getId());
            }
        }

        // 3. 组装结果
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("faceShape", faceShape);
        r.put("faceName", analysis.get("faceName"));
        r.put("advice", analysis.get("advice"));
        r.put("confidence", analysis.get("confidence"));
        r.put("storeId", device.getStoreId());
        r.put("deviceSn", deviceSn);

        // 推荐列表精简字段（推荐服务已输出 frameId/frameName/mainImage 等商品字段）
        List<Map<String, Object>> simpleRecs = recommendations.stream().map(item -> {
            Map<String, Object> rec = new LinkedHashMap<>();
            rec.put("frameId", item.get("frameId"));
            rec.put("frameName", item.get("frameName"));
            rec.put("frameShape", item.get("frameShape"));
            rec.put("brand", item.get("brand"));
            rec.put("frameMaterial", item.get("frameMaterial"));
            rec.put("frameColor", item.get("frameColor"));
            rec.put("mainImage", fullUrl(String.valueOf(item.get("mainImage"))));
            rec.put("retailPrice", item.get("retailPrice"));
            rec.put("matchReason", item.get("matchReason"));
            rec.put("score", item.get("score"));
            return rec;
        }).collect(Collectors.toList());

        r.put("recommendations", simpleRecs);
        r.put("totalRecommendations", simpleRecs.size());
        // 已生效的筛选条件回显（便于客户端排查"为什么只有这几款"）
        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("age", ageKey);
        filters.put("type", typeKey);
        filters.put("gender", gender == null ? "" : gender);
        r.put("filters", filters);
        r.put("emptyReason", simpleRecs.isEmpty() ? emptyReason(ageKey, typeKey) : null);

        return ResponseEntity.ok(r);
    }

    /**
     * 将相对路径转换为完整URL（https://lenscabin.com + path），
     * 方便小程序/网页端 image 组件直接加载；已是完整URL或空值则原样返回。
     */
    private String fullUrl(String path) {
        if (path == null || path.isEmpty() || "null".equals(path) || path.startsWith("http")) return path;
        if (path.startsWith("/")) return "https://lenscabin.com" + path;
        return path;
    }

    /**
     * 构建补充推荐项（脸型推荐不足时兜底）。
     * 2026-12-13：形状/颜色改从 spec_json 读取，缺失则留空；
     * 不再硬编码「方形/银色」，也不再声称"适合X脸型"（补位商品未做脸型匹配）。
     */
    private Map<String, Object> buildSupplementRec(com.lenscabin.common.entity.MerchantProduct p,
                                                   String material, String faceShape) {
        JsonNode spec = null;
        try {
            if (p.getSpecJson() != null && !p.getSpecJson().isBlank()) {
                spec = SPEC_OM.readTree(p.getSpecJson());
            }
        } catch (Exception ignored) {
            // spec_json 非法不影响补位
        }
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("frameId", p.getId());
        rec.put("frameName", p.getName());
        rec.put("frameShape", spec != null && spec.has("shape") ? spec.get("shape").asText() : "");
        rec.put("brand", p.getBrand() != null && !p.getBrand().isEmpty() ? p.getBrand() : "LensCabin");
        rec.put("frameMaterial", material);
        rec.put("frameColor", spec != null && spec.has("color") ? spec.get("color").asText() : "");
        rec.put("mainImage", fullUrl(p.getMainImage()));
        rec.put("retailPrice", p.getRetailPrice());
        rec.put("matchReason", "同类可选");
        return rec;
    }

    /** 取第一个非空字符串参数（兼容客户端字段名差异） */
    private static String firstNonBlank(Object... vals) {
        for (Object v : vals) {
            if (v == null) continue;
            String s = String.valueOf(v).trim();
            if (!s.isEmpty() && !"null".equalsIgnoreCase(s)) return s;
        }
        return null;
    }

    /** 推荐为空时给客户端的可读原因，避免前端拿假数据凑数 */
    private static String emptyReason(String ageKey, String typeKey) {
        String ageLabel = switch (ageKey == null ? "" : ageKey) {
            case "children" -> "儿童";
            case "adult" -> "成人";
            case "elder" -> "老人";
            default -> "";
        };
        String typeLabel = switch (typeKey == null ? "" : typeKey) {
            case "myopia" -> "近视镜";
            case "sunglasses" -> "太阳镜";
            case "swimming" -> "泳镜";
            case "children" -> "儿童镜";
            case "reading" -> "老花镜";
            default -> "";
        };
        if (ageLabel.isEmpty() && typeLabel.isEmpty()) return "当前门店暂无可试戴镜框";
        StringBuilder sb = new StringBuilder("按");
        if (!ageLabel.isEmpty()) sb.append("「").append(ageLabel).append("」");
        if (!typeLabel.isEmpty()) sb.append("「").append(typeLabel).append("」");
        sb.append("筛选后暂无可试戴镜框");
        return sb.toString();
    }
}