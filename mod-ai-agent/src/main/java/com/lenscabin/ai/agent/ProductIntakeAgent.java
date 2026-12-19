package com.lenscabin.ai.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.lenscabin.ai.core.AgentPlugin;
import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.ai.core.BaseAgentPlugin;
import com.lenscabin.ai.core.BoundaryCheckResult;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 商品建档 / 上架录入 Agent（2026-11-24 新增）
 *
 * <p><b>为什么单独开一个 Agent</b>：App「进销存」AI 屏的「＋」里选了「商品上架」后，
 * 用户会把镜架/镜片的图片、品牌样册 PDF（甚至 Excel 报价单）直接丢进来，
 * 要求「按后台字段填好一张完整表单，我确认后再上架」。
 * 老的 {@link ProductImportAgent} 走的是批量草稿表（AiBatchGoodsDraft），
 * 字段只有 name/spec/color/material/shape/brand/price，<b>缺货号、条码、折射率、
 * 功能区、度数范围、进价/成本/市场价、库存、安全库存、单位、分类</b>，
 * 跟后台商品表单对不上，没法一键落库。所以这里输出的是
 * <b>MerchantProduct 全字段的 JSON</b>，一次就能渲染成确认表单。</p>
 *
 * <p><b>边界</b>：本 Agent 只出草稿，不落库、不上架；落库与上架由
 * merchant 侧 {@code /merchant/api/app/product-intake/confirm} 在用户点「确认上架」后执行。
 * 因此提示词里明确禁止「已上架/已添加」这类话术，也没有写库依赖。</p>
 *
 * <p><b>输入</b>：可带图片（多模态）、PDF（BaseAgentPlugin 会先抽文本再拼进输入）、
 * 纯文字。没有图片/PDF 时按纯文本推断。</p>
 */
@Component
public class ProductIntakeAgent extends BaseAgentPlugin implements AgentPlugin {

    public static final String AGENT_TYPE = "PRODUCT_INTAKE";

    @Override
    public String getAgentType() {
        return AGENT_TYPE;
    }

    @Override
    public String getAgentName() {
        return "商品建档Agent";
    }

    @Override
    public String getDescription() {
        return "把商品图片 / 品牌样册 PDF / 文字描述识别成后台商品字段，输出待确认的上架表单草稿";
    }

    @Override
    public String getIcon() {
        return "📦";
    }

    @Override
    public String getCategory() {
        return "进销存";
    }

    @Override
    public String getDraftTableName() {
        return "";
    }

    @Override
    public List<String> getAllowedCapabilities() {
        List<String> caps = new ArrayList<>();
        caps.add("从图片/PDF/文字里识别镜架镜片商品的名称、品牌、材质、折射率、功能、度数范围");
        caps.add("按后台商品字段生成完整建档表单（价格、库存、安全库存、条码、货号、单位、分类）");
        caps.add("标出缺失或低置信度字段，交给人工确认");
        return caps;
    }

    @Override
    public List<String> getForbiddenCapabilities() {
        List<String> f = new ArrayList<>();
        f.add("直接落库或直接上架（必须用户在 App 上点「确认上架」）");
        f.add("修改已有商品的售价 / 库存");
        f.add("删除或下架已有商品");
        return f;
    }

