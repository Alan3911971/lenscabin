package com.lenscabin.merchant.service;

import com.lenscabin.common.entity.GuideProfile;
import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.entity.FirstOrderDiscount;
import com.lenscabin.common.repository.FirstOrderDiscountRepository;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.common.repository.GuideProfileRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.saas.service.MemberWalletService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 订单写操作服务（2026-10-21 新建，P0 订单域重构第一期）
 *
 * <p><b>为什么抽出来</b>：订单的「改状态/发货/改验光信息/删除/批量推进」写逻辑原来直接写在
 * {@code MerchantOrderController} 里，Controller 直接操作 {@code SpectacleOrderRepository}。
 * 抽成 service 后：① 写逻辑 + 事务边界统一收敛；② 别的入口（App / 未来的其他模块）复用同一套
 * 状态流转规则，避免「状态时间戳」逻辑在多处漂移。
 *
 * <p><b>逻辑完全照抄原 Controller</b>（一个字符都没改），仅把 {@code orderRepo.save/delete}
 * 与状态时间戳规则集中到这里，Controller 只保留参数绑定 + 视图/重定向返回。
 *
 * <p>状态时间戳规则（原 updateOrderStatus / batchUpdateStatus 中重复的部分，此处合一）：
 * <ul>
 *   <li>PRODUCING：若 submittedAt 为空则记为当前时间</li>
 *   <li>SHIPPED：若 submittedAt 为空则记为当前时间</li>
 *   <li>ARRIVED：记为 arrivedAt 当前时间</li>
 *   <li>PICKED_UP：记为 pickedUpAt 当前时间</li>
 * </ul>
 */
@Service
public class OrderService {

    private final SpectacleOrderRepository orderRepo;
    private final GuideProfileRepository guideRepo;
    private final StoreStaffRepository staffRepo;
    private final StoreMemberRepository memberRepo;
    private final OrderRepository siteOrderRepo;
    private final OrderItemRepository siteOrderItemRepo;
    private final FirstOrderDiscountRepository firstOrderRepo;
    private final TryonRecordRepository tryonRepo;
    private final MemberWalletService walletService;
    private final ObjectMapper objectMapper;
    private final MerchantProductRepository productRepo;
    private final AutoOutboundService autoOutboundService;

    public OrderService(SpectacleOrderRepository orderRepo,
                        GuideProfileRepository guideRepo,
                        StoreStaffRepository staffRepo,
                        StoreMemberRepository memberRepo,
                        OrderRepository siteOrderRepo,
                        OrderItemRepository siteOrderItemRepo,
                        FirstOrderDiscountRepository firstOrderRepo,
                        TryonRecordRepository tryonRepo,
                        MemberWalletService walletService,
                        ObjectMapper objectMapper,
                        MerchantProductRepository productRepo,
                        AutoOutboundService autoOutboundService) {
        this.orderRepo = orderRepo;
        this.guideRepo = guideRepo;
        this.staffRepo = staffRepo;
        this.memberRepo = memberRepo;
        this.siteOrderRepo = siteOrderRepo;
        this.siteOrderItemRepo = siteOrderItemRepo;
        this.firstOrderRepo = firstOrderRepo;
        this.tryonRepo = tryonRepo;
        this.walletService = walletService;
        this.objectMapper = objectMapper;
        this.productRepo = productRepo;
        this.autoOutboundService = autoOutboundService;
    }

