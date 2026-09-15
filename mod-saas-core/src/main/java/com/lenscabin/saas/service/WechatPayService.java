package com.lenscabin.saas.service;

import com.lenscabin.common.entity.WechatPayConfig;
import com.lenscabin.common.repository.WechatPayConfigRepository;
import com.wechat.pay.java.core.Config;
import com.wechat.pay.java.core.RSAAutoCertificateConfig;
import com.wechat.pay.java.service.payments.nativepay.NativePayService;
import com.wechat.pay.java.service.payments.nativepay.model.Amount;
import com.wechat.pay.java.service.payments.nativepay.model.PrepayRequest;
import com.wechat.pay.java.service.payments.nativepay.model.PrepayResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.PrivateKey;
import java.security.KeyFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * 微信支付服务
 * 实现统一下单接口，生成支付二维码
 */
@Service
public class WechatPayService {

    private static final Logger logger = LoggerFactory.getLogger(WechatPayService.class);

    private final WechatPayConfigRepository wechatPayConfigRepository;

    public WechatPayService(WechatPayConfigRepository wechatPayConfigRepository) {
        this.wechatPayConfigRepository = wechatPayConfigRepository;
    }

    /**
     * 获取启用的微信支付配置
     */
    public WechatPayConfig getActiveConfig() {
        return wechatPayConfigRepository.findByEnabledTrue().stream().findFirst().orElse(null);
    }

    /**
     * 创建Native支付订单（扫码支付）
     *
     * @param orderNo 订单号
     * @param description 商品描述
     * @param amount 金额（分）
     * @param notifyUrl 回调地址
     * @return 支付二维码链接（code_url）
     */
    public String createNativePayOrder(String orderNo, String description, int amount, String notifyUrl) {
        try {
            WechatPayConfig config = getActiveConfig();
            if (config == null) {
                logger.error("未找到启用的微信支付配置");
                return null;
            }

            logger.info("创建Native支付订单，订单号：{}，金额：{}分，商户号：{}", orderNo, amount, config.getMchId());
            logger.info("微信支付配置：apiPrivateKey长度={}，apiCert长度={}，apiV3Key长度={}",
                    config.getApiPrivateKey() != null ? config.getApiPrivateKey().length() : 0,
                    config.getApiCert() != null ? config.getApiCert().length() : 0,
                    config.getApiV3Key() != null ? config.getApiV3Key().length() : 0);

            // 构建微信支付配置
            PrivateKey privateKey = getPrivateKey(config.getApiPrivateKey());
            if (privateKey == null) {
                logger.error("从商户API私钥中提取PrivateKey对象失败");
                return null;
            }

            String merchantSerialNumber = getMerchantSerialNumber(config.getApiCert());
            if (merchantSerialNumber == null) {
                logger.error("从商户API证书中提取商户序列号失败");
                return null;
            }

            logger.info("商户序列号：{}", merchantSerialNumber);

            Config payConfig = new RSAAutoCertificateConfig.Builder()
                    .merchantId(config.getMchId())
                    .privateKey(privateKey)
                    .merchantSerialNumber(merchantSerialNumber)
                    .apiV3Key(config.getApiV3Key())
                    .build();

            // 创建Native支付服务
            NativePayService nativePayService = new NativePayService.Builder().config(payConfig).build();

            // 构建请求参数
            PrepayRequest request = new PrepayRequest();
            request.setOutTradeNo(orderNo);
            request.setDescription(description);
            request.setNotifyUrl(notifyUrl);

            Amount payAmount = new Amount();
            payAmount.setTotal(amount);
            payAmount.setCurrency("CNY");
            request.setAmount(payAmount);

            logger.info("调用微信支付统一下单接口，请求参数：outTradeNo={}, description={}, notifyUrl={}, amount={}",
                    orderNo, description, notifyUrl, amount);

            // 调用统一下单接口
            PrepayResponse response = nativePayService.prepay(request);

            logger.info("Native支付订单创建成功，订单号：{}，code_url：{}", orderNo, response.getCodeUrl());

            return response.getCodeUrl();
        } catch (Exception e) {
            logger.error("创建Native支付订单失败，订单号：{}", orderNo, e);
            logger.error("异常类型：{}，异常信息：{}", e.getClass().getName(), e.getMessage());
            if (e.getCause() != null) {
                logger.error("根本原因：{}，根本原因信息：{}", e.getCause().getClass().getName(), e.getCause().getMessage());
            }
            return null;
        }
    }

    /**
     * 从商户API私钥中提取PrivateKey对象
     */
    private PrivateKey getPrivateKey(String apiPrivateKey) {
        try {
            // 移除PEM格式的头尾
            String privateKeyPEM = apiPrivateKey
                    .replace("-----BEGIN PRIVATE KEY-----", "")
                    .replace("-----END PRIVATE KEY-----", "")
                    .replaceAll("\\s", "");

            // 解码Base64
            byte[] keyBytes = Base64.getDecoder().decode(privateKeyPEM);

            // 生成PrivateKey对象
            PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(keyBytes);
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            return keyFactory.generatePrivate(keySpec);
        } catch (Exception e) {
            logger.error("从商户API私钥中提取PrivateKey对象失败", e);
            return null;
        }
    }

    /**
     * 从商户API证书中提取商户序列号
     */
    private String getMerchantSerialNumber(String apiCert) {
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            X509Certificate certificate = (X509Certificate) factory.generateCertificate(
                    new ByteArrayInputStream(apiCert.getBytes(StandardCharsets.UTF_8)));
            return certificate.getSerialNumber().toString(16).toUpperCase();
        } catch (Exception e) {
            logger.error("从商户API证书中提取商户序列号失败", e);
            return null;
        }
    }
}
