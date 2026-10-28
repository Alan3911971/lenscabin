package com.lenscabin.admin.service.agentcore.tools;

import com.lenscabin.admin.service.agentcore.AgentTool;
import com.lenscabin.admin.service.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

import static com.lenscabin.admin.service.agentcore.tools.MemberQueryTool.nvl;

/**
 * 优惠券查询（只读）。营销方案里「用哪张券、还剩多少张」靠它。
 */
@Component
public class CouponQueryTool implements AgentTool {

    @Override
    public String name() {
        return "query_coupons";
    }

    @Override
    public String description() {
        return "查询本店优惠券：券标题、类型、门槛/面额、已发/已用/剩余张数、有效期。"
                + "设计营销活动选券时用；查会员、查库存不要用这个。";
    }

    @Override
    public String argsExample() {
        return "{\"status\":\"ACTIVE\"}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) throws Exception {
        String status = args.get("status") == null ? "ACTIVE" : String.valueOf(args.get("status"));

        StringBuilder sb = new StringBuilder();
        sb.append("【优惠券】status=").append(status).append('\n');

        List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                "SELECT id, title, coupon_type, threshold_amount, discount_amount, discount_rate, "
                        + "total_quantity, issued_quantity, used_quantity, start_time, end_time "
                        + "FROM lc_coupon WHERE store_id=? AND status=? "
                        + "ORDER BY id DESC LIMIT 20",
                ctx.storeId, status);
        if (rows.isEmpty()) {
            sb.append("没有符合条件的券（若需要发券，先让运营在后台创建券，不能直接编造券ID）\n");
            return sb.toString();
        }
        for (Map<String, Object> r : rows) {
            sb.append("  #").append(r.get("id")).append(' ').append(nvl(r.get("title")))
              .append("｜类型 ").append(nvl(r.get("coupon_type")))
              .append("｜门槛 ").append(nvl(r.get("threshold_amount")))
              .append(" 面额 ").append(nvl(r.get("discount_amount")))
              .append(" 折扣率 ").append(nvl(r.get("discount_rate")))
              .append("｜已发 ").append(nvl(r.get("issued_quantity")))
              .append(" 已用 ").append(nvl(r.get("used_quantity")))
              .append(" 剩余 ").append(remain(r))
              .append("｜有效期 ").append(nvl(r.get("start_time"))).append(" ~ ").append(nvl(r.get("end_time")))
              .append('\n');
        }
        sb.append("（发券需要 couponId，就是上面的 #数字）");
        return sb.toString();
    }

    private long remain(Map<String, Object> r) {
        long total = toLong(r.get("total_quantity"));
        long issued = toLong(r.get("issued_quantity"));
        return Math.max(0, total - issued);
    }

    private long toLong(Object o) {
        return o == null ? 0 : ((Number) o).longValue();
    }
}
