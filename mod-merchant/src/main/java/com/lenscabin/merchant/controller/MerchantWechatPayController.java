package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreQuotaPurchase;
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
            @RequestParam Double amount,
            @RequestParam Integer quantity) {
        Map<String, Object> result = new HashMap<>();
        try {
            logger.info("收到创建Native支付订单请求，门店ID：{}，金额：{}元，数量：{}", storeId, amount, quantity);

            // 生成订单号
            String orderNo = "LC" + System.currentTimeMillis() + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            logger.info("生成订单号：{}", orderNo);

            // 计算金额（分）
            int amountFen = (int) (amount * 100);
            logger.info("计算金额（分）：{}", amountFen);

            // 商品描述
            String description = "AI试戴额充值" + quantity + "次";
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
            purchase.setFactoryId(1L); // 默认为第一个商家
            purchase.setQuotaType("TRYON");
            purchase.setTryonAmount(quantity);
            purchase.setUnitPrice(BigDecimal.valueOf(amount / quantity));
            purchase.setTotalAmount(BigDecimal.valueOf(amount));
            purchase.setPaymentStatus("PENDING");
            purchase.setPaymentMethod("WECHAT");
            purchase.setRemark("微信支付订单号：" + orderNo);
            storeQuotaPurchaseRepository.save(purchase);
            logger.info("购买记录保存成功，购买记录ID：{}", purchase.getId());

            result.put("success", true);
            result.put("orderNo", orderNo);
            result.put("codeUrl", codeUrl);
            result.put("amount", amount);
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

            // 根据备注中的订单号查询购买记录（remark = "微信支付订单号：LC..."，按尾匹配，忽略前缀）
            StoreQuotaPurchase purchase = storeQuotaPurchaseRepository.findAll().stream()
                    .filter(p -> p.getRemark() != null && p.getRemark().endsWith(orderNo))
                    .findFirst()
                    .orElse(null);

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
