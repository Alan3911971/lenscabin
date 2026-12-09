package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.StoreQuotaModel;
import com.lenscabin.common.entity.StoreQuotaPurchase;
import com.lenscabin.common.entity.StoreQuotaTryon;
import com.lenscabin.common.repository.StoreQuotaModelRepository;
import com.lenscabin.common.repository.StoreQuotaPurchaseRepository;
import com.lenscabin.common.repository.StoreQuotaTryonRepository;
import com.lenscabin.saas.service.AiCreditOrderService;
import com.lenscabin.saas.service.QuotaLedgerService;
import com.lenscabin.saas.service.WechatPayService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 微信支付结果通知（V2）
 *
 * P0-2 修复要点（2026-10-27）：
 * 1. 接收格式：V2 通知是 text/xml，原实现用 @RequestBody Map 按 JSON 收，真实通知必 415，永远到不了业务逻辑。
 * 2. 验签：原实现只看 trade_state，任何人 POST 一个 JSON 就能白拿额度。现在先验 sign，不通过一律拒绝。
 * 3. 金额核对：total_fee 必须等于订单应付（totalAmount × 100），不等则拒绝入账。
 * 4. 幂等：状态置 PAID 用原子 UPDATE（影响 0 行 = 已处理），不做「查-改-写」。
 * 5. 入账原子性：抢状态 + 加余额 + 写流水在同一事务，任一步失败整体回滚。
 * 6. 已删除 /mock-callback 测试后门；FACTORY_/STORE_ 旧采购单格式停用。
 */
@Controller
@RequestMapping("/api/wechat-pay")
public class WechatPayCallbackController {

    private static final Logger logger = LoggerFactory.getLogger(WechatPayCallbackController.class);

    private final WechatPayService wechatPayService;
    private final TransactionTemplate txTemplate;
    private final StoreQuotaPurchaseRepository storePurchaseRepo;
    private final StoreQuotaTryonRepository sTryonRepo;
    private final StoreQuotaModelRepository sModelRepo;
    private final QuotaLedgerService quotaLedger;
    private final AiCreditOrderService aiCreditOrderService;

    public WechatPayCallbackController(WechatPayService wechatPayService,
                                       PlatformTransactionManager txManager,
                                       StoreQuotaPurchaseRepository storePurchaseRepo,
                                       StoreQuotaTryonRepository sTryonRepo,
                                       StoreQuotaModelRepository sModelRepo,
                                       QuotaLedgerService quotaLedger,
                                       AiCreditOrderService aiCreditOrderService) {
        this.wechatPayService = wechatPayService;
        // TransactionTemplate 不是 Boot 自动配置的 Bean，必须由事务管理器构造
        this.txTemplate = new TransactionTemplate(txManager);
        this.storePurchaseRepo = storePurchaseRepo;
        this.sTryonRepo = sTryonRepo;
        this.sModelRepo = sModelRepo;
        this.quotaLedger = quotaLedger;
        this.aiCreditOrderService = aiCreditOrderService;
    }

