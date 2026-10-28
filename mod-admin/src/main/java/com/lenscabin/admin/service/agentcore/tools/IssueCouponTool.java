package com.lenscabin.admin.service.agentcore.tools;

import com.lenscabin.admin.service.agentcore.AgentTool;
import com.lenscabin.admin.service.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

import static com.lenscabin.admin.service.agentcore.tools.MemberQueryTool.nvl;

/**
 * 发券（高危，只登记不执行）。
 *
 * 为什么在这里做「参数体检」：agent 很容易拿错的券ID或超发。
 * 在登记阶段就把「券不存在 / 跨门店 / 剩余不足」拦掉，
 * 人工确认时看到的是一条已经验过货的动作，而不是让用户替模型兜底。
 */
@Component
public class IssueCouponTool implements AgentTool {

    @Override
    public String name() {
        return "issue_coupon";
    }

    @Override
    public String description() {
        return "【高危·需人工确认】向指定客群批量发券。调用前必须先用 query_coupons 拿到真实 couponId，"
                + "并用 query_members 确认客群规模。本工具只生成待确认卡片，不会真的发出去。";
    }

    @Override
    public String argsExample() {
        return "{\"couponId\":12,\"audience\":\"沉睡90天以上会员\",\"size\":50,\"reason\":\"唤醒回流\"}";
    }

    @Override
    public boolean dangerous() {
        return true;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) throws Exception {
        // 危险工具不会被执行到（引擎侧已拦截），这里只做参数体检供确认文案使用
        Object couponId = args.get("couponId");
        if (couponId == null) {
            throw new NonRetryable("缺少 couponId，先用 query_coupons 查券");
        }
        List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                "SELECT id, title, total_quantity, issued_quantity FROM lc_coupon WHERE id=? AND store_id=?",
                couponId, ctx.storeId);
        if (rows.isEmpty()) {
            throw new NonRetryable("券 #" + couponId + " 不存在或不属于本门店");
        }
        Map<String, Object> c = rows.get(0);
        long remain = ((Number) c.get("total_quantity")).longValue()
                - ((Number) c.get("issued_quantity")).longValue();
        int size = 0;
        try {
            size = (int) Math.round(Double.parseDouble(nvl(args.get("size"))));
        } catch (Exception ignore) {
        }
        if (size <= 0) {
            throw new NonRetryable("缺少发放人数 size");
        }
        if (size > remain) {
            throw new NonRetryable("券 #" + couponId + " 剩余 " + remain + " 张，不够发 " + size + " 人");
        }
        return "OK";
    }

    @Override
    public String confirmText(Map<String, Object> args) {
        return "向「" + nvl(args.get("audience")) + "」发放优惠券 #" + nvl(args.get("couponId"))
                + " 共 " + nvl(args.get("size")) + " 张；目的：" + nvl(args.get("reason"));
    }
}
