package com.lenscabin.ai.agent.marketing.facts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 确定性事实核验器（T4 阶段 A，设计稿 §3）。
 *
 * 输入：文案文本 + FactCatalogService 装配的事实 catalog。
 * 输出：FactAuditReport（matched / unsourced / contradicted 三态）。
 *
 * 设计约束：
 * - 纯规则抽取，不用模型（设计稿 §3 阶段 A 第 1 条）；
 * - contradicted 只在能锚定到具体商品时判定，避免误报（验收 §5：unsourced 误报 ≤1/条）；
 * - 本类不依赖 Spring / 数据库，可纯单测（A2 验收 ≥12 例）。
 */
public class FactAuditor {

    // ---------- 抽取规则（设计稿 §3 阶段 A 第 1 条） ----------

    /** 价格：288 元 / ¥288 / 288块 */
    private static final Pattern P_PRICE = Pattern.compile("(?<![\\d.])(\\d{1,6}(?:\\.\\d{1,2})?)\\s*(?:元|块钱|块)|(?:[¥￥])\\s*(\\d{1,6}(?:\\.\\d{1,2})?)");
    /** 折扣：8折 / 8.5折 */
    private static final Pattern P_DISCOUNT = Pattern.compile("(?<![\\d.])(\\d(?:\\.\\d)?)\\s*折");
    /** 折射率：1.50 ~ 1.74（眼镜行业区间，避免把普通小数当折射率） */
    private static final Pattern P_REFRACTIVE = Pattern.compile("(?<![\\d.])(1\\.(?:5[0-9]|6[0-9]|7[0-4]))(?![\\d])");
    /** 度数区间（小数形式，带符号或两位小数）：-8.00~+6.00 */
    private static final Pattern P_DEGREE_DECIMAL = Pattern.compile("([-+]?\\d{1,2}\\.\\d{2})\\s*[~～\\-—]\\s*([-+]?\\d{1,2}\\.\\d{2})\\s*度?");
    /** 度数区间（整数形式，必须带「度」）：100~1000度 / 0-800度 */
    private static final Pattern P_DEGREE_INT = Pattern.compile("(?<![\\d.])(\\d{1,4})\\s*[~～\\-—]\\s*(\\d{1,4})\\s*度");
    /** 数值+单位（重量/尺寸）：25g / 15克 / 140mm / 12°（不含 %，防「100%」类噪音） */
    private static final Pattern P_MEASURE = Pattern.compile("(?<![\\d.])(\\d{1,4}(?:\\.\\d+)?)\\s*(mm|g|克|°)(?![\\w一-龥])");

    /** 同义组：组内任一词出现且 catalog 含组内任一词 → matched */
    private static final String[][] SYNONYM_GROUPS = {
            {"防蓝光", "抗蓝光"},
            {"纯钛", "钛金属"}
    };

    /** 眼镜行业常见品牌/材质词（不在 catalog 即 unsourced 的天然探针，设计稿 §3「蔡司」例） */
    private static final String[] KNOWN_LEXICON = {
            "蔡司", "依视路", "明月镜片", "万新", "豪雅", "精工", "尼康", "罗敦司德",
            "暴龙", "陌森", "雷朋", "欧克利", "海伦凯勒", "帕莎", "木九十", "JINS",
            "康耐特", "钛合金", "β钛", "钛架"
    };

    /** 功效/认证类高风险词（广告法敏感，无 catalog 支撑一律 unsourced） */
    private static final String[] EFFICACY_LEXICON = {
            "控制近视加深", "治愈近视", "治疗近视", "近视治愈", "恢复视力", "医用级", "国家认证", "防辐射"
    };

    private final List<FactCard> catalog;

    // ---------- catalog 索引 ----------
    private final Set<String> priceSet = new HashSet<>();
    private final Map<String, String> priceFactId = new LinkedHashMap<>();
    private final Set<String> refractiveSet = new HashSet<>();
    private final Map<String, String> refractiveFactId = new LinkedHashMap<>();
    /** 归一化词（小写）→ factId（品牌/材质/功能） */
    private final Map<String, String> vocabFactId = new LinkedHashMap<>();
    private final Map<String, List<FactCard>> factsBySubject = new LinkedHashMap<>();
    private final List<String> subjectsByLenDesc = new ArrayList<>();
    private final List<FactCard> activityFacts = new ArrayList<>();
    private final List<FactCard> degreeFacts = new ArrayList<>();
    private final List<FactCard> weightFacts = new ArrayList<>();

