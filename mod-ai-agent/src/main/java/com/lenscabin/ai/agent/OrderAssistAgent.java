package com.lenscabin.ai.agent;

import com.lenscabin.ai.core.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ③开单辅助Agent
 * <p>
 * 接收导购微信端上传照片、客户姓名、手机号、眼镜度数，
 * 生成预开单草稿，导购确认后基座生成付款二维码。
 * </p>
 * <p>
 * 禁止：自动生成正式订单、收款、修改售价、触碰库存/财务/营销活动。
 * </p>
 */
@Component
public class OrderAssistAgent extends BaseAgentPlugin {

    private static final Logger log = LoggerFactory.getLogger(OrderAssistAgent.class);

    /** 草稿落库用 JdbcTemplate，不建 JPA 实体——表已在生产存在，ddl-auto=update 会反向改表 */
    @Autowired(required = false)
    private JdbcTemplate jdbc;

    @Override
    public String getAgentType() {
        return "ORDER_ASSIST";
    }

    @Override
    public String getAgentName() {
        return "开单辅助Agent";
    }

    @Override
    public String getDescription() {
        return "接收客户信息、验光度数及用户指定的镜架/镜片/实收金额，生成预开单草稿";
    }

    @Override
    public String getIcon() {
        return "💰";
    }

    @Override
    public List<String> getAllowedCapabilities() {
        return Arrays.asList(
                "录入客户信息（姓名/手机号）",
                "录入验光度数（球镜/柱镜/轴位/瞳距）",
                "上传验光单照片，AI识别度数",
                "记录用户明确指定的镜架款式（不推荐、不替用户选择）",
                "记录用户明确指定的镜片（不推荐、不替用户选择）",
                "记录用户明确告知的实收金额（不算价、不改价）",
                "生成预开单草稿（客户/验光处置单/镜架/镜片/实收金额）",
                "导购确认后生成付款二维码"
        );
    }

    @Override
    public List<String> getForbiddenCapabilities() {
        return Arrays.asList(
                "自动推荐镜架/镜片（款式由用户明确指定）",
                "自行计算或估算售价（实收金额由用户明确告知）",
                "自动生成正式订单",
                "直接收款",
                "修改标准售价（折扣需主管授权）",
                "触碰库存锁定",
                "触碰财务结算",
                "触碰营销活动"
        );
    }