    /**
     * 微信支付结果通知入口
     * 必须返回 XML，微信只在收到 return_code=SUCCESS 时停止重试
     */
    @PostMapping(value = "/callback", produces = "application/xml;charset=UTF-8")
    @ResponseBody
    public String callback(@RequestBody(required = false) String rawBody) {
        logger.info("[微信回调] 收到通知，bodyLength={}", rawBody == null ? 0 : rawBody.length());

        if (rawBody == null || rawBody.trim().isEmpty()) {
            return xmlFail("空请求体");
        }

        Map<String, String> p;
        try {
            p = wechatPayService.parseXml(rawBody);
        } catch (Exception e) {
            logger.error("[微信回调] XML 解析异常", e);
            return xmlFail("XML解析失败");
        }

        if (!"SUCCESS".equals(p.get("return_code"))) {
            logger.error("[微信回调] return_code 非 SUCCESS：{}", p.get("return_msg"));
            return xmlFail("通信标识失败");
        }

        // 验签：不通过绝不入账
        if (!wechatPayService.verifyNotifySign(p)) {
            logger.error("[微信回调] 验签失败，拒绝处理，outTradeNo={}", p.get("out_trade_no"));
            return xmlFail("验签失败");
        }

        String outTradeNo = p.get("out_trade_no");
        String transactionId = p.get("transaction_id");
        String resultCode = p.get("result_code");
        String totalFee = p.get("total_fee");

        logger.info("[微信回调] 验签通过 outTradeNo={} transactionId={} resultCode={} totalFee={}",
                outTradeNo, transactionId, resultCode, totalFee);

        if (outTradeNo == null || outTradeNo.trim().isEmpty()) {
            logger.error("[微信回调] 缺少 out_trade_no");
            return xmlFail("缺少订单号");
        }
        outTradeNo = outTradeNo.trim();

        // 支付失败通知：确认收到但不入账
        if (!"SUCCESS".equals(resultCode)) {
            logger.warn("[微信回调] 支付未成功，不入账 outTradeNo={} errCode={} errDesc={}",
                    outTradeNo, p.get("err_code"), p.get("err_code_des"));
            return xmlSuccess();
        }

        try {
            if (outTradeNo.startsWith("AIC")) {
                // AI 积分购买：验签已过，金额由服务层核对，幂等靠订单状态原子翻转
                String err = aiCreditOrderService.handlePaidNotify(outTradeNo, transactionId, totalFee);
                if (err != null) {
                    logger.error("[微信回调] AI积分入账被拒 outTradeNo={} reason={}", outTradeNo, err);
                    return xmlFail(err);
                }
                return xmlSuccess();
            }
            if (outTradeNo.startsWith("LC")) {
                return handleStoreRecharge(outTradeNo, transactionId, totalFee);
            }
            if (outTradeNo.startsWith("STORE_") || outTradeNo.startsWith("FACTORY_")) {
                // 「工厂与门店各自对 SaaS 结算」已生效，旧采购单链路不再入账
                logger.warn("[微信回调] 旧采购单格式已停用，不入账 outTradeNo={}", outTradeNo);
                return xmlFail("旧订单格式已停用");
            }
            logger.error("[微信回调] 未知订单号前缀，不入账 outTradeNo={}", outTradeNo);
            return xmlFail("未知订单号格式");
        } catch (Exception e) {
            logger.error("[微信回调] 处理异常 outTradeNo={}", outTradeNo, e);
            return xmlFail("处理异常");
        }
    }

