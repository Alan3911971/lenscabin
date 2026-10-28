package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentToolContext;

/**
 * 触达通道体检 —— 只查「这条通道现在到底能不能真发、能发给多少人」。
 *
 * 存在的理由（2026-10-28 生产实测）：
 * · 会员 16 人：10 人有公众号 openid、11 人有手机、0 人有邮箱（表里根本没有 email 列）
 * · 微信好友池 345 人：phone 100% 为空，且只有 1 个号在线
 * 门店方案里最容易吹的牛就是「触达 500 人」。所有发送工具在生成待确认单时
 * 都必须把这个真实数字写进去，让人一眼看出「确认下去会发给几个人」。
 */
final class ChannelProbe {

    private ChannelProbe() {
    }

    static long friends(AgentToolContext ctx) {
        return count(ctx, "SELECT COUNT(*) FROM lc_wx_contact WHERE store_id=?", ctx.storeId);
    }

    static long friendsInGroups(AgentToolContext ctx, String groupFilter) {
        if (groupFilter == null || groupFilter.trim().isEmpty()) return friends(ctx);
        // groupFilter 用逗号分隔的分组名，SQL 侧用 FIND_IN_SET 不适用（含中文逗号风险），
        // 这里逐个分组累加，分组数量很少（<20），不会成为瓶颈。
        long sum = 0;
        for (String g : groupFilter.split("[,，]")) {
            String name = g.trim();
            if (name.isEmpty()) continue;
            sum += count(ctx, "SELECT COUNT(*) FROM lc_wx_contact WHERE store_id=? AND group_name=?",
                    ctx.storeId, name);
        }
        return sum == 0 ? friends(ctx) : sum;
    }

    static long onlineAccounts(AgentToolContext ctx) {
        return count(ctx, "SELECT COUNT(*) FROM lc_wx_agent_account WHERE store_id=? AND status='ONLINE'",
                ctx.storeId);
    }

    static String onlineAccountNames(AgentToolContext ctx) {
        try {
            StringBuilder sb = new StringBuilder();
            ctx.jdbc.queryForList(
                            "SELECT name FROM lc_wx_agent_account WHERE store_id=? AND status='ONLINE' ORDER BY id DESC LIMIT 3",
                            ctx.storeId)
                    .forEach(r -> {
                        if (sb.length() > 0) sb.append('、');
                        sb.append(MemberQueryTool.nvl(r.get("name")));
                    });
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    static long openidMembers(AgentToolContext ctx) {
        return count(ctx,
                "SELECT COUNT(*) FROM lc_store_member WHERE store_id=? AND status='ACTIVE' "
                        + "AND wechat_openid IS NOT NULL AND wechat_openid<>''", ctx.storeId);
    }

    static long phoneMembers(AgentToolContext ctx) {
        return count(ctx,
                "SELECT COUNT(*) FROM lc_store_member WHERE store_id=? AND status='ACTIVE' "
                        + "AND phone IS NOT NULL AND phone<>''", ctx.storeId);
    }

    static boolean mpConfigured(AgentToolContext ctx) {
        return count(ctx,
                "SELECT COUNT(*) FROM lc_store_wechat_config WHERE store_id=? "
                        + "AND mp_app_id IS NOT NULL AND mp_app_id<>'' "
                        + "AND mp_app_secret IS NOT NULL AND mp_app_secret<>''", ctx.storeId) > 0;
    }

    /** 短信服务商是否已配置（库里约定键名 sms.*，未配则明确报「未开通」，不许假装发成功） */
    static boolean smsConfigured(AgentToolContext ctx) {
        try {
            return count(ctx,
                    "SELECT COUNT(*) FROM lc_saas_config WHERE config_key LIKE 'sms.%' "
                            + "AND config_value IS NOT NULL AND config_value<>''") > 0;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean emailConfigured(AgentToolContext ctx) {
        try {
            return count(ctx,
                    "SELECT COUNT(*) FROM lc_saas_config WHERE config_key='mail.username' "
                            + "AND config_value IS NOT NULL AND config_value<>''") > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** 会员表是否有邮箱列 —— 没有就是「0 人可达」，不能靠想象 */
    static boolean memberHasEmailColumn(AgentToolContext ctx) {
        try {
            return count(ctx,
                    "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() "
                            + "AND TABLE_NAME='lc_store_member' AND COLUMN_NAME='email'") > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static long count(AgentToolContext ctx, String sql, Object... args) {
        try {
            Long v = ctx.jdbc.queryForObject(sql, Long.class, args);
            return v == null ? 0 : v;
        } catch (Exception e) {
            return 0;
        }
    }
}
