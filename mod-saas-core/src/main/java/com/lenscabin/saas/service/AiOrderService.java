package com.lenscabin.saas.service;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class AiOrderService {

    private final MerchantProductRepository productRepo;
    private final LensProductRepository lensRepo;
    private final SpectacleOrderRepository orderRepo;
    private final PrescriptionRepository presRepo;
    private final StoreFrameInventoryRepository invRepo;
    private final GuideProfileRepository guideRepo;
    private final TryonRecordRepository tryonRepo;
    private final Map<Long, AiOrderSession> sessions = new HashMap<>();

    public AiOrderService(MerchantProductRepository productRepo,
                           LensProductRepository lensRepo,
                           SpectacleOrderRepository orderRepo,
                           PrescriptionRepository presRepo,
                           StoreFrameInventoryRepository invRepo,
                           GuideProfileRepository guideRepo,
                           TryonRecordRepository tryonRepo) {
        this.productRepo = productRepo;
        this.lensRepo = lensRepo;
        this.orderRepo = orderRepo;
        this.presRepo = presRepo;
        this.invRepo = invRepo;
        this.guideRepo = guideRepo;
        this.tryonRepo = tryonRepo;
    }

    public AiOrderSession startOrder(Long storeId, Long guideId, String input, Long factoryId) {
        AiOrderSession s = new AiOrderSession();
        s.storeId = storeId;
        s.guideId = guideId;
        s.step = "MATCH_PRODUCT";
        s.createdAt = LocalDateTime.now();
        List<com.lenscabin.common.entity.MerchantProduct> products = productRepo.findByFactoryIdAndStatus(factoryId, "ACTIVE");
        com.lenscabin.common.entity.MerchantProduct matched = null;
        for (com.lenscabin.common.entity.MerchantProduct f : products) {
            if (input.contains(f.getName())) { matched = f; break; }
        }
        if (matched != null) {
            s.frameId = matched.getId();
            s.frameName = matched.getName();
            s.framePrice = matched.getRetailPrice();
            s.step = "CONFIRM_PRODUCT";
            s.messages.add("\u2705 已匹配: " + matched.getName() + " \u00a5" + matched.getRetailPrice());
        } else {
            s.step = "SELECT_PRODUCT";
            s.messages.add("\u2753 未匹配，请从列表选择镜架");
        }
        sessions.put(guideId, s);
        return s;
    }

    public AiOrderSession startFromTryon(Long storeId, Long guideId, Long tryonRecordId) {
        AiOrderSession s = new AiOrderSession();
        s.storeId = storeId;
        s.guideId = guideId;
        s.tryonRecordId = tryonRecordId;
        s.createdAt = LocalDateTime.now();
        tryonRepo.findById(tryonRecordId).ifPresent(r -> {
            if (r.getFrameId() != null) {
                productRepo.findById(r.getFrameId()).ifPresent(f -> {
                    s.frameId = f.getId();
                    s.frameName = f.getName();
                    s.framePrice = f.getRetailPrice();
                    s.step = "CONFIRM_PRODUCT";
                    s.messages.add("\u2705 试戴转化: " + f.getName() + " \u00a5" + f.getRetailPrice());
                });
            }
        });
        if (s.step == null) { s.step = "SELECT_PRODUCT"; s.messages.add("请手动选择镜架"); }
        sessions.put(guideId, s);
        return s;
    }

    public AiOrderSession confirm(Long guideId, String input) {
        AiOrderSession s = sessions.get(guideId);
        if (s == null) { s = new AiOrderSession(); s.messages.add("会话已过期"); return s; }
        switch (s.step) {
            case "SELECT_PRODUCT": case "CONFIRM_PRODUCT":
                if (input.contains("确认") || input.contains("ok") || input.contains("OK")) {
                    s.step = "LENS_PARAMS";
                    s.messages.add("\u8bf7\u5f55\u5165\u914d\u955c\u53c2\u6570(SPH/CYL/AXIS/PD)\uff0c\u8bf4[\u8df3\u8fc7]\u53ef\u7565\u8fc7");
                } else { s.step = "SELECT_PRODUCT"; s.frameId = null; }
                break;
            case "LENS_PARAMS":
                s.step = "PRICE_CONFIRM";
                s.messages.add("验光处置单已录入。总价: \u00a5" + calcTotal(s) + "，确认？");
                break;
            case "PRICE_CONFIRM":
                if (input.contains("确认") || input.contains("好的")) {
                    s.step = "SUBMIT";
                    s.messages.add("\u8bf4[\u63d0\u4ea4]\u751f\u6210\u8ba2\u5355");
                }
                break;
            case "SUBMIT":
                if (input.contains("提交")) { s.step = "DONE"; s.messages.add("\u2705 订单已生成"); }
                break;
        }
        return s;
    }

    public SpectacleOrder submitOrder(Long guideId, Long storeId) {
        AiOrderSession s = sessions.get(guideId);
        if (s == null || !"DONE".equals(s.step)) return null;
        String orderNo = "LC" + DateTimeFormatter.ofPattern("yyyyMMddHHmmss").format(LocalDateTime.now())
                         + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
        SpectacleOrder o = new SpectacleOrder();
        o.setOrderNo(orderNo);
        o.setStoreId(storeId);
        o.setFrameId(s.frameId);
        o.setFrameName(s.frameName);
        o.setFramePrice(s.framePrice);
        o.setLensId(s.lensId);
        o.setLensName(s.lensName);
        o.setLensPrice(s.lensPrice);
        o.setProcessingFee(BigDecimal.ZERO);
        o.setTotalAmount(calcTotal(s));
        o.setActualPayAmount(calcTotal(s));
        o.setStatus("PENDING");
        o.setPaymentMethod("PENDING");
        o.setStaffId(guideId);
        o.setGuideId(guideId);
        o.setOrderSource(s.tryonRecordId != null ? "TRYON_CONVERT" : "WALK_IN");
        o.setChannelType("STORE");
        o.setTryonRecordId(s.tryonRecordId);
        o.setSubmittedAt(LocalDateTime.now());
        orderRepo.save(o);
        if (s.frameId != null) {
            invRepo.findByStoreIdAndFrameId(storeId, s.frameId).ifPresent(inv -> {
                inv.setQuantity(inv.getQuantity() - 1);
                invRepo.save(inv);
            });
        }
        sessions.remove(guideId);
        return o;
    }

    public AiOrderSession getSession(Long guideId) { return sessions.get(guideId); }

    private BigDecimal calcTotal(AiOrderSession s) {
        BigDecimal fp = s.framePrice != null ? s.framePrice : BigDecimal.ZERO;
        BigDecimal lp = s.lensPrice != null ? s.lensPrice : BigDecimal.ZERO;
        return fp.add(lp);
    }


    /**
     * 完整配镜参数解析(16参数)
     * 支持格式: SPH右-2.00 SPH左-1.75 CYL右-0.50 AXIS右180 PD62
     */
    private void parsePrescription(AiOrderSession s, String input) {
        String upper = input.toUpperCase();
        java.util.List<String> parsed = new java.util.ArrayList<>();

        BigDecimal sphR = extractDecimal(upper, "SPH\u53f3", "OD", "\u53f3\u773c");
        BigDecimal sphL = extractDecimal(upper, "SPH\u5de6", "OS", "\u5de6\u773c");
        if (sphR != null) { s.sphRight = sphR; parsed.add("SPH\u53f3=" + sphR); }
        if (sphL != null) { s.sphLeft = sphL; parsed.add("SPH\u5de6=" + sphL); }

        BigDecimal cylR = extractDecimal(upper, "CYL\u53f3", "\u6563\u5149\u53f3");
        BigDecimal cylL = extractDecimal(upper, "CYL\u5de6", "\u6563\u5149\u5de6");
        if (cylR != null) { s.cylRight = cylR; parsed.add("CYL\u53f3=" + cylR); }
        if (cylL != null) { s.cylLeft = cylL; parsed.add("CYL\u5de6=" + cylL); }

        Integer axisR = extractInt(upper, "AXIS\u53f3", "\u8f74\u4f4d\u53f3");
        Integer axisL = extractInt(upper, "AXIS\u5de6", "\u8f74\u4f4d\u5de6");
        if (axisR != null) { s.axisRight = clampAxis(axisR); parsed.add("AXIS\u53f3=" + s.axisRight); }
        if (axisL != null) { s.axisLeft = clampAxis(axisL); parsed.add("AXIS\u5de6=" + s.axisLeft); }

        Integer pd = extractInt(upper, "PD", "\u77b8\u8ddd");
        if (pd != null && pd > 20 && pd < 90) { s.pdTotal = pd; parsed.add("PD=" + pd); }

        Integer phR = extractInt(upper, "PH\u53f3");
        Integer phL = extractInt(upper, "PH\u5de6");
        if (phR != null) { s.phRight = phR; parsed.add("PH\u53f3=" + phR); }
        if (phL != null) { s.phLeft = phL; parsed.add("PH\u5de6=" + phL); }

        BigDecimal addR = extractDecimal(upper, "ADD\u53f3");
        BigDecimal addL = extractDecimal(upper, "ADD\u5de6");
        if (addR != null) { s.addRight = addR; parsed.add("ADD\u53f3=" + addR); }
        if (addL != null) { s.addLeft = addL; parsed.add("ADD\u5de6=" + addL); }

        if (parsed.isEmpty()) {
            s.messages.add("\u672a\u8bc6\u522b\u5230\u5904\u65b9\u53c2\u6570\uff0c\u8bf7\u6309\u683c\u5f0f\u8f93\u5165\uff1aSPH\u53f3-2.00 SPH\u5de6-1.75 CYL\u53f3-0.50 AXIS\u53f3180 PD62");
        } else {
            s.messages.add("\u5df2\u5f55\u5165: " + String.join(", ", parsed));
            validatePrescription(s);
        }
    }

    private BigDecimal extractDecimal(String input, String... keys) {
        for (String key : keys) {
            int idx = input.indexOf(key);
            if (idx >= 0) {
                String rest = input.substring(idx + key.length()).trim();
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("(-?\\d+\\.?\\d*)").matcher(rest);
                if (m.find()) { try { return new BigDecimal(m.group(1)); } catch (Exception e) {} }
            }
        }
        return null;
    }

    private Integer extractInt(String input, String... keys) {
        BigDecimal d = extractDecimal(input, keys);
        return d != null ? d.intValue() : null;
    }

    private Integer clampAxis(int axis) {
        while (axis < 0) axis += 180;
        while (axis > 180) axis -= 180;
        return axis;
    }

    private void validatePrescription(AiOrderSession s) {
        java.util.List<String> warnings = new java.util.ArrayList<>();
        if (s.sphRight != null && s.sphRight.abs().compareTo(new BigDecimal("20")) > 0)
            warnings.add("SPH\u53f3\u5f02\u5e38(\u8d85\u51fa-20~+20\u8303\u56f4)");
        if (s.sphLeft != null && s.sphLeft.abs().compareTo(new BigDecimal("20")) > 0)
            warnings.add("SPH\u5de6\u5f02\u5e38(\u8d85\u51fa-20~+20\u8303\u56f4)");
        if (s.cylRight != null && s.cylRight.abs().compareTo(new BigDecimal("6")) > 0)
            warnings.add("CYL\u53f3\u5f02\u5e38(\u8d85\u51fa-6~0\u8303\u56f4)");
        if (s.cylLeft != null && s.cylLeft.abs().compareTo(new BigDecimal("6")) > 0)
            warnings.add("CYL\u5de6\u5f02\u5e38(\u8d85\u51fa-6~0\u8303\u56f4)");
        if (!warnings.isEmpty()) s.messages.add("\u53c2\u6570\u5f02\u5e38: " + String.join("; ", warnings));
    }

    public static class AiOrderSession {
        public Long storeId, guideId, frameId, lensId, tryonRecordId;
        public String guideName, step, frameName, lensName;
        public BigDecimal framePrice, lensPrice;
        public LocalDateTime createdAt;
        public List<String> messages = new ArrayList<>();
        // 验光处置单参数(16参数)
        public BigDecimal sphRight, sphLeft;       // 球镜 SPH
        public BigDecimal cylRight, cylLeft;       // 柱镜 CYL
        public Integer axisRight, axisLeft;         // 轴位 AXIS
        public Integer pdTotal, pdRight, pdLeft;   // 瞳距 PD
        public Integer phRight, phLeft;             // 瞳高 PH
        public BigDecimal addRight, addLeft;       // 下加光 ADD
    }
}
