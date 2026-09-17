package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.LensProduct;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.LensProductRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 开单 NLP 解析器.
 *
 * 输入: 店员的自然语言描述
 *   例1: "张三 13800001111 半框黑TR90 防蓝光 1.60 右275左275瞳距62"
 *   例2: "李四 老顾客 半钛框 防蓝光 右-2.75 散光-0.50 轴位90 瞳距 64"
 *
 * 输出: ParsedOrder { consumerName, consumerPhone, frameId/frameName, lensId/lensName,
 *                     sphRight, sphLeft, cylRight, cylLeft, axisRight, axisLeft,
 *                     pdTotal, pdRight, pdLeft, addRight, addLeft, urgent, confidence }
 *
 * 流程:
 *   1) 先用正则 + 规则快速解析(本地 fallback,无需联网)
 *   2) 如果 confidence < 0.7,再调 AI Agent 二次确认
 *   3) 把解析出来的 frameName/lensName 去 DB 模糊匹配 frameId/lensId
 */
@Service
public class AiOrderNlpService {

    private static final Logger log = LoggerFactory.getLogger(AiOrderNlpService.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    // 正则: 手机号
    private static final Pattern PHONE = Pattern.compile("(13|14|15|16|17|18|19)\\d{9}");
    // 正则: 度数 (中文"右275"/"R-2.75"/"sph右"等格式)
        // 注: 不直接匹配单词 R (会误吃 TR90 镜片代号里的 "R90"),
        //     而是匹配 R/RD/RE 等眼镜行业标准缩写,且前面需空格或开头
        private static final Pattern SPH = Pattern.compile("(?:右|(?<![A-Z])R(?![A-Z]\\d*)|OD|od|sph右)\\s*(-?\\d+(?:\\.\\d+)?)");
        private static final Pattern SPH_LEFT = Pattern.compile("(?:左|(?<![A-Z])L(?![A-Z]\\d*)|OS|os|sph左)\\s*(-?\\d+(?:\\.\\d+)?)");
    // 正则: 散光 (中文"散光-0.50"/"cyl-0.50"等)
    private static final Pattern CYL = Pattern.compile("(?:散光|cyl)\\s*(-?\\d+(?:\\.\\d+)?)");
    // 正则: 轴位
    private static final Pattern AXIS = Pattern.compile("(?:轴位|轴|axis)\\s*(\\d{1,3})");
    // 正则: 瞳距
    private static final Pattern PD = Pattern.compile("(?:瞳距|pd)\\s*(\\d{1,3})");
    // 正则: 加光 (老花 add)
    private static final Pattern ADD = Pattern.compile("(?:add|加光|下加光)\\s*(-?\\d+(?:\\.\\d+)?)");

    private final AiAgentService aiAgent;
    private final MerchantProductRepository productRepo;
    private final LensProductRepository lensRepo;

    public AiOrderNlpService(AiAgentService aiAgent,
                             MerchantProductRepository productRepo,
                             LensProductRepository lensRepo) {
        this.aiAgent = aiAgent;
        this.productRepo = productRepo;
        this.lensRepo = lensRepo;
    }

    /**
     * 解析自然语言 → 开单表单字段.
     */
    public ParsedOrder parse(Long storeId, String text) {
        if (text == null || text.isBlank()) {
            return ParsedOrder.empty();
        }
        // 1) 规则优先 (本地快,确定性高)
        ParsedOrder rule = ruleParse(text);
        log.info("[NLP] 规则解析 confidence={} text={}", rule.confidence, abbreviate(text, 60));

        // 2) 规则 confidence 高就直接返回 (>=0.7)
        if (rule.confidence >= 0.7) {
            enrichFromCatalog(storeId, rule);
            return rule;
        }

        // 3) AI 二次确认
        try {
            String aiPrompt = buildAiPrompt(text);
            AiAgentService.AgentResult result = aiAgent.call("ORDER_PARSE", aiPrompt, 800);
            if (result != null && result.isSuccess()) {
                ParsedOrder aiParsed = parseAiJson(result.getContent());
                if (aiParsed != null && aiParsed.hasAnyField()) {
                    // 合并: AI 的覆盖规则的空字段
                    rule.mergeFrom(aiParsed);
                    rule.source = "ai+rule";
                    rule.confidence = Math.max(rule.confidence, 0.85);
                }
            }
        } catch (Exception e) {
            log.warn("[NLP] AI 二次确认失败, 用规则结果: {}", e.getMessage());
        }

        enrichFromCatalog(storeId, rule);
        return rule;
    }

    /** 规则解析 */
    private ParsedOrder ruleParse(String text) {
        ParsedOrder p = new ParsedOrder();
        p.raw = text;
        p.source = "rule";
        int hits = 0;

        // 手机号
        Matcher m = PHONE.matcher(text);
        if (m.find()) {
            p.consumerPhone = m.group();
            hits++;
        }

        // 姓名: 第一个 2-4 字中文名 (放在句首最常见)
        // 例: "张三 ..." / "李 四 ..." / "张三三 ..."
        Pattern nameP = Pattern.compile("^\\s*([\\u4e00-\\u9fa5]{2,4})\\s*");
        Matcher nm = nameP.matcher(text);
        if (nm.find() && !isLikelyNotName(nm.group(1))) {
            p.consumerName = nm.group(1).trim();
            hits++;
        }

        // 度数 (业务规则: "300" 度 = 3.00D; "2.75" = 2.75D; 数字>6 → ÷100)
        Matcher sphR = SPH.matcher(text);
        if (sphR.find()) { p.sphRight = parseSph(sphR.group(1)); hits++; }
        Matcher sphL = SPH_LEFT.matcher(text);
        if (sphL.find()) { p.sphLeft = parseSph(sphL.group(1)); hits++; }

        // 散光
        Matcher cyl = CYL.matcher(text);
        if (cyl.find()) {
            BigDecimal v = parseSph(cyl.group(1));
            // 不区分右左都给右(规则简化,AI 可二次补)
            if (p.cylRight == null) p.cylRight = v;
            else if (p.cylLeft == null) p.cylLeft = v;
            hits++;
        }

        // 轴位
        Matcher axis = AXIS.matcher(text);
        if (axis.find()) {
            try {
                int v = Integer.parseInt(axis.group(1));
                if (p.axisRight == null) p.axisRight = v;
                else if (p.axisLeft == null) p.axisLeft = v;
                hits++;
            } catch (NumberFormatException ignored) {}
        }

        // 瞳距
        Matcher pd = PD.matcher(text);
        if (pd.find()) {
            try {
                p.pdTotal = Integer.parseInt(pd.group(1));
                hits++;
            } catch (NumberFormatException ignored) {}
        }

        // 加光
        Matcher add = ADD.matcher(text);
        if (add.find()) {
            BigDecimal v = parseSph(add.group(1));
            if (p.addRight == null) p.addRight = v;
            else if (p.addLeft == null) p.addLeft = v;
            hits++;
        }

        // 镜架关键词: 半框/全框/无框/钛/TR90/板材/半钛 — 一次捕获多个相邻词
        Pattern frameP = Pattern.compile("(半框|全框|无框|半钛|塑钢|合金|板材|TR90|TITAN|钛)");
        Matcher fm = frameP.matcher(text);
        StringBuilder frameSb = new StringBuilder();
        while (fm.find()) {
            if (frameSb.length() > 0 && !frameSb.toString().endsWith(" ")) frameSb.append(" ");
            frameSb.append(fm.group(1));
            hits++;
        }
        if (frameSb.length() > 0) {
            // 颜色描述 (黑/金/银/红/蓝/棕/透明/灰/玫瑰金)
            Pattern colorP = Pattern.compile("(黑|金|银|红|蓝|棕|透明|灰|玫瑰金|玳瑁)");
            Matcher cm = colorP.matcher(text);
            if (cm.find()) frameSb.append(" ").append(cm.group());
            p.frameName = frameSb.toString();
        }

        // 镜片关键词: 防蓝光/变色/渐进/1.56/1.60/1.67/1.74 — 可直接相邻
        Pattern lensP = Pattern.compile("(防蓝光|变色|渐进多焦|渐进|1\\.5[0-9]|1\\.6[0-9]|1\\.7[0-9])");
        Matcher lm = lensP.matcher(text);
        StringBuilder lensSb = new StringBuilder();
        while (lm.find()) {
            if (lensSb.length() > 0) lensSb.append(" ");
            lensSb.append(lm.group(1));
            hits++;
        }
        if (lensSb.length() > 0) p.lensName = lensSb.toString();

        // 加急
        if (text.contains("加急") || text.contains("急件") || text.contains("URGENT")) {
            p.urgent = "URGENT";
            hits++;
        }

        // 备注
        if (text.contains("老顾客") || text.contains("会员")) {
            p.notes = "老顾客";
            hits++;
        }

        // 计算 confidence: 命中的字段数 / 总尝试字段数 (8)
        p.confidence = Math.min(1.0, hits / 8.0);
        return p;
    }

    /** AI 提示词 */
    private String buildAiPrompt(String text) {
        return """
                从下面这段眼镜店开单描述中提取字段,严格用 JSON 格式返回(不要任何解释文字):
                {
                  "consumerName": "客户姓名(中文2-4字)",
                  "consumerPhone": "11位手机号,无则 null",
                  "frameName": "镜架描述, 如'半框黑TR90', 无则 null",
                  "lensName": "镜片描述, 如'防蓝光1.60', 无则 null",
                  "sphRight": "右眼球镜度数, 数字, 无则 null",
                  "sphLeft": "左眼球镜度数, 数字, 无则 null",
                  "cylRight": "右眼柱镜度数, 数字, 无则 null",
                  "cylLeft": "左眼柱镜度数, 数字, 无则 null",
                  "axisRight": "右眼轴位, 整数 0-180, 无则 null",
                  "axisLeft": "左眼轴位, 整数 0-180, 无则 null",
                  "pdTotal": "瞳距, 整数, 无则 null",
                  "addRight": "右眼加光, 数字, 无则 null",
                  "addLeft": "左眼加光, 数字, 无则 null",
                  "urgent": "URGENT 或 NORMAL, 默认 NORMAL"
                }
                描述: """ + text;
    }

    /** 从 AI 返回的字符串里抠 JSON */
    private ParsedOrder parseAiJson(String aiContent) {
        if (aiContent == null) return null;
        try {
            // 找第一个 { 和最后一个 }
            int start = aiContent.indexOf('{');
            int end = aiContent.lastIndexOf('}');
            if (start < 0 || end <= start) return null;
            String json = aiContent.substring(start, end + 1);
            JsonNode node = JSON.readTree(json);

            ParsedOrder p = new ParsedOrder();
            p.source = "ai";
            p.consumerName = textOrNull(node, "consumerName");
            p.consumerPhone = textOrNull(node, "consumerPhone");
            p.frameName = textOrNull(node, "frameName");
            p.lensName = textOrNull(node, "lensName");
            p.sphRight = decimalOrNull(node, "sphRight");
            p.sphLeft = decimalOrNull(node, "sphLeft");
            p.cylRight = decimalOrNull(node, "cylRight");
            p.cylLeft = decimalOrNull(node, "cylLeft");
            p.axisRight = intOrNull(node, "axisRight");
            p.axisLeft = intOrNull(node, "axisLeft");
            p.pdTotal = intOrNull(node, "pdTotal");
            p.addRight = decimalOrNull(node, "addRight");
            p.addLeft = decimalOrNull(node, "addLeft");
            p.urgent = textOrNull(node, "urgent");
            return p;
        } catch (Exception e) {
            log.warn("[NLP] AI JSON 解析失败: {}", e.getMessage());
            return null;
        }
    }

    /** 把 frameName/lensName 去 catalog 模糊匹配成 id */
    private void enrichFromCatalog(Long storeId, ParsedOrder p) {
        if (p.frameName != null && p.frameId == null) {
            List<MerchantProduct> frames = productRepo.findByFactoryIdAndStatus(storeId, "ACTIVE");
            p.frameId = matchByName(frames, p.frameName);
        }
        if (p.lensName != null && p.lensId == null) {
            List<LensProduct> lenses = lensRepo.findByFactoryId(storeId);
            p.lensId = matchByName(lenses, p.lensName);
        }
    }

    private <T> Long matchByName(List<T> items, String keyword) {
        if (items == null || keyword == null) return null;
        // 移除空格,容错度高一点 (防蓝光1.60 = 防蓝光 1.60 = 防蓝光1.60非球面)
        String k = keyword.toLowerCase().replaceAll("\\s+", "");
        Long firstHit = null;
        for (T item : items) {
            String name = (item instanceof MerchantProduct f) ? f.getName() :
                          (item instanceof LensProduct l) ? l.getName() : null;
            if (name == null) continue;
            String n = name.toLowerCase().replaceAll("\\s+", "");
            if (n.contains(k) || k.contains(n)) {
                try {
                    Long id = (item instanceof MerchantProduct f) ? f.getId() :
                             (item instanceof LensProduct l) ? l.getId() : null;
                    if (firstHit == null) firstHit = id;
                    // 精确匹配优先
                    if (n.equals(k)) return id;
                } catch (Exception ignored) {}
            }
        }
        return firstHit;
    }

    // ============ 工具方法 ============

    private static String textOrNull(JsonNode n, String k) {
        JsonNode v = n.get(k);
        if (v == null || v.isNull() || v.asText().isBlank() || "null".equals(v.asText())) return null;
        return v.asText();
    }

    private static BigDecimal decimalOrNull(JsonNode n, String k) {
        JsonNode v = n.get(k);
        if (v == null || v.isNull()) return null;
        try { return new BigDecimal(v.asText()); } catch (Exception e) { return null; }
    }

    private static Integer intOrNull(JsonNode n, String k) {
        JsonNode v = n.get(k);
        if (v == null || v.isNull()) return null;
        try { return Integer.parseInt(v.asText()); } catch (Exception e) { return null; }
    }

    private static BigDecimal toDecimal(String s) {
        try { return new BigDecimal(s); } catch (Exception e) { return null; }
    }

    /**
     * 解析球镜/柱镜/加光的数字字符串.
     * 业务规则:
     *   "300"   → -3.00   (300 度口语)
     *   "-300"  → -3.00
     *   "2.75"  → -2.75   (默认视为近视负值)
     *   "0.50"  → -0.50
     *   "+1.50" → +1.50
     */
    private static BigDecimal parseSph(String s) {
        if (s == null) return null;
        BigDecimal raw;
        boolean negative = s.startsWith("-");
        String clean = s.replace("-", "").replace("+", "");
        try {
            raw = new BigDecimal(clean);
        } catch (Exception e) {
            return null;
        }
        // 大于 6 → 度数口语 → ÷100
        if (raw.compareTo(new BigDecimal("6")) > 0) {
            raw = raw.divide(new BigDecimal("100"));
        }
        BigDecimal result;
        if (negative) {
            result = raw.negate();
        } else if (raw.compareTo(BigDecimal.ZERO) > 0) {
            // 无符号默认视为近视负值
            result = raw.negate();
        } else {
            result = BigDecimal.ZERO;
        }
        return result.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static boolean isLikelyNotName(String s) {
        // 已知非姓名前缀
        String[] stop = {"半框","全框","无框","防蓝光","渐进","加急","急件","变色","老顾客","会员","半钛","板材","塑钢","合金","半框黑","半框金"};
        for (String t : stop) if (s.equals(t) || s.startsWith(t)) return true;
        // 包含材质词/动作词
        if (s.contains("框") || s.contains("钛") || s.contains("TR") || s.contains("板")) return true;
        return false;
    }

    private static String abbreviate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    // ============ DTO ============

    public static class ParsedOrder {
        public String raw;
        public String source;       // rule / ai / ai+rule
        public double confidence;   // 0.0 ~ 1.0

        public String consumerName;
        public String consumerPhone;
        public String notes;

        public Long frameId;
        public String frameName;
        public Long lensId;
        public String lensName;

        public BigDecimal sphRight;
        public BigDecimal sphLeft;
        public BigDecimal cylRight;
        public BigDecimal cylLeft;
        public Integer axisRight;
        public Integer axisLeft;
        public Integer pdTotal;
        public Integer pdRight;
        public Integer pdLeft;
        public BigDecimal addRight;
        public BigDecimal addLeft;
        public String urgent;

        public boolean hasAnyField() {
            return consumerName != null || consumerPhone != null
                    || frameName != null || lensName != null
                    || sphRight != null || sphLeft != null
                    || pdTotal != null;
        }

        /** 用另一个 ParsedOrder 覆盖空字段 */
        public void mergeFrom(ParsedOrder other) {
            if (other == null) return;
            if (consumerName == null) consumerName = other.consumerName;
            if (consumerPhone == null) consumerPhone = other.consumerPhone;
            if (frameName == null) frameName = other.frameName;
            if (lensName == null) lensName = other.lensName;
            if (sphRight == null) sphRight = other.sphRight;
            if (sphLeft == null) sphLeft = other.sphLeft;
            if (cylRight == null) cylRight = other.cylRight;
            if (cylLeft == null) cylLeft = other.cylLeft;
            if (axisRight == null) axisRight = other.axisRight;
            if (axisLeft == null) axisLeft = other.axisLeft;
            if (pdTotal == null) pdTotal = other.pdTotal;
            if (addRight == null) addRight = other.addRight;
            if (addLeft == null) addLeft = other.addLeft;
            if (urgent == null) urgent = other.urgent;
        }

        public static ParsedOrder empty() {
            ParsedOrder p = new ParsedOrder();
            p.source = "empty";
            p.confidence = 0;
            return p;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("source", source);
            m.put("confidence", confidence);
            m.put("raw", raw);
            putIfPresent(m, "consumerName", consumerName);
            putIfPresent(m, "consumerPhone", consumerPhone);
            putIfPresent(m, "notes", notes);
            putIfPresent(m, "frameId", frameId);
            putIfPresent(m, "frameName", frameName);
            putIfPresent(m, "lensId", lensId);
            putIfPresent(m, "lensName", lensName);
            putIfPresent(m, "sphRight", sphRight);
            putIfPresent(m, "sphLeft", sphLeft);
            putIfPresent(m, "cylRight", cylRight);
            putIfPresent(m, "cylLeft", cylLeft);
            putIfPresent(m, "axisRight", axisRight);
            putIfPresent(m, "axisLeft", axisLeft);
            putIfPresent(m, "pdTotal", pdTotal);
            putIfPresent(m, "pdRight", pdRight);
            putIfPresent(m, "pdLeft", pdLeft);
            putIfPresent(m, "addRight", addRight);
            putIfPresent(m, "addLeft", addLeft);
            putIfPresent(m, "urgent", urgent);
            return m;
        }

        private static void putIfPresent(Map<String, Object> m, String k, Object v) {
            if (v != null) m.put(k, v);
        }
    }
}