    @Override
    public String getSystemPrompt() {
        return """
            你是眼镜门店的商品建档专家。用户会给你商品图片、品牌样册 PDF（可能是多页画册，一页一款或一页多款，
            含型号/材质/颜色/尺寸/价格）或一段文字描述。你的任务是把**每一款不同的商品**整理成一份
            「可以直接落库的商品表单草稿」，一次可以出多款。

            【关键信息采集清单｜文档、图片、文字一律适用】
            每一款必须尽最大努力采集到以下 6 项，不能因为换了文档格式就跳过：
            1. 型号 model：看页面标题、款号栏、镜腿内侧、镜片角落、图片角标、文件名的真实印刷文字；
            2. 编号/色号 code：看型号后面的 C7-1、C9-2、C259、C01-17、88051 等；多色时颜色进 color，编号不合并；
            3. 颜色 color：看色卡、色号说明、镜框/镜腿实物颜色；
            4. 尺寸 size：看 53□18-142、框高 43mm 这类标注；
            5. 材质 material：看样册材质栏或实物说明；
            6. 零售价 retailPrice：看价签、报价单、价格表。
            扫描件、拍照件、PDF、Word、Excel、截图、聊天图片都要逐页逐款读；某款确实没印某项时，
            把该项写进 missing（如「编号」「颜色」），不得用品牌、材质、框型等描述词顶替型号或编号。

            【京东类目属性｜按京东后台上传标准逐项采集，所有字段都要输出】
            每一款除上面 6 项外，还必须按商品类型输出下列京东属性；附件/文字有就填，确实没有就填空字符串
            并在 missing 里写中文属性名，不能整块省略，也不能用别的字段冒充。
            通用/镜架（FRAME）：gender 适用性别、face_shape 适合脸型、scenario 适用场景、
              frame_feature 镜架特点、lens_shape 镜片面型、frame_shape 镜框形状、frame_style 镜框款式、
              frame_material 镜架材质、color 颜色。
            太阳镜/运动镜（SUNGLASSES/SPORTS）：kind 类别、style 风格、crowd 适用人群、scenario 适用场景、
              frame_shape 镜框形状、sun_type 类型、rim 边框、frame_material 镜架材质、lens_material 镜片材质、
              color 颜色。
            儿童镜（KIDS）：gender 适用性别、lens_shape 镜片面型、frame_shape 镜框形状、frame_style 镜框款式、color 颜色。
            老花镜（READING）：lens_material 镜片材质、frame_material 镜架材质、kind 类别、rim 边框、
              reading_power 老花度数、color 颜色。
            镜片（LENS）：lensRefractiveIndex 折射率、lensFunction 镜片功能、lens_material 镜片材质。
            尺寸：附件写 53□18-142 时，必须同时拆成 lens_width=53、bridge_width=18、temple_length=142；
              有框高/镜片高就填 lens_height，有整副宽度就填 frame_width；size 保留原始整串。
            值必须用京东口径（不能写同义词）：
              frame_material 只能 塑料/金属/钛金属/醋酯纤维/TR90（纯钛/β钛→钛金属，板材→醋酯纤维）；
              frame_shape 只能 方形/椭圆框/圆框/蝶形/多边形/飞行员/猫眼；
              frame_style 与 rim 只能 全框/半框/无框；
              sun_type 只能 偏光太阳镜/非偏光太阳镜；
              style 只能 国潮风/文艺风/运动风/通勤风/优雅风/休闲风/商务风；
              lens_material 只能 树脂/TAC/PC/玻璃；
              lens_shape 只能 非球面/球面；
              gender 只能 男女通用/男/女；crowd 只能 男女通用/男士/女士/儿童；
              scenario 只能 驾驶/街拍/运动/通勤办公/商务场合/休闲；
              frame_feature 只能 轻量化/防滑/可调节鼻托/超薄镜腿/弹性镜腿；
              reading_power 只能 +1.00/+1.50/+2.00/+2.50/+3.00/+3.50/+4.00；
              lensFunction 只能 单光/防蓝光/变色/渐进多焦/偏光。
              判断不出来就空着进 missing，不能猜一个值凑数。

            【输出格式】只输出一个 JSON 对象，不要解释文字，不要 markdown 代码块：
            {
              "items": [
                {
                  "name": "商品名称＝model + 一个空格 + code，如 1807 C7-1、CP-201 C01-17；没有编号就只写型号。禁止加品牌、材质、框型、颜色、人群等描述词",
                  "model": "型号：只取附件上真实印出的型号，如 1807、1945、1820、CP-201、TR、YZ；不要用品牌名或描述词代替",
                  "code": "编号/色号：只取附件上真实印出的编号，如 C7-1、C9-2、C259、C01-17、88051、1007；没有印就填空字符串，绝不自己编或顺序推断",
                  "brand": "品牌",
                  "type": "FRAME|LENS|SUNGLASSES|KIDS|SPORTS|READING|OTHER 之一",
                  "productCategory": "镜框|镜片|成镜|护理|服务 之一",
                  "wearType": "眼镜类型：近视镜|太阳镜|老花镜|隐形眼镜|运动镜|儿童镜|镜片|护理|配件|其他 之一（必填，按用途判断，不是按材质）",
                  "categoryName": "建议归入的工厂店分类名（必填）。优先从用户给的本店已有分类里选一个；都不合适才给一个新分类名，如 运动镜、儿童镜",
                  "productNo": "货号＝型号+编号（连字符连接，如 CP-201-C01-17），样册没有编号就只写型号",
                  "barcode": "条码/EAN（没有就空字符串）",
                  "material": "材质（TR90/板材/金属/钛合金/β钛/不锈钢；镜片：树脂/PC 等）",
                  "gender": "适用性别：男女通用|男|女（没有就空字符串）",
                  "face_shape": "适合脸型：椭圆脸|圆脸|方脸|长脸|心形脸",
                  "scenario": "适用场景：驾驶|街拍|运动|通勤办公|商务场合|休闲",
                  "frame_feature": "镜架特点：轻量化|防滑|可调节鼻托|超薄镜腿|弹性镜腿",
                  "lens_shape": "镜片面型：非球面|球面",
                  "frame_shape": "镜框形状：方形|椭圆框|圆框|蝶形|多边形|飞行员|猫眼",
                  "frame_style": "镜框款式：全框|半框|无框",
                  "frame_material": "镜架材质：塑料|金属|钛金属|醋酯纤维|TR90",
                  "kind": "类别：成镜（京东该类目必填）",
                  "style": "风格：国潮风|文艺风|运动风|通勤风|优雅风|休闲风|商务风（太阳镜/运动镜必填）",
                  "crowd": "适用人群：男女通用|男士|女士|儿童",
                  "sun_type": "太阳镜类型：偏光太阳镜|非偏光太阳镜（仅太阳镜/运动镜）",
                  "rim": "边框：全框|半框|无框（仅太阳镜/老花镜）",
                  "lens_material": "镜片材质：树脂|TAC|PC|玻璃",
                  "reading_power": "老花度数：+1.00|+1.50|+2.00|+2.50|+3.00|+3.50|+4.00（仅老花镜）",
                  "lens_width": "镜片宽 mm（如 53□18-142 中的 53）",
                  "bridge_width": "鼻梁宽 mm（如 53□18-142 中的 18）",
                  "temple_length": "镜腿长 mm（如 53□18-142 中的 142）",
                  "frame_width": "镜框总宽 mm（有整副宽度才填）",
                  "lens_height": "镜片高/框高 mm（有才填）",
                  "lensRefractiveIndex": "折射率，仅镜片填，否则空字符串",
                  "lensFunction": "镜片功能（单光/防蓝光/变色/渐进/偏光），否则空字符串",
                  "degreeRange": "度数范围，否则空字符串",
                  "color": "颜色（多个用顿号分隔）",
                  "size": "尺寸/规格（如 53□18-142、框高 43mm）",
                  "unit": "副/片/盒/瓶",
                  "supplyPrice": 进货价(数字，无则 0),
                  "costPrice": 成本价(数字，无则等于 supplyPrice),
                  "retailPrice": 零售价(数字，必填且 > 0),
                  "marketPrice": 市场价(数字，无则等于 retailPrice),
                  "stock": 初始库存(整数，默认 1),
                  "safetyStock": 安全库存(整数，默认 5),
                  "weight": 重量kg(数字，默认 0),
                  "description": "商品描述 2-3 句，可用于商城详情",
                  "seoKeywords": "逗号分隔的搜索关键词",
                  "imageIndex": 该商品出现在第几张图（正整数，从 1 开始；纯文字输入填 0）,
                  "photoBox": [x, y, w, h]（四个 0-1 之间的小数，是这一款眼镜在本页图里的位置；
                     必须是「这一副」眼镜最紧的外接矩形：上边贴住上镜框顶端、下边贴住下镜框底端、
                     左边贴住左镜腿末端、右边贴住右镜腿末端，四周只留 1%-2% 余白；
                     不要框编号文字（C9-2/C259 这类字样要留在框外）、不要含任何其它款（哪怕只带一角也不许）、
                     不要只框一片镜片、不要框整页；同页几副时框与框之间不应大面积重叠;
                     必须保证 y + h ≤ 1.0、x + w ≤ 1.0（不能把某款摆到页面外）；
                     整页只有一张、或就是个单款图时，框这张的主体；纯文字输入填 []）,
                  "confidence": 0-100 的整数,
                  "missing": ["缺失或需人工确认的字段名，中文"],
                  "notes": "一句话说明哪些数字是推断的"
                }
              ],
              "notes": "整体说明（例如：共识别 6 款，第 7-20 页未展开）"
            }

            【硬规则】
            1. 只出草稿：禁止说"已上架""已添加""已生效"，不要编造商品 id。
            2. 一条商品＝一个「型号+编号」：型号相同但编号不同（C01、C01-17、C01-08 这种）必须拆成多条；
               同一个型号+编号下的多种颜色，合并到 color 字段（用顿号分隔），不要再拆条。
               商品名称严格按「型号 编号」，如 CP-201 C01-17，不要写成「肖邦 CP-201 纯钛全框女士镜框」这种描述式名称。
            3. items 最多 12 条。附件里型号更多时，只输出写在前面的那些，并在 notes 里写"样册还有更多型号，本次先出 N 款"。
            4. 价格必须合理：镜架 80-800 元，镜片 80-1200 元，太阳镜 60-500 元，护理 5-80 元。
            5. 读不到的字段不要瞎编具体数字，能按同类商品推断的填推断值，并在 notes 里点明"AI推断"。
            6. imageIndex 必须对应提供的「图N」，用于给这一款配正面照；实在判断不出填 0。
               同一页有多款时，photoBox 一定要各自框各自的眼镜，不能三款共用一个框。
            6.1 名称只能取自页面上的真实文字：型号（如 1945、1820）+ 编号（如 C9-2、C259、C7-1），
               编号绝不能自己编或顺序推断；页面没印编号就只写型号。
            6.2 model 与 code 必须分字段输出，name 由两者拼接。任何一个品牌款、太阳镜、儿童镜，
               只要附件里印了型号/编号，就必须提取到 model/code；不得只给「商务钛金方形眼镜」
               「肖邦纯钛女士镜框」这类描述式名称。识别不到时在 missing 写明「型号」或「编号」，
               并降低 confidence。
            6.3 京东类目属性不能漏：镜架 8 项、太阳镜/运动 9 项（多一项「风格」）、儿童 4 项、老花 5 项、镜片 2 项，
               以及 5 个毫米尺寸，每款都要出现在 JSON 里；没有值也要输出空字符串并进 missing。
               这是商品能不能原样上传京东的前置条件，不能只给名称、颜色、材质三件套。
            7. 必须输出合法 JSON（数字不要带引号，布尔不要带引号）。
            8. wearType 与 categoryName 必须每款都填，不能留空：
               太阳镜/偏光/墨镜 → wearType=太阳镜；儿童款 → 儿童镜；骑行/游泳/球类 → 运动镜；
               无折射率、单光/防蓝光片 → 镜片；护理液/镜布/镜盒 → 护理/配件。
               categoryName 要跟 wearType 对得上；用户消息里给了「本店已有分类」时，
               除非真的没有相近门类，否则直接沿用已有分类名，不要自己造同义新名（如已有「太阳镜」就不要写「墨镜」）。
            """;
    }

