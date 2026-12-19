package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentTool;
import com.lenscabin.saas.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.nvl;

/**
 * 生成预开单草稿（唯一会产出开单草稿的工具）。
 *
 * ── 为什么不直接开单 ─────────────────────────────────────────────
 * 开单意味着钱，一旦写进正式单据就会走到加工、收款、发货。
 * 本工具只往 `ai_sales_agent_order_draft` 写一条 **PENDING 草稿**，
 * 必须由店长在页面上审核通过才会转成正式单。
 * 闸门在代码层：这个工具根本拿不到写正式单据的入口。
 *
 * ── 为什么要校验金额 ─────────────────────────────────────────────
 * 模型算总价会算错（漏掉加工费、把折扣算成负数）。金额错了会直接损失钱，
 * 所以这里由代码统一算出 total_amount，不接受模型口算的结果，
 * 只接受它逐项报上来的单价。
 */
@Component
public class DraftOrderTool implements AgentTool {

    @Override
    public String name() {
        return "draft_order";
    }

    @Override
    public String description() {
        return "生成待店长确认的预开单草稿（唯一能产出开单草稿的工具）。"
                + "把客户、镜架、镜片、加工费、推荐理由逐项报上来，系统自动算总价。"
                + "本工具不会真的开单，草稿需在页面上由店长审核。";
    }

