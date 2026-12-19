package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.NotificationService;
import com.lenscabin.saas.service.StoreCashDeskService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 取镜管理 Controller
 * <p>页面：/admin/store/pickup（接口驱动，数据与操作走 /admin/store/pickup/api/*）。
 * <p>JSON 接口由 StorePickupApiController 提供。
 */
@Controller
@RequestMapping("/admin/store/pickup")
public class StorePickupController {

    /** 尚未到店、可由店员确认到货的订单状态 */
    private static final Set<String> NOT_ARRIVED = Set.of(
            "PAID", "PENDING_PROCESS", "PROCESSING", "PENDING_DELIVERY", "SHIPPED");

    private final SpectacleOrderRepository orderRepo;
    private final StoreRepository storeRepo;
    private final StoreFollowupRepository followupRepo;
    private final StoreMemberRepository memberRepo;
    private final PickupReceiptRepository receiptRepo;
    private final NotificationService notificationService;
    /** 签收单 + 订单状态 + 回访任务需同一事务写入 */
    private final TransactionTemplate tx;

    /** 签名图片目录, 可 -Dlenscabin.upload.dir 覆盖, 默认工作目录下 uploads */
    private static final String UPLOAD_DIR =
            System.getProperty("lenscabin.upload.dir", "./uploads");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    public StorePickupController(SpectacleOrderRepository orderRepo,
                                  StoreRepository storeRepo,
                                  StoreFollowupRepository followupRepo,
                                  StoreMemberRepository memberRepo,
                                  PickupReceiptRepository receiptRepo,
                                  NotificationService notificationService,
                                  PlatformTransactionManager transactionManager) {
        this.orderRepo = orderRepo;
        this.storeRepo = storeRepo;
        this.followupRepo = followupRepo;
        this.memberRepo = memberRepo;
        this.receiptRepo = receiptRepo;
        this.notificationService = notificationService;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** 页面数据：待到货 / 待取镜 / 已取镜、已取消或未支付 / 逾期未取。未支付订单不进入取镜流程 */
    public void fillModel(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<Map<String, Object>> all = listJson(storeId);
        List<Map<String, Object>> pending = all.stream()
                .filter(o -> "PENDING_DELIVERY".equals(o.get("pickupStatus"))).toList();
        List<Map<String, Object>> arrived = all.stream()
                .filter(o -> "ARRIVED".equals(o.get("pickupStatus"))).toList();
        model.addAttribute("pendingArrival", pending);
        model.addAttribute("arrivedOrders", arrived);
        model.addAttribute("historyOrders", all.stream()
                .filter(o -> !"PENDING_DELIVERY".equals(o.get("pickupStatus")) && !"ARRIVED".equals(o.get("pickupStatus"))).toList());
        model.addAttribute("overdueOrders", arrived.stream()
                .filter(o -> o.get("overdueDays") != null && (int) o.get("overdueDays") >= 7).toList());
        model.addAttribute("boundStore", storeId != null);
        model.addAttribute("pageTitle", "取镜管理");
        if (storeId != null) {
            // 列表页标准块指标：口径为全量取镜单（不受页面搜索/分页签影响）
            long overdueCount = arrived.stream()
                    .filter(o -> o.get("overdueDays") != null && (int) o.get("overdueDays") >= 7).count();
            long historyCount = all.stream()
                    .filter(o -> !"PENDING_DELIVERY".equals(o.get("pickupStatus")) && !"ARRIVED".equals(o.get("pickupStatus"))).count();
            model.addAttribute("stats", ListStats.of(
                    ListStats.stat("待到货", pending.size(), "accent"),
                    ListStats.stat("待取镜", arrived.size(), "ok"),
                    ListStats.stat("逾期未取", overdueCount, "danger"),
                    ListStats.stat("已取镜 / 其他", historyCount)));
        }
    }

    /** 取镜管理页面：数据与操作走 /admin/store/pickup/api/*（旧的表单页与表单接口已删除） */
    @GetMapping
    public String list(Model model) {
        fillModel(model);
        return "admin/store/pickup";
    }

    // ───────────────────────── 业务方法（表单与 JSON 共用） ─────────────────────────

    /** 单笔操作结果 */
    public record Act(boolean ok, String message, String pickupCode) {}

    private Act doGenerateCode(Long storeId, Long id) {
        SpectacleOrder o = ownOrder(storeId, id);
        if (o == null) return new Act(false, "订单不存在或不属于当前门店", null);
        if (!NOT_ARRIVED.contains(nz(o.getStatus())) && !"ARRIVED".equals(o.getStatus())) {
            return new Act(false, "该订单当前状态为「" + orderStatusName(o.getStatus()) + "」，不能生成取镜码", null);
        }
        String code = String.format("%06d", new Random().nextInt(1000000));
        o.setPickupCode(code);
        orderRepo.save(o);
        return new Act(true, "取镜码已生成: " + code, code);
    }

    protected Act doConfirmPickup(Long storeId, Long orderId, String pickupCode, String pickedUpBy, String pickupMethod) {
        SpectacleOrder o = ownOrder(storeId, orderId);
        if (o == null) return new Act(false, "订单不存在或不属于当前门店", null);
        if (!"ARRIVED".equals(o.getStatus())) {
            return new Act(false, "订单尚未到店，不能确认取镜", null);
        }
        if (o.getPickupCode() == null || !o.getPickupCode().equals(pickupCode)) {
            return new Act(false, "取镜码不正确", null);
        }
        o.setStatus("PICKED_UP");
        o.setPickedUpAt(LocalDateTime.now());
        o.setPickedUpBy(pickedUpBy);
        o.setPickupMethod(pickupMethod != null ? pickupMethod : "CODE_SCAN");
        orderRepo.save(o);
        int created = autoCreateFollowups(o);
        return new Act(true, "取镜确认成功！" + followupMsg(created), null);
    }

    /** 确认到货 + 触发到货通知（人工入口） */
    protected Act doArrive(Long storeId, Long id) {
        SpectacleOrder o = ownOrder(storeId, id);
        if (o == null) return new Act(false, "订单不存在或不属于当前门店", null);
        if (!NOT_ARRIVED.contains(nz(o.getStatus()))) {
            return new Act(false, "订单当前状态为「" + orderStatusName(o.getStatus()) + "」，无需确认到货", null);
        }
        o.setStatus("ARRIVED");
        o.setArrivedAt(LocalDateTime.now());
        o.setArriveNotifyAt(LocalDateTime.now());
        orderRepo.save(o);
        notifyPickupArrived(o);
        return new Act(true, "已确认到货并发送到货通知", null);
    }

    /** 重发到货通知 */
    protected Act doNotify(Long storeId, Long id) {
        SpectacleOrder o = ownOrder(storeId, id);
        if (o == null) return new Act(false, "订单不存在或不属于当前门店", null);
        if (!"ARRIVED".equals(o.getStatus())) {
            return new Act(false, "仅已到货订单可发送到货通知", null);
        }
        if (o.getPickupCode() == null) {
            return new Act(false, "该订单还没有取镜码，请先生成取镜码", null);
        }
        o.setArriveNotifyAt(LocalDateTime.now());
        orderRepo.save(o);
        notifyPickupArrived(o);
        return new Act(true, "到货通知已重发", null);
    }

    /** 取消订单（已取镜的不能取消） */
    protected Act doCancel(Long storeId, Long id) {
        SpectacleOrder o = ownOrder(storeId, id);
        if (o == null) return new Act(false, "订单不存在或不属于当前门店", null);
        if ("PICKED_UP".equals(o.getStatus()) || "COMPLETED".equals(o.getStatus())) {
            return new Act(false, "该订单已取镜，不能取消；如需退款请走退款流程", null);
        }
        if ("CANCELLED".equals(o.getStatus())) {
            return new Act(false, "该订单已是取消状态", null);
        }
        o.setStatus("CANCELLED");
        orderRepo.save(o);
        return new Act(true, "订单已取消", null);
    }

    /** 保存签收单、把订单置为已取镜、生成回访任务，三步在同一事务内完成 */
    protected Act doReceipt(Long storeId, Long orderId, String signerName, String signerRelation,
                            String idCardLast4, String signatureImg, Integer prescriptionCheck, String checkNotes) {
        return tx.execute(status -> receiptInTx(storeId, orderId, signerName, signerRelation,
                idCardLast4, signatureImg, prescriptionCheck, checkNotes));
    }

    private Act receiptInTx(Long storeId, Long orderId, String signerName, String signerRelation,
                            String idCardLast4, String signatureImg, Integer prescriptionCheck, String checkNotes) {
        SpectacleOrder o = ownOrder(storeId, orderId);
        if (o == null) return new Act(false, "订单不存在或不属于当前门店", null);
        if (!"ARRIVED".equals(o.getStatus())) {
            return new Act(false, "仅已到货订单可电子签收", null);
        }
        if (receiptRepo.existsByOrderId(orderId)) {
            return new Act(false, "该订单已签收，无需重复提交", null);
        }
        if (signerName == null || signerName.isBlank()) {
            return new Act(false, "签收人姓名不能为空", null);
        }
        if (signatureImg == null || signatureImg.isBlank()) {
            return new Act(false, "缺少手写签名", null);
        }
        String relation = signerRelation == null || signerRelation.isBlank() ? "SELF" : signerRelation;
        // 代取必填证件后4位
        if (!"SELF".equals(relation) && (idCardLast4 == null || !idCardLast4.matches("\\d{4}"))) {
            return new Act(false, "代取签收必须填写证件后4位", null);
        }
        int check = prescriptionCheck != null ? prescriptionCheck : 0;
        if (check == 2 && (checkNotes == null || checkNotes.isBlank())) {
            return new Act(false, "验配结果选择「需调整」时请填写备注说明", null);
        }
        SessionUser u = SessionUtils.currentUser();

        PickupReceipt r = new PickupReceipt();
        r.setOrderId(orderId);
        r.setStoreId(o.getStoreId());
        r.setSignerName(signerName.trim());
        r.setSignerRelation(relation);
        r.setIdCardLast4("SELF".equals(relation) ? null : idCardLast4.trim());
        r.setSignatureImg(signatureImg);
        r.setVerifiedBy(u != null && u.getUserId() != null ? u.getUserId() : 0L);
        r.setVerifiedByName(StoreCashDeskService.staffName(u));
        r.setPrescriptionCheck(check);
        r.setCheckNotes(checkNotes != null && !checkNotes.isBlank() ? checkNotes.trim() : null);
        receiptRepo.save(r);

        o.setStatus("PICKED_UP");
        o.setPickedUpAt(LocalDateTime.now());
        o.setPickedUpBy(signerName.trim());
        o.setPickupMethod("RECEIPT");
        orderRepo.save(o);

        int created = autoCreateFollowups(o);
        String msg = "电子签收成功！" + (check == 2 ? "验配结果需调整，可到售后维修开单(ADJUST 免费)。" : "") + followupMsg(created);
        return new Act(true, msg, null);
    }

    /** 写入签名图片，返回可访问路径 */
    private String saveSign(byte[] png) throws IOException {
        Path dir = Paths.get(UPLOAD_DIR, "sign").toAbsolutePath();
        Files.createDirectories(dir);
        String name = "sign_" + LocalDateTime.now().format(TS) + ".png";
        Files.write(dir.resolve(name), png);
        return "/uploads/sign/" + name;
    }

    /** 本店全部订单的取镜视图：pickupStatus 由订单状态归一，overdueDays 为到店后天数 */
    private List<Map<String, Object>> listJson(Long storeId) {
        Map<Long, PickupReceipt> receipts = receiptRepo.findByStoreIdOrderByCreatedAtDesc(storeId).stream()
                .collect(Collectors.toMap(PickupReceipt::getOrderId, r -> r, (a, b) -> a));
        LocalDateTime cutoff = LocalDateTime.now().minusDays(7);
        List<Map<String, Object>> out = new ArrayList<>();
        for (SpectacleOrder o : orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId)) {
            String ps = pickupStatusOf(o.getStatus());
            Integer days = daysSince(o.getArrivedAt());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", o.getId());
            m.put("orderNo", o.getOrderNo());
            m.put("consumerName", o.getConsumerName());
            m.put("consumerPhone", o.getConsumerPhone());
            m.put("frameName", o.getFrameName());
            m.put("lensName", o.getLensName());
            m.put("totalAmount", o.getTotalAmount());
            m.put("status", ps);
            m.put("pickupStatus", ps);
            m.put("orderStatus", nz(o.getStatus()));
            m.put("orderStatusName", orderStatusName(o.getStatus()));
            m.put("pickupCode", o.getPickupCode());
            m.put("arrivedAt", fmtMinute(o.getArrivedAt()));
            m.put("pickedUpAt", fmtMinute(o.getPickedUpAt()));
            m.put("pickedUpBy", o.getPickedUpBy());
            m.put("pickupMethod", o.getPickupMethod());
            m.put("overdueDays", "ARRIVED".equals(ps) ? days : null);
            m.put("overdue", "ARRIVED".equals(ps) && o.getArrivedAt() != null && o.getArrivedAt().isBefore(cutoff));
            PickupReceipt r = receipts.get(o.getId());
            m.put("receipt", r != null ? Map.of("id", r.getId(), "signerName", nz(r.getSignerName()),
                    "verifiedByName", nz(r.getVerifiedByName()), "createdAt", fmt(r.getCreatedAt())) : null);
            out.add(m);
        }
        return out;
    }