    /**
     * 门店充值到账（LC 前缀）
     */
    private String handleStoreRecharge(String outTradeNo, String transactionId, String totalFee) {
        List<StoreQuotaPurchase> found = storePurchaseRepo.findByRemarkEndingWithOrderByIdDesc(outTradeNo);
        if (found.isEmpty()) {
            logger.error("[微信回调] 未找到购买记录 outTradeNo={}", outTradeNo);
            return xmlFail("订单不存在");
        }
        StoreQuotaPurchase purchase = found.get(0);

        // 幂等：已 PAID 直接确认，不重复加额度
        if ("PAID".equals(purchase.getPaymentStatus())) {
            logger.info("[微信回调] 订单已处理，幂等返回 outTradeNo={}", outTradeNo);
            return xmlSuccess();
        }
        if (purchase.getTotalAmount() == null) {
            logger.error("[微信回调] 订单金额为空，无法核对 outTradeNo={} purchaseId={}", outTradeNo, purchase.getId());
            return xmlFail("订单金额缺失");
        }
        if (totalFee == null || totalFee.trim().isEmpty()) {
            logger.error("[微信回调] 缺少 total_fee outTradeNo={}", outTradeNo);
            return xmlFail("缺少金额");
        }

        BigDecimal paidFen;
        BigDecimal expectFen;
        try {
            paidFen = new BigDecimal(totalFee.trim());
            expectFen = purchase.getTotalAmount().multiply(BigDecimal.valueOf(100));
        } catch (NumberFormatException e) {
            logger.error("[微信回调] 金额格式非法 totalFee={} outTradeNo={}", totalFee, outTradeNo);
            return xmlFail("金额格式非法");
        }
        if (expectFen.compareTo(paidFen) != 0) {
            logger.error("[微信回调] 金额不符，拒绝入账 outTradeNo={} purchaseId={} 应付={}分 实付={}分",
                    outTradeNo, purchase.getId(), expectFen.toPlainString(), paidFen.toPlainString());
            return xmlFail("金额不符");
        }

        final String txId = transactionId == null ? "-" : transactionId;
        boolean tryon = "TRYON".equals(purchase.getQuotaType());
        int tryonAmount = purchase.getTryonAmount() == null ? 0 : purchase.getTryonAmount();
        long modelAmount = purchase.getModelAmount() == null ? 0L : purchase.getModelAmount();

        Boolean done = txTemplate.execute(status -> {
            // 抢占处理权：只有「当前不是 PAID」的那一次能拿到 1
            int claimed = storePurchaseRepo.markPaidAtomic(
                    purchase.getId(), "微信支付自动到账[" + txId + "]", LocalDateTime.now());
            if (claimed == 0) {
                logger.info("[微信回调] 并发重复通知，已跳过 outTradeNo={}", outTradeNo);
                return true;
            }

            ensureQuotaRow(purchase.getStoreId(), tryon);

            // 入账统一走总闸：原子加余额 + 写 lc_quota_topup 台账，同一事务
            // paymentRef 用 out_trade_no，重复通知时由 payment_ref 幂等挡住双重入账
            QuotaLedgerService.CreditResult r = quotaLedger.creditStore(
                    purchase.getStoreId(), purchase.getQuotaType(),
                    tryon ? tryonAmount : modelAmount,
                    "WECHAT_PAY", outTradeNo,
                    purchase.getUnitPrice(), purchase.getTotalAmount(),
                    null, "微信支付",
                    "微信支付到账，订单号 " + outTradeNo + "（微信单号 " + txId + "）");

            logger.info("[微信回调] 入账成功 storeId={} quotaType={} amount={} outTradeNo={} topupId={} balanceAfter={} applied={}",
                    purchase.getStoreId(), purchase.getQuotaType(),
                    tryon ? tryonAmount : modelAmount, outTradeNo,
                    r.getTopupId(), r.getBalanceAfter(), r.isApplied());
            return true;
        });

        return Boolean.TRUE.equals(done) ? xmlSuccess() : xmlFail("入账失败");
    }

    /**
     * 兜底建行。正常路径 QuotaLedgerService.ensureStoreRow 已做，
     * 这里保留是为了让历史上从未充值过的门店在首笔支付时也不会因缺少额度行而失败。
     */
    private void ensureQuotaRow(Long storeId, boolean tryon) {
        try {
            if (tryon) {
                if (sTryonRepo.findByStoreId(storeId).isPresent()) {
                    return;
                }
                StoreQuotaTryon n = new StoreQuotaTryon();
                n.setStoreId(storeId);
                n.setBalance(0);
                n.setTotalRecharged(0);
                sTryonRepo.saveAndFlush(n);
            } else {
                if (sModelRepo.findByStoreId(storeId).isPresent()) {
                    return;
                }
                StoreQuotaModel n = new StoreQuotaModel();
                n.setStoreId(storeId);
                n.setBalance(0L);
                n.setTotalRecharged(0L);
                sModelRepo.saveAndFlush(n);
            }
        } catch (Exception e) {
            // 并发下唯一约束冲突，说明行已被其它线程建好，忽略即可
            logger.warn("[微信回调] 并发创建额度行冲突 storeId={} tryon={}", storeId, tryon);
        }
    }

    private String xmlSuccess() {
        return "<xml><return_code><![CDATA[SUCCESS]]></return_code>"
                + "<return_msg><![CDATA[OK]]></return_msg></xml>";
    }

    private String xmlFail(String msg) {
        return "<xml><return_code><![CDATA[FAIL]]></return_code>"
                + "<return_msg><![CDATA[" + safeCdata(msg) + "]]></return_msg></xml>";
    }

    private String safeCdata(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("]]>", "]]&gt;");
    }
}
