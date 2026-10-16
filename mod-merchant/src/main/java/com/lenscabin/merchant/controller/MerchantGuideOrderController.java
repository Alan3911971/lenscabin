package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.GuideProfile;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.entity.LensProduct;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.PrescriptionPackage;
import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.entity.FirstOrderDiscount;
import com.lenscabin.common.repository.FirstOrderDiscountRepository;
import com.lenscabin.common.repository.GuideProfileRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.LensProductRepository;
import com.lenscabin.common.repository.PrescriptionPackageRepository;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** 门店后台 — 导购订单 */
@Controller
@RequestMapping("/merchant/guide-orders")
public class MerchantGuideOrderController {

    private final SpectacleOrderRepository orderRepo;
    private final GuideProfileRepository guideRepo;
    private final StoreStaffRepository staffRepo;
    private final StoreMemberRepository memberRepo;
    private final MerchantProductRepository frameRepo;
    private final LensProductRepository lensRepo;
    private final PrescriptionPackageRepository packageRepo;
    private final CouponRepository couponRepo;
    private final OrderRepository siteOrderRepo;
    private final OrderItemRepository siteOrderItemRepo;
    private final FirstOrderDiscountRepository firstOrderRepo;
    private final ObjectMapper objectMapper;

    public MerchantGuideOrderController(SpectacleOrderRepository orderRepo,
                                        GuideProfileRepository guideRepo,
                                        StoreStaffRepository staffRepo,
                                        StoreMemberRepository memberRepo,
                                        MerchantProductRepository frameRepo,
                                        LensProductRepository lensRepo,
                                        PrescriptionPackageRepository packageRepo,
                                        CouponRepository couponRepo,
                                        OrderRepository siteOrderRepo,
                                        OrderItemRepository siteOrderItemRepo,
                                        FirstOrderDiscountRepository firstOrderRepo,
                                        ObjectMapper objectMapper) {
        this.orderRepo = orderRepo;
        this.guideRepo = guideRepo;
        this.staffRepo = staffRepo;
        this.memberRepo = memberRepo;
        this.frameRepo = frameRepo;
        this.lensRepo = lensRepo;
        this.packageRepo = packageRepo;
        this.couponRepo = couponRepo;
        this.siteOrderRepo = siteOrderRepo;
        this.siteOrderItemRepo = siteOrderItemRepo;
        this.firstOrderRepo = firstOrderRepo;
        this.objectMapper = objectMapper;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) Long guideId, Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<SpectacleOrder> orders = guideId != null
                ? orderRepo.findByGuideIdOrderByCreatedAtDesc(guideId)
                : orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("orders", orders);
        List<GuideProfile> guides = guideRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("guides", guides);
        Map<Long, String> guideNames = new HashMap<>();
        for (GuideProfile g : guides) {
            if (g.getStaffId() != null) {
                staffRepo.findById(g.getStaffId()).ifPresent(st -> guideNames.put(g.getId(), st.getRealName()));
            }
        }
        model.addAttribute("guideNames", guideNames);
        // 查询会员列表，用于开单时选择
        List<StoreMember> members = memberRepo.findByStoreId(storeId);
        members.sort((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()));
        model.addAttribute("members", members);
        // 查询配镜套餐列表，用于开单时选择
        List<PrescriptionPackage> packages = packageRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("packages", packages);
        // 查询优惠券列表，用于开单时选择
        List<Coupon> coupons = couponRepo.findByStoreIdAndStatus(storeId, "ACTIVE");
        model.addAttribute("coupons", coupons);
        // 将会员数据转换为JSON，供JavaScript使用
        try {
            List<Map<String, Object>> membersJson = new ArrayList<>();
            for (StoreMember m : members) {
                Map<String, Object> map = new HashMap<>();
                map.put("id", m.getId());
                map.put("name", m.getName());
                map.put("phone", m.getPhone());
                membersJson.add(map);
            }
            model.addAttribute("membersJson", objectMapper.writeValueAsString(membersJson));
        } catch (Exception e) {
            model.addAttribute("membersJson", "[]");
        }
        // 将套餐数据转换为JSON，供JavaScript使用
        try {
            List<Map<String, Object>> packagesJson = new ArrayList<>();
            for (PrescriptionPackage p : packages) {
                Map<String, Object> map = new HashMap<>();
                map.put("id", p.getId());
                map.put("name", p.getPackageName());
                map.put("price", p.getPrice());
                map.put("productIds", p.getProductIds());
                packagesJson.add(map);
            }
            model.addAttribute("packagesJson", objectMapper.writeValueAsString(packagesJson));
        } catch (Exception e) {
            model.addAttribute("packagesJson", "[]");
        }
        model.addAttribute("currentGuideId", guideId);
        // 获取当前用户角色和当前员工信息
        String currentRole = MerchantSessionUtils.currentRole();
        model.addAttribute("currentRole", currentRole);
        Long currentUserId = MerchantSessionUtils.currentUserId();
        model.addAttribute("currentUserId", currentUserId);
        String currentUsername = MerchantSessionUtils.currentUsername();
        model.addAttribute("currentUsername", currentUsername);
        // 查找当前员工对应的导购ID
        Long currentGuideIdByUser = null;
        for (GuideProfile g : guides) {
            if (g.getStaffId() != null && g.getStaffId().equals(currentUserId)) {
                currentGuideIdByUser = g.getId();
                break;
            }
        }
        model.addAttribute("currentGuideIdByUser", currentGuideIdByUser);
        model.addAttribute("pageTitle", "导购订单");
        return "guide-orders";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long guideId,
                       @RequestParam String consumerName,
                       @RequestParam String consumerPhone,
                       @RequestParam(required = false) String frameName,
                       @RequestParam(required = false) BigDecimal framePrice,
                       @RequestParam(required = false) String lensName,
                       @RequestParam(required = false) BigDecimal lensPrice,
                       @RequestParam(required = false) BigDecimal processingFee,
                       @RequestParam(required = false) BigDecimal discount,
                       @RequestParam(required = false) String itemsJson,
                       @RequestParam(required = false) String paymentMethod,
                       @RequestParam(required = false) String leftDegree,
                       @RequestParam(required = false) String rightDegree,
                       @RequestParam(required = false) String leftAstigmatism,
                       @RequestParam(required = false) String rightAstigmatism,
                       @RequestParam(required = false) String orderDate,
                       @RequestParam(required = false) String lensSpecs,
                       @RequestParam(required = false) String lensBrand,
                       @RequestParam(required = false) String shippingAddress,
                       @RequestParam(required = false) String shippingAddressPickup,
                       @RequestParam(required = false) String pickupMethod,
                       @RequestParam(required = false) String applyFirstOrder,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        SpectacleOrder o = new SpectacleOrder();
        o.setStoreId(storeId);
        o.setGuideId(guideId);
        o.setStaffId(MerchantSessionUtils.currentUserId());
        o.setStaffName(MerchantSessionUtils.currentUsername());
        o.setOrderNo(genOrderNo());
        o.setConsumerName(consumerName);
        o.setConsumerPhone(consumerPhone);
        o.setOrderSource("GUIDE");
        o.setChannelType("STORE");
        o.setFrameName(frameName);
        o.setFramePrice(framePrice != null ? framePrice : BigDecimal.ZERO);
        o.setLensName(lensName);
        o.setLensPrice(lensPrice != null ? lensPrice : BigDecimal.ZERO);
        o.setProcessingFee(processingFee != null ? processingFee : BigDecimal.ZERO);
        o.setLensSpecs(lensSpecs);
        o.setLensBrand(lensBrand);
        // 取镜方式为代发货时，使用代发货地址
        if ("AGENT_DELIVERY".equals(pickupMethod) && shippingAddressPickup != null && !shippingAddressPickup.isEmpty()) {
            o.setShippingAddress(shippingAddressPickup);
        } else {
            o.setShippingAddress(shippingAddress);
        }
        o.setPickupMethod(pickupMethod != null ? pickupMethod : "STORE_PICKUP");
        // 开单日期
        if (orderDate != null && !orderDate.isEmpty()) {
            try {
                o.setOrderDate(LocalDateTime.parse(orderDate + "T00:00:00"));
            } catch (Exception e) {
                o.setOrderDate(LocalDateTime.now());
            }
        } else {
            o.setOrderDate(LocalDateTime.now());
        }
        // 计算总金额（从商品列表计算）
        BigDecimal goodsTotal = BigDecimal.ZERO;
        BigDecimal actualGoodsTotal = BigDecimal.ZERO;
        // 整体折扣（百分比形式，100=不打折）
        BigDecimal globalDiscountRate = discount != null ? discount : BigDecimal.valueOf(100);
        if (globalDiscountRate.compareTo(BigDecimal.ZERO) < 0) globalDiscountRate = BigDecimal.ZERO;
        if (globalDiscountRate.compareTo(BigDecimal.valueOf(100)) > 0) globalDiscountRate = BigDecimal.valueOf(100);
        if (itemsJson != null && !itemsJson.isEmpty()) {
            try {
                List<Map<String, Object>> items = objectMapper.readValue(itemsJson, new TypeReference<List<Map<String, Object>>>() {});
                for (Map<String, Object> item : items) {
                    BigDecimal price = item.get("price") != null ? new BigDecimal(item.get("price").toString()) : BigDecimal.ZERO;
                    int qty = item.get("qty") != null ? Integer.parseInt(item.get("qty").toString()) : 1;
                    BigDecimal itemTotal = price.multiply(BigDecimal.valueOf(qty));
                    goodsTotal = goodsTotal.add(itemTotal);
                    // 商品折扣（百分比形式，默认100）
                    BigDecimal itemDiscount = item.get("discount") != null ? new BigDecimal(item.get("discount").toString()) : BigDecimal.valueOf(100);
                    boolean notDiscountable = item.get("notDiscountable") != null && Boolean.parseBoolean(item.get("notDiscountable").toString());
                    if (notDiscountable) {
                        // 限制打折的商品，不使用整体折扣，只使用商品自己的折扣（固定为100）
                        actualGoodsTotal = actualGoodsTotal.add(itemTotal.multiply(itemDiscount).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP));
                    } else {
                        // 参与打折的商品，使用商品折扣 × 整体折扣
                        BigDecimal finalDiscount = itemDiscount.multiply(globalDiscountRate).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
                        actualGoodsTotal = actualGoodsTotal.add(itemTotal.multiply(finalDiscount).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP));
                    }
                }
            } catch (Exception e) {
                // 解析失败，使用默认值
            }
        }
        // 如果商品列表为空，使用镜框和镜片价格
        if (goodsTotal.compareTo(BigDecimal.ZERO) == 0) {
            goodsTotal = o.getFramePrice().add(o.getLensPrice());
            actualGoodsTotal = goodsTotal.multiply(globalDiscountRate).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
        }
        BigDecimal total = goodsTotal.add(o.getProcessingFee());
        o.setTotalAmount(total);
        // 折扣和实收金额
        o.setDiscountRate(globalDiscountRate);
        BigDecimal actualAmount = actualGoodsTotal.add(o.getProcessingFee());

        // ---- 新用户首单优惠（营销中心「首单优惠」配置）----
        // 后台手动下单默认应用；操作员可在开单表单取消勾选（applyFirstOrder=0）来手动取消打折
        // 只作用于实收金额（actualAmount），totalAmount 保留原价便于对账
        BigDecimal firstOrderDiscountAmount = BigDecimal.ZERO;
        // 只有显式传 1/true 才打折：表单 checkbox 未勾选时不会提交该参数，此时视为操作员手动取消打折
        boolean applyFO = "1".equals(applyFirstOrder) || "true".equalsIgnoreCase(applyFirstOrder);
        if (applyFO) {
            try {
                FirstOrderDiscount foCfg = firstOrderRepo.findFirstByStoreId(storeId != null ? storeId : 1L).orElse(null);
                boolean foActive = foCfg != null && foCfg.getEnabled() != null && foCfg.getEnabled() == 1
                        && (foCfg.getEndTime() == null || LocalDateTime.now().isBefore(foCfg.getEndTime()));
                if (foActive && actualAmount.compareTo(BigDecimal.ZERO) > 0
                        && consumerPhone != null && !consumerPhone.trim().isEmpty()) {
                    long paidCount = siteOrderRepo.countByPhoneAndStatusIn(consumerPhone.trim(),
                            java.util.List.of("PAID", "SHIPPED", "DELIVERED", "COMPLETED"));
                    if (paidCount == 0) {
                        BigDecimal rate = foCfg.getDiscountRate() != null ? foCfg.getDiscountRate() : new BigDecimal("0.80");
                        BigDecimal payAmount = actualAmount.multiply(rate).setScale(2, java.math.RoundingMode.HALF_UP);
                        firstOrderDiscountAmount = actualAmount.subtract(payAmount);
                        actualAmount = payAmount;
                        System.out.println("[GuideOrder] 首单优惠生效 phone=" + consumerPhone
                                + " 立减=" + firstOrderDiscountAmount + " 实收=" + actualAmount);
                    }
                }
            } catch (Exception foe) {
                // 折扣计算失败绝不阻断开单，回退原价
                System.out.println("[GuideOrder] 首单优惠计算失败，按原价开单: " + foe.getMessage());
            }
        }
        o.setFirstOrderDiscount(firstOrderDiscountAmount);
        o.setActualAmount(actualAmount);
        // 度数信息保存到备注
        StringBuilder notes = new StringBuilder();
        if (leftDegree != null && !leftDegree.isEmpty()) notes.append("左眼:").append(leftDegree).append("度 ");
        if (rightDegree != null && !rightDegree.isEmpty()) notes.append("右眼:").append(rightDegree).append("度 ");
        if (leftAstigmatism != null && !leftAstigmatism.isEmpty()) notes.append("左散光:").append(leftAstigmatism).append(" ");
        if (rightAstigmatism != null && !rightAstigmatism.isEmpty()) notes.append("右散光:").append(rightAstigmatism).append(" ");
        if (firstOrderDiscountAmount.compareTo(BigDecimal.ZERO) > 0) notes.append("[新客户首单优惠]立减").append(firstOrderDiscountAmount).append("元 ");
        if (notes.length() > 0) o.setNotes(notes.toString());
        // 如果选择了支付方式，标记为已支付
        if (paymentMethod != null && !paymentMethod.isEmpty()) {
            o.setStatus("PAID");
            o.setActualPayAmount(actualAmount);
            o.setPaymentMethod(paymentMethod);
            o.setPayTime(LocalDateTime.now());
        } else {
            o.setStatus("PENDING");
        }
        orderRepo.save(o);

        // 同步创建前台订单(lc_order)，使线下订单显示在顾客"我的订单"中，类型标记为线下
        try {
            Order siteOrder = new Order();
            siteOrder.setOrderNo(o.getOrderNo());
            siteOrder.setSiteId(storeId != null ? storeId : 1L);
            siteOrder.setUserId(0L);
            siteOrder.setPhone(consumerPhone);
            siteOrder.setTotalAmount(o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO);
            siteOrder.setStatus(o.getStatus());
            siteOrder.setShippingAddress(o.getShippingAddress());
            siteOrder.setFulfillmentType("offline");
            siteOrder.setProcessingStatus(o.getProcessingStatus() != null ? o.getProcessingStatus() : "PENDING");
            siteOrder.setPayTime(o.getPayTime());
            siteOrder.setCreatedAt(o.getCreatedAt() != null ? o.getCreatedAt() : LocalDateTime.now());
            siteOrder.setUpdatedAt(LocalDateTime.now());
            // 验光信息
            if (o.getRightSph() != null) siteOrder.setRSph(o.getRightSph().toString());
            if (o.getRightCyl() != null) siteOrder.setRCyl(o.getRightCyl().toString());
            if (o.getRightAxis() != null) siteOrder.setRAxis(o.getRightAxis().toString());
            if (o.getLeftSph() != null) siteOrder.setLSph(o.getLeftSph().toString());
            if (o.getLeftCyl() != null) siteOrder.setLCyl(o.getLeftCyl().toString());
            if (o.getLeftAxis() != null) siteOrder.setLAxis(o.getLeftAxis().toString());
            if (o.getLeftPd() != null) siteOrder.setPd(o.getLeftPd().toString());
            Order savedSiteOrder = siteOrderRepo.save(siteOrder);

            // 同步订单明细
            if (itemsJson != null && !itemsJson.isEmpty()) {
                try {
                    List<Map<String, Object>> items = objectMapper.readValue(itemsJson, new TypeReference<List<Map<String, Object>>>() {});
                    for (Map<String, Object> item : items) {
                        OrderItem oi = new OrderItem();
                        oi.setOrderId(savedSiteOrder.getId());
                        oi.setItemType("FRAME");
                        if (item.get("id") != null) oi.setFrameId(Long.valueOf(item.get("id").toString()));
                        oi.setFrameName(item.get("name") != null ? item.get("name").toString() : "眼镜");
                        oi.setFrameImage(item.get("image") != null ? item.get("image").toString() : null);
                        int qty = item.get("qty") != null ? Integer.parseInt(item.get("qty").toString()) : 1;
                        oi.setQuantity(qty);
                        BigDecimal price = item.get("price") != null ? new BigDecimal(item.get("price").toString()) : BigDecimal.ZERO;
                        oi.setPrice(price);
                        oi.setSubtotal(price.multiply(BigDecimal.valueOf(qty)));
                        siteOrderItemRepo.save(oi);
                    }
                } catch (Exception ie) {
                    System.out.println("[GuideOrder] 明细同步失败: " + ie.getMessage());
                }
            } else if (o.getFrameName() != null && !o.getFrameName().isEmpty()) {
                // 没有itemsJson时，用frameName创建一条明细
                OrderItem oi = new OrderItem();
                oi.setOrderId(savedSiteOrder.getId());
                oi.setItemType("FRAME");
                oi.setFrameName(o.getFrameName());
                oi.setQuantity(1);
                oi.setPrice(o.getFramePrice() != null ? o.getFramePrice() : BigDecimal.ZERO);
                oi.setSubtotal(o.getFramePrice() != null ? o.getFramePrice() : BigDecimal.ZERO);
                siteOrderItemRepo.save(oi);
            }
            System.out.println("[GuideOrder] 同步创建前台订单成功: " + o.getOrderNo());
        } catch (Exception soe) {
            System.out.println("[GuideOrder] 同步创建前台订单失败: " + soe.getMessage());
            soe.printStackTrace();
        }

        if ("PAID".equals(o.getStatus())) {
            ra.addFlashAttribute("success", "导购订单已创建并收费成功：" + o.getOrderNo() + "，实收金额：¥" + actualAmount);
            ra.addFlashAttribute("printOrderId", o.getId());
        } else {
            ra.addFlashAttribute("success", "导购订单已创建：" + o.getOrderNo() + "，待收费");
        }
        return "redirect:/merchant/guide-orders";
    }

    @GetMapping("/search-member")
    @ResponseBody
    public Map<String, Object> searchMember(@RequestParam String phone) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long storeId = MerchantSessionUtils.currentStoreId();
            List<StoreMember> members = memberRepo.findByStoreId(storeId);
            StoreMember found = null;
            for (StoreMember m : members) {
                if (phone.equals(m.getPhone())) {
                    found = m;
                    break;
                }
            }
            if (found != null) {
                result.put("success", true);
                Map<String, Object> memberData = new HashMap<>();
                memberData.put("id", found.getId());
                memberData.put("name", found.getName());
                memberData.put("phone", found.getPhone());
                memberData.put("shippingAddress", found.getShippingAddress());
                memberData.put("gender", found.getGender());
                memberData.put("memberLevel", found.getMemberLevel());
                memberData.put("points", found.getPoints());
                result.put("member", memberData);
                // 查询会员历史订单
                List<SpectacleOrder> memberOrders = orderRepo.findByStoreIdAndConsumerPhoneOrderByCreatedAtDesc(storeId, phone);
                List<Map<String, Object>> ordersData = new ArrayList<>();
                BigDecimal totalAmount = BigDecimal.ZERO;
                for (SpectacleOrder o : memberOrders) {
                    Map<String, Object> orderMap = new HashMap<>();
                    orderMap.put("orderNo", o.getOrderNo());
                    orderMap.put("frameName", o.getFrameName());
                    orderMap.put("lensName", o.getLensName());
                    orderMap.put("totalAmount", o.getTotalAmount());
                    orderMap.put("status", o.getStatus());
                    orderMap.put("createdAt", o.getCreatedAt() != null ? o.getCreatedAt().toString() : "");
                    ordersData.add(orderMap);
                    if (o.getTotalAmount() != null) {
                        totalAmount = totalAmount.add(o.getTotalAmount());
                    }
                }
                result.put("orders", ordersData);
                result.put("orderCount", ordersData.size());
                result.put("totalAmount", totalAmount);
            } else {
                result.put("success", false);
                result.put("message", "未找到该手机号对应的会员");
            }
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "查询失败：" + e.getMessage());
        }
        return result;
    }

    @GetMapping("/search-frames")
    @ResponseBody
    public Map<String, Object> searchFrames(@RequestParam(required = false) String keyword) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long factoryId = MerchantSessionUtils.currentFactoryId();
            List<MerchantProduct> frames = frameRepo.findByFactoryIdAndStatus(factoryId, "ACTIVE");
            List<Map<String, Object>> frameData = new ArrayList<>();
            for (MerchantProduct f : frames) {
                // 只保留镜框商品
                if (!"FRAME".equalsIgnoreCase(f.getType()) && !"镜框".equals(f.getProductCategory())) {
                    continue;
                }
                if (keyword != null && !keyword.isEmpty()) {
                    String name = f.getName() != null ? f.getName() : "";
                    String brand = f.getBrand() != null ? f.getBrand() : "";
                    if (!name.contains(keyword) && !brand.contains(keyword)) {
                        continue;
                    }
                }
                Map<String, Object> map = new HashMap<>();
                map.put("id", f.getId());
                map.put("name", f.getName());
                map.put("brand", f.getBrand());
                map.put("frameMaterial", f.getMaterial());
                map.put("frameColor", specVal(f.getSpecJson(), "color"));
                map.put("frameShape", specVal(f.getSpecJson(), "shape"));
                map.put("frameSize", specVal(f.getSpecJson(), "size"));
                map.put("retailPrice", f.getRetailPrice());
                map.put("supplyPrice", f.getSupplyPrice());
                map.put("stock", f.getStock());
                frameData.add(map);
            }
            result.put("success", true);
            result.put("frames", frameData);
            result.put("total", frameData.size());
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "查询失败：" + e.getMessage());
        }
        return result;
    }

    @GetMapping("/search-lenses")
    @ResponseBody
    public Map<String, Object> searchLenses(@RequestParam(required = false) String keyword) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long factoryId = MerchantSessionUtils.currentFactoryId();
            List<LensProduct> lenses = lensRepo.findByFactoryIdAndStatus(factoryId, "ACTIVE");
            List<Map<String, Object>> lensData = new ArrayList<>();
            for (LensProduct l : lenses) {
                if (keyword != null && !keyword.isEmpty()) {
                    String name = l.getName() != null ? l.getName() : "";
                    String brand = l.getBrand() != null ? l.getBrand() : "";
                    if (!name.contains(keyword) && !brand.contains(keyword)) {
                        continue;
                    }
                }
                Map<String, Object> map = new HashMap<>();
                map.put("id", l.getId());
                map.put("name", l.getName());
                map.put("brand", l.getBrand());
                map.put("refractiveIndex", l.getRefractiveIndex());
                map.put("features", l.getFeatures());
                map.put("retailPrice", l.getRetailPrice());
                map.put("supplyPrice", l.getSupplyPrice());
                lensData.add(map);
            }
            result.put("success", true);
            result.put("lenses", lensData);
            result.put("total", lensData.size());
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "查询失败：" + e.getMessage());
        }
        return result;
    }

    private String genOrderNo() {
        return "GO" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }

    /** 从 spec_json 取字段值(容错) */
    private String specVal(String specJson, String key) {
        if (specJson == null || specJson.isBlank()) return "";
        try {
            Map<String, Object> spec = objectMapper.readValue(specJson, new TypeReference<Map<String, Object>>() {});
            Object v = spec.get(key);
            return v != null ? String.valueOf(v) : "";
        } catch (Exception e) {
            return "";
        }
    }
}
