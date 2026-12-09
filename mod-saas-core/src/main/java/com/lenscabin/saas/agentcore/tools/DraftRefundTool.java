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
 * 生成退款/补偿方案草稿（唯一会产出售后草稿的工具）。
 *
 * ── 为什么不直接退款 ─────────────────────────────────────────────────
 * 退款会真的把钱退回去，退错了追都追不回来。
 * 本工具只往 `ai_refund_compensate_draft` 写 PENDING 草稿，
 * 必须店长审核通过才执行退款/补偿。
 *
 * ── 为什么要强校验 solution 和 reason ─────────────────────────────────
 * 售后方案如果没有依据，审核的人无从判断该不该批。
 * 所以「为什么会出问题」和「怎么处理」都是硬必填，
 * 而且 solution 必须写够 15 字 —— 短于这个长度基本等于没说处理方式。
 */
@Component
public class DraftRefundTool implements AgentTool {

    @Override
    public String name() {
        return "draft_refund_plan";
    }

    @Override
    public String description() {
        return "生成待店长确认的退款/补偿方案草稿（唯一能产出售后草稿的工具）。"
                + "说清问题原因、归类问题类型、给出处理方案与金额。"
                + "本工具不会真的退款，草稿需在页面上由店长审核。";
    }

    @Override
    public String argsExample() {
        // 不写具体姓名与金额：模型会把示例里的假金额当成真实退款额抄进方案
        return "{\"orderNo\":\"单据号，没有就留空\",\"customerName\":\"客户真实姓名\","
                + "\"customerPhone\":\"客户真实手机号\",\"refundType\":\"退货退款\",\"amount\":\"单据上的真实金额\","
                + "\"compensationType\":\"补偿方式，没有就留空\",\"problemType\":\"加工失误\","
                + "\"reason\":\"依据工具返回的原因，说清问题出在哪一步\","
                + "\"solution\":\"怎么处理、多久能好、谁承担费用\"}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) {
        // 用 val() 而不是 nvl()：nvl 是显示辅助（null →「—」），拿它判空会让必填校验失效
        String orderNo = val(args, "orderNo");
        String customerName = val(args, "customerName");
        String customerPhone = val(args, "customerPhone");
        String rawType = val(args, "refundType");
        String compensationType = val(args, "compensationType");
        String problemType = val(args, "problemType");
        String reason = val(args, "reason");
        String solution = val(args, "solution");

        List<String> errors = new ArrayList<>();
        if (customerName.isEmpty()) {
            errors.add("customerName 为空。必须写客户姓名，方案要落到具体的人");
        }
        if (reason.length() < 10) {
            errors.add("reason 太短（" + reason.length() + " 字，至少 10 字）。"
                    + "必须说清问题出在哪一步（验光/加工/物流/使用），审核的人要凭这个定责");
        }
        if (solution.length() < 15) {
            errors.add("solution 太短（" + solution.length() + " 字，至少 15 字）。"
                    + "必须写清怎么处理、多久能好、谁承担费用，例如「免费重新加工并包邮寄回，工期 3 天」");
        }
        String refundType = normalizeRefundType(rawType);
        if (rawType.isEmpty()) {
            errors.add("refundType 为空。必须写明处理方式：退货退款 / 换货"
                    + "（不提供仅退款：退款一律走退货，退货运费由顾客自行承担）");
        } else if (refundType == null) {
            errors.add("refundType「" + rawType + "」不可用。只能写：退货退款 / 换货"
                    + "（不提供仅退款：退款一律走退货，退货运费由顾客自行承担）");
        }

        BigDecimal amount = money(args.get("amount"));
        if (amount.compareTo(BigDecimal.ZERO) < 0) {
            errors.add("金额不能为负");
        }

        if (!errors.isEmpty()) {
            StringBuilder sb = new StringBuilder("✗ 草稿未生成（" + errors.size() + " 项要改）：\n");
            for (String e : errors) sb.append("  · ").append(e).append('\n');
            sb.append("改完参数后重新调用 draft_refund_plan。\n");
            return sb.toString();
        }

        Long id;
        try {
            ctx.jdbc.update(
                    "INSERT INTO ai_refund_compensate_draft (store_id, agent_type, draft_status, created_by,"
                            + " order_no, customer_name, customer_phone, refund_type, amount,"
                            + " compensation_type, problem_type, reason, solution, created_at, updated_at)"
                            + " VALUES (?, 'CUSTOMER_SERVICE', 'PENDING', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())",
                    ctx.storeId, ctx.userId,
                    orderNo.isEmpty() ? null : orderNo, customerName,
                    customerPhone.isEmpty() ? null : customerPhone,
                    refundType, amount,
                    compensationType.isEmpty() ? null : compensationType,
                    problemType.isEmpty() ? null : problemType,
                    reason, solution);
            id = ctx.jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        } catch (Exception e) {
            return "✗ 草稿写入失败：" + e.getMessage() + "。请去掉参数里的特殊字符后重试。";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("✓ 已生成售后方案草稿 #").append(id).append("（不会自动退款，需店长审核）\n");
        sb.append("────────────────\n");
        sb.append("客户：").append(customerName)
          .append(customerPhone.isEmpty() ? "" : " " + customerPhone).append('\n');
        if (!orderNo.isEmpty()) sb.append("订单：").append(orderNo).append('\n');
        sb.append("处理类型：").append(refundTypeName(refundType)).append('\n');
        if (amount.compareTo(BigDecimal.ZERO) > 0) sb.append("涉及金额：¥").append(amount).append('\n');
        if (!compensationType.isEmpty()) sb.append("补偿方式：").append(compensationType).append('\n');
        if (!problemType.isEmpty()) sb.append("问题归类：").append(problemType).append('\n');
        sb.append("原因：").append(reason).append('\n');
        sb.append("方案：").append(solution).append('\n');
        sb.append("────────────────\n");
        sb.append("下一步：直接输出 FINAL，把这套方案讲给店长，并说明需要他审核。");
        return sb.toString();
    }

    /** 取参：null、空白、占位「—」都视为缺失 */
    private static String val(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) return "";
        String s = String.valueOf(v).trim();
        return "—".equals(s) || "-".equals(s) ? "" : s;
    }

    /**
     * 中文说法归一化。顺序重要：先判「退货」，否则「退货退款」会命中「退款」。
     * 2026-11-24：不再接受「仅退款」（退款一律走退货、退货运费顾客承担），传了直接判为不可用。
     */
    private static String normalizeRefundType(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        String s = raw.toUpperCase();
        if (s.contains("仅退") || s.contains("ONLY_REFUND")) return null;
        if (s.contains("退货") || s.contains("RETURN")) return "RETURN";
        if (s.contains("换货") || s.contains("换") || s.contains("EXCHANGE")) return "EXCHANGE";
        return null;
    }

    private static String refundTypeName(String t) {
        if ("EXCHANGE".equals(t)) return "换货";
        return "退货退款";
    }

    private static BigDecimal money(Object v) {
        if (v == null) return BigDecimal.ZERO;
        try {
            return new BigDecimal(String.valueOf(v).trim());
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }
}