    public FactAuditor(List<FactCard> catalog) {
        this.catalog = catalog == null ? new ArrayList<>() : catalog;
        index(this.catalog);
    }

    private void index(List<FactCard> cards) {
        for (FactCard c : cards) {
            if (FactCard.TYPE_PRODUCT.equals(c.getType())) {
                factsBySubject.computeIfAbsent(c.getSubject(), k -> new ArrayList<>()).add(c);
                if (!subjectsByLenDesc.contains(c.getSubject())) {
                    subjectsByLenDesc.add(c.getSubject());
                }
                if ("retail_price".equals(c.getField()) || "market_price".equals(c.getField())) {
                    String v = normNum(c.getValue());
                    if (v != null) {
                        priceSet.add(v);
                        priceFactId.putIfAbsent(v, c.getFactId());
                    }
                } else if ("lens_refractive_index".equals(c.getField())) {
                    String v = normNum(c.getValue());
                    if (v != null) {
                        refractiveSet.add(v);
                        refractiveFactId.putIfAbsent(v, c.getFactId());
                    }
                } else if ("degree_range".equals(c.getField()) && c.getValue() != null && !c.getValue().isEmpty()) {
                    degreeFacts.add(c);
                } else if ("weight".equals(c.getField())) {
                    weightFacts.add(c);
                } else if ("brand".equals(c.getField()) || "material".equals(c.getField()) || "lens_function".equals(c.getField())) {
                    for (String w : splitVocab(c.getValue())) {
                        vocabFactId.putIfAbsent(norm(w), c.getFactId());
                    }
                }
            } else if (FactCard.TYPE_PACKAGE.equals(c.getType()) && "price".equals(c.getField())) {
                String v = normNum(c.getValue());
                if (v != null) {
                    priceSet.add(v);
                    priceFactId.putIfAbsent(v, c.getFactId());
                }
            } else if (FactCard.TYPE_ACTIVITY.equals(c.getType())) {
                activityFacts.add(c);
                if ("group_price".equals(c.getField())) {
                    String v = normNum(c.getValue());
                    if (v != null) {
                        priceSet.add(v);
                        priceFactId.putIfAbsent(v, c.getFactId());
                    }
                }
            }
        }
        subjectsByLenDesc.sort((a, b) -> Integer.compare(b.length(), a.length()));
    }

    // ---------- 对外入口 ----------

    /**
     * 核验一段文案，产出三态报告。任何内部异常都被吞掉并返回已有结果（不伤主链）。
     */
    public FactAuditReport audit(int step, String text) {
        FactAuditReport report = FactAuditReport.empty(step);
        if (text == null || text.isEmpty() || catalog.isEmpty()) {
            return report;
        }
        try {
            doAudit(report, text);
        } catch (Exception e) {
            // 核验器自身故障不得影响流水线（验收 §5：不伤主链）
        }
        return report;
    }

    private void doAudit(FactAuditReport report, String text) {
        Set<String> seen = new LinkedHashSet<>();
        List<FactCard> anchored = anchorProducts(text);

        // 1. 数值类主张
        extractPrices(text, report, anchored, seen);
        extractDiscounts(text, report, anchored, seen);
        extractRefractive(text, report, anchored, seen);
        extractDegreeRanges(text, report, anchored, seen);
        extractMeasures(text, report, anchored, seen);

        // 2. 品牌/材质/功能词（catalog 词 + 行业词库 + 功效词库）
        extractVocabulary(text, report, seen);
    }

    // ---------- 锚定：文本中出现的商品名 ----------

    private List<FactCard> anchorProducts(String text) {
        List<FactCard> anchored = new ArrayList<>();
        Set<String> anchoredSubjects = new HashSet<>();
        if (!subjectsByLenDesc.isEmpty() && !text.isEmpty()) {
            // 长名优先，避免短名是长名子串造成重复锚定
            for (String subject : subjectsByLenDesc) {
                if (subject != null && subject.length() >= 2 && text.contains(subject)
                        && anchoredSubjects.add(subject)) {
                    List<FactCard> cards = factsBySubject.get(subject);
                    if (cards != null) {
                        anchored.addAll(cards);
                    }
                }
            }
        }
        return anchored;
    }