    /**
     * 更新单个订单状态（含状态时间戳自动回填）。
     * 返回 true=找到并更新，false=订单不存在。
     */
    @Transactional
    public boolean updateStatus(Long id, String status) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) {
            return false;
        }
        o.setStatus(status);
        applyStatusTimestamp(o, status);
        orderRepo.save(o);
        return true;
    }

    /**
     * 发货：填写快递公司 + 快递单号，状态置 SHIPPED。
     * shipRemark 参数保留（原代码接收但未使用，保持一致）。
     * 返回 true=成功，false=订单不存在。
     */
    @Transactional
    public boolean ship(Long id, String expressCompany, String expressNo, String shipRemark) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) {
            return false;
        }
        o.setExpressCompany(expressCompany);
        o.setExpressNo(expressNo);
        o.setStatus("SHIPPED");
        if (o.getArrivedAt() == null) {
            o.setArrivedAt(LocalDateTime.now());
        }
        orderRepo.save(o);
        // 2027-01-01（LC-AUTO-OUTBOUND-0101）：后台发货成功自动出库；按订单号幂等，已出过直接跳过
        autoOutboundService.outbound(o, "发货成功", MerchantSessionUtils.currentUsername());
        return true;
    }

    /**
     * 更新订单验光信息（镜片规格、品牌、左右眼验光数据）。
     * 返回 true=成功，false=订单不存在。
     */
    @Transactional
    public boolean updateInfo(Long id,
                              BigDecimal leftSph, BigDecimal leftCyl, Integer leftAxis, BigDecimal leftPd,
                              BigDecimal rightSph, BigDecimal rightCyl, Integer rightAxis, BigDecimal rightPd,
                              String lensSpecs, String lensBrand) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) {
            return false;
        }
        if (leftSph != null) o.setLeftSph(leftSph);
        if (leftCyl != null) o.setLeftCyl(leftCyl);
        if (leftAxis != null) o.setLeftAxis(leftAxis);
        if (leftPd != null) o.setLeftPd(leftPd);
        if (rightSph != null) o.setRightSph(rightSph);
        if (rightCyl != null) o.setRightCyl(rightCyl);
        if (rightAxis != null) o.setRightAxis(rightAxis);
        if (rightPd != null) o.setRightPd(rightPd);
        if (lensSpecs != null) o.setLensSpecs(lensSpecs);
        if (lensBrand != null) o.setLensBrand(lensBrand);
        orderRepo.save(o);
        return true;
    }

    /**
     * 批量更新订单状态（生产看板选中多单统一推进）。
     * 返回实际更新的订单数。
     */
    @Transactional
    public int batchUpdateStatus(List<Long> orderIds, String status) {
        int count = 0;
        for (Long id : orderIds) {
            SpectacleOrder o = orderRepo.findById(id).orElse(null);
            if (o != null) {
                o.setStatus(status);
                applyStatusTimestamp(o, status);
                orderRepo.save(o);
                count++;
            }
        }
        return count;
    }

    /**
     * 删除订单（只能删除未收费的订单）。
     * 返回结果码：DELETED=已删除，NOT_FOUND=不存在，PAID=已收费不可删。
     */
    @Transactional
    public String deleteOrder(Long id) {
        Optional<SpectacleOrder> opt = orderRepo.findById(id);
        if (opt.isEmpty()) {
            return "NOT_FOUND";
        }
        SpectacleOrder order = opt.get();
        String status = order.getStatus();
        if ("PAID".equals(status) || "PENDING_PROCESS".equals(status) ||
            "PROCESSING".equals(status) || "PENDING_DELIVERY".equals(status) ||
            "COMPLETED".equals(status)) {
            return "PAID";
        }
        orderRepo.delete(order);

        /* 2026-11-30：未支付订单删除时，同步清掉前台订单（lc_order）与明细，并回滚库存，
           否则小程序「我的订单」里还会挂着一条幽灵单、库存也白扣。 */
        try {
            siteOrderRepo.findByOrderNo(order.getOrderNo()).ifPresent(siteOrder -> {
                List<OrderItem> items = siteOrderItemRepo.findByOrderId(siteOrder.getId());
                for (OrderItem it : items) {
                    if (it.getFrameId() == null) continue;
                    int qty = it.getQuantity() == null ? 0 : it.getQuantity();
                    productRepo.findById(it.getFrameId()).ifPresent(p -> {
                        if (p.getStock() != null && qty > 0) {
                            p.setStock(p.getStock() + qty);
                            productRepo.save(p);
                        }
                    });
                }
                if (!items.isEmpty()) siteOrderItemRepo.deleteAll(items);
                siteOrderRepo.delete(siteOrder);
            });
        } catch (Exception e) {
            // 前台订单清理失败不影响后台删单结果
        }
        return "DELETED";
    }

    /** 状态时间戳回填（原 updateOrderStatus / batchUpdateStatus 重复逻辑合一） */
    private void applyStatusTimestamp(SpectacleOrder o, String status) {
        if ("PRODUCING".equals(status) && o.getSubmittedAt() == null) {
            o.setSubmittedAt(LocalDateTime.now());
        } else if ("SHIPPED".equals(status) && o.getSubmittedAt() == null) {
            o.setSubmittedAt(LocalDateTime.now());
        } else if ("ARRIVED".equals(status)) {
            o.setArrivedAt(LocalDateTime.now());
        } else if ("PICKED_UP".equals(status)) {
            o.setPickedUpAt(LocalDateTime.now());
        }
    }

    /**
     * 导购开单主链路（2026-10-21 第二期，从 MerchantGuideOrderController.save 整体下沉）。
     *
     * <p><b>事务边界（用户拍板「整体下沉 + 事务化」）</b>：
     * 主链路「创建订单 + 余额扣款」在同一事务内；余额扣款失败抛异常 → 整单回滚，绝不留下
     * 只写了订单没扣到款的半截数据（原代码是 save 之后才扣款，扣款失败靠 return 提前退出，
     * 但订单已落库）。
     *
     * <p><b>保留原设计的容错语义</b>：试戴绑定、前台订单同步两段仍用 try-catch 吞异常，
     * 「辅助功能失败不阻断开单主流程」。
     *
     * <p>逻辑完全照抄原 save 方法（一个字符没改），仅：① 返回结构改为 Map 供 Controller 转 flash；
     * ② 余额扣款失败改为抛异常回滚（而非 return 提前退出留脏数据）。
     *
     * @return map：{result: "success"|"redirect_error", message, printOrderId(可选)}
     */
    @Transactional
    public Map<String, Object> createGuideOrder(Long guideId,
                                                String consumerName, String consumerPhone,
                                                String frameName, BigDecimal framePrice,
                                                String lensName, BigDecimal lensPrice,
                                                BigDecimal processingFee, BigDecimal discount,
                                                String itemsJson, String paymentMethod,
                                                String leftDegree, String rightDegree,
                                                String leftAstigmatism, String rightAstigmatism,
                                                String orderDate, String lensSpecs, String lensBrand,
                                                String shippingAddress, String shippingAddressPickup,
                                                String pickupMethod, String applyFirstOrder,
                                                Long tryonRecordId) {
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
                        actualGoodsTotal = actualGoodsTotal.add(itemTotal.multiply(itemDiscount).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP));
                    } else {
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
        BigDecimal firstOrderDiscountAmount = BigDecimal.ZERO;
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

        // ★ 余额支付（微信/支付宝/现金/银行卡之外的第 5 种）
        // 关键：在 orderRepo.save 之后扣款，扣不动就抛异常让事务回滚 —— 绝不静默转现金/挂单
        if ("BALANCE".equals(paymentMethod)) {
            StoreMember m = memberRepo.findByStoreIdAndPhone(storeId, consumerPhone)
                    .orElse(null);
            if (m == null || m.getId() == null) {
                throw new IllegalStateException("这个手机号在本店查不到会员，无法用余额支付");
            }
            boolean paidByWallet;
            try {
                paidByWallet = walletService.pay(m.getId(), storeId, actualAmount, o.getId());
            } catch (Exception e) {
                throw new IllegalStateException("余额扣款失败：" + e.getMessage(), e);
            }
            if (!paidByWallet) {
                throw new IllegalStateException("会员余额不足（需 " + actualAmount + " 元），本单未收成、未扣款");
            }
        }

        // ---- 试戴记录绑定导购（辅助，失败不阻断开单）----
        bindTryonRecord(o, storeId, guideId, tryonRecordId);

        // ---- 同步创建前台订单(lc_order)，失败不阻断开单 ----
        syncSiteOrder(o, itemsJson, consumerPhone);

        // 2027-01-01（LC-AUTO-OUTBOUND-0101）：后台手动开单成功自动出库；只扣订单明细真实商品 ID，
        // 按订单号幂等，后续发货/提货不会重复扣减
        autoOutboundService.outbound(o, "手动开单", o.getStaffName());

        Map<String, Object> result = new java.util.HashMap<>();
        result.put("result", "success");
        result.put("orderNo", o.getOrderNo());
        result.put("orderId", o.getId());
        result.put("actualAmount", actualAmount);
        result.put("status", o.getStatus());
        return result;
    }

    /** 开单时把试戴记录绑到导购名下（原 bindTryonRecord 平移，失败不阻断开单） */
    private void bindTryonRecord(SpectacleOrder order, Long storeId, Long guideId, Long tryonRecordId) {
        if (tryonRepo == null) return;
        try {
            Long effectiveGuideId = guideId;
            if (effectiveGuideId == null) {
                GuideProfile gp = findGuideProfileOfCurrentStaff();
                if (gp != null) effectiveGuideId = gp.getId();
            }
            if (effectiveGuideId == null) {
                return;
            }
            TryonRecord target = null;
            if (tryonRecordId != null) {
                target = tryonRepo.findById(tryonRecordId).orElse(null);
                if (target == null) {
                    System.out.println("[GuideOrder] 指定的试戴记录不存在 id=" + tryonRecordId + "，跳过绑定");
                    return;
                }
                if (storeId != null && target.getStoreId() != null
                        && !storeId.equals(target.getStoreId())) {
                    System.out.println("[GuideOrder] 试戴记录不属于本店 storeId 不符，跳过绑定 id=" + tryonRecordId);
                    return;
                }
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
            if (order != null) {
                order.setTryonRecordId(target.getId());
                orderRepo.save(order);
            }
            System.out.println("[GuideOrder] 试戴记录已绑定导购 tryonId=" + target.getId()
                    + " guideId=" + effectiveGuideId);
        } catch (Exception e) {
            System.out.println("[GuideOrder] 试戴记录绑定失败（不影响开单）: " + e.getMessage());
        }
    }

    /** 当前登录员工对应的导购档案（原 findGuideProfileOfCurrentStaff 平移） */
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

    /** 同步创建前台订单 + 明细（原 save 里那段 try-catch 平移，失败不阻断开单） */
    private void syncSiteOrder(SpectacleOrder o, String itemsJson, String consumerPhone) {
        try {
            Order siteOrder = new Order();
            siteOrder.setOrderNo(o.getOrderNo());
            siteOrder.setSiteId(o.getStoreId() != null ? o.getStoreId() : 1L);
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
            if (o.getRightSph() != null) siteOrder.setRSph(o.getRightSph().toString());
            if (o.getRightCyl() != null) siteOrder.setRCyl(o.getRightCyl().toString());
            if (o.getRightAxis() != null) siteOrder.setRAxis(o.getRightAxis().toString());
            if (o.getLeftSph() != null) siteOrder.setLSph(o.getLeftSph().toString());
            if (o.getLeftCyl() != null) siteOrder.setLCyl(o.getLeftCyl().toString());
            if (o.getLeftAxis() != null) siteOrder.setLAxis(o.getLeftAxis().toString());
            if (o.getLeftPd() != null) siteOrder.setPd(o.getLeftPd().toString());
            Order savedSiteOrder = siteOrderRepo.save(siteOrder);

            if (itemsJson != null && !itemsJson.isEmpty()) {
                try {
                    List<Map<String, Object>> items = objectMapper.readValue(itemsJson, new TypeReference<List<Map<String, Object>>>() {});
                    for (Map<String, Object> item : items) {
                        OrderItem oi = new OrderItem();
                        oi.setOrderId(savedSiteOrder.getId());
                        String it = item.get("itemType") != null
                                ? item.get("itemType").toString().trim().toUpperCase() : "";
                        boolean isLens = "LENS".equals(it);
                        oi.setItemType(isLens ? "LENS" : "FRAME");
                        Long itemId = item.get("id") != null ? Long.valueOf(item.get("id").toString()) : null;
                        String itemName = item.get("name") != null ? item.get("name").toString() : (isLens ? "镜片" : "镜架");
                        if (isLens) {
                            oi.setLensId(itemId);
                            oi.setLensName(itemName);
                        } else {
                            oi.setFrameId(itemId);
                            oi.setFrameName(itemName);
                            oi.setFrameImage(item.get("image") != null ? item.get("image").toString() : null);
                        }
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
    }

    /** 生成导购订单号（原 genOrderNo 平移） */
    private String genOrderNo() {
        return "GO" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }
}
