package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.entity.SpectacleOrder;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 渠道退款 amount.total 口径：必须等于原支付单金额，不能拿商品原价合计冒充 */
class MerchantRefundTotalTest {

    private SpectacleOrder order(String total, String actual) {
        SpectacleOrder o = new SpectacleOrder();
        o.setTotalAmount(new BigDecimal(total));
        o.setActualPayAmount(new BigDecimal(actual));
        return o;
    }

    private PaymentRecord record(String platform, String amount) {
        PaymentRecord pr = new PaymentRecord();
        pr.setPlatform(platform);
        pr.setAmount(new BigDecimal(amount));
        return pr;
    }

    @Test
    void aiCustomItemOrderUsesPaymentRecordAmount() {
        SpectacleOrder o = order("288.00", "565.00");
        List<PaymentRecord> records = List.of(record("WECHAT", "565.00"));
        assertEquals(new BigDecimal("565.00"),
                MerchantRefundController.resolveChannelTotal(o, records, "WECHAT"));
    }

    @Test
    void fallsBackToActualPayAmountWhenNoMatchingPlatformRecord() {
        SpectacleOrder o = order("288.00", "565.00");
        assertEquals(new BigDecimal("565.00"),
                MerchantRefundController.resolveChannelTotal(o, List.of(record("ALIPAY", "100.00")), "WECHAT"));
    }

    @Test
    void fallsBackToTotalAmountWhenActualPayMissing() {
        SpectacleOrder o = new SpectacleOrder();
        o.setTotalAmount(new BigDecimal("0.01"));
        assertEquals(new BigDecimal("0.01"),
                MerchantRefundController.resolveChannelTotal(o, List.of(), "WECHAT"));
    }
}