    /** 订单状态 → 取镜环节 */
    static String pickupStatusOf(String status) {
        if (status == null) return "PENDING_DELIVERY";
        return switch (status) {
            case "ARRIVED" -> "ARRIVED";
            case "PICKED_UP", "COMPLETED" -> "PICKED_UP";
            case "CANCELLED", "REFUNDED", "REFUNDING" -> "CANCELLED";
            case "PENDING" -> "UNPAID";
            default -> "PENDING_DELIVERY";
        };
    }

    static String orderStatusName(String status) {
        if (status == null) return "—";
        return switch (status) {
            case "PENDING" -> "待支付";
            case "PAID" -> "已支付";
            case "PENDING_PROCESS" -> "待加工";
            case "PROCESSING" -> "加工中";
            case "PENDING_DELIVERY" -> "待发货";
            case "SHIPPED" -> "已发货";
            case "ARRIVED" -> "已到店";
            case "PICKED_UP" -> "已取镜";
            case "COMPLETED" -> "已完成";
            case "CANCELLED" -> "已取消";
            case "REFUNDING" -> "退款中";
            case "REFUNDED" -> "已退款";
            default -> status;
        };
    }

    static String pickupStatusName(String ps) {
        if (ps == null) return "—";
        return switch (ps) {
            case "ARRIVED" -> "待取镜";
            case "PICKED_UP" -> "已取镜";
            case "CANCELLED" -> "已取消";
            case "UNPAID" -> "未支付";
            default -> "待到货";
        };
    }