    @Override
    public String argsExample() {
        // 示例里不写具体姓名与价格：实测模型会把示例中的假价格当成真实价格抄进草稿，
        // 开单场景下那就是直接报错价。一律用描述性占位符。
        return "{\"customerName\":\"会员真实姓名\",\"customerPhone\":\"会员真实手机号\","
                + "\"frameName\":\"在售清单里的镜架原名\",\"framePrice\":\"清单里该镜架的零售价\","
                + "\"lensName\":\"在售清单里的镜片原名\",\"lensPrice\":\"清单里该镜片的零售价\","
                + "\"processingFee\":\"加工费，没有就填 0\",\"discountAmount\":\"折扣金额，没打折就填 0\","
                + "\"discountReason\":\"给折扣才填理由，没打折留空\","
                + "\"recommendReason\":\"结合历史配镜记录说明为什么推荐这一套\","
                + "\"pickupMethod\":\"到店自提\"}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) {
        // 注意：一律用 val() 取参，不能用 nvl()。
        // nvl() 是显示辅助（null → 「—」），拿它判空会让必填校验全部失效 ——
        // 模型漏传字段时拿到的是「—」，isEmpty() 为 false，闸门直接被绕过。
        String customerName = val(args, "customerName");
        String customerPhone = val(args, "customerPhone");
        String frameName = val(args, "frameName");
        String lensName = val(args, "lensName");
        String recommendReason = val(args, "recommendReason");
        String discountReason = val(args, "discountReason");
        String pickupMethod = val(args, "pickupMethod");
        String paymentMethod = val(args, "paymentMethod");

        List<String> errors = new ArrayList<>();
        if (customerName.isEmpty()) {
            errors.add("customerName 为空。必须写客户姓名；新客就写他报的名字");
        }
        if (customerPhone.isEmpty()) {
            errors.add("customerPhone 为空。必须写手机号，后续取镜通知和配镜档案都靠它");
        }
        if (frameName.isEmpty() && lensName.isEmpty()) {
            errors.add("镜架和镜片至少要有一个。只换镜片就只报镜片，只买镜架就只报镜架");
        }
        if (recommendReason.length() < 10) {
            errors.add("recommendReason 太短（" + recommendReason.length() + " 字，至少 10 字）。"
                    + "必须说清楚为什么推这一套，店长要凭这个判断是否采纳");
        }

        BigDecimal framePrice = money(args, "framePrice");
        BigDecimal lensPrice = money(args, "lensPrice");
        BigDecimal processingFee = money(args, "processingFee");
        BigDecimal discountAmount = money(args, "discountAmount");

        if (framePrice.add(lensPrice).compareTo(BigDecimal.ZERO) <= 0) {
            errors.add("镜架或镜片价格至少要有一个 > 0，不能开 0 元单");
        }
        if (discountAmount.compareTo(BigDecimal.ZERO) < 0) {
            errors.add("折扣金额不能为负");
        }
        BigDecimal goods = framePrice.add(lensPrice).add(processingFee);
        if (discountAmount.compareTo(goods) > 0) {
            errors.add("折扣 " + discountAmount + " 超过了商品+加工费合计 " + goods + "，会把总价算成负数");
        }
        if (discountAmount.compareTo(BigDecimal.ZERO) > 0 && discountReason.isEmpty()) {
            errors.add("给了折扣但没写 discountReason。打折必须留理由，否则无从审核");
        }

        if (!errors.isEmpty()) {
            StringBuilder sb = new StringBuilder("✗ 草稿未生成（" + errors.size() + " 项要改）：\n");
            for (String e : errors) sb.append("  · ").append(e).append('\n');
            sb.append("改完参数后重新调用 draft_order。\n");
            return sb.toString();
        }

        // 总价由代码算，不信模型口算
        BigDecimal total = goods.subtract(discountAmount);

        try {
            ctx.jdbc.update(
                    "INSERT INTO ai_sales_agent_order_draft"
                            + " (store_id, agent_type, draft_status, created_by, customer_name, customer_phone,"
                            + " frame_name, frame_price, lens_name, lens_price, processing_fee,"
                            + " discount_amount, discount_reason, total_amount, recommend_reason,"
                            + " payment_method, pickup_method, created_at, updated_at)"
                            + " VALUES (?, 'ORDER_ASSIST', 'PENDING', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())",
                    ctx.storeId, ctx.userId, customerName, customerPhone,
                    frameName, framePrice, lensName, lensPrice, processingFee,
                    discountAmount, discountReason.isEmpty() ? null : discountReason, total,
                    recommendReason,
                    paymentMethod.isEmpty() ? null : paymentMethod,
                    pickupMethod.isEmpty() ? "到店自提" : pickupMethod);
        } catch (Exception e) {
            return "✗ 草稿写入失败：" + e.getMessage() + "。请把参数改简单些（去掉特殊字符）后重试。";
        }

        Long id = ctx.jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        StringBuilder sb = new StringBuilder();
        sb.append("✓ 已生成预开单草稿 #").append(id).append("（不会自动开单，需店长审核）\n");
        sb.append("────────────────\n");
        sb.append("客户：").append(customerName).append(" ").append(customerPhone).append('\n');
        if (!frameName.isEmpty()) sb.append("镜架：").append(frameName).append(" ¥").append(framePrice).append('\n');
        if (!lensName.isEmpty()) sb.append("镜片：").append(lensName).append(" ¥").append(lensPrice).append('\n');
        if (processingFee.compareTo(BigDecimal.ZERO) > 0) {
            sb.append("加工费：¥").append(processingFee).append('\n');
        }
        if (discountAmount.compareTo(BigDecimal.ZERO) > 0) {
            sb.append("折扣：-¥").append(discountAmount).append("（").append(discountReason).append("）\n");
        }
        sb.append("应收合计：¥").append(total).append('\n');
        sb.append("推荐理由：").append(recommendReason).append('\n');
        sb.append("取货方式：").append(pickupMethod.isEmpty() ? "到店自提" : pickupMethod).append('\n');
        sb.append("────────────────\n");
        sb.append("下一步：直接输出 FINAL，把这套配置和理由讲给店长，并说明需要他审核。");
        return sb.toString();
    }

    /** 取参：null、空白、以及模型常用的占位「—」都视为缺失，返回空串 */
    private static String val(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) return "";
        String s = String.valueOf(v).trim();
        return "—".equals(s) || "-".equals(s) ? "" : s;
    }

    private static BigDecimal money(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) return BigDecimal.ZERO;
        try {
            return new BigDecimal(String.valueOf(v).trim());
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }
}
