package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreQuotaPricing;
import com.lenscabin.common.entity.StoreQuotaPurchase;
import com.lenscabin.common.repository.StoreQuotaPricingRepository;
import com.lenscabin.common.repository.StoreQuotaPurchaseRepository;
import com.lenscabin.saas.service.WechatPayService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 微信支付控制器
 * 用于商家和门店购买额度时的微信支付
 */
@Controller
@RequestMapping("/merchant/wechat-pay")
public class MerchantWechatPayController {

    private static final Logger logger = LoggerFactory.getLogger(MerchantWechatPayController.class);

    @Autowired
    private WechatPayService wechatPayService;

    @Autowired
    private StoreQuotaPurchaseRepository storeQuotaPurchaseRepository;

    @Autowired
    private StoreQuotaPricingRepository storeQuotaPricingRepository;

    /**
     * 创建Native支付订单（扫码支付）
     *
     * @param storeId 门店ID
     * @param amount  金额（元）
     * @param quantity 数量
     * @return 支付二维码链接
     */
    @PostMapping("/create-native-order")
    @ResponseBody
    public Map<String, Object> createNativeOrder(
            @RequestParam Long storeId,
            @RequestParam Integer quantity,
            @RequestParam(required = false) String quotaType,
            @RequestParam(required = false) Double amount) {
        Map<String, Object> result = new HashMap<>();
        try {
            logger.info("收到创建Native支付订单请求，门店ID：{}，数量：{}，类型：{}，前端传入金额：{}（不采信）",
                    storeId, quantity, quotaType, amount);

            if (quantity == null || quantity <= 0) {
                result.put("success", false);
                result.put("message", "购买数量必须大于 0");
                return result;
            }

            // P0-2：金额一律由服务端按后台定价计算，忽略前端传入的 amount。
            // 原实现直接采信前端金额，构造 amount=0.01&quantity=99999 即可一分钱白拿。
            String type = (quotaType == null || quotaType.trim().isEmpty()) ? "TRYON" : quotaType.trim().toUpperCase();
            Long factoryId = 1L;
            StoreQuotaPricing pricing = storeQuotaPricingRepository
                    .findByFactoryIdAndQuotaType(factoryId, type).orElse(null);
            if (pricing == null || pricing.getUnitPrice() == null) {
                logger.error("未配置额度价格 factoryId={} quotaType={}", factoryId, type);
                result.put("success", false);
                result.put("message", "该额度类型尚未配置价格，无法下单");
                return result;
            }
            BigDecimal totalAmount = pricing.getUnitPrice().multiply(BigDecimal.valueOf(quantity));
            int amountFen = totalAmount.multiply(BigDecimal.valueOf(100)).intValue();
            if (amountFen <= 0) {
                result.put("success", false);
                result.put("message", "应付金额不足 1 分，无法发起支付");
                return result;
            }

            // 生成订单号
            String orderNo = "LC" + System.currentTimeMillis() + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            logger.info("生成订单号：{}，服务端计算金额：{}元（{}分）", orderNo, totalAmount, amountFen);

            // 商品描述
            String description = ("TRYON".equals(type) ? "AI试戴额度" + quantity + "次" : "模型Token " + quantity);
            logger.info("商品描述：{}", description);

            // 回调地址
            String notifyUrl = "https://saas.lenscabin.com/api/wechat-pay/callback";
            logger.info("回调地址：{}", notifyUrl);

            // 调用微信支付API创建Native支付订单
            logger.info("开始调用微信支付API创建Native支付订单");
            String codeUrl = wechatPayService.createNativePayOrder(orderNo, description, amountFen, notifyUrl);
            logger.info("微信支付API返回结果：codeUrl={}", codeUrl);

            if (codeUrl == null) {
                logger.error("微信支付API返回codeUrl为null，创建支付订单失败");
                logger.error("检查微信支付配置是否正确");
                result.put("success", false);
                result.put("message", "创建支付订单失败");
                return result;
            }

            // 保存购买记录
            logger.info("开始保存购买记录");
            StoreQuotaPurchase purchase = new StoreQuotaPurchase();
            purchase.setStoreId(storeId);
            purchase.setFactoryId(factoryId);
            purchase.setQuotaType(type);
            if ("TRYON".equals(type)) {
                purchase.setTryonAmount(quantity);
                purchase.setModelAmount(0L);
            } else {
                purchase.setModelAmount(quantity.longValue());
                purchase.setTryonAmount(0);
            }
            purchase.setUnitPrice(pricing.getUnitPrice());
            purchase.setTotalAmount(totalAmount);
            purchase.setPaymentStatus("PENDING");
            purchase.setPaymentMethod("WECHAT");
            purchase.setRemark("微信支付订单号：" + orderNo);
            storeQuotaPurchaseRepository.save(purchase);
            logger.info("购买记录保存成功，购买记录ID：{}", purchase.getId());

            result.put("success", true);
            result.put("orderNo", orderNo);
            result.put("codeUrl", codeUrl);
            result.put("amount", totalAmount);
            result.put("quantity", quantity);

            logger.info("Native支付订单创建成功，订单号：{}，code_url：{}", orderNo, codeUrl);

        } catch (Exception e) {
            logger.error("创建Native支付订单失败，门店ID：{}，金额：{}元，数量：{}", storeId, amount, quantity, e);
            logger.error("异常类型：{}，异常信息：{}", e.getClass().getName(), e.getMessage());
            if (e.getCause() != null) {
                logger.error("根本原因：{}，根本原因信息：{}", e.getCause().getClass().getName(), e.getCause().getMessage());
            }
            result.put("success", false);
            result.put("message", "创建支付订单失败：" + e.getMessage());
        }
        return result;
    }

    /**
     * 查询支付订单状态
     *
     * @param orderNo 订单号
     * @return 支付订单状态
     */
    @GetMapping("/query-order/{orderNo}")
    @ResponseBody
    public Map<String, Object> queryOrder(@PathVariable String orderNo) {
        Map<String, Object> result = new HashMap<>();
        try {
            logger.info("查询支付订单状态，订单号：{}", orderNo);

            // 按备注后缀直查，替代原先 findAll() 全表扫描
            StoreQuotaPurchase purchase = storeQuotaPurchaseRepository
                    .findByRemarkEndingWithOrderByIdDesc(orderNo).stream().findFirst().orElse(null);

            if (purchase == null) {
                result.put("success", false);
                result.put("message", "订单不存在");
                return result;
            }

            result.put("success", true);
            result.put("orderNo", orderNo);
            result.put("paymentStatus", purchase.getPaymentStatus());
            result.put("amount", purchase.getTotalAmount());
            result.put("quantity", purchase.getTryonAmount());

        } catch (Exception e) {
            logger.error("查询支付订单状态失败", e);
            result.put("success", false);
            result.put("message", "查询支付订单状态失败：" + e.getMessage());
        }
        return result;
    }
}
