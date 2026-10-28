package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentTool;
import com.lenscabin.saas.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.intArg;
import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.maskPhone;
import static com.lenscabin.saas.agentcore.tools.MemberQueryTool.nvl;

/**
 * 营销圈人（只读）—— 营销 Agent 的入口工具。
 *
 * ── 为什么单独做这个工具，而不是复用 query_members ────────────────
 * query_members 只答「有多少会员」。真做营销要回答的是「这批人能不能真的触达、
 * 走哪个通道、有多少人收得到」。门店最容易踩的坑就是「方案写了发给 500 人，
 * 实际只能发出去 10 个」。所以本工具必须同时返回：
 *   命中人数 + 每个通道的真实可达人数 + 样本名单。
 *
 * ── 三条硬事实（2026-10-28 生产库实测，方案里必须尊重）────────────
 * 1. lc_wx_contact（微信好友池）有 345 人，但 phone 列 100% 为空 →
 *    好友池无法与会员库按手机号关联，只能按昵称泛触达，做不了「李伟你的眼镜该换了」。
 * 2. 会员表 16 人里只有 10 人有公众号 openid、11 人有手机、0 人有邮箱（表无 email 列）。
 * 3. 所以精准营销只对少数人成立，泛触达靠微信个人号。工具如实报数，不许美化。
 */
@Component
public class SegmentAudienceTool implements AgentTool {

    @Override
    public String name() {
        return "segment_audience";
    }

    @Override
    public String description() {
        return "圈定营销人群并返回每个通道的真实可达人数。"
                + "preset 可选：SLEEPING(沉睡未到店) / REPURCHASE(配镜到期该换镜) / HIGH_VALUE(高价值) / "
                + "NEW(新客) / ALL(全部活跃会员) / WECHAT_FRIENDS(微信好友池)。"
                + "做任何营销方案前必须先调这个，用它的数字作为方案依据；"
                + "它的返回里已经包含微信个人号/公众号/短信/邮件四个通道各自能触达多少人。";
    }

