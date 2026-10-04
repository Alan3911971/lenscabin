package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.saas.service.WechatPayConfigService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * 微信支付回调Controller
 * 处理微信支付回调，自动到账额度
 */
@Controller
@RequestMapping("/api/wechat-pay")
public class WechatPayCallbackController {

    private final WechatPayConfigService configService;
    private final QuotaPurchaseRepository purchaseRepo;
    private final WholesaleQuotaTryonRepository wTryonRepo;
    private final WholesaleQuotaModelRepository wModelRepo;
    private final StoreQuotaPurchaseRepository storePurchaseRepo;
    private final StoreQuotaTryonRepository sTryonRepo;
    private final StoreQuotaModelRepository sModelRepo;

    public WechatPayCallbackController(WechatPayConfigService configService,
                                        QuotaPurchaseRepository purchaseRepo,
                                        WholesaleQuotaTryonRepository wTryonRepo,
                                        WholesaleQuotaModelRepository wModelRepo,
                                        StoreQuotaPurchaseRepository storePurchaseRepo,
                                        StoreQuotaTryonRepository sTryonRepo,
                                        StoreQuotaModelRepository sModelRepo) {
        this.configService = configService;
        this.purchaseRepo = purchaseRepo;
        this.wTryonRepo = wTryonRepo;
        this.wModelRepo = wModelRepo;
        this.storePurchaseRepo = storePurchaseRepo;
        this.sTryonRepo = sTryonRepo;
        this.sModelRepo = sModelRepo;
    }