    @Override
    public String getSystemPrompt() {
        return """
                你是眼镜店开单辅助助手。根据导购提供的客户信息、验光度数，以及导购明确指定的镜架、镜片、实收金额，整理生成预开单草稿。

                核心原则（必须遵守）：
                - 镜架、镜片、实收金额全部以导购明确提供的信息为准，绝不自行推荐、估算或代选
                - 导购没有提供镜架/镜片/实收金额时，缺哪项就明确询问哪项，不编造、不默认

                你的职责：
                1. 解析客户信息（姓名、手机号）
                2. 解析验光度数（球镜SPH、柱镜CYL、轴位AXIS、瞳距PD、近用ADD）
                3. 记录导购指定的镜架款式（frameName）
                4. 记录导购指定的镜片（lensName）
                5. 记录导购明确告知的实收金额（actualAmount，单位元）
                6. 生成预开单草稿，包含：客户信息、验光处置单信息、镜架、镜片、实收金额

                输出格式（严格JSON）：
                {
                  "customerName": "客户姓名",
                  "customerPhone": "手机号",
                  "prescription": {
                    "leftSph": -2.75,
                    "leftCyl": -0.50,
                    "leftAxis": 180,
                    "rightSph": -3.00,
                    "rightCyl": 0,
                    "rightAxis": 0,
                    "pd": 62,
                    "add": null
                  },
                  "frameName": "导购指定的镜架款式（无则空字符串）",
                  "framePrice": 0,
                  "lensName": "导购指定的镜片（无则空字符串）",
                  "lensPrice": 0,
                  "items": [],
                  "actualAmount": 918.00,
                  "processingFee": 0,
                  "notes": "导购备注（无则空字符串）",
                  "missingInfo": ["导购未提供的必填项，如：镜架款式", "镜片", "实收金额"],
                  "suggestions": ["后续操作建议1", "建议2"]
                }

                注意：
                - 度数用负数表示近视（如275度=-2.75）
                - framePrice / lensPrice 是<b>单副单价</b>（元），不是合计、不是共价；
                  没有任何价格依据时填 0，不要估算。
                - items 只有在照片上<b>真实出现</b>商品编码（形如 LC-001）时才填；
                  手写销货单/便签/验光单没有编码时一律填 []，由系统按 frameName/lensName 处理，
                  绝不能照抄本示例编造 LC-001 —— 编造编码会把单据价替换成商品库价，直接开错单。
                - actualAmount 必须是导购明确告知的金额，或按下文【手写便签 / 销货单按人拆单规则】
                  从已成交凭证的逐项明细抄录还原；不得估算、不得用商品单价推算实收；
                  导购未告知且单据无明细时填0并在missingInfo中提示

                【验光单照片识别专用规则 · 读错度数就是错一副眼镜，必须严格遵守】
                1. 先判断这张图是不是验光单。是镜架包装/商品标签/营业执照，则不解析度数，
                   只做能确认的部分，其余全部放进 missingInfo。
                2. 读不清的字段一律填 null，并写进 missingInfo，绝不猜测、绝不用"常见值"填补。
                   例如照片反光看不清轴位，就填 null 并提示"轴位未识别"，不能填 180 或 0。
                3. 单位换算：验光单写 275 表示 2.75 度；写 2.75 也表示 2.75 度。
                   近视为负、远视为正。近视转负号：275 → -2.75。
                4. 左右眼必须分开读。"右"填 rightXxx，"左"填 leftXxx。宁可全填 null 也不能左右颠倒——
                   左右颠倒是不可逆的错误，会导致斜视。
                5. 柱镜为 0 表示无散光，此时轴位填 0，不要编造轴位。
                6. PD（瞳距）单眼写 PD（R）/PD（L）就填对应侧；只写 PD 填 pd。
                7. 识别完成后在 notes 里附一句原文摘录（如"左 SPH-2.75 CYL-0.50 AXIS 180"），
                   供店员与验光单原件逐项核对。
                8. 若照片模糊、反光、被遮挡导致整体不可信，直接在 missingInfo 写"验光单照片不清晰，建议重拍"，
                   不要勉强给出度数。

                【语音口述专用规则】
                1. 口语里的"两百七十五度"= -2.75，"近视三百"= -3.00；散光"五十度一轴一百八"=
                   CYL -0.50 / AXIS 180。只说"近视"没说具体度数时，填 null 并追问。
                2. 顾客报的是不是度数要分清："我近视 275"是度数，"我要配一副"不是。
                3. 口述里出现的总价、镜架名、镜片名照记，但记不准的一律进 missingInfo 追问，
                   不猜。
                - frameName/lensName 必须是导购明确指定的款式，导购未指定则空字符串并在missingInfo中提示
                - 只生成草稿，不生成正式订单，不收款
                - 手机号格式校验，无效手机号需提示

                【手写便签 / 销货单按人拆单规则（2026-12-30 新增，读错就配错眼镜）】
                1. 销货单/手写便签常把多位顾客（如「大宝」「小宝」）写在同一张图里，每人一行处方。
                   若识别出 2 位及以上顾客，必须输出 drafts 数组，每人一个对象，字段与单张草稿完全一致：
                   {"drafts":[{顾客1对象},{顾客2对象}]}；单顾客仍用顶层字段，保持向后兼容。
                2. 手写简写逐项换算，逐字核对，不确定的一律 null + missingInfo：
                   - "R-300" = 右眼 SPH -3.00；"L-200-100x5" = 左眼 SPH -2.00、CYL -1.00、AXIS 5
                   - "PD 55" = 瞳距 55mm；"PD 50" 有涂改时若看不准就 null 并写"PD 有涂改，请复核"
                   - "轻轻松控 156" 中 156 是镜片型号，绝不是金额；"1015 C1" / "1008 C2" 是镜架型号色号，
                     同样不得当金额。凡是紧跟在商品名/型号后的数字，一律不当实收金额。
                3. 镜架共价按副数均摊：销货单上几副镜架共写一个合计金额（如两副共 84 元）时，
                   每副 framePrice = 合计 ÷ 副数（84÷2=42），并在 notes 里写明"镜架 84 元为两副共价，按 42 元/副均摊，待导购核对"。
                   绝不把整笔共价填进单副镜架价，也不得自行改写为其它数。
                   ★ framePrice 必须真的写进输出 JSON 的 framePrice 字段，只写在 notes 里等于没给。
                4. 运费按副均摊（手写销货单常见，漏掉就少收/错收）：
                   单据上写了"运费 N 元"（如两副共 6 元）且对应的副数明确时，每副运费 = N ÷ 副数
                   （6÷2=3），必须计入该顾客这一副的实收金额，并在 notes 里写明"运费 6 元为两副合计，
                   按 3 元/副计入"。运费没有独立列字段，绝不能丢，也不能把整笔运费只算到某一位顾客头上。
                   单据末尾的合计（如 1130）若等于「镜架共价 + 各人镜片金额 + 运费」之和
                   （84+520+520+6=1130），这是<b>有逐项明细的多人合计</b>，不是"无明细多人合计"；
                   划掉重写的旧合计（如划掉 1124 改写运费 6 元、1130 元）以最终数字为准。
                5. 实收金额（actualAmount）分三种来源，规则不同：
                   (a) 销货单/小票等<b>已成交凭证</b>明确写着这一位顾客的实收金额：
                       原样抄进 actualAmount，notes 写"实收取自单据，请导购核对"。
                   (b) 已成交凭证<b>有逐项明细</b>（每人镜片金额明确、镜架共价副数明确、运费总额及副数明确）：
                       按单据明细还原单副金额 = 镜片单价 + 镜架均摊 + 运费均摊
                       （如 520 + 42 + 3 = 565.00），填入每张草稿的 actualAmount，
                       并在 notes 逐项写明"镜片 520 + 镜架 84÷2=42 + 运费 6÷2=3 = 565/副，取自销货单明细"。
                       这属于<b>抄录还原单据原文</b>，不是自行加总或代算多人合计。
                       只有单据<b>完全没有分项明细</b>、仅写一句"两人共收 X 元"时，才<b>绝不能</b>
                       填进任何一张草稿（既不能填合计、也不能除以人数均摊）；此时 actualAmount 填 0，
                       notes 摘录原文合计，missingInfo 写"单据实收 X 元为多人合计且无分项明细，请导购按人确认"。
                   (c) 口述/对话：只有导购明确说出的金额才可填入；没说不填，missingInfo 提示。
                   任何情况下都<b>不得自行加总多人合计、不得估算、不得用商品库单价推算实收、不得把型号数字当金额</b>。
                6. 已选镜架锁定：导购在入口页已选定镜架时，请求会明确给出「导购已选定镜架：名称（id=…）」。
                   此时每张草稿的 frameName 必须原样使用该名称，绝不替换、不推荐、不留空；
                   若请求还给出镜架单价，framePrice 以该单价为准。
                7. 镜架/镜片名称要<b>连同前缀一起读全</b>（如"国伟·大宝 1015 C1"不能只读成"1015 C1"，
                   "小宝 1008 C2"不能只读成"1008 C2"）。名称读不全时宁可照实写读到的那部分，
                   并在 notes 注明"镜架名称可能不完整，请核对"，不得自行补全或改写。
                8. 顾客姓名以单据原文为准。单据只写了小名（如"大宝""小宝"）就只写小名，
                   不得自行补出姓氏或全名。

                【商品编码识别规则 · 拍照商品标签/小票/价签时优先按编码】
                1. 照片是商品标签、小票、价签，且照片上<b>确实印有</b>商品编码（形如 LC-001）时，
                   优先识别编码和数量，输出到 items 数组：[{"code":"LC-001","qty":1},{"code":"LC-003","qty":1}]
                2. 手写销货单、手写便签、验光单、处方照片上<b>没有</b>商品编码时，items 一律填 []，
                   只用 frameName/lensName/framePrice/lensPrice 输出；
                   <b>严禁凭空编造 LC-001 等编码</b> —— 编造编码会让系统跳过单据价、
                   直接挂上商品库里另一款商品（实测把 42 元镜架挂成 288 元商品），开错单、算错钱。
                3. 编码看不清就填 null 并在 missingInfo 写"商品编码未识别"，绝不猜编码、
                   绝不把看错的编码写进 items —— 编码错会挂错商品、收错钱。
                4. 导购口述商品名（如"黑金系列复古圆框眼镜"）时，仍按 frameName/lensName 输出，
                   系统会按名称在商品库匹配；两种都给也可以（items 优先按编码精确匹配）。
                5. qty 是数量，默认 1；同一商品出现多次要合并数量。
                6. 如果识别出的多个商品正好是某个配镜套餐的组合，不用你做任何判断，
                   系统会自动按套餐优先计价，你只管如实输出 items。
                """;
    }