    @Override
    public String argsExample() {
        return "{\"preset\":\"REPURCHASE\",\"days\":365,\"sample\":8}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) throws Exception {
        String preset = nvl(args.get("preset")).toUpperCase();
        if ("—".equals(preset)) preset = "ALL";
        int days = intArg(args, "days", 0);
        int sample = Math.min(Math.max(intArg(args, "sample", 8), 1), 15);
        Long sid = ctx.storeId;

        StringBuilder sb = new StringBuilder();
        sb.append("【圈人结果 preset=").append(preset).append("】\n");

        // ── 微信好友池（无论选什么 preset 都要报，它是泛触达的唯一底座）──
        appendFriendPool(sb, ctx, sid);

        if ("WECHAT_FRIENDS".equals(preset)) {
            appendFriendSample(sb, ctx, sid, sample);
            return sb.toString();
        }

        // ── 会员侧筛选 ──
        String where;
        Object[] params;
        String label;
        switch (preset) {
            case "SLEEPING": {
                int d = days > 0 ? days : 90;
                where = "AND (last_visit_at IS NULL OR last_visit_at < DATE_SUB(NOW(), INTERVAL ? DAY))";
                params = new Object[]{sid, d};
                label = "沉睡会员（超过 " + d + " 天未到店，含从未到店）";
                break;
            }
            case "REPURCHASE": {
                int d = days > 0 ? days : 365;
                // 配镜到期：取该会员最近一次成功订单时间，超过 d 天视为该换镜
                where = "AND EXISTS (SELECT 1 FROM lc_spectacle_order o WHERE o.store_id=m.store_id "
                        + "AND (o.member_id=m.id OR (m.phone<>'' AND o.consumer_phone=m.phone)) "
                        + "AND COALESCE(o.pay_time,o.created_at) < DATE_SUB(NOW(), INTERVAL ? DAY))";
                params = new Object[]{sid, d};
                label = "配镜到期会员（上次配镜超过 " + d + " 天）";
                break;
            }
            case "HIGH_VALUE": {
                where = "AND (member_level IN ('GOLD','PLATINUM','DIAMOND') OR points >= 500)";
                params = new Object[]{sid};
                label = "高价值会员（金卡及以上或积分≥500）";
                break;
            }
            case "NEW": {
                int d = days > 0 ? days : 30;
                where = "AND created_at >= DATE_SUB(NOW(), INTERVAL ? DAY)";
                params = new Object[]{sid, d};
                label = "近 " + d + " 天新增会员";
                break;
            }
            default: {
                where = "";
                params = new Object[]{sid};
                label = "全部活跃会员";
            }
        }

        String baseSql = "FROM lc_store_member m WHERE m.store_id=? AND m.status='ACTIVE' " + where;

        Long hit = ctx.jdbc.queryForObject("SELECT COUNT(*) " + baseSql, Long.class, params);
        hit = hit == null ? 0L : hit;
        sb.append("\n会员侧命中：").append(hit).append(" 人 —— ").append(label).append('\n');

        if (hit == 0) {
            sb.append("该人群为空。\n");
            // 只给「0 人」模型会束手无策，甚至答成「做不了」。
            // 补一个可解释的事实（最近一单在什么时候），它就能说清「为什么是 0」。
            if ("REPURCHASE".equals(preset)) {
                try {
                    Object last = ctx.jdbc.queryForObject(
                            "SELECT MAX(COALESCE(pay_time,created_at)) FROM lc_spectacle_order WHERE store_id=?",
                            Object.class, sid);
                    if (last != null) {
                        sb.append("参考：本店最近一笔配镜订单在 ").append(shortDate(last))
                                .append("，即目前没有超过 ").append(days > 0 ? days : 365)
                                .append(" 天未配镜的会员。这不是数据丢了，是确实还没到期。\n");
                    } else {
                        sb.append("参考：本店还没有任何配镜订单记录，所以算不出「配镜到期」。\n");
                    }
                } catch (Exception ignore) {
                }
            }
            // 直接在这里换一个能用的 preset 再算一次。
            // 为什么不把「换人群」交给模型做：实测它会在两个 preset 之间来回打转
            // （REPURCHASE→SLEEPING→REPURCHASE），把轮数烧光，最后连发送单都没生成。
            // 圈人是一次性决策，工具内联兜底最省事。
            appendFallbackAudience(sb, ctx, sid, preset, sample);
            return sb.toString();
        }

        // 命中人群里，各通道的可达数
        Long withOpenid = ctx.jdbc.queryForObject(
                "SELECT COUNT(*) " + baseSql + " AND m.wechat_openid IS NOT NULL AND m.wechat_openid<>''",
                Long.class, params);
        Long withPhone = ctx.jdbc.queryForObject(
                "SELECT COUNT(*) " + baseSql + " AND m.phone IS NOT NULL AND m.phone<>''",
                Long.class, params);
        sb.append("  其中可走公众号（有 openid）：").append(withOpenid == null ? 0 : withOpenid).append(" 人\n");
        sb.append("  其中可走短信（有手机号）：").append(withPhone == null ? 0 : withPhone).append(" 人\n");

        // 样本
        List<Map<String, Object>> list = ctx.jdbc.queryForList(
                "SELECT m.name, m.phone, m.member_level, m.points, m.last_visit_at, "
                        + "(SELECT MAX(COALESCE(o.pay_time,o.created_at)) FROM lc_spectacle_order o "
                        + " WHERE o.store_id=m.store_id AND (o.member_id=m.id OR (m.phone<>'' AND o.consumer_phone=m.phone))) AS last_order "
                        + baseSql + " ORDER BY m.last_visit_at IS NULL DESC, m.last_visit_at ASC LIMIT ?",
                append(params, sample));

        if (!list.isEmpty()) {
            sb.append("样本（最多 ").append(sample).append(" 条）：\n");
            for (Map<String, Object> r : list) {
                sb.append("  - ").append(nvl(r.get("name")))
                        .append(" / ").append(nvl(r.get("member_level")))
                        .append(" / 积分 ").append(nvl(r.get("points")))
                        .append(" / 末次到店 ").append(shortDate(r.get("last_visit_at")))
                        .append(" / 末次配镜 ").append(shortDate(r.get("last_order")))
                        .append(" / ").append(maskPhone(nvl(r.get("phone"))))
                        .append('\n');
            }
        }

        // 配镜到期场景补一句人话，方便模型直接写进方案
        if ("REPURCHASE".equals(preset)) {
            sb.append("提示：这批人是眼镜店复购率最高的一群 —— 度数变化+镜片老化是真实需求，"
                    + "文案要落在「该复查度数了」，不要写成打折促销。\n");
        }
        return sb.toString();
    }

