package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.admin.service.StoreNotificationService;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 取镜管理 REST API (PH1-20 §1 / PH1-24 契约先行)
 * 路径: /admin/store/pickup/api/*, 供 pickup.html (取镜管理·新) 调用。
 *
 * 与 PH1-24 前端契约严格对齐:
 *   GET  /api/list              → 全部取镜单(含 receipt 是否已签收)
 *   GET  /api/overdue           → 逾期未取列表(ARRIVED 且到店≥7天)
 *   POST /api/arrive/{id}       → 确认到货+触发通知
 *   POST /api/notify/{id}       → 重发到货通知
 *   POST /api/generate-code/{id}→ 生成6位取镜码
 *   POST /api/cancel/{id}       → 取消订单(仅未签收)
 *   POST /api/upload-sign       → 签名图上传(FormData file) → {path}
 *   POST /api/receipt           → 提交签收单(JSON body, 事务内订单→PICKED_UP, uk_order幂等)
 *   GET  /api/receipt/{orderId} → 签收单详情(打印凭证)
 */
@RestController
@RequestMapping("/admin/store/pickup/api")
public class StorePickupApiController {

    private final SpectacleOrderRepository orderRepo;
    private final StoreFollowupRepository followupRepo;
    private final StoreMemberRepository memberRepo;
    private final PickupReceiptRepository receiptRepo;
    private final StoreNotificationService notificationService;

    private static final String UPLOAD_DIR = System.getProperty("lenscabin.upload.dir", "./uploads");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    public StorePickupApiController(SpectacleOrderRepository orderRepo,
                                    StoreFollowupRepository followupRepo,
                                    StoreMemberRepository memberRepo,
                                    PickupReceiptRepository receiptRepo,
                                    StoreNotificationService notificationService) {
        this.orderRepo = orderRepo;
        this.followupRepo = followupRepo;
        this.memberRepo = memberRepo;
        this.receiptRepo = receiptRepo;
        this.notificationService = notificationService;
    }

    private Long currentStoreId() {
        Long storeId = SessionUtils.currentStoreId();
        return storeId != null ? storeId : 1L;
    }