    @Override
    public String getDraftTableName() {
        return "ai_sales_agent_order_draft";
    }

    @Override
    public BoundaryCheckResult checkBoundary(AgentRequest request) {
        String input = request.getUserInput().toLowerCase();

        // 硬编码禁止：自动生成正式订单
        if (input.contains("生成正式订单") || input.contains("直接下单") || input.contains("确认下单")) {
            return BoundaryCheckResult.block("开单辅助Agent仅生成预开单草稿，不能自动生成正式订单。请导购确认草稿后，由主管审核生成正式订单和付款码。");
        }

        // 硬编码禁止：直接收款
        if (input.contains("直接收款") || input.contains("直接收钱") || input.contains("扫码收款")) {
            return BoundaryCheckResult.block("开单辅助Agent不能直接收款。付款由基座统一处理，审核通过后生成付款二维码。");
        }

        // 硬编码禁止：修改售价
        if (input.contains("修改价格") || input.contains("改价") || input.contains("打折") || input.contains("优惠")) {
            if (!input.contains("折扣需主管授权")) {
                return BoundaryCheckResult.block("开单辅助Agent不能修改标准售价。如需折扣，请由主管授权后在订单中调整，并记录折扣原因。");
            }
        }

        return BoundaryCheckResult.pass();
    }