    private void appendFriendPool(StringBuilder sb, AgentToolContext ctx, Long sid) {
        try {
            Long poolTotal = ctx.jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_wx_contact WHERE store_id=?", Long.class, sid);
            Long poolPhone = ctx.jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_wx_contact WHERE store_id=? AND phone IS NOT NULL AND phone<>''",
                    Long.class, sid);
            poolTotal = poolTotal == null ? 0 : poolTotal;
            poolPhone = poolPhone == null ? 0 : poolPhone;
            sb.append("微信好友池：").append(poolTotal).append(" 人");
            if (poolTotal > 0 && poolPhone == 0) {
                sb.append("（手机号 0 条 —— 无法与会员库关联，只能按微信备注名泛触达，")
                        .append("文案里不能出现具体消费金额/上次配镜时间这类个人化信息）");
            } else if (poolPhone > 0) {
                sb.append("（其中 ").append(poolPhone).append(" 人有手机号，可与会员库关联）");
            }
            sb.append('\n');

            // 在线账号：没有在线账号，个人号群发根本发不出去
            List<Map<String, Object>> accs = ctx.jdbc.queryForList(
                    "SELECT name, status, IFNULL(contact_total,0) AS c FROM lc_wx_agent_account "
                            + "WHERE store_id=? ORDER BY (status='ONLINE') DESC, id DESC LIMIT 5", sid);
            int online = 0;
            StringBuilder accLine = new StringBuilder();
            for (Map<String, Object> a : accs) {
                boolean on = "ONLINE".equals(String.valueOf(a.get("status")));
                if (on) online++;
                accLine.append(on ? "●" : "○").append(nvl(a.get("name")))
                        .append('(').append(nvl(a.get("status"))).append(')').append(' ');
            }
            sb.append("微信执行账号：").append(online).append(" 个在线");
            if (accLine.length() > 0) sb.append("  ").append(accLine);
            if (online == 0) {
                sb.append("\n  ⚠ 当前没有在线微信号 —— 个人号群发只能生成待确认单，")
                        .append("要真发必须先在「微信营销 Agent」里手机扫码上线。");
            }
            sb.append('\n');
        } catch (Exception e) {
            sb.append("微信好友池：读取失败（").append(e.getMessage()).append("）\n");
        }

