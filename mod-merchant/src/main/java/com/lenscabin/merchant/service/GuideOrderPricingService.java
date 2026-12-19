package com.lenscabin.merchant.service;

import com.lenscabin.common.entity.FirstOrderDiscount;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.repository.FirstOrderDiscountRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 门店开单算价服务（2026-10-17 新建）
 *
 * <p><b>为什么抽出来</b>：算价逻辑原来写在 {@code MerchantGuideOrderController.save} 方法体里。
 * App 要开单就需要同一套算法，如果 App 端另写一份，<b>两份算法必然漂移</b>
 * （后台改一条规则，App 就对不上，账算不平）。所以抽成 service，两边共用。
 *
 * <p><b>算法完全照抄后台</b>（一个字符都没改）：
 * <ol>
 *   <li>商品原价合计 = Σ(单价 × 数量)</li>
 *   <li>单品折扣（默认 100 = 不打折）</li>
 *   <li>整体折扣（默认 100 = 不打折），限幅 0~100</li>
 *   <li>参与打折的商品：最终折扣 = 单品折扣 × 整体折扣 / 100</li>
 *   <li><b>限制打折商品</b>（notDiscountable）：只用自己的折扣，<b>不乘整体折扣</b></li>
 *   <li>总价 = 商品原价合计 + 加工费</li>
 *   <li>实收 = Σ(商品原价 × 最终折扣) + 加工费</li>
 *   <li>新客首单优惠：只作用于实收，总价保留原价便于对账</li>
 * </ol>
 */
@Service
public class GuideOrderPricingService {

    private final FirstOrderDiscountRepository firstOrderRepo;
    private final OrderRepository siteOrderRepo;
    private final ObjectMapper objectMapper;

    public GuideOrderPricingService(FirstOrderDiscountRepository firstOrderRepo,
                                    OrderRepository siteOrderRepo,
                                    ObjectMapper objectMapper) {
        this.firstOrderRepo = firstOrderRepo;
        this.siteOrderRepo = siteOrderRepo;
        this.objectMapper = objectMapper;
    }

    /** 算价结果 */
    public static class Pricing {
        /** 商品原价合计 */
        public BigDecimal goodsTotal = BigDecimal.ZERO;
        /** 实收（已扣各项折扣与首单优惠） */
        public BigDecimal actualAmount = BigDecimal.ZERO;
        /** 总价（原价 + 加工费），保留原价便于对账 */
        public BigDecimal totalAmount = BigDecimal.ZERO;
        /** 首单优惠立减金额 */
        public BigDecimal firstOrderDiscount = BigDecimal.ZERO;
        /** 生效的整体折扣（百分比，100 = 不打折） */
        public BigDecimal globalDiscountRate = BigDecimal.valueOf(100);
    }

