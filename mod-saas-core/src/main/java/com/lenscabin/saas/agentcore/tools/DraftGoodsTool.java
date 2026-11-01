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
 * 批量建档草稿（唯一会产出建档草稿的工具）。
 *
 * ── 为什么不直接建商品 ─────────────────────────────────────────────
 * 商品一旦进档案库就会出现在开单选品和商城里，选错型号会一路错到客户手上。
 * 本工具只写 `ai_batch_goods_draft` + `ai_batch_goods_item_draft` 的 PENDING 草稿，
 * 必须店长审核通过才转正式商品。
 *
 * ── 为什么不猜价格 ─────────────────────────────────────────────────
 * 建档缺价格时，模型容易编一个"看起来合理"的价。这里允许留空并把
 * parse_confidence 压到低位，让审核的人一眼看出「这个数是猜的」。
 * 宁可留空让人填，也不要编个数让人信。
 */
@Component
public class DraftGoodsTool implements AgentTool {

    @Override
    public String name() {
        return "draft_goods_batch";
    }

    @Override
    public String description() {
        return "生成待店长确认的批量建档草稿（唯一能产出建档草稿的工具）。"
                + "一次可提交 1-20 个商品，逐个写清名称/规格/材质/颜色/建议零售价。"
                + "本工具不会真的建商品，草稿需在页面上由店长审核。";
    }

    @Override
    public String argsExample() {
        return "{\"batchName\":\"2026秋季钛架到货\",\"sourceType\":\"到货清单\","
                + "\"items\":[{\"productName\":\"纯钛镜架 TR-8801\",\"spec\":\"54□18-145\",\"material\":\"纯钛\","
                + "\"color\":\"枪色\",\"brand\":\"川久\",\"suggestedPrice\":680,\"quantity\":10},"
                + "{\"productName\":\"1.67非球面镜片\",\"spec\":\"1.67\",\"material\":\"树脂\","
                + "\"brand\":\"明月\",\"suggestedPrice\":980,\"quantity\":20}]}";
    }

    @Override
    public boolean dangerous() {
        return false;
    }

    @Override
    @SuppressWarnings("unchecked")
    public String execute(Map<String, Object> args, AgentToolContext ctx) {
        // 用 val() 而不是 nvl()：nvl 是显示辅助（null →「—」），拿它判空会让必填校验失效
        String batchName = val(args, "batchName");
        String sourceType = val(args, "sourceType");
        Object itemsObj = args.get("items");

        List<String> errors = new ArrayList<>();
        if (batchName.isEmpty()) {
            errors.add("batchName 为空。必须给这批货起个名字，店长要凭它认这批单");
        }
        if (!(itemsObj instanceof List) || ((List<Object>) itemsObj).isEmpty()) {
            errors.add("items 为空。必须给至少一个商品，格式 [{\"productName\":\"...\",\"suggestedPrice\":680}]");
        }
        if (!errors.isEmpty()) {
            return refuse(errors);
        }

        List<Object> raw = (List<Object>) itemsObj;
        if (raw.size() > 20) {
            errors.add("一次最多 20 个商品，本次给了 " + raw.size() + " 个，请分批提交");
            return refuse(errors);
        }

        List<Map<String, Object>> items = new ArrayList<>();
        List<String> warns = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            Object o = raw.get(i);
            if (!(o instanceof Map)) {
                errors.add("第 " + (i + 1) + " 项不是对象，必须是 {\"productName\":\"...\"} 形式");
                continue;
            }
            Map<String, Object> it = (Map<String, Object>) o;
            String name = val(it, "productName");
            if (name.isEmpty()) {
                errors.add("第 " + (i + 1) + " 项缺 productName");
                continue;
            }
            BigDecimal price = money(it.get("suggestedPrice"));
            if (price.compareTo(BigDecimal.ZERO) <= 0) {
                warns.add("第 " + (i + 1) + " 项「" + name + "」没有建议零售价，已留空并标记为待确认");
            }
            it.put("__name", name);
            it.put("__price", price);
            items.add(it);
        }
        if (!errors.isEmpty()) {
            return refuse(errors);
        }