        // 公众号 / 短信 / 邮件通道体检（一次给全，省模型再查一轮）
        try {
            Long openidAll = ctx.jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_store_member WHERE store_id=? AND status='ACTIVE' "
                            + "AND wechat_openid IS NOT NULL AND wechat_openid<>''", Long.class, sid);
            Long phoneAll = ctx.jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_store_member WHERE store_id=? AND status='ACTIVE' "
                            + "AND phone IS NOT NULL AND phone<>''", Long.class, sid);
            Integer mpCfg = ctx.jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_store_wechat_config WHERE store_id=? "
                            + "AND mp_app_id IS NOT NULL AND mp_app_id<>'' "
                            + "AND mp_app_secret IS NOT NULL AND mp_app_secret<>''", Integer.class, sid);
            sb.append("通道体检：公众号 ").append(mpCfg != null && mpCfg > 0 ? "已配置" : "未配置")
                    .append("（可触达 ").append(openidAll == null ? 0 : openidAll).append(" 人）")
                    .append("｜短信 ").append(phoneAll == null ? 0 : phoneAll).append(" 人可用")
                    .append("｜邮件 0 人可用（会员表无邮箱字段）")
                    .append('\n');
        } catch (Exception e) {
            sb.append("通道体检失败：").append(e.getMessage()).append('\n');
        }
    }

    /**
     * 圈人命中 0 时的内联兜底：按 SLEEPING → ALL 顺序找一个有人的群体，一次给全。
     *
     * 为什么不把「换人群」留给模型：实测它会在 REPURCHASE 与 SLEEPING 之间来回打转
     * （#1 REPURCHASE 0人 → #2 SLEEPING 4人 → #3 又回到 REPURCHASE），把 5 轮预算烧光，
     * 最后连发送单都没生成。圈人是一次性决策，在工具里一次做完最稳。
     */
    private void appendFallbackAudience(StringBuilder sb, AgentToolContext ctx, Long sid,
                                        String triedPreset, int sample) {
        String[][] fallbacks = {
                {"SLEEPING", "沉睡会员（超过 90 天未到店）",
                        "AND (m.last_visit_at IS NULL OR m.last_visit_at < DATE_SUB(NOW(), INTERVAL 90 DAY))"},
                {"ALL", "全部活跃会员", ""}
        };
        for (String[] f : fallbacks) {
            if (f[0].equals(triedPreset)) continue;
            try {
                String where = "FROM lc_store_member m WHERE m.store_id=? AND m.status='ACTIVE' " + f[2];
                Long c = ctx.jdbc.queryForObject("SELECT COUNT(*) " + where, Long.class, sid);
                long n = c == null ? 0 : c;
                if (n == 0) continue;

                sb.append("\n→ 已自动改查【").append(f[0]).append("】：").append(f[1])
                        .append(" 命中 ").append(n).append(" 人，可用。\n");
                Long openid = ctx.jdbc.queryForObject(
                        "SELECT COUNT(*) " + where + " AND m.wechat_openid IS NOT NULL AND m.wechat_openid<>''",
                        Long.class, sid);
                Long phone = ctx.jdbc.queryForObject(
                        "SELECT COUNT(*) " + where + " AND m.phone IS NOT NULL AND m.phone<>''",
                        Long.class, sid);
                sb.append("  其中可走公众号 ").append(openid == null ? 0 : openid)
                        .append(" 人，可走短信 ").append(phone == null ? 0 : phone).append(" 人。\n");

                List<Map<String, Object>> list = ctx.jdbc.queryForList(
                        "SELECT m.name, m.phone, m.member_level, m.last_visit_at " + where
                                + " ORDER BY m.last_visit_at IS NULL DESC, m.last_visit_at ASC LIMIT ?",
                        sid, sample);
                for (Map<String, Object> r : list) {
                    sb.append("  - ").append(nvl(r.get("name")))
                            .append(" / ").append(nvl(r.get("member_level")))
                            .append(" / 末次到店 ").append(shortDate(r.get("last_visit_at")))
                            .append(" / ").append(maskPhone(nvl(r.get("phone")))).append('\n');
                }
                sb.append("【人群已定】请直接用这批人继续：调一次 draft_campaign，"
                        + "它会在合规检查通过后直接生成待确认发送单。"
                        + "不要再调 segment_audience 换 preset 重查 —— 多绕一轮就出不了结果。\n");
                return;
            } catch (Exception ignore) {
            }
        }
        sb.append("\n→ 备用人群（SLEEPING / ALL）也都是 0 人：本店还没有可触达的会员。\n");
        sb.append("这种情况如实告诉店长「需要先积累会员」，不要编造人群。\n");
    }

    private void appendFriendSample(StringBuilder sb, AgentToolContext ctx, Long sid, int sample) {
        try {
            List<Map<String, Object>> rows = ctx.jdbc.queryForList(
                    "SELECT contact_name, group_name FROM lc_wx_contact WHERE store_id=? "
                            + "ORDER BY id ASC LIMIT ?", sid, sample);
            if (!rows.isEmpty()) {
                sb.append("好友样本：");
                for (Map<String, Object> r : rows) {
                    sb.append(nvl(r.get("contact_name"))).append("（").append(nvl(r.get("group_name"))).append("） ");
                }
                sb.append('\n');
            }
            List<Map<String, Object>> groups = ctx.jdbc.queryForList(
                    "SELECT group_name, COUNT(*) c FROM lc_wx_contact WHERE store_id=? "
                            + "GROUP BY group_name ORDER BY c DESC LIMIT 10", sid);
            if (!groups.isEmpty()) {
                sb.append("分组分布：");
                for (Map<String, Object> g : groups) {
                    sb.append(nvl(g.get("group_name"))).append('=').append(nvl(g.get("c"))).append("  ");
                }
                sb.append('\n');
            }
        } catch (Exception e) {
            sb.append("好友样本读取失败：").append(e.getMessage()).append('\n');
        }
    }

    private static Object[] append(Object[] a, Object extra) {
        Object[] r = new Object[a.length + 1];
        System.arraycopy(a, 0, r, 0, a.length);
        r[a.length] = extra;
        return r;
    }

    /** LocalDateTime 直接 toString 会带 T，模型容易照抄进文案 */
    static String shortDate(Object o) {
        if (o == null) return "—";
        String s = String.valueOf(o).replace('T', ' ');
        return s.length() > 10 ? s.substring(0, 10) : s;
    }
}
