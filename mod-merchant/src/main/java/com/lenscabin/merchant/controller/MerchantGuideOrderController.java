package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.GuideProfile;
import com.lenscabin.common.entity.TryonRecord;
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
import com.lenscabin.common.repository.TryonRecordRepository;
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
import org.springframework.data.domain.PageRequest;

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
    private final TryonRecordRepository tryonRepo;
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
                                        TryonRecordRepository tryonRepo,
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
        this.tryonRepo = tryonRepo;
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
                       @RequestParam(required = false) Long tryonRecordId,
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

        // ---- 试戴记录绑定导购（2026-10-17 新增，用户拍板「导购开单自动绑定」）----
        // 背景：生产库 105 条 lc_tryon_record.guide_id 全是 NULL，「谁的业绩」算不出来。
        // 两种绑定方式：
        //   ① 显式：前端传了 tryonRecordId（「用这次试戴记录开单」按钮）→ 只绑这一条；
        //   ② 隐式：没传 → 拿当前登录导购去认领本店最近一条未归属的试戴记录。
        bindTryonRecord(o, storeId, guideId, tryonRecordId);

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

    /**
     * 开单时把试戴记录绑到导购名下（2026-10-17 新增）。
     *
     * 为什么需要：生产库 105 条 lc_tryon_record.guide_id **全是 NULL**，
     * 导致「导购试戴转化率」的分母算不出来（分子有 guide_id，分母没有）。
     *
     * 两条绑定路径：
     * ① tryonRecordId != null → 前端明确带了某条记录（「用这次记录开单」），只绑这一条；
     * ② tryonRecordId == null → 自动认领本店最近 1 条未归属的记录。
     *
     * 刻意不做的事：
     *  · 不批量回填历史 105 条 —— 那等于替用户决定这 105 条属于谁，属于编造业绩；
     *    历史记录走 /claim-tryon 由导购自己认领。
     *  · 认领失败不阻断开单 —— 业绩归因是辅助信息，绑不上不是开单的理由。
     */
    private void bindTryonRecord(SpectacleOrder order, Long storeId, Long guideId, Long tryonRecordId) {
        if (tryonRepo == null) return;
        try {
            // 导购 ID 优先取显式传的 guideId，否则取当前登录员工
            Long effectiveGuideId = guideId;
            if (effectiveGuideId == null) {
                GuideProfile gp = findGuideProfileOfCurrentStaff();
                if (gp != null) effectiveGuideId = gp.getId();
            }
            if (effectiveGuideId == null) {
                // 连导购身份都取不到（店长/管理员在开单），不硬绑，避免把记录算到某人头上
                return;
            }

            TryonRecord target = null;
            if (tryonRecordId != null) {
                target = tryonRepo.findById(tryonRecordId).orElse(null);
                if (target == null) {
                    System.out.println("[GuideOrder] 指定的试戴记录不存在 id=" + tryonRecordId + "，跳过绑定");
                    return;
                }
                // 门店隔离：不允许把别家门店的记录绑走
                if (storeId != null && target.getStoreId() != null
                        && !storeId.equals(target.getStoreId())) {
                    System.out.println("[GuideOrder] 试戴记录不属于本店 storeId 不符，跳过绑定 id=" + tryonRecordId);
                    return;
                }
                // 已经归属给别人就不抢 —— 抢业绩比绑不上更糟
                if (target.getGuideId() != null && !effectiveGuideId.equals(target.getGuideId())) {
                    System.out.println("[GuideOrder] 试戴记录已归属导购 guideId=" + target.getGuideId() + "，不覆盖");
                    return;
                }
            } else {
                List<TryonRecord> unassigned =
                        tryonRepo.findUnassignedByStoreId(storeId, PageRequest.of(0, 1));
                if (!unassigned.isEmpty()) target = unassigned.get(0);
            }

            if (target == null) {
                System.out.println("[GuideOrder] 没有可绑定的试戴记录（本店未归属记录已认领完）");
                return;
            }
            target.setGuideId(effectiveGuideId);
            tryonRepo.save(target);
            // 订单侧也留个指向，方便「这单是哪次试戴来的」回查
            if (order != null) {
                order.setTryonRecordId(target.getId());
                orderRepo.save(order);
            }
            System.out.println("[GuideOrder] 试戴记录已绑定导购 tryonId=" + target.getId()
                    + " guideId=" + effectiveGuideId);
        } catch (Exception e) {
            // 归因失败绝不阻断开单，只记日志
            System.out.println("[GuideOrder] 试戴记录绑定失败（不影响开单）: " + e.getMessage());
        }
    }

    /** 当前登录员工对应的导购档案（没有就说明不是导购） */
    private GuideProfile findGuideProfileOfCurrentStaff() {
        try {
            Long staffId = MerchantSessionUtils.currentUserId();
            if (staffId == null) return null;
            return staffRepo.findById(staffId)
                    .map(s -> s.getGuideProfileId() != null ? guideRepo.findById(s.getGuideProfileId()).orElse(null) : null)
                    .orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 手动认领试戴记录（2026-10-17 新增，对应设计稿 rec 屏「认领为我名下」按钮）。
     * POST /merchant/guide-orders/claim-tryon  body: tryonRecordId
     *
     * 用于消化历史遗留的 guide_id=NULL 的记录 —— 让导购自己认领，
     * 不用脚本替他决定这些记录属于谁。
     */
    @PostMapping("/claim-tryon")
    @ResponseBody
    public Map<String, Object> claimTryon(@RequestParam Long tryonRecordId,
                                          @RequestParam(required = false) Long guideId) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", false);
        try {
            Long storeId = MerchantSessionUtils.currentStoreId();
            GuideProfile gp = findGuideProfileOfCurrentStaff();

            // ---- 认领人：两种来源 ----
            // ① 导购自己调用（不传 guideId）→ 归到「我」名下
            // ② 店长/管理员调用（传 guideId）→ 分配给指定导购
            //    店长自己也有 guide_profile_id 时，两种都支持。
            Long targetGuideId = guideId;
            String mode;
            if (targetGuideId == null) {
                if (gp == null) {
                    result.put("message", "当前账号没有导购身份，无法认领。店长请指定要分配给哪位导购");
                    return result;
                }
                targetGuideId = gp.getId();
                mode = "CLAIM";
            } else {
                // 指定导购时必须真实存在，且属于本店
                GuideProfile target = guideRepo.findById(targetGuideId).orElse(null);
                if (target == null) {
                    result.put("message", "指定的导购不存在");
                    return result;
                }
                if (storeId != null && target.getStoreId() != null && !storeId.equals(target.getStoreId())) {
                    result.put("message", "该导购不属于本店，不能分配");
                    return result;
                }
                mode = "ASSIGN";
            }

            TryonRecord rec = tryonRepo.findById(tryonRecordId).orElse(null);
            if (rec == null) {
                result.put("message", "试戴记录不存在");
                return result;
            }
            if (storeId != null && rec.getStoreId() != null && !storeId.equals(rec.getStoreId())) {
                result.put("message", "这条记录不属于本店，不能认领");
                return result;
            }
            if (rec.getGuideId() != null && !targetGuideId.equals(rec.getGuideId())) {
                result.put("message", "这条记录已归属其他导购，不能重复认领");
                return result;
            }
            rec.setGuideId(targetGuideId);
            tryonRepo.save(rec);
            result.put("success", true);
            result.put("message", "CLAIM".equals(mode)
                    ? "已认领，业绩归到你名下"
                    : "已分配给该导购");
            result.put("mode", mode);
            result.put("tryonRecordId", rec.getId());
            result.put("guideId", targetGuideId);
        } catch (Exception e) {
            result.put("message", "认领失败：" + e.getMessage());
        }
        return result;
    }

    /** 本店未归属的试戴记录数（rec 屏角标用；之前算不出来，所以设计稿只能显示「—」） */
    @GetMapping("/tryon-unassigned-count")
    @ResponseBody
    public Map<String, Object> tryonUnassignedCount() {
        Map<String, Object> result = new HashMap<>();
        try {
            Long storeId = MerchantSessionUtils.currentStoreId();
            List<TryonRecord> list = tryonRepo.findUnassignedByStoreId(storeId, PageRequest.of(0, 100));
            result.put("success", true);
            result.put("count", list.size());
            // 满 100 就是"至少 100"，不假装精确
            result.put("capped", list.size() >= 100);
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "查询失败：" + e.getMessage());
        }
        return result;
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