        String batchNo = "BG" + System.currentTimeMillis();
        Long draftId;
        try {
            ctx.jdbc.update(
                    "INSERT INTO ai_batch_goods_draft (store_id, agent_type, draft_status, created_by,"
                            + " batch_no, total_count, source_type, created_at, updated_at)"
                            + " VALUES (?, 'PRODUCT_IMPORT', 'PENDING', ?, ?, ?, ?, NOW(), NOW())",
                    ctx.storeId, ctx.userId, batchNo, items.size(),
                    sourceType.isEmpty() ? null : sourceType);
            draftId = ctx.jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

            for (Map<String, Object> it : items) {
                BigDecimal price = (BigDecimal) it.get("__price");
                boolean known = price.compareTo(BigDecimal.ZERO) > 0;
                ctx.jdbc.update(
                        "INSERT INTO ai_batch_goods_item_draft (draft_id, store_id, product_name, spec,"
                                + " color, material, shape, brand, suggested_price, quantity, description,"
                                + " parse_confidence, item_status, created_at, updated_at)"
                                + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,'PENDING',NOW(),NOW())",
                        draftId, ctx.storeId, it.get("__name"), nullIf(val(it, "spec")),
                        nullIf(val(it, "color")), nullIf(val(it, "material")),
                        nullIf(val(it, "shape")), nullIf(val(it, "brand")),
                        known ? price : null, intVal(it.get("quantity"), 1),
                        nullIf(val(it, "description")),
                        known ? new BigDecimal("0.90") : new BigDecimal("0.50"));
            }
        } catch (Exception e) {
            return "✗ 草稿写入失败：" + e.getMessage() + "。请去掉名称里的特殊字符后重试。";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("✓ 已生成批量建档草稿 #").append(draftId).append(" 批次号 ").append(batchNo)
          .append("（不会自动建商品，需店长审核）\n");
        sb.append("────────────────\n");
        sb.append("批次：").append(batchName);
        if (!sourceType.isEmpty()) sb.append("（来源 ").append(sourceType).append("）");
        sb.append('\n');
        sb.append("共 ").append(items.size()).append(" 项：\n");
        for (Map<String, Object> it : items) {
            BigDecimal price = (BigDecimal) it.get("__price");
            sb.append("  - ").append(it.get("__name"));
            if (!nvl(it.get("spec")).isEmpty()) sb.append(" ").append(nvl(it.get("spec")));
            if (!nvl(it.get("material")).isEmpty()) sb.append(" ").append(nvl(it.get("material")));
            sb.append(" 建议零售 ").append(price.compareTo(BigDecimal.ZERO) > 0 ? "¥" + price : "待定")
              .append(" × ").append(intVal(it.get("quantity"), 1)).append('\n');
        }
        sb.append("────────────────\n");
        if (!warns.isEmpty()) {
            for (String w : warns) sb.append("△ ").append(w).append('\n');
        }
        sb.append("下一步：直接输出 FINAL，说明这批货的来源与哪些价格还需店长确认。");
        return sb.toString();
    }

    private static String refuse(List<String> errors) {
        StringBuilder sb = new StringBuilder("✗ 草稿未生成（" + errors.size() + " 项要改）：\n");
        for (String e : errors) sb.append("  · ").append(e).append('\n');
        sb.append("改完参数后重新调用 draft_goods_batch。\n");
        return sb.toString();
    }

    private static BigDecimal money(Object v) {
        if (v == null) return BigDecimal.ZERO;
        try {
            return new BigDecimal(String.valueOf(v).trim());
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private static int intVal(Object v, int def) {
        if (v == null) return def;
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static String nullIf(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    /** 取参：null、空白、占位「—」都视为缺失 */
    private static String val(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) return "";
        String s = String.valueOf(v).trim();
        return "—".equals(s) || "-".equals(s) ? "" : s;
    }
}
