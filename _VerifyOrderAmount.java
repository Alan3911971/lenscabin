/**
 * 验证 MerchantAppAiController.confirm() 修复后的金额逻辑
 * 不依赖 Spring，纯复现那段 BigDecimal 运算，断言输出。
 */
import java.math.BigDecimal;

public class _VerifyOrderAmount {

    static BigDecimal nvl(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    /** 与 MerchantAppAiController.confirm() 中改后的逻辑逐行一致 */
    static BigDecimal[] compute(BigDecimal draftTotalAmount, BigDecimal framePrice,
                                BigDecimal lensPrice, BigDecimal processingFee) {
        BigDecimal declaredAmount = nvl(draftTotalAmount);
        BigDecimal fee = nvl(processingFee);

        BigDecimal goodsTotal = BigDecimal.ZERO;
        if (framePrice != null && framePrice.compareTo(BigDecimal.ZERO) > 0) {
            goodsTotal = goodsTotal.add(framePrice);
        }
        if (lensPrice != null && lensPrice.compareTo(BigDecimal.ZERO) > 0) {
            goodsTotal = goodsTotal.add(lensPrice);
        }
        if (goodsTotal.compareTo(BigDecimal.ZERO) == 0) {
            goodsTotal = declaredAmount.subtract(fee);
            if (goodsTotal.compareTo(BigDecimal.ZERO) < 0) goodsTotal = BigDecimal.ZERO;
        }
        goodsTotal = goodsTotal.add(fee);

        BigDecimal discount = goodsTotal.subtract(declaredAmount);
        // [actualPayAmount, totalAmount, discountAmount]
        return new BigDecimal[]{declaredAmount, goodsTotal, discount};
    }

    /** 修复前的旧逻辑：items 用 framePrice/lensPrice，算出的 actual 覆盖实收 */
    static BigDecimal oldActual(BigDecimal framePrice, BigDecimal lensPrice, BigDecimal fee) {
        BigDecimal g = BigDecimal.ZERO;
        g = g.add(framePrice == null ? BigDecimal.ZERO : framePrice);
        g = g.add(lensPrice == null ? BigDecimal.ZERO : lensPrice);
        return g.add(fee == null ? BigDecimal.ZERO : fee);
    }

    static int pass = 0, fail = 0;

    static void check(String name, BigDecimal actual, BigDecimal expected) {
        boolean ok = actual.compareTo(expected) == 0;
        if (ok) pass++; else fail++;
        System.out.printf("%s %s  实际=%s  期望=%s%n",
                ok ? "[PASS]" : "[FAIL]", name,
                actual.stripTrailingZeros().toPlainString(),
                expected.stripTrailingZeros().toPlainString());
    }

    public static void main(String[] args) {
        System.out.println("=== 场景1：导购口述实收 918，价格字段全为 0（真实主流场景）===");
        BigDecimal[] r1 = compute(new BigDecimal("918.00"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        System.out.println("  修复前入库 = " + oldActual(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO) + " 元  ← 这就是资损");
        check("实收金额", r1[0], new BigDecimal("918.00"));
        check("原价合计兜底=实收", r1[1], new BigDecimal("918.00"));
        check("折扣(应为0)", r1[2], BigDecimal.ZERO);

        System.out.println("\n=== 场景2：加工费 50（口径对齐 OrderService: total=商品原价+加工费, actual=折后商品+加工费）===");
        BigDecimal[] r2 = compute(new BigDecimal("918.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("50"));
        check("实收金额", r2[0], new BigDecimal("918.00"));
        check("原价合计(918含50加工费, 与手动开单同口径)", r2[1], new BigDecimal("918.00"));
        check("折扣(应为0)", r2[2], BigDecimal.ZERO);

        System.out.println("\n=== 场景2b：有真实单价 1200 + 加工费 50，实收 918 ===");
        BigDecimal[] r2b = compute(new BigDecimal("918.00"), new BigDecimal("800"), new BigDecimal("400"), new BigDecimal("50"));
        check("实收金额", r2b[0], new BigDecimal("918.00"));
        check("原价合计(1200+50=1250)", r2b[1], new BigDecimal("1250"));
        check("折扣(1250-918=332)", r2b[2], new BigDecimal("332"));

        System.out.println("\n=== 场景3：有真实单价 镜架800+镜片400=1200，导购打折后实收 918 ===");
        BigDecimal[] r3 = compute(new BigDecimal("918.00"), new BigDecimal("800"), new BigDecimal("400"), BigDecimal.ZERO);
        check("实收金额(保持918不被改写)", r3[0], new BigDecimal("918.00"));
        check("原价合计(1200)", r3[1], new BigDecimal("1200"));
        check("折扣(1200-918=282)", r3[2], new BigDecimal("282"));

        System.out.println("\n=== 场景4：实收 0（应被业务层拦截，不进支付）===");
        BigDecimal[] r4 = compute(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        check("实收=0(触发 <=0 校验)", r4[0], BigDecimal.ZERO);
        boolean blocked = r4[0].compareTo(BigDecimal.ZERO) <= 0;
        System.out.println((blocked ? "[PASS]" : "[FAIL]") + " 0元单被拦截: " + blocked);
        if (blocked) pass++; else fail++;

        System.out.println("\n=== 场景5：null 安全（草稿字段全 null 不 NPE）===");
        BigDecimal[] r5 = compute(null, null, null, null);
        check("实收=0不崩", r5[0], BigDecimal.ZERO);

        System.out.printf("%n结果: PASS=%d  FAIL=%d%n", pass, fail);
        if (fail > 0) System.exit(1);
    }
}
