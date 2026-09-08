package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.saas.service.NotificationService;
import org.springframework.stereotype.Controller;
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
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

/**
 * 取镜管理 Controller (PH1-20 增强)
 * 原: 列表 / 生成取镜码 / confirmPickup / cancel
 * 增: arrive 确认到货+通知 / notify 重发 / upload-sign 签名上传 / receipt 电子签收+验配 / overdue 逾期列表
 */
@Controller
@RequestMapping("/admin/store/pickup")
public class StorePickupController {

    private final SpectacleOrderRepository orderRepo;
    private final StoreRepository storeRepo;
    private final StoreFollowupRepository followupRepo;
    private final StoreMemberRepository memberRepo;
    private final PickupReceiptRepository receiptRepo;
    private final NotificationService notificationService;

    /** 签名图片目录, 可 -Dlenscabin.upload.dir 覆盖, 默认工作目录下 uploads */
    private static final String UPLOAD_DIR =
            System.getProperty("lenscabin.upload.dir", "./uploads");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    public StorePickupController(SpectacleOrderRepository orderRepo,
                                  StoreRepository storeRepo,
                                  StoreFollowupRepository followupRepo,
                                  StoreMemberRepository memberRepo,
                                  PickupReceiptRepository receiptRepo,
                                  NotificationService notificationService) {
        this.orderRepo = orderRepo;
        this.storeRepo = storeRepo;
        this.followupRepo = followupRepo;
        this.memberRepo = memberRepo;
        this.receiptRepo = receiptRepo;
        this.notificationService = notificationService;
    }

    @GetMapping
    public String list(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        List<SpectacleOrder> storeOrders = orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        // 待到货: 已支付/加工中/待履约 (可手工确认到货)
        List<SpectacleOrder> pendingArrival = storeOrders.stream()
                .filter(o -> "PAID".equals(o.getStatus()) || "PENDING_PROCESS".equals(o.getStatus())
                        || "PROCESSING".equals(o.getStatus()) || "PENDING_DELIVERY".equals(o.getStatus()))
                .toList();
        List<SpectacleOrder> arrivedOrders = storeOrders.stream()
                .filter(o -> "ARRIVED".equals(o.getStatus()))
                .toList();
        List<SpectacleOrder> historyOrders = storeOrders.stream()
                .filter(o -> "PICKED_UP".equals(o.getStatus()) || "CANCELLED".equals(o.getStatus()))
                .toList();
        // 逾期未取: ARRIVED 且到店超 7 天 (PH1-20 §1.4)
        LocalDateTime cutoff = LocalDateTime.now().minusDays(7);
        List<SpectacleOrder> overdueOrders = arrivedOrders.stream()
                .filter(o -> o.getArrivedAt() != null && o.getArrivedAt().isBefore(cutoff))
                .toList();
        // 已签收单据 (幂等, 页面展示"已签收")
        Map<Long, PickupReceipt> receiptMap = arrivedOrders.stream()
                .map(o -> receiptRepo.findByOrderId(o.getId()).orElse(null))
                .filter(r -> r != null)
                .collect(Collectors.toMap(PickupReceipt::getOrderId, r -> r, (a, b) -> a));
        model.addAttribute("pendingArrival", pendingArrival);
        model.addAttribute("arrivedOrders", arrivedOrders);
        model.addAttribute("historyOrders", historyOrders);
        model.addAttribute("overdueOrders", overdueOrders);
        model.addAttribute("receiptMap", receiptMap);
        model.addAttribute("pageTitle", "取镜管理");
        return "admin/store/pickup-list";
    }