    /** 全部取镜单 (待发货/待取镜/已取镜/已取消), 含签收状态 */
    @GetMapping("/list")
    public List<Map<String, Object>> list() {
        Long storeId = currentStoreId();
        return orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId).stream()
                .map(o -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", o.getId());
                    m.put("orderNo", o.getOrderNo());
                    m.put("consumerName", o.getConsumerName());
                    m.put("consumerPhone", o.getConsumerPhone());
                    m.put("frameName", o.getFrameName());
                    m.put("lensName", o.getLensName());
                    m.put("totalAmount", o.getTotalAmount());
                    m.put("status", o.getStatus());
                    m.put("pickupCode", o.getPickupCode());
                    m.put("arrivedAt", o.getArrivedAt());
                    m.put("pickedUpAt", o.getPickedUpAt());
                    m.put("pickedUpBy", o.getPickedUpBy());
                    m.put("pickupMethod", o.getPickupMethod());
                    m.put("receipt", receiptRepo.existsByOrderId(o.getId()));
                    return m;
                })
                .toList();
    }

    /** 逾期未取列表 (ARRIVED 且到店≥7天) */
    @GetMapping("/overdue")
    public List<Map<String, Object>> overdue() {
        Long storeId = currentStoreId();
        LocalDateTime cutoff = LocalDateTime.now().minusDays(7);
        return orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId).stream()
                .filter(o -> "ARRIVED".equals(o.getStatus()) && o.getArrivedAt() != null && o.getArrivedAt().isBefore(cutoff))
                .map(o -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", o.getId());
                    m.put("orderNo", o.getOrderNo());
                    m.put("consumerName", o.getConsumerName());
                    m.put("consumerPhone", o.getConsumerPhone());
                    m.put("frameName", o.getFrameName());
                    m.put("lensName", o.getLensName());
                    m.put("totalAmount", o.getTotalAmount());
                    m.put("status", o.getStatus());
                    m.put("pickupCode", o.getPickupCode());
                    m.put("arrivedAt", o.getArrivedAt());
                    m.put("receipt", receiptRepo.existsByOrderId(o.getId()));
                    return m;
                })
                .toList();
    }

    /** 确认到货 + 触发到货通知 (人工入口) */
    @PostMapping("/arrive/{id}")
    public Map<String, Object> arrive(@PathVariable Long id) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) return Map.of("success", false, "error", "订单不存在");
        o.setStatus("ARRIVED");
        o.setArrivedAt(o.getArrivedAt() != null ? o.getArrivedAt() : LocalDateTime.now());
        o.setArriveNotifyAt(LocalDateTime.now());
        orderRepo.save(o);
        notificationService.sendPickupNotify(o);
        return Map.of("success", true, "message", "已确认到货并发送到货通知");
    }

    /** 重发到货通知 */
    @PostMapping("/notify/{id}")
    public Map<String, Object> notify(@PathVariable Long id) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) return Map.of("success", false, "error", "订单不存在");
        if (!"ARRIVED".equals(o.getStatus())) {
            return Map.of("success", false, "error", "仅已到货订单可发送到货通知");
        }
        o.setArriveNotifyAt(LocalDateTime.now());
        orderRepo.save(o);
        notificationService.sendPickupNotify(o);
        return Map.of("success", true, "message", "到货通知已重发");
    }

    /** 生成6位取镜码 */
    @PostMapping("/generate-code/{id}")
    public Map<String, Object> generateCode(@PathVariable Long id) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) return Map.of("success", false, "error", "订单不存在");
        String code = String.format("%06d", new Random().nextInt(1000000));
        o.setPickupCode(code);
        orderRepo.save(o);
        return Map.of("success", true, "pickupCode", code);
    }

    /** 取消订单 (仅未签收) */
    @PostMapping("/cancel/{id}")
    public Map<String, Object> cancel(@PathVariable Long id) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) return Map.of("success", false, "error", "订单不存在");
        if (receiptRepo.existsByOrderId(id)) {
            return Map.of("success", false, "error", "订单已签收，不可取消");
        }
        o.setStatus("CANCELLED");
        orderRepo.save(o);
        return Map.of("success", true, "message", "订单已取消");
    }

    /** 手写签名图片上传 (FormData file), 存 uploads/sign/, 返回访问路径 */
    @PostMapping("/upload-sign")
    public Map<String, Object> uploadSign(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return Map.of("success", false, "error", "文件为空");
        }
        try {
            String ext = "";
            String orig = file.getOriginalFilename();
            if (orig != null && orig.contains(".")) {
                ext = orig.substring(orig.lastIndexOf(".")).toLowerCase();
            }
            if (ext.isBlank()) ext = ".png";
            Path dir = Paths.get(UPLOAD_DIR, "sign").toAbsolutePath();
            Files.createDirectories(dir);
            String name = "sign_" + LocalDateTime.now().format(TS) + ext;
            Files.write(dir.resolve(name), file.getBytes());
            String url = "/uploads/sign/" + name;
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("success", true);
            out.put("signatureImg", url);
            out.put("path", url);
            return out;
        } catch (IOException e) {
            return Map.of("success", false, "error", "图片保存失败: " + e.getMessage());
        }
    }

    /**
     * 提交电子签收单 (JSON body)。事务内:
     *   - uk_order 幂等(已存在直接返回已有单据)
     *   - 订单 → PICKED_UP + 取镜人/时间
     *   - 自动生成 7/30/90 天回访
     *   - 验配需调整(2) → 提示可开维修单(ADJUST 免费)
     */
    @org.springframework.transaction.annotation.Transactional
    @PostMapping("/receipt")
    public Map<String, Object> submitReceipt(@RequestBody Map<String, Object> body) {
        Long orderId = body.get("orderId") != null ? ((Number) body.get("orderId")).longValue() : null;
        String signerName = str(body.get("signerName"));
        String signerRelation = body.get("signerRelation") != null ? str(body.get("signerRelation")) : "SELF";
        String idCardLast4 = str(body.get("idCardLast4"));
        String signatureImg = str(body.get("signatureImg"));
        String photoImg = str(body.get("photoImg"));
        Integer prescriptionCheck = body.get("prescriptionCheck") != null ? ((Number) body.get("prescriptionCheck")).intValue() : 0;
        String checkNotes = str(body.get("checkNotes"));

        if (orderId == null) return Map.of("success", false, "error", "缺少订单ID");
        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        if (o == null) return Map.of("success", false, "error", "订单不存在");
        if (!"ARRIVED".equals(o.getStatus()) && !"PICKED_UP".equals(o.getStatus())) {
            return Map.of("success", false, "error", "仅已到货订单可电子签收");
        }
        if (signerName == null || signerName.isBlank()) {
            return Map.of("success", false, "error", "签收人姓名不能为空");
        }
        // 幂等: 已存在签收单 → 返回已有单据
        if (receiptRepo.existsByOrderId(orderId)) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("success", true);
            out.put("message", "该订单已签收");
            out.put("receipt", receiptRepo.findByOrderId(orderId).orElse(null));
            return out;
        }
        if (!"SELF".equals(signerRelation) && (idCardLast4 == null || idCardLast4.isBlank())) {
            return Map.of("success", false, "error", "代取签收必须填写证件后4位");
        }
        SessionUser u = SessionUtils.currentUser();
        Long staffId = u != null && u.getUserId() != null ? u.getUserId() : 0L;
        String staffName = u != null && u.getRealName() != null ? u.getRealName() : (u != null ? u.getUsername() : "");

        PickupReceipt r = new PickupReceipt();
        r.setOrderId(orderId);
        r.setStoreId(o.getStoreId());
        r.setSignerName(signerName.trim());
        r.setSignerRelation(signerRelation);
        r.setIdCardLast4(idCardLast4 != null ? idCardLast4.trim() : null);
        r.setSignatureImg(signatureImg);
        r.setPhotoImg(photoImg);
        r.setVerifiedBy(staffId);
        r.setVerifiedByName(staffName);
        r.setPrescriptionCheck(prescriptionCheck != null ? prescriptionCheck : 0);
        r.setCheckNotes(checkNotes);
        receiptRepo.save(r);

        o.setStatus("PICKED_UP");
        o.setPickedUpAt(LocalDateTime.now());
        o.setPickedUpBy(signerName.trim());
        o.setPickupMethod("RECEIPT");
        orderRepo.save(o);

        int created = autoCreateFollowups(o);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", true);
        out.put("message", "电子签收成功"
                + (prescriptionCheck != null && prescriptionCheck == 2 ? "；验配需调整，可开维修单(ADJUST免费)" : "")
                + (created > 0 ? "；已生成 " + created + " 条回访任务" : ""));
        out.put("receiptId", r.getId());
        return out;
    }

    /** 签收单详情 (打印凭证) */
    @GetMapping("/receipt/{orderId}")
    public Map<String, Object> receiptDetail(@PathVariable Long orderId) {
        PickupReceipt r = receiptRepo.findByOrderId(orderId).orElse(null);
        if (r == null) return Map.of("success", false, "error", "该订单暂无签收单");
        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", true);
        out.put("data", r);
        if (o != null) {
            out.put("orderNo", o.getOrderNo());
            out.put("consumerName", o.getConsumerName());
            out.put("consumerPhone", o.getConsumerPhone());
            out.put("frameName", o.getFrameName());
            out.put("lensName", o.getLensName());
            out.put("pickedUpAt", o.getPickedUpAt());
        }
        return out;
    }

    /** 自动生成 7/30/90 天回访 (幂等) */
    private int autoCreateFollowups(SpectacleOrder o) {
        LocalDateTime base = o.getPickedUpAt() != null ? o.getPickedUpAt() : LocalDateTime.now();
        Long memberId = o.getMemberId();
        if (memberId == null && o.getConsumerPhone() != null && !o.getConsumerPhone().isBlank()) {
            memberId = memberRepo.findByStoreIdAndPhone(o.getStoreId(), o.getConsumerPhone())
                    .map(StoreMember::getId).orElse(null);
        }
        int created = 0;
        int[] days = {7, 30, 90};
        String[] types = {"7DAY", "30DAY", "90DAY"};
        for (int i = 0; i < types.length; i++) {
            if (followupRepo.existsByOrderIdAndFollowupType(o.getId(), types[i])) continue;
            StoreFollowup f = new StoreFollowup();
            f.setStoreId(o.getStoreId());
            f.setOrderId(o.getId());
            f.setMemberId(memberId);
            f.setCustomerName(o.getConsumerName());
            f.setCustomerPhone(o.getConsumerPhone());
            f.setFollowupType(types[i]);
            f.setScheduledAt(base.plusDays(days[i]));
            f.setStatus("PENDING");
            followupRepo.save(f);
            created++;
        }
        return created;
    }

    private String str(Object v) {
        if (v == null) return null;
        String s = v.toString().trim();
        return s.isEmpty() ? null : s;
    }
}