    private static String findFact(List<FactCard> anchored, String field) {
        for (FactCard c : anchored) {
            if (field.equals(c.getField()) && c.getValue() != null && !c.getValue().isEmpty()) {
                return c.getValue();
            }
        }
        return null;
    }

    private static String findFactId(List<FactCard> anchored, String field) {
        for (FactCard c : anchored) {
            if (field.equals(c.getField()) && c.getValue() != null && !c.getValue().isEmpty()) {
                return c.getFactId();
            }
        }
        return null;
    }

    // ---------- 数值类抽取与比对 ----------

    private void extractPrices(String text, FactAuditReport report, List<FactCard> anchored, Set<String> seen) {
        Matcher m = P_PRICE.matcher(text);
        while (m.find()) {
            String raw = m.group(1) != null ? m.group(1) : m.group(2);
            String claim = normNum(raw);
            if (claim == null || !seen.add("price:" + claim)) {
                continue;
            }
            // 价格特殊：锚定商品的 retail_price 与 market_price 任一相等即 matched
            String retail = findFact(anchored, "retail_price");
            String market = findFact(anchored, "market_price");
            if (claim.equals(normNum(retail))) {
                report.addMatched(claim, findFactId(anchored, "retail_price"));
            } else if (claim.equals(normNum(market))) {
                report.addMatched(claim, findFactId(anchored, "market_price"));
            } else if (retail != null || market != null) {
                String actual = retail != null ? retail : market;
                String factId = retail != null ? findFactId(anchored, "retail_price")
                        : findFactId(anchored, "market_price");
                report.addContradicted(claim, factId, actual);
            } else if (priceSet.contains(claim)) {
                report.addMatched(claim, priceFactId.get(claim));
            } else {
                report.addUnsourced(claim);
            }
        }
    }