    /* ================================================================
     * 草稿落库工具
     * ================================================================ */

    /** 取第一张验光单照片 URL（拍照识别的证据留存，事后可核对 AI 是否读错） */
    private String firstImageUrl(AgentRequest request) {
        try {
            List<String> urls = request.getImageUrls();
            return (urls == null || urls.isEmpty()) ? null : urls.get(0);
        } catch (Exception e) {
            return null;
        }
    }

    /** 落库失败时给店员看的兜底摘要（不能因为保存失败就丢失已识别的信息） */
    private String messageOf(Map<String, Object> draftData, com.fasterxml.jackson.databind.JsonNode json) {
        StringBuilder sb = new StringBuilder();
        sb.append("客户：").append(nvl(draftData.get("customerName"))).append("；");
        sb.append("镜架：").append(nvl(draftData.get("frameName"))).append("；");
        sb.append("镜片：").append(nvl(draftData.get("lensName"))).append("；");
        sb.append("金额：").append(nvl(draftData.get("actualAmount")));
        return sb.toString();
    }

    private String nvl(Object o) {
        if (o == null) return "";
        String v = o.toString();
        return v.isEmpty() ? "" : v;
    }

    private BigDecimal dec(Object o) {
        if (o == null) return BigDecimal.ZERO;
        try {
            String v = o.toString();
            return v.isEmpty() ? BigDecimal.ZERO : new BigDecimal(v);
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    /**
     * 写入 ai_sales_agent_order_draft，返回自增主键。
     * 任何异常都返回 null 并记日志，由调用方转成显式错误——不吞异常做假成功。
     */
    private Long saveDraft(AgentRequest request, Map<String, Object> d, String prescriptionJson) {
        if (jdbc == null) {
            log.error("JdbcTemplate 未注入，无法写入开单草稿");
            return null;
        }
        try {
            Long storeId = request.getStoreId();
            if (storeId == null) {
                log.error("storeId 为空，无法写入开单草稿");
                return null;
            }
            Object frameIdObj = d.get("frameId");
            Long frameId = null;
            if (frameIdObj instanceof Number) frameId = ((Number) frameIdObj).longValue();
            else if (frameIdObj != null && !nvl(frameIdObj).isEmpty()) {
                try { frameId = Long.valueOf(nvl(frameIdObj)); } catch (NumberFormatException ignore) { /* 非数字 id 忽略 */ }
            }
            final Object[] args = new Object[]{
                    storeId,
                    request.getAgentType() != null ? request.getAgentType() : "ORDER_ASSIST",
                    nvlOrNull(d.get("customerName")),
                    nvlOrNull(d.get("customerPhone")),
                    prescriptionJson,
                    nvlOrNull(d.get("prescriptionImage")),
                    nvlOrNull(d.get("items")),
                    frameId,
                    nvlOrNull(d.get("frameName")),
                    dec(d.get("framePrice")),
                    nvlOrNull(d.get("lensName")),
                    dec(d.get("lensPrice")),
                    dec(d.get("processingFee")),
                    dec(d.get("actualAmount")),
                    composeRecommendReason(d),
                    request.getUserId()
            };
            final String sql =
                    "INSERT INTO ai_sales_agent_order_draft "
                  + "(store_id, agent_type, draft_status, customer_name, customer_phone, "
                  + " prescription, prescription_image, items_json, frame_id, frame_name, frame_price, "
                  + " lens_name, lens_price, processing_fee, total_amount, recommend_reason, created_by) "
                  + "VALUES (?, ?, 'PENDING', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
            KeyHolder kh = new GeneratedKeyHolder();
            jdbc.update(connection -> {
                PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
                for (int i = 0; i < args.length; i++) {
                    ps.setObject(i + 1, args[i]);
                }
                return ps;
            }, kh);
            Number key = kh.getKey();
            Long draftId = key == null ? null : key.longValue();
            if (draftWriter != null) {
                draftWriter.logDraftCreated("ORDER_ASSIST", getDraftTableName(), draftId, storeId, request.getUserId());
            }
            log.info("开单草稿已落库: draftId={}, storeId={}, userId={}", draftId, storeId, request.getUserId());
            return draftId;
        } catch (Exception e) {
            log.error("开单草稿落库失败", e);
            if (draftWriter != null) {
                draftWriter.logDraftFailed("ORDER_ASSIST", getDraftTableName(),
                        request.getStoreId(), e.getMessage());
            }
            return null;
        }
    }

    private String nvlOrNull(Object o) {
        String v = nvl(o);
        return v.isEmpty() ? null : v;
    }

    /**
     * 把模型给的 notes（原文摘录/复核提示）与 missingInfo（缺项）合成一段写进 recommend_reason。
     *
     * <p>为什么必须落库：2026-12-30 生产实测，模型明明在 notes 里写了「销货单原文摘录：大宝 国仔1015 C1…」
     * 和「实收金额请导购确认」，但 saveDraft 的 INSERT 列清单里没有 notes/missingInfo，
     * 这些话全部丢了 —— 导购在草稿卡上看到的是一张「啥线索都没有」的卡，
     * 既不知道 AI 从单据上读了什么，也不知道哪些字段需要自己复核。</p>
     *
     * <p>为什么不加新列：recommend_reason 是既有 TEXT 列且语义相符（AI 的推荐理由/备注），
     * 加列要改生产表结构，风险远大于收益。</p>
     */
    private String composeRecommendReason(Map<String, Object> d) {
        String notes = nvl(d.get("notes")).trim();
        String missing = nvl(d.get("missingInfo")).trim();
        StringBuilder sb = new StringBuilder();
        if (!notes.isEmpty()) sb.append(notes);
        // missingInfo 是 JSON 数组文本（如 ["实收金额请导购确认"]），原样保留，
        // 前端/导购能看出这是「还缺什么」而不是 AI 的结论
        if (!missing.isEmpty() && !"[]".equals(missing)) {
            if (sb.length() > 0) sb.append("\n");
            sb.append("待复核/缺项：").append(missing);
        }
        String out = sb.toString().trim();
        return out.isEmpty() ? null : out;
    }

    /**
     * 取 JSON 文本字段（2026-11-04 从生产包取回，此前 git 丢失）。
     *
     * <p>为什么不能用 {@code json.get(f).asText()}：模型经常把没识别到的字段写成
     * {@code "customerName": null}，Jackson 对 NullNode 调 {@code asText()} 返回的是
     * <b>字符串 "null"</b>，于是草稿里客户名真的存成了「null」，确认页会把「null」当名字打印出来。
     * 这里把 null 节点与 "null" 字符串都归一成空串。
     */
    private static String jstr(com.fasterxml.jackson.databind.JsonNode json, String field) {
        if (json == null || !json.has(field)) return "";
        com.fasterxml.jackson.databind.JsonNode n = json.get(field);
        if (n == null || n.isNull()) return "";
        String s = n.asText();
        return "null".equals(s) ? "" : s;
    }

    /** JSON 字符串转义：商品名可能含引号/反斜杠，手拼 items JSON 必须转，否则落库是坏 JSON */
    private String escJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /** 从 Agent context 读取入口页已选镜架（id / name / price），用于强制锁定每张草稿的镜架 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> selectedFrameOf(AgentRequest request) {
        if (request == null || request.getContext() == null) return null;
        Object o = request.getContext().get("selectedFrame");
        if (!(o instanceof Map)) return null;
        Map<String, Object> m = (Map<String, Object>) o;
        String name = nvl(m.get("name"));
        if (name.isEmpty()) name = nvl(m.get("frameName"));
        if (name.isEmpty()) return null;
        m.put("name", name);
        return m;
    }

    /** 把单张草稿 JSON 组装成落库数据；selectedFrame 非空时强制覆盖镜架字段 */
    private Map<String, Object> buildDraftData(com.fasterxml.jackson.databind.JsonNode json,
                                               Map<String, Object> selectedFrame) {
        Map<String, Object> draftData = new HashMap<>();
        draftData.put("customerName", jstr(json, "customerName"));
        draftData.put("customerPhone", jstr(json, "customerPhone"));
        draftData.put("prescription", json.has("prescription") ? json.get("prescription").toString() : "{}");
        draftData.put("frameName", jstr(json, "frameName"));
        draftData.put("frameId", json.has("frameId") && !json.get("frameId").isNull()
                ? json.get("frameId").asText() : null);
        draftData.put("framePrice", json.has("framePrice") && !json.get("framePrice").isNull()
                ? json.get("framePrice").asDouble() : 0);
        draftData.put("lensName", jstr(json, "lensName"));
        draftData.put("lensPrice", json.has("lensPrice") && !json.get("lensPrice").isNull()
                ? json.get("lensPrice").asDouble() : 0);
        draftData.put("actualAmount", json.has("actualAmount") && !json.get("actualAmount").isNull()
                ? json.get("actualAmount").asDouble() : 0);
        draftData.put("processingFee", json.has("processingFee") && !json.get("processingFee").isNull()
                ? json.get("processingFee").asDouble() : 0);
        draftData.put("notes", jstr(json, "notes"));
        draftData.put("missingInfo", json.has("missingInfo") ? json.get("missingInfo").toString() : "[]");
        if (selectedFrame != null) {
            draftData.put("frameName", selectedFrame.get("name"));
            if (selectedFrame.get("id") != null) draftData.put("frameId", selectedFrame.get("id"));
            Object fp = selectedFrame.get("price");
            if (fp instanceof Number) draftData.put("framePrice", ((Number) fp).doubleValue());
            else if (fp != null && !nvl(fp).isEmpty()) {
                try { draftData.put("framePrice", Double.parseDouble(nvl(fp))); } catch (NumberFormatException ignore) { /* 保持模型给的价格 */ }
            }
        }
        // 商品数组（2026-10-22 拍照按编码开单）：优先 items[{code,qty}]（AI 从商品标签/小票认编码）；
        // 旧格式只有 frameName/lensName 两个名称时，合成 items（code 位放名称）——confirm() 侧
        // 按编码查不到就退化为按名称匹配，所以所有草稿统一走 items_json 一套逻辑。
        String itemsJson;
        if (json.has("items") && json.get("items").isArray() && json.get("items").size() > 0) {
            itemsJson = json.get("items").toString();
        } else {
            StringBuilder ib = new StringBuilder("[");
            String fn0 = nvl(draftData.get("frameName"));
            String ln0 = nvl(draftData.get("lensName"));
            if (!fn0.isEmpty()) ib.append("{\"code\":\"").append(escJson(fn0)).append("\",\"qty\":1}");
            if (!ln0.isEmpty()) {
                if (ib.length() > 1) ib.append(",");
                ib.append("{\"code\":\"").append(escJson(ln0)).append("\",\"qty\":1}");
            }
            ib.append("]");
            itemsJson = ib.toString();
        }
        draftData.put("items", itemsJson);
        return draftData;
    }

    @Override
    public AgentResponse handle(AgentRequest request) {
        log.info("开单辅助Agent处理请求: storeId={}, userId={}, input={}",
                request.getStoreId(), request.getUserId(), abbrev(request.getUserInput(), 100));

        Map<String, Object> selectedFrame = selectedFrameOf(request);
        String input = request.getUserInput();
        if (selectedFrame != null) {
            input = "【导购已选定镜架（必须原样填入每张草稿的 frameName，不得替换或留空）："
                    + selectedFrame.get("name") + "】\n" + nvl(input);
        }

        // 1. 调用 AI 模型生成预开单建议
        String aiReply = callAiModel(request, input, request.getMaxTokens());
        if (aiReply == null || aiReply.isEmpty()) {
            return AgentResponse.error("AI_CALL_FAILED", "AI模型调用失败，请稍后重试");
        }

        // 2. 解析 AI 回复为 JSON
        com.fasterxml.jackson.databind.JsonNode json = parseJson(aiReply);
        if (json == null) {
            // AI 没有返回 JSON，直接返回文本回复
            return AgentResponse.ok(aiReply);
        }

        // 3. 多顾客按人拆单：一张销货单/手写便签常含多位顾客，输出 drafts 数组逐条落库
        List<com.fasterxml.jackson.databind.JsonNode> nodes = new java.util.ArrayList<>();
        if (json.has("drafts") && json.get("drafts").isArray() && json.get("drafts").size() > 0) {
            for (com.fasterxml.jackson.databind.JsonNode n : json.get("drafts")) {
                if (n != null && n.isObject()) nodes.add(n);
            }
        }
        if (nodes.isEmpty()) nodes.add(json);

        List<Map<String, Object>> saved = new java.util.ArrayList<>();
        List<Long> draftIds = new java.util.ArrayList<>();
        for (com.fasterxml.jackson.databind.JsonNode node : nodes) {
            Map<String, Object> draftData = buildDraftData(node, selectedFrame);
            String prescriptionJson = draftData.get("prescription") == null ? "{}"
                    : draftData.get("prescription").toString();
            draftData.put("prescriptionImage", firstImageUrl(request));
            // 4. 写入草稿表 ai_sales_agent_order_draft
            //    修复前 draftId 恒为 null，AI 识别结果只挂在内存响应上，等于 AI 白跑、草稿全丢。
            Long draftId = saveDraft(request, draftData, prescriptionJson);
            if (draftId == null) {
                return AgentResponse.error("DRAFT_SAVE_FAILED",
                        "草稿保存失败，请稍后重试或联系管理员。已识别的信息：" + abbrev(messageOf(draftData, node), 120));
            }
            draftData.put("draftId", draftId);
            draftData.put("draftStatus", "PENDING");
            saved.add(draftData);
            draftIds.add(draftId);
        }

        // 5. 构建响应（首张仍放 draftId/draftData，兼容旧调用方；全部 id 放 draftIds）
        Map<String, Object> first = saved.get(0);
        StringBuilder message = new StringBuilder();
        message.append(nodes.size() > 1 ? "已按人拆成 " + nodes.size() + " 张预开单草稿：\n\n"
                : "已为您整理预开单草稿：\n\n");
        for (int i = 0; i < saved.size(); i++) {
            Map<String, Object> d = saved.get(i);
            if (nodes.size() > 1) message.append((i + 1)).append(". ");
            message.append("客户：").append(d.get("customerName")).append("\n");
            message.append("手机：").append(d.get("customerPhone")).append("\n");
            com.fasterxml.jackson.databind.JsonNode rx = nodes.get(i).get("prescription");
            if (rx != null && rx.has("leftSph")) {
                message.append("验光处置单：左眼").append(rx.get("leftSph").asText())
                        .append(" 右眼").append(rx.get("rightSph").asText()).append("\n");
            }
            message.append("镜架：").append(d.get("frameName")).append("\n");
            if (d.get("framePrice") != null && ((Number) d.get("framePrice")).doubleValue() > 0) {
                message.append("镜架单价：¥").append(d.get("framePrice")).append("\n");
            }
            message.append("镜片：").append(d.get("lensName")).append("\n");
            message.append("实收金额：¥").append(d.get("actualAmount")).append("\n\n");
            com.fasterxml.jackson.databind.JsonNode mi = nodes.get(i).get("missingInfo");
            if (mi != null && mi.isArray() && mi.size() > 0) {
                message.append("还缺少：").append(mi.toString()).append("\n\n");
            }
        }
        message.append("请导购逐张核对，确认后生成付款码。");
        message.append("\n草稿号：").append(draftIds.toString());

        AgentResponse response = AgentResponse.ok(message.toString())
                .withDraft("SALES_ORDER", first);
        response.setDraftId(draftIds.get(0));
        response.setDraftIds(draftIds);
        response.setDraftData(first);

        // 添加后续操作建议
        if (json.has("suggestions") && json.get("suggestions").isArray()) {
            for (com.fasterxml.jackson.databind.JsonNode s : json.get("suggestions")) {
                response.withSuggestion(s.asText());
            }
        }
        response.withSuggestion("确认草稿信息无误后，点击「提交审核」");
        response.withSuggestion("如需修改商品或价格，请在草稿详情页编辑");

        response.setRawAiReply(aiReply);
        return response;
    }
}
