package com.lenscabin.saas.service;

import com.lenscabin.common.entity.PurchaseOrder;
import com.lenscabin.common.entity.PurchasePayment;
import com.lenscabin.common.repository.PurchasePaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * 门店采购付款流水服务 (PROC-10)
 * 每笔付款登记写入 lc_purchase_payment,形成可追溯的付款流水
 */
@Service
public class PurchasePaymentService {

    private static final Logger log = LoggerFactory.getLogger(PurchasePaymentService.class);

    private final PurchasePaymentRepository paymentRepo;

    public PurchasePaymentService(PurchasePaymentRepository paymentRepo) {
        this.paymentRepo = paymentRepo;
    }

    /**
     * 登记一笔付款流水
     *
     * @param po            采购单
     * @param payAmount     本次支付金额
     * @param settlementType 结算方式 MONTHLY/QUARTERLY/CASH/WEEKLY
     * @param paymentStatus 本次支付后状态 UNPAID/INSTALLMENT/FULL
     * @param method        支付方式 CASH/BANK/ALIPAY/WECHAT
     * @param operator      操作人
     * @param remark        备注
     */
    @Transactional
    public PurchasePayment record(PurchaseOrder po, BigDecimal payAmount,
                                  String settlementType, String paymentStatus,
                                  String method, String operator, String remark) {
        PurchasePayment p = new PurchasePayment();
        p.setPurchaseOrderId(po.getId());
        p.setOrderNo(po.getOrderNo());
        p.setStoreId(po.getStoreId());
        p.setPayAmount(payAmount != null ? payAmount : BigDecimal.ZERO);
        p.setSettlementType(settlementType);
        p.setPaymentStatus(paymentStatus);
        p.setMethod(method);
        p.setOperator(operator);
        p.setRemark(remark);
        return paymentRepo.save(p);
    }

    /** 查询某采购单的付款流水(新→旧) */
    @Transactional(readOnly = true)
    public List<PurchasePayment> listByPurchaseOrder(Long purchaseOrderId) {
        return paymentRepo.findByPurchaseOrderIdOrderByCreatedAtDesc(purchaseOrderId);
    }

    /** 查询某门店的全部付款流水(新→旧) */
    @Transactional(readOnly = true)
    public List<PurchasePayment> listByStore(Long storeId) {
        return paymentRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
    }

    /** 统计某采购单累计已付金额 */
    @Transactional(readOnly = true)
    public BigDecimal sumPaidByPurchaseOrder(Long purchaseOrderId) {
        return paymentRepo.findByPurchaseOrderIdOrderByCreatedAtDesc(purchaseOrderId).stream()
                .map(p -> p.getPayAmount() != null ? p.getPayAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