    private void extractDiscounts(String text, FactAuditReport report, List<FactCard> anchored, Set<String> seen) {
        Matcher m = P_DISCOUNT.matcher(text);
        while (m.find()) {
            String claim = m.group(1) + "折";
            if (!seen.add("discount:" + claim)) {
                continue;
            }
            boolean matched = false;
            // 与 ACTIVE 拼团的 groupPrice/originalPrice 比对
            Map<Long, BigDecimal> orig = new LinkedHashMap<>();
            Map<Long, BigDecimal> grp = new LinkedHashMap<>();
            for (FactCard c : activityFacts) {
                if ("original_price".equals(c.getField()) && normNum(c.getValue()) != null) {
                    orig.put(c.getRowId(), new BigDecimal(normNum(c.getValue())));
                } else if ("group_price".equals(c.getField()) && normNum(c.getValue()) != null) {
                    grp.put(c.getRowId(), new BigDecimal(normNum(c.getValue())));
                }
            }
            for (Map.Entry<Long, BigDecimal> e : orig.entrySet()) {
                BigDecimal g = grp.get(e.getKey());
                if (g == null || e.getValue().signum() == 0) {
                    continue;
                }
                String zhe = g.multiply(BigDecimal.TEN).divide(e.getValue(), 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
                if (zhe.equals(m.group(1)) || (zhe + "折").equals(claim)) {
                    report.addMatched(claim, "activity:lc_group_buy:" + e.getKey() + ":group_price");
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                report.addUnsourced(claim);
            }
        }
    }

    private void extractRefractive(String text, FactAuditReport report, List<FactCard> anchored, Set<String> seen) {
        Matcher m = P_REFRACTIVE.matcher(text);
        while (m.find()) {
            String claim = normNum(m.group(1));
            if (claim == null || !seen.add("refractive:" + claim)) {
                continue;
            }
            judgeNumeric(report, anchored, claim, "refractive", "lens_refractive_index", refractiveSet, refractiveFactId);
        }
    }

    /** 数值类通用三态判定：锚定商品有该字段 → 比对；否则全局集合比对（价格走 extractPrices 专用分支） */
    private void judgeNumeric(FactAuditReport report, List<FactCard> anchored, String claim,
                              String claimType, String field, Set<String> globalSet, Map<String, String> globalFactId) {
        String anchoredVal = findFact(anchored, field);
        if (anchoredVal != null) {
            String anchoredNorm = normNum(anchoredVal);
            if (claim.equals(anchoredNorm)) {
                report.addMatched(claim, findFactId(anchored, field));
            } else {
                report.addContradicted(claim, findFactId(anchored, field), anchoredVal);
            }
            return;
        }
        if (globalSet.contains(claim)) {
            report.addMatched(claim, globalFactId.get(claim));
        } else {
            report.addUnsourced(claim);
        }
    }

    private void extractDegreeRanges(String text, FactAuditReport report, List<FactCard> anchored, Set<String> seen) {
        List<double[]> ranges = new ArrayList<>();
        List<String> claims = new ArrayList<>();
        Matcher m = P_DEGREE_DECIMAL.matcher(text);
        while (m.find()) {
            try {
                ranges.add(new double[]{Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2))});
                claims.add(m.group(0).trim());
            } catch (NumberFormatException ignore) {
            }
        }
        m = P_DEGREE_INT.matcher(text);
        while (m.find()) {
            try {
                ranges.add(new double[]{Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2))});
                claims.add(m.group(0).trim());
            } catch (NumberFormatException ignore) {
            }
        }
        for (int i = 0; i < claims.size(); i++) {
            String claim = claims.get(i);
            if (!seen.add("degree:" + claim)) {
                continue;
            }
            double[] r = ranges.get(i);
            double lo = normDegree(Math.min(r[0], r[1]));
            double hi = normDegree(Math.max(r[0], r[1]));

            String anchoredVal = findFact(anchored, "degree_range");
            if (anchoredVal != null) {
                double[] ar = parseRange(anchoredVal);
                if (ar != null && lo >= normDegree(ar[0]) && hi <= normDegree(ar[1])) {
                    report.addMatched(claim, findFactId(anchored, "degree_range"));
                } else {
                    report.addContradicted(claim, findFactId(anchored, "degree_range"), anchoredVal);
                }
                continue;
            }
            boolean matched = false;
            for (FactCard df : degreeFacts) {
                double[] ar = parseRange(df.getValue());
                if (ar != null && lo >= normDegree(ar[0]) && hi <= normDegree(ar[1])) {
                    report.addMatched(claim, df.getFactId());
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                report.addUnsourced(claim);
            }
        }
    }

    private void extractMeasures(String text, FactAuditReport report, List<FactCard> anchored, Set<String> seen) {
        Matcher m = P_MEASURE.matcher(text);
        while (m.find()) {
            String val = m.group(1);
            String unit = m.group(2);
            String claim = val + unit;
            if (!seen.add("measure:" + claim)) {
                continue;
            }
            // 只对重量（g/克）做 catalog 比对（weight 字段，kg 存储）；mm/° 无来源列，一律 unsourced
            if ("mm".equals(unit) || "°".equals(unit)) {
                report.addUnsourced(claim);
                continue;
            }
            BigDecimal claimG = new BigDecimal(val);
            String anchoredVal = findFact(anchored, "weight");
            if (anchoredVal != null) {
                BigDecimal anchoredG = kgToG(anchoredVal);
                if (anchoredG != null && anchoredG.compareTo(claimG) == 0) {
                    report.addMatched(claim, findFactId(anchored, "weight"));
                } else {
                    report.addContradicted(claim, findFactId(anchored, "weight"),
                            anchoredG == null ? anchoredVal : anchoredG.stripTrailingZeros().toPlainString() + "g");
                }
                continue;
            }
            boolean matched = false;
            for (FactCard wf : weightFacts) {
                BigDecimal g = kgToG(wf.getValue());
                if (g != null && g.compareTo(claimG) == 0) {
                    report.addMatched(claim, wf.getFactId());
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                report.addUnsourced(claim);
            }
        }
    }

    // ---------- 词汇类抽取与比对 ----------

    private void extractVocabulary(String text, FactAuditReport report, Set<String> seen) {
        // 1) catalog 词表命中 → matched
        for (Map.Entry<String, String> e : vocabFactId.entrySet()) {
            String word = e.getKey();
            if (word.length() >= 2 && textContainsNorm(text, word) && seen.add("vocab:" + word)) {
                report.addMatched(word, e.getValue());
            }
        }
        // 2) 同义组：文本出现组内词且 catalog 有组内任一词 → matched；否则 unsourced
        for (String[] group : SYNONYM_GROUPS) {
            String inText = null;
            for (String w : group) {
                if (textContainsNorm(text, w)) {
                    inText = w;
                    break;
                }
            }
            if (inText == null) {
                continue;
            }
            boolean catalogHas = false;
            for (String w : group) {
                if (vocabFactId.containsKey(norm(w))) {
                    catalogHas = true;
                    break;
                }
            }
            if (catalogHas) {
                if (seen.add("vocab:" + norm(inText))) {
                    report.addMatched(inText, vocabFactId.get(norm(group[0])) != null
                            ? vocabFactId.get(norm(group[0])) : vocabFactId.get(norm(group[1])));
                }
            } else if (seen.add("vocab:" + norm(inText))) {
                report.addUnsourced(inText);
            }
        }
        // 3) 裸「钛」：catalog 任一材质含钛 → matched，否则交给词库判 unsourced
        if (textContainsNorm(text, "钛") && seen.add("vocab:钛")) {
            boolean any = vocabFactId.keySet().stream().anyMatch(k -> k.contains("钛"));
            if (any) {
                report.addMatched("钛", vocabFactId.entrySet().stream()
                        .filter(e -> e.getKey().contains("钛")).findFirst().get().getValue());
            }
        }
        // 4) 行业品牌/材质词库：不在 catalog → unsourced（设计稿例子：蔡司）
        for (String w : KNOWN_LEXICON) {
            String nw = norm(w);
            if (textContainsNorm(text, nw) && !vocabFactId.containsKey(nw) && seen.add("lexicon:" + nw)) {
                // 裸「钛」已按 catalog 判定过，避免「钛架」重复报
                if (nw.equals("钛架") && vocabFactId.keySet().stream().anyMatch(k -> k.contains("钛"))) {
                    continue;
                }
                report.addUnsourced(w);
            }
        }
        // 5) 功效/认证高风险词：一律 unsourced（catalog 无此类事实）
        for (String w : EFFICACY_LEXICON) {
            if (textContainsNorm(text, w) && seen.add("efficacy:" + norm(w))) {
                report.addUnsourced(w);
            }
        }
    }

    // ---------- 工具 ----------
    private static BigDecimal kgToG(String kg) {
        String n = normNum(kg);
        if (n == null) {
            return null;
        }
        return new BigDecimal(n).multiply(new BigDecimal("1000"));
    }

    /** 度数单位归一：「度」= 屈光度×100；|v|>30 视为「度」口径除以 100（600度→6.00D） */
    static double normDegree(double v) {
        return Math.abs(v) > 30 ? v / 100.0 : v;
    }

    /** 解析度数区间字符串为 [lo,hi]，兼容 -8.00~+6.00 / 0~800度 / 100-1000 */
    private static double[] parseRange(String s) {
        if (s == null) {
            return null;
        }
        Matcher m = Pattern.compile("([-+]?\\d+(?:\\.\\d+)?)\\s*[~～\\-—]\\s*([-+]?\\d+(?:\\.\\d+)?)").matcher(s);
        if (!m.find()) {
            return null;
        }
        try {
            double a = Double.parseDouble(m.group(1));
            double b = Double.parseDouble(m.group(2));
            return new double[]{Math.min(a, b), Math.max(a, b)};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 数值归一化：去前导零/尾零，统一无小数尾 */
    static String normNum(String s) {
        if (s == null || s.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(s.trim()).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 词表拆分：支持 / 、 ， 空格 分隔的多值字段 */
    static List<String> splitVocab(String v) {
        List<String> out = new ArrayList<>();
        if (v == null || v.isEmpty()) {
            return out;
        }
        for (String w : v.split("[/、，,;；|\\s]+")) {
            if (!w.isEmpty()) {
                out.add(w);
            }
        }
        return out;
    }

    static String norm(String w) {
        return w == null ? "" : w.trim().toLowerCase();
    }

    private static boolean textContainsNorm(String text, String word) {
        return text.toLowerCase().contains(norm(word));
    }
}