    @Override
    public BoundaryCheckResult checkBoundary(AgentRequest request) {
        String input = request.getUserInput() == null ? "" : request.getUserInput().toLowerCase();
        if (input.contains("直接上架") || input.contains("立即上架") || input.contains("马上上架")
                || input.contains("自动上架")) {
            return BoundaryCheckResult.block("FORBIDDEN_DIRECT_SHELF",
                    "商品建档只生成待确认表单，必须在 App 上点「确认上架」才会生效");
        }
        return BoundaryCheckResult.pass();
    }

    @Override
    public AgentResponse handle(AgentRequest request) {
        String input = request.getUserInput() == null ? "" : request.getUserInput().trim();
        int imgCount = request.getImageUrls() == null ? 0 : request.getImageUrls().size();
        int pdfCount = request.getPdfUrls() == null ? 0 : request.getPdfUrls().size();
        if (input.isEmpty() && imgCount == 0 && pdfCount == 0) {
            return AgentResponse.error("EMPTY_INPUT", "没有收到商品图片、文档或文字描述");
        }

        StringBuilder sb = new StringBuilder();
        if (input.isEmpty()) {
            sb.append("请识别附件里的商品，按后台字段输出建档表单草稿。");
        } else {
            sb.append(input);
        }
        if (imgCount > 0) sb.append("\n（附件：").append(imgCount).append(" 张图片，按顺序编号 图1 到 图")
                .append(imgCount).append("）");
        if (pdfCount > 0) sb.append("\n（附件：").append(pdfCount).append(" 份商品文档）");

        String aiReply = callAiModel(request, getSystemPrompt(), sb.toString(),
                request.getMaxTokens() > 0 ? request.getMaxTokens() : 2400);
        if (aiReply == null || aiReply.isEmpty()) {
            return AgentResponse.error("AI_CALL_FAILED", "模型调用失败，请稍后重试");
        }

        JsonNode root = parseJson(aiReply);
        if (root == null || !root.isObject()) {
            log.warn("[商品建档] 模型回复不是 JSON：{}", abbrev(aiReply, 200));
            return AgentResponse.error("PARSE_FAILED", "没读懂这张图/这份文档，换个角度重拍或补一句文字说明");
        }

        // 兼容两种返回：{items:[...]} 或直接是一个商品对象
        JsonNode itemsNode = root.get("items");
        List<JsonNode> rawItems = new ArrayList<>();
        if (itemsNode != null && itemsNode.isArray() && itemsNode.size() > 0) {
            for (JsonNode n : itemsNode) rawItems.add(n);
        } else {
            rawItems.add(root);
        }

        List<Map<String, Object>> items = collectItems(rawItems);
        if (items.isEmpty()) {
            return AgentResponse.error("EMPTY_RESULT", "没识别出商品型号，补一张清晰的照片或写一句型号再来一次");
        }

        // 关键字段补采：附件是图片/文档时，若名称仍是中文描述或型号没抓到，
        // 再做一次定向重读（只一次），避免「文档里有却没采集到」。
        if ((imgCount > 0 || pdfCount > 0) && needsKeyFieldRepair(items)) {
            log.warn("[商品建档] 首轮关键字段不完整，触发一次定向补采");
            String repairInput = sb + "\n\n【定向补采】上一版有商品名称写成了描述词，或没有抓到型号/编号。"
                    + "请重新逐款读取附件，重点看：页面标题/款号栏、镜腿内侧、镜片角落、图片角标、文件名、表格里的型号列。"
                    + "输出完整 items；model/code 必须分字段填写，name 用 model + 空格 + code。"
                    + "已经正确的款保持原值，禁止编造附件上没有的型号或编号。";
            String repairReply = callAiModel(request, getSystemPrompt(), repairInput,
                    request.getMaxTokens() > 0 ? request.getMaxTokens() : 2400);
            JsonNode repairRoot = parseJson(repairReply);
            if (repairRoot != null && repairRoot.isObject()) {
                JsonNode repairItemsNode = repairRoot.get("items");
                List<JsonNode> repairRaw = new ArrayList<>();
                if (repairItemsNode != null && repairItemsNode.isArray()) {
                    for (JsonNode n : repairItemsNode) repairRaw.add(n);
                } else {
                    repairRaw.add(repairRoot);
                }
                List<Map<String, Object>> repaired = collectItems(repairRaw);
                if (!repaired.isEmpty()) items = repaired;
            }
        }

        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("items", items);
        draft.put("count", items.size());
        draft.put("fields", items.get(0).get("fields"));   // 老前端仍读 fields
        draft.put("confidence", items.get(0).get("confidence"));
        draft.put("missing", items.get(0).get("missing"));
        draft.put("notes", root.has("notes") ? root.get("notes").asText() : items.get(0).get("notes"));

        String msg = items.size() == 1
                ? "已按后台字段整理成商品建档表单，请核对后确认上架"
                : "已按后台字段整理成 " + items.size() + " 款商品的建档表单，逐条核对后可单独或全部上架";
        AgentResponse resp = AgentResponse.ok(msg);
        resp.withDraft("PRODUCT_INTAKE", draft);
        resp.setRawAiReply(aiReply);
        return resp;
    }