    @PostMapping("/generateCode/{id}")
    public String generateCode(@PathVariable Long id, RedirectAttributes ra) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o != null) {
            String code = String.format("%06d", new Random().nextInt(1000000));
            o.setPickupCode(code);
            orderRepo.save(o);
            ra.addFlashAttribute("success", "取镜码已生成: " + code);
        }
        return "redirect:/admin/store/pickup";
    }

    @PostMapping("/confirmPickup")
    public String confirmPickup(@RequestParam Long orderId,
                                @RequestParam String pickupCode,
                                @RequestParam String pickedUpBy,
                                @RequestParam(required = false) String pickupMethod,
                                RedirectAttributes ra) {
        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        if (o == null) {
            ra.addFlashAttribute("error", "订单不存在");
            return "redirect:/admin/store/pickup";
        }
        if (o.getPickupCode() == null || !o.getPickupCode().equals(pickupCode)) {
            ra.addFlashAttribute("error", "取镜码不正确");
            return "redirect:/admin/store/pickup";
        }
        o.setStatus("PICKED_UP");
        o.setPickedUpAt(LocalDateTime.now());
        o.setPickedUpBy(pickedUpBy);
        o.setPickupMethod(pickupMethod != null ? pickupMethod : "CODE_SCAN");
        orderRepo.save(o);
        int created = autoCreateFollowups(o);
        ra.addFlashAttribute("success", "取镜确认成功！" + (created > 0 ? "已自动生成 " + created + " 条回访任务(7/30/90天)" : ""));
        return "redirect:/admin/store/pickup";
    }

    // ───────────────────────── PH1-20 增强 ─────────────────────────

    /** ① 确认到货 + 触发到货通知 (人工入口) */
    @PostMapping("/arrive/{id}")
    public String arrive(@PathVariable Long id, RedirectAttributes ra) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) {
            ra.addFlashAttribute("error", "订单不存在");
            return "redirect:/admin/store/pickup";
        }
        o.setStatus("ARRIVED");
        o.setArrivedAt(o.getArrivedAt() != null ? o.getArrivedAt() : LocalDateTime.now());
        o.setArriveNotifyAt(LocalDateTime.now());
        orderRepo.save(o);
        notifyPickupArrived(o);
        ra.addFlashAttribute("success", "已确认到货并发送到货通知");
        return "redirect:/admin/store/pickup";
    }

    /** ② 重发到货通知 */
    @PostMapping("/notify/{id}")
    public String resendNotify(@PathVariable Long id, RedirectAttributes ra) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) {
            ra.addFlashAttribute("error", "订单不存在");
            return "redirect:/admin/store/pickup";
        }
        if (!"ARRIVED".equals(o.getStatus())) {
            ra.addFlashAttribute("error", "仅已到货订单可发送到货通知");
            return "redirect:/admin/store/pickup";
        }
        o.setArriveNotifyAt(LocalDateTime.now());
        orderRepo.save(o);
        notifyPickupArrived(o);
        ra.addFlashAttribute("success", "到货通知已重发");
        return "redirect:/admin/store/pickup";
    }

    /** 到货通知 (PH1-21): 走 lc_notification + 模板 PICKUP_ARRIVED, 失败不阻断业务 */
    private void notifyPickupArrived(SpectacleOrder o) {
        try {
            notificationService.sendPickupArrived(o);
        } catch (Exception e) {
            // 忽略: 通知失败不影响取镜主流程
        }
    }

    /** ③ 手写签名图片上传 (base64 PNG), 返回图片路径, 前端再随 /receipt 提交 */
    @ResponseBody
    @PostMapping("/upload-sign")
    public Map<String, Object> uploadSign(@RequestBody Map<String, Object> body) {
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            String data = body.get("data") == null ? null : body.get("data").toString();
            if (data == null || !data.contains(",")) {
                out.put("success", false);
                out.put("error", "缺少签名图片数据");
                return out;
            }
            String base64 = data.substring(data.indexOf(',') + 1);
            byte[] png = Base64.getDecoder().decode(base64);
            Path dir = Paths.get(UPLOAD_DIR, "sign").toAbsolutePath();
            Files.createDirectories(dir);
            String name = "sign_" + LocalDateTime.now().format(TS) + ".png";
            Files.write(dir.resolve(name), png);
            out.put("success", true);
            out.put("path", "/uploads/sign/" + name);
        } catch (IllegalArgumentException e) {
            out.put("success", false);
            out.put("error", "图片数据格式不正确");
        } catch (IOException e) {
            out.put("success", false);
            out.put("error", "图片保存失败: " + e.getMessage());
        }
        return out;
    }

    /** ④ 提交电子签收单 (含验配确认), 事务内更新订单为 PICKED_UP + 自动生成回访 */
    @PostMapping("/receipt")
    public String submitReceipt(@RequestParam Long orderId,
                                @RequestParam String signerName,
                                @RequestParam(required = false, defaultValue = "SELF") String signerRelation,
                                @RequestParam(required = false) String idCardLast4,
                                @RequestParam(required = false) String signatureImg,
                                @RequestParam(required = false) String photoImg,
                                @RequestParam(required = false, defaultValue = "0") Integer prescriptionCheck,
                                @RequestParam(required = false) String checkNotes,
                                RedirectAttributes ra) {
        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        if (o == null) {
            ra.addFlashAttribute("error", "订单不存在");
            return "redirect:/admin/store/pickup";
        }
        if (!"ARRIVED".equals(o.getStatus()) && !"PICKED_UP".equals(o.getStatus())) {
            ra.addFlashAttribute("error", "仅已到货订单可电子签收");
            return "redirect:/admin/store/pickup";
        }
        if (signerName == null || signerName.isBlank()) {
            ra.addFlashAttribute("error", "签收人姓名不能为空");
            return "redirect:/admin/store/pickup";
        }
        // 幂等: 已存在签收单则提示
        if (receiptRepo.existsByOrderId(orderId)) {
            ra.addFlashAttribute("error", "该订单已签收，无需重复提交");
            return "redirect:/admin/store/pickup";
        }
        // 代取必填证件后4位
        if (!"SELF".equals(signerRelation) && (idCardLast4 == null || idCardLast4.isBlank())) {
            ra.addFlashAttribute("error", "代取签收必须填写证件后4位");
            return "redirect:/admin/store/pickup";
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

        // 同步订单: 已取镜 + 取镜人 + 时间
        o.setStatus("PICKED_UP");
        o.setPickedUpAt(LocalDateTime.now());
        o.setPickedUpBy(signerName.trim());
        o.setPickupMethod("RECEIPT");
        orderRepo.save(o);

        int created = autoCreateFollowups(o);
        String msg = "电子签收成功！";
        if (prescriptionCheck != null && prescriptionCheck == 2) {
            msg += "验配结果需调整，可到售后维修开单(ADJUST 免费)。";
        }
        if (created > 0) msg += "已自动生成 " + created + " 条回访任务(7/30/90天)。";
        ra.addFlashAttribute("success", msg);
        return "redirect:/admin/store/pickup";
    }

    /** ⑤ 查看签收单 (打印凭证用) */
    @ResponseBody
    @GetMapping("/receipt/{orderId}")
    public Map<String, Object> receiptDetail(@PathVariable Long orderId) {
        Map<String, Object> out = new LinkedHashMap<>();
        PickupReceipt r = receiptRepo.findByOrderId(orderId).orElse(null);
        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        if (r == null) {
            out.put("success", false);
            out.put("error", "该订单暂无签收单");
            return out;
        }
        out.put("success", true);
        out.put("receipt", r);
        if (o != null) {
            out.put("orderNo", o.getOrderNo());
            out.put("consumerName", o.getConsumerName());
            out.put("frameName", o.getFrameName());
            out.put("lensName", o.getLensName());
            out.put("pickedUpAt", o.getPickedUpAt());
        }
        return out;
    }

    /** ⑥ 逾期未取列表 (JSON, 供页面角标/统计) */
    @ResponseBody
    @GetMapping("/overdue")
    public List<Map<String, Object>> overdue() {
        Long storeId = SessionUtils.currentStoreId();
        LocalDateTime cutoff = LocalDateTime.now().minusDays(7);
        return orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId).stream()
                .filter(o -> "ARRIVED".equals(o.getStatus()) && o.getArrivedAt() != null && o.getArrivedAt().isBefore(cutoff))
                .map(o -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", o.getId());
                    m.put("orderNo", o.getOrderNo());
                    m.put("consumerName", o.getConsumerName());
                    m.put("consumerPhone", o.getConsumerPhone());
                    m.put("arrivedAt", o.getArrivedAt());
                    return m;
                })
                .toList();
    }

    @PostMapping("/cancel/{id}")
    public String cancel(@PathVariable Long id, RedirectAttributes ra) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o != null) {
            o.setStatus("CANCELLED");
            orderRepo.save(o);
        }
        ra.addFlashAttribute("success", "已取消");
        return "redirect:/admin/store/pickup";
    }

    /**
     * 取镜完成后自动生成 7/30/90 天回访任务(PH1-8)。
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