    /**
     * 算价。
     *
     * @param itemsJson     商品列表 JSON：[{id,name,price,qty,discount,notDiscountable}]
     * @param processingFee 加工费
     * @param discount      整体折扣（百分比），null 视为 100
     * @param consumerPhone 手机号（首单优惠判重用）
     * @param applyFirstOrder 是否应用新客首单优惠
     * @param storeId       门店 ID
     */
    public Pricing price(String itemsJson,
                         BigDecimal processingFee,
                         BigDecimal discount,
                         String consumerPhone,
                         boolean applyFirstOrder,
                         Long storeId) {
        Pricing p = new Pricing();
        BigDecimal fee = processingFee != null ? processingFee : BigDecimal.ZERO;

        // 整体折扣限幅 0~100
        BigDecimal globalRate = discount != null ? discount : BigDecimal.valueOf(100);
        if (globalRate.compareTo(BigDecimal.ZERO) < 0) globalRate = BigDecimal.ZERO;
        if (globalRate.compareTo(BigDecimal.valueOf(100)) > 0) globalRate = BigDecimal.valueOf(100);
        p.globalDiscountRate = globalRate;

        BigDecimal goodsTotal = BigDecimal.ZERO;
        BigDecimal actualGoods = BigDecimal.ZERO;

        if (itemsJson != null && !itemsJson.isEmpty()) {
            try {
                List<Map<String, Object>> items = objectMapper.readValue(
                        itemsJson, new TypeReference<List<Map<String, Object>>>() {});
                for (Map<String, Object> item : items) {
                    BigDecimal price = item.get("price") != null
                            ? new BigDecimal(item.get("price").toString()) : BigDecimal.ZERO;
                    int qty = item.get("qty") != null
                            ? Integer.parseInt(item.get("qty").toString()) : 1;
                    BigDecimal itemTotal = price.multiply(BigDecimal.valueOf(qty));
                    goodsTotal = goodsTotal.add(itemTotal);

                    BigDecimal itemDiscount = item.get("discount") != null
                            ? new BigDecimal(item.get("discount").toString()) : BigDecimal.valueOf(100);
                    boolean notDiscountable = item.get("notDiscountable") != null
                            && Boolean.parseBoolean(item.get("notDiscountable").toString());

                    if (notDiscountable) {
                        // 限制打折商品：只用自己的折扣，不乘整体折扣
                        actualGoods = actualGoods.add(
                                itemTotal.multiply(itemDiscount).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
                    } else {
                        // 参与打折：单品折扣 × 整体折扣
                        BigDecimal finalDiscount = itemDiscount.multiply(globalRate)
                                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                        actualGoods = actualGoods.add(
                                itemTotal.multiply(finalDiscount).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
                    }
                }
            } catch (Exception e) {
                // 解析失败：按后台同样的方式处理 —— 走下面的"商品为空"分支
                goodsTotal = BigDecimal.ZERO;
                actualGoods = BigDecimal.ZERO;
            }
        }

        // 商品列表为空时，用镜架 + 镜片价格
        if (goodsTotal.compareTo(BigDecimal.ZERO) == 0) {
            goodsTotal = BigDecimal.ZERO; // 调用方会传入 framePrice/lensPrice 兜底
        }

        p.goodsTotal = goodsTotal;
        p.totalAmount = goodsTotal.add(fee);
        BigDecimal actual = actualGoods.add(fee);

        // ---- 新客首单优惠（营销中心「首单优惠」配置）----
        BigDecimal foAmount = BigDecimal.ZERO;
        if (applyFirstOrder) {
            try {
                FirstOrderDiscount foCfg = firstOrderRepo
                        .findFirstByStoreId(storeId != null ? storeId : 1L).orElse(null);
                boolean foActive = foCfg != null && foCfg.getEnabled() != null && foCfg.getEnabled() == 1
                        && (foCfg.getEndTime() == null || LocalDateTime.now().isBefore(foCfg.getEndTime()));
                if (foActive && actual.compareTo(BigDecimal.ZERO) > 0
                        && consumerPhone != null && !consumerPhone.trim().isEmpty()) {
                    long paidCount = siteOrderRepo.countByPhoneAndStatusIn(consumerPhone.trim(),
                            java.util.List.of("PAID", "SHIPPED", "DELIVERED", "COMPLETED"));
                    if (paidCount == 0) {
                        BigDecimal rate = foCfg.getDiscountRate() != null
                                ? foCfg.getDiscountRate() : new BigDecimal("0.80");
                        BigDecimal payAmount = actual.multiply(rate).setScale(2, RoundingMode.HALF_UP);
                        foAmount = actual.subtract(payAmount);
                        actual = payAmount;
                    }
                }
            } catch (Exception foe) {
                // 折扣计算失败绝不阻断开单，回退原价（与后台一致）
                System.out.println("[Pricing] 首单优惠计算失败，按原价开单: " + foe.getMessage());
            }
        }
        p.firstOrderDiscount = foAmount;
        p.actualAmount = actual;
        return p;
    }

    /**
     * 商品列表为空时的兜底：镜架价 + 镜片价。
     * 与后台「goodsTotal == 0 时用 framePrice + lensPrice」一致。
     */
    public BigDecimal fallbackGoodsTotal(BigDecimal framePrice, BigDecimal lensPrice) {
        return (framePrice != null ? framePrice : BigDecimal.ZERO)
                .add(lensPrice != null ? lensPrice : BigDecimal.ZERO);
    }
}