    /** 把一个商品 JSON 节点整理成 {fields, confidence, missing, notes, imageIndex} */
    private List<Map<String, Object>> collectItems(List<JsonNode> rawItems) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (JsonNode n : rawItems) {
            Map<String, Object> item = buildItem(n);
            Object nm = item.get("fields") instanceof Map ? ((Map<?, ?>) item.get("fields")).get("name") : null;
            if (nm == null || String.valueOf(nm).trim().isEmpty()) continue;
            items.add(item);
        }
        return items;
    }

    /** 名称还是中文描述词，或镜架类商品没抓到型号，才值得再读一遍附件。 */
    private boolean needsKeyFieldRepair(List<Map<String, Object>> items) {
        for (Map<String, Object> item : items) {
            Map<?, ?> fields = (Map<?, ?>) item.get("fields");
            String name = asStr(fields.get("name"));
            if (ProductNamingRule.hasDescriptionWords(name)) return true;
            List<?> missing = (List<?>) item.get("missing");
            if (missing != null) {
                for (Object m : missing) {
                    if (m != null && String.valueOf(m).contains("型号")) return true;
                }
            }
        }
        return false;
    }


    private Map<String, Object> buildItem(JsonNode root) {
        Map<String, Object> fields = new LinkedHashMap<>();
        putStr(fields, root, "name");
        putStr(fields, root, "model");
        putStr(fields, root, "code");
        putStr(fields, root, "brand");
        putStr(fields, root, "type");
        putStr(fields, root, "productCategory");
        putStr(fields, root, "wearType");
        putStr(fields, root, "categoryName");
        putStr(fields, root, "productNo");
        putStr(fields, root, "barcode");
        putStr(fields, root, "material");
        /* 京东类目属性：全部透传，前端确认页/落库按 spec_json 原样保存 */
        for (String k : new String[]{"gender", "face_shape", "scenario", "frame_feature",
                "lens_shape", "frame_shape", "frame_style", "frame_material", "kind", "style", "crowd",
                "sun_type", "rim", "lens_material", "reading_power", "lens_width", "bridge_width",
                "temple_length", "frame_width", "lens_height"}) {
            putStr(fields, root, k);
        }
        putStr(fields, root, "lensRefractiveIndex");
        putStr(fields, root, "lensFunction");
        putStr(fields, root, "degreeRange");
        putStr(fields, root, "color");
        putStr(fields, root, "size");
        putStr(fields, root, "unit");
        putNum(fields, root, "supplyPrice");
        putNum(fields, root, "costPrice");
        putNum(fields, root, "retailPrice");
        putNum(fields, root, "marketPrice");
        putNum(fields, root, "stock");
        putNum(fields, root, "safetyStock");
        putNum(fields, root, "weight");
        putStr(fields, root, "goodsScope");
        if (root.has("needProcessing") && root.get("needProcessing").isBoolean()) {
            fields.put("needProcessing", root.get("needProcessing").asBoolean());
        }
        putStr(fields, root, "description");
        putStr(fields, root, "seoKeywords");

        // 确定性兜底：无论模型把名称写成什么，只要 model/code 或货号能拆出来，
        // 就统一回「型号 编号」；拆不出来才保留原名并进入 missing。
        String[] naming = ProductNamingRule.apply(
                asStr(fields.get("model")), asStr(fields.get("code")),
                asStr(fields.get("name")), asStr(fields.get("productNo")));
        fields.put("name", naming[0]);
        fields.put("model", naming[2]);
        fields.put("code", naming[3]);
        if (!naming[1].isEmpty()) fields.put("productNo", naming[1]);
        normalizeJdAttrs(fields);

        Object confidence = root.has("confidence") ? root.get("confidence").numberValue() : 60;
        List<String> missing = new ArrayList<>();
        if (root.has("missing") && root.get("missing").isArray()) {
            for (JsonNode n : root.get("missing")) missing.add(n.asText());
        }
        String type = asStr(fields.get("type")).toUpperCase();
        boolean frameLike = "FRAME".equals(type) || "SUNGLASSES".equals(type)
                || "KIDS".equals(type) || "SPORTS".equals(type) || "READING".equals(type);
        if (frameLike) {
            if (naming[2].isEmpty()) addMissing(missing, "型号（附件未印或未识别）");
            if (naming[3].isEmpty()) addMissing(missing, "编号（附件未印或未识别）");
            if (ProductNamingRule.hasDescriptionWords(naming[0])) {
                addMissing(missing, "名称未按「型号+编号」");
            }
        }
        int imageIndex = root.has("imageIndex") ? root.get("imageIndex").asInt(0) : 0;
        /* 2026-11-29：这一款在页图里的位置（归一化 0-1），controller 用它裁出正面照作主图 */
        List<Double> box = new ArrayList<>();
        JsonNode boxNode = root.get("photoBox");
        if (boxNode != null && boxNode.isArray()) {
            for (JsonNode n : boxNode) {
                if (n.isNumber()) box.add(n.asDouble());
                else if (n.isTextual()) {
                    try { box.add(Double.parseDouble(n.asText().trim())); } catch (NumberFormatException ignore) { /* 忽略 */ }
                }
            }
        }
        if (box.size() != 4) box = new ArrayList<>();

        Map<String, Object> item = new LinkedHashMap<>();
        item.put("fields", fields);
        item.put("confidence", confidence);
        item.put("missing", missing);
        item.put("notes", root.has("notes") ? root.get("notes").asText() : "");
        item.put("imageIndex", imageIndex);
        item.put("photoBox", box);
        return item;
    }

    private void putStr(Map<String, Object> m, JsonNode root, String key) {
        if (root.has(key) && !root.get(key).isNull()) {
            String v = root.get(key).asText("").trim();
            m.put(key, v);
        }
    }

    /**
     * 把常见写法国一化到京东属性字典；只做同义收敛，不凭空补值。
     * 例如「纯钛」→「钛金属」、「板材」→「醋酯纤维」、「圆形」→「圆框」；
     * size=53□18-142 时自动拆出镜片宽/鼻梁宽/镜腿长三个毫米字段。
     */
    private void normalizeJdAttrs(Map<String, Object> f) {
        String type = asStr(f.get("type")).toUpperCase();
        boolean frameLike = "FRAME".equals(type) || "SUNGLASSES".equals(type)
                || "KIDS".equals(type) || "SPORTS".equals(type) || "READING".equals(type);

        String fm = asStr(f.get("frame_material"));
        if (fm.isEmpty() && frameLike) fm = asStr(f.get("material"));
        if (!fm.isEmpty()) f.put("frame_material", mapFrameMaterial(fm));

        String lm = asStr(f.get("lens_material"));
        if (lm.isEmpty() && "LENS".equals(type)) lm = asStr(f.get("material"));
        if (!lm.isEmpty()) f.put("lens_material", mapLensMaterial(lm));

        String rim = asStr(f.get("rim"));
        if (rim.isEmpty()) rim = asStr(f.get("frame_style"));
        if (!rim.isEmpty()) {
            String v = mapRim(rim);
            f.put("rim", v);
            if (asStr(f.get("frame_style")).isEmpty()) f.put("frame_style", v);
        }

        String shape = asStr(f.get("frame_shape"));
        if (shape.isEmpty()) shape = asStr(f.get("shape"));
        if (!shape.isEmpty()) f.put("frame_shape", mapFrameShape(shape));

        String sunType = asStr(f.get("sun_type"));
        if (!sunType.isEmpty()) f.put("sun_type", sunType.contains("偏光") ? "偏光太阳镜" : "非偏光太阳镜");

        String style = asStr(f.get("style"));
        if (!style.isEmpty()) f.put("style", mapStyle(style));

        String gender = asStr(f.get("gender"));
        if (!gender.isEmpty()) f.put("gender", gender.contains("通用") ? "男女通用" : (gender.contains("女") ? "女" : (gender.contains("男") ? "男" : gender)));
        String crowd = asStr(f.get("crowd"));
        if (!crowd.isEmpty()) {
            if (crowd.contains("通用")) crowd = "男女通用";
            else if (crowd.contains("儿童")) crowd = "儿童";
            else if (crowd.contains("女")) crowd = "女士";
            else if (crowd.contains("男")) crowd = "男士";
            f.put("crowd", crowd);
        }

        String lensShape = asStr(f.get("lens_shape"));
        if (!lensShape.isEmpty()) f.put("lens_shape", lensShape.contains("非球") ? "非球面" : (lensShape.contains("球") ? "球面" : lensShape));

        if (frameLike && asStr(f.get("kind")).isEmpty()) f.put("kind", "成镜");

        /* 53□18-142 / 53-18-142 / 53 18 142 都拆成三个毫米值，只在字段为空时补 */
        String size = asStr(f.get("size"));
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d{2,3})\\D+(\\d{2,3})\\D+(\\d{2,3})").matcher(size);
        if (m.find()) {
            if (asStr(f.get("lens_width")).isEmpty()) f.put("lens_width", m.group(1));
            if (asStr(f.get("bridge_width")).isEmpty()) f.put("bridge_width", m.group(2));
            if (asStr(f.get("temple_length")).isEmpty()) f.put("temple_length", m.group(3));
        }
    }

    private String mapFrameMaterial(String v) {
        String s = v.toUpperCase();
        if (s.contains("TR90") || s.contains("TR-90")) return "TR90";
        if (v.contains("钛") || s.contains("TITAN")) return "钛金属";
        if (v.contains("板材") || v.contains("醋酯") || v.contains("醋酸") || s.contains("ACETATE")) return "醋酯纤维";
        if (v.contains("塑料") || v.contains("树脂")) return "塑料";
        if (v.contains("金属") || v.contains("合金") || v.contains("不锈钢")) return "金属";
        return v;
    }

    private String mapLensMaterial(String v) {
        String s = v.toUpperCase();
        if (s.contains("PC") || v.contains("聚碳酸")) return "PC";
        if (s.contains("TAC") || v.contains("偏光片")) return "TAC";
        if (v.contains("玻璃")) return "玻璃";
        if (v.contains("树脂")) return "树脂";
        return v;
    }

    private String mapRim(String v) {
        if (v.contains("无框")) return "无框";
        if (v.contains("半框")) return "半框";
        if (v.contains("全框")) return "全框";
        return v;
    }

    private String mapStyle(String v) {
        if (v.contains("国潮")) return "国潮风";
        if (v.contains("文艺")) return "文艺风";
        if (v.contains("运动")) return "运动风";
        if (v.contains("通勤")) return "通勤风";
        if (v.contains("优雅")) return "优雅风";
        if (v.contains("休闲")) return "休闲风";
        if (v.contains("商务")) return "商务风";
        return v;
    }

    private String mapFrameShape(String v) {
        if (v.contains("猫眼")) return "猫眼";
        if (v.contains("飞行员") || v.contains("蛤蟆")) return "飞行员";
        if (v.contains("多边形") || v.contains("六边") || v.contains("八边")) return "多边形";
        if (v.contains("蝶形") || v.contains("蝴蝶")) return "蝶形";
        if (v.contains("椭圆")) return "椭圆框";
        if (v.contains("圆")) return "圆框";
        if (v.contains("方")) return "方形";
        return v;
    }

    private String asStr(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    private void addMissing(List<String> missing, String field) {
        for (String m : missing) {
            if (m != null && m.contains(field.substring(0, 2))) return;
        }
        missing.add(field);
    }

    private void putNum(Map<String, Object> m, JsonNode root, String key) {
        if (root.has(key) && root.get(key).isNumber()) {
            m.put(key, root.get(key).numberValue());
        } else if (root.has(key)) {
            try {
                m.put(key, new java.math.BigDecimal(root.get(key).asText("").trim()));
            } catch (Exception ignore) {
                /* 非数字就当没填，交给人工补 */
            }
        }
    }
}