    static Integer daysSince(LocalDateTime t) {
        return t == null ? null : (int) java.time.Duration.between(t, LocalDateTime.now()).toDays();
    }

    /** 页面上手机号中间四位打码，完整号码不随列表下发 */
    static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) return phone;
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    static String fmt(LocalDateTime t) {
        return t == null ? null : t.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    static String fmtMinute(LocalDateTime t) {
        return t == null ? null : t.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    static String nz(String s) {
        return s != null ? s : "";
    }

    static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        return body.get(key).toString();
    }

    static Long toLong(Object v) {
        if (v == null) return null;
        try {
            return Long.valueOf(v.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static Integer toInt(Object v) {
        Long l = toLong(v);
        return l != null ? l.intValue() : null;
    }

    private SpectacleOrder ownOrder(Long storeId, Long id) {
        if (storeId == null || id == null) return null;
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        return o != null && storeId.equals(o.getStoreId()) ? o : null;
    }

    /** 到货通知 (PH1-21): 走 lc_notification + 模板 PICKUP_ARRIVED, 失败不阻断业务 */
    private void notifyPickupArrived(SpectacleOrder o) {
        try {
            notificationService.sendPickupArrived(o);
        } catch (Exception e) {
            // 忽略: 通知失败不影响取镜主流程
        }
    }

    private static String followupMsg(int created) {
        return created > 0 ? "已自动生成 " + created + " 条回访任务(7/30/90天)。" : "";
    }

    /**
     * 取镜完成后自动生成 7/30 天回访任务。
     * 幂等: 同一订单同一类型只生成一次(重复确认取镜不会重复建任务)。
     * memberId 为空时按手机号匹配会员兜底。
     */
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
}