    /**
     * 微信支付回调接口
     * 接收微信支付的回调通知，处理支付结果，自动到账额度
     */
    @PostMapping("/callback")
    public ResponseEntity<Map<String, String>> callback(@RequestBody Map<String, Object> payload) {
        Map<String, String> result = new HashMap<>();
        try {
            // 解析回调数据
            String outTradeNo = (String) payload.get("out_trade_no");
            String transactionId = (String) payload.get("transaction_id");
            String tradeState = (String) payload.get("trade_state");
            BigDecimal totalFee = payload.get("total_fee") != null ?
                    new BigDecimal(payload.get("total_fee").toString()) : BigDecimal.ZERO;

            if (outTradeNo == null || outTradeNo.isEmpty()) {
                result.put("code", "FAIL");
                result.put("message", "缺少订单号");
                return ResponseEntity.badRequest().body(result);
            }

            // 判断是商家购买还是门店购买
            if (outTradeNo.startsWith("FACTORY_")) {
                // 商家购买额度 - 新格式：FACTORY_{storeId}_{timestamp}
                String[] parts = outTradeNo.split("_");
                if (parts.length >= 3) {
                    // 新格式：直接增加门店额度
                    Long storeId = Long.parseLong(parts[1]);
                    processStoreRechargeDirect(storeId, "TRYON", 1, transactionId, tradeState);
                } else {
                    // 旧格式：通过购买记录ID处理
                    Long purchaseId = Long.parseLong(outTradeNo.replace("FACTORY_", ""));
                    processFactoryPurchase(purchaseId, transactionId, tradeState, totalFee);
                }
            } else if (outTradeNo.startsWith("STORE_")) {
                // 门店购买额度
                Long purchaseId = Long.parseLong(outTradeNo.replace("STORE_", ""));
                processStorePurchase(purchaseId, transactionId, tradeState, totalFee);
            } else if (outTradeNo.startsWith("LC")) {
                // P0-1 修复：C 端/门店后台充值 Native 单（LC 前缀），remark 记录为 "微信支付订单号：LC..."
                // 按 remark 尾匹配订单号定位购买记录，自动到账
                StoreQuotaPurchase purchase = storePurchaseRepo.findAll().stream()
                        .filter(p -> p.getRemark() != null && p.getRemark().endsWith(outTradeNo))
                        .findFirst()
                        .orElse(null);
                if (purchase != null) {
                    processStorePurchase(purchase.getId(), transactionId, tradeState, totalFee);
                } else {
                    result.put("code", "FAIL");
                    result.put("message", "LC订单未找到购买记录: " + outTradeNo);
                    return ResponseEntity.ok(result);
                }
            }

            result.put("code", "SUCCESS");
            result.put("message", "处理成功");
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            result.put("code", "FAIL");
            result.put("message", "处理失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    /**
     * 处理商家购买额度的支付回调
     */
    private void processFactoryPurchase(Long purchaseId, String transactionId,
                                         String tradeState, BigDecimal totalFee) {
        QuotaPurchase purchase = purchaseRepo.findById(purchaseId).orElse(null);
        // P0-1 修复：生成端写 PENDING 而非 UNPAID；已 PAID 防重复到账
        if (purchase == null || "PAID".equals(purchase.getPaymentStatus())) {
            return;
        }

        if ("SUCCESS".equals(tradeState)) {
            // 支付成功，更新购买记录
            purchase.setPaymentStatus("PAID");
            purchase.setOperator("微信支付自动到账");
            purchaseRepo.save(purchase);

            // 自动到账额度
            Long factoryId = purchase.getFactoryId();
            if ("TRYON".equals(purchase.getQuotaType())) {
                WholesaleQuotaTryon wqt = wTryonRepo.findByFactoryId(factoryId).orElseGet(() -> {
                    WholesaleQuotaTryon n = new WholesaleQuotaTryon();
                    n.setFactoryId(factoryId);
                    return n;
                });
                wqt.setBalance(wqt.getBalance() + purchase.getTryonAmount());
                wqt.setTotalPurchased(wqt.getTotalPurchased() + purchase.getTryonAmount());
                wTryonRepo.save(wqt);
            } else {
                WholesaleQuotaModel wqm = wModelRepo.findByFactoryId(factoryId).orElseGet(() -> {
                    WholesaleQuotaModel n = new WholesaleQuotaModel();
                    n.setFactoryId(factoryId);
                    return n;
                });
                wqm.setBalance(wqm.getBalance() + purchase.getModelAmount());
                wqm.setTotalPurchased(wqm.getTotalPurchased() + purchase.getModelAmount());
                wModelRepo.save(wqm);
            }
        }
    }

    /**
     * 处理门店购买额度的支付回调
     */
    private void processStorePurchase(Long purchaseId, String transactionId,
                                       String tradeState, BigDecimal totalFee) {
        StoreQuotaPurchase purchase = storePurchaseRepo.findById(purchaseId).orElse(null);
        // P0-1 修复：生成端写 PENDING 而非 UNPAID；已 PAID 防重复到账
        if (purchase == null || "PAID".equals(purchase.getPaymentStatus())) {
            return;
        }

        if ("SUCCESS".equals(tradeState)) {
            // 支付成功，更新购买记录
            purchase.setPaymentStatus("PAID");
            purchase.setConfirmedBy("微信支付自动到账");
            purchase.setConfirmedAt(LocalDateTime.now());
            storePurchaseRepo.save(purchase);

            // 自动到账额度
            Long storeId = purchase.getStoreId();
            if ("TRYON".equals(purchase.getQuotaType())) {
                StoreQuotaTryon s = sTryonRepo.findByStoreId(storeId).orElseGet(() -> {
                    StoreQuotaTryon n = new StoreQuotaTryon();
                    n.setStoreId(storeId);
                    return n;
                });
                s.setBalance(s.getBalance() + purchase.getTryonAmount());
                s.setTotalRecharged(s.getTotalRecharged() + purchase.getTryonAmount());
                sTryonRepo.save(s);
            } else {
                StoreQuotaModel s = sModelRepo.findByStoreId(storeId).orElseGet(() -> {
                    StoreQuotaModel n = new StoreQuotaModel();
                    n.setStoreId(storeId);
                    return n;
                });
                s.setBalance(s.getBalance() + purchase.getModelAmount());
                s.setTotalRecharged(s.getTotalRecharged() + purchase.getModelAmount());
                sModelRepo.save(s);
            }
        }
    }

    /**
     * 直接增加门店额度（用于新格式的订单号 FACTORY_{storeId}_{timestamp}）
     */
    private void processStoreRechargeDirect(Long storeId, String quotaType, Integer amount,
                                             String transactionId, String tradeState) {
        if (!"SUCCESS".equals(tradeState)) {
            return;
        }

        if ("TRYON".equals(quotaType)) {
            StoreQuotaTryon s = sTryonRepo.findByStoreId(storeId).orElseGet(() -> {
                StoreQuotaTryon n = new StoreQuotaTryon();
                n.setStoreId(storeId);
                n.setBalance(0);
                n.setTotalRecharged(0);
                return n;
            });
            s.setBalance(s.getBalance() + amount);
            s.setTotalRecharged(s.getTotalRecharged() + amount);
            sTryonRepo.save(s);
        } else {
            StoreQuotaModel s = sModelRepo.findByStoreId(storeId).orElseGet(() -> {
                StoreQuotaModel n = new StoreQuotaModel();
                n.setStoreId(storeId);
                n.setBalance(0L);
                n.setTotalRecharged(0L);
                return n;
            });
            s.setBalance(s.getBalance() + amount.longValue());
            s.setTotalRecharged(s.getTotalRecharged() + amount.longValue());
            sModelRepo.save(s);
        }
    }

    /**
     * 模拟支付回调（用于测试）
     */
    @PostMapping("/mock-callback")
    public ResponseEntity<Map<String, String>> mockCallback(@RequestParam String outTradeNo) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("out_trade_no", outTradeNo);
        payload.put("transaction_id", "MOCK_" + System.currentTimeMillis());
        payload.put("trade_state", "SUCCESS");
        payload.put("total_fee", "0.01");
        return callback(payload);
    }
}
