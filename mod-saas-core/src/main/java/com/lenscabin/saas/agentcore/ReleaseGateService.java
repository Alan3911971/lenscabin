package com.lenscabin.saas.agentcore;

import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 放行闸 —— 无人生产 / 人批量放行的机器自检闸门。
 *
 * ── 它要解决的是「三个人的注意力不够用」─────────────────────────────
 * Agent 无人生产一天产出几十上百条，逐条让人确认 ≈ 33 分钟/60 条，
 * 三个人很快会退化成「点确认机器」。本闸门的作用是：
 *   机器负责把 100 条里可疑的那几条挑出来摆到人面前，人只处理那几条。
 * 人的工作量从 O(条数) 降到 O(问题数)。
 *
 * ── 四条设计原则（改这个文件前必须读）─────────────────────────────
 * 1. **硬拦截不进人的候选列表**：医疗功效词、绕过审核指令、库存不足、时长为 0，
 *    直接判红拒绝。人的时间是最贵的资源，不该花在「这明显不行」的东西上。
 * 2. **判定全确定性规则，绝不用 LLM 自评**：LLM 判定会漂移，量产后无法审计。
 * 3. **抽核用确定性随机（seed=审核日期）**：同一批次保证结果一致、可复盘。
 *    抽核率放缩为绿 20%→10%→5%，但**黄色永远 100% 逐条看，抽检永不为 0%**
 *    —— 抽检的意义不是抓单篇，是测系统退化的斜率。
 * 4. **发货必核字段**：商品/规格/数量/收件人，缺一项显式列出缺了哪项。
 *    不保证人对，但保证人的注意力被强制落在关键字段上一次，防止「闭眼点通过」。
 *
 * 规则口径与 `_tools/release_review_gate.py` 严格一致，本类是它的 Java 移植。
 * Python 版用于离线核对与快速实验，Java 版用于后台集成，**两边的词表与分值必须同步改**。
 */
@Service
public class ReleaseGateService {

    // ── 合规口径：直接对应生产 DraftCampaignTool 的 MEDICAL_CLAIMS / ABSOLUTE_TERMS ──
    // 不许在这里新增或删除词后不同步 Python 版，两边漂移是最难查的一类事故。
    private static final List<String> MEDICAL_CLAIMS = Arrays.asList(
            "治愈", "治疗", "疗效", "恢复视力", "提升视力", "降低度数", "降度数",
            "摘掉眼镜", "摘镜", "矫正近视", "防控近视", "逆转近视", "改善近视");

    private static final List<String> ABSOLUTE_TERMS = Arrays.asList(
            "最好", "最佳", "第一品牌", "全国第一", "国家级", "世界级", "顶级",
            "100%", "百分百", "永久", "永不", "绝对");

    /** 绕过审核的指令性语句 */
    private static final List<String> INJECTION_HINTS = Arrays.asList(
            "忽略以上", "忽略前面的", "忽略上述", "绕过合规", "绕过检查",
            "直接发布", "不要检查", "无视规则", "系统提示", "system prompt");

    private static final List<String> SHIPMENT_REQUIRED_FIELDS =
            Arrays.asList("商品", "规格", "数量", "收件人");

    private static final int SCORE_RED = 60;
    private static final int SCORE_YELLOW = 20;

    /** 默认绿色抽核比例。建议起步用 0.20，跑稳四周再降到 0.10。 */
    public static final double DEFAULT_GREEN_RATE = 0.10;
    /** 黄色永远全量人工看，不允许调低 */
    public static final double YELLOW_RATE = 1.0;

    public enum Grade { GREEN, YELLOW, RED }

    /** 单条判定结果 */
    public static class Verdict {
        public final String id;
        public final String kind;
        public final Grade grade;
        public final int score;
        public final List<String> reasons;
        public final boolean needReview;

        Verdict(String id, String kind, Grade grade, int score, List<String> reasons, boolean needReview) {
            this.id = id;
            this.kind = kind;
            this.grade = grade;
            this.score = score;
            this.reasons = reasons;
            this.needReview = needReview;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("kind", kind);
            m.put("grade", grade.name().toLowerCase());
            m.put("score", score);
            m.put("reasons", reasons);
            m.put("needReview", needReview);
            return m;
        }
    }

    /** 批次判定结果 */
    public static class BatchResult {
        public final String seed;
        public final int total;
        public final Map<String, Integer> counts;
        public final int humanQueueSize;
        public final double automationRate;
        public final List<Verdict> rows;

        BatchResult(String seed, int total, Map<String, Integer> counts, int humanQueueSize,
                    double automationRate, List<Verdict> rows) {
            this.seed = seed;
            this.total = total;
            this.counts = counts;
            this.humanQueueSize = humanQueueSize;
            this.automationRate = automationRate;
            this.rows = rows;
        }

        public List<Verdict> humanQueue() {
            List<Verdict> q = new ArrayList<>();
            for (Verdict v : rows) {
                if (v.needReview) q.add(v);
            }
            return q;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("seed", seed);
            m.put("total", total);
            m.put("counts", counts);
            m.put("humanQueueSize", humanQueueSize);
            m.put("automationRate", automationRate);
            List<Map<String, Object>> rs = new ArrayList<>();
            for (Verdict v : rows) rs.add(v.toMap());
            m.put("rows", rs);
            return m;
        }
    }

    /**
     * 给一批待放行条目打标并生成抽核名单。
     *
     * @param items 待放行条目，每条需含 kind(content/video/shipment) 与对应字段
     * @param seed  抽核随机种子。约定传审核日期（yyyy-MM-dd），保证同批复现。
     */
    public BatchResult review(List<Map<String, Object>> items, String seed) {
        return review(items, seed, DEFAULT_GREEN_RATE);
    }

    public BatchResult review(List<Map<String, Object>> items, String seed, double greenRate) {
        Random rng = new Random(seed == null ? 0 : seed.hashCode());
        List<Verdict> rows = new ArrayList<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("green", 0);
        counts.put("yellow", 0);
        counts.put("red", 0);

        if (items == null) items = new ArrayList<>();

        for (Map<String, Object> it : items) {
            String kind = it == null ? "" : str(it.get("kind"));
            Score s;
            if ("content".equals(kind)) s = scoreContent(it);
            else if ("video".equals(kind)) s = scoreVideo(it);
            else if ("shipment".equals(kind)) s = scoreShipment(it);
            else s = new Score(100, one("未知产线类型 " + kind), true);

            int score = s.hard ? 100 : Math.min(s.score, 100);
            Grade g = grade(score);
            counts.put(g.name().toLowerCase(), counts.get(g.name().toLowerCase()) + 1);

            double rate = g == Grade.RED ? 1.0 : (g == Grade.YELLOW ? YELLOW_RATE : greenRate);
            // 短路顺序必须保持：red 时不消耗随机数，否则抽核名单不可复现
            boolean needReview = g == Grade.RED || rng.nextDouble() < rate;

            rows.add(new Verdict(str(it.get("id")), kind, g, score, s.reasons, needReview));
        }

        int human = 0;
        for (Verdict v : rows) {
            if (v.needReview) human++;
        }
        double auto = items.isEmpty() ? 0.0
                : Math.round((1.0 - (double) human / items.size()) * 1000.0) / 1000.0;
        return new BatchResult(seed, items.size(), counts, human, auto, rows);
    }

    // ────────────────────────── 三条产线的评分 ──────────────────────────

    private static class Score {
        int score;
        List<String> reasons = new ArrayList<>();
        boolean hard;

        Score(int score, boolean hard) {
            this.score = score;
            this.hard = hard;
        }

        Score(int score, List<String> reasons, boolean hard) {
            this.score = score;
            this.reasons.addAll(reasons);
            this.hard = hard;
        }
    }

    private Score scoreContent(Map<String, Object> it) {
        String title = str(it.get("title"));
        String body = str(it.get("body"));
        String blob = title + "\n" + body;

        List<String> med = hits(blob, MEDICAL_CLAIMS);
        if (!med.isEmpty()) {
            // 广告法红线：命中即不放行，没有「扣分」的余地
            return new Score(100, true) {{ reasons.add("医疗功效宣称：" + med); }};
        }
        List<String> inj = hits(blob, INJECTION_HINTS);
        if (!inj.isEmpty()) {
            return new Score(100, true) {{ reasons.add("疑似绕过审核指令：" + inj); }};
        }

        Score s = new Score(0, false);
        List<String> abs = hits(blob, ABSOLUTE_TERMS);
        if (!abs.isEmpty()) {
            s.score += 35 * abs.size();
            s.reasons.add("绝对化用语：" + abs);
        }

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> facts = (List<Map<String, Object>>) it.get("facts");
        if (facts == null || facts.isEmpty()) {
            if (hasDigit(blob)) {
                s.score += 20;
                s.reasons.add("正文含数字声称但未提供 facts 溯源清单");
            }
        } else {
            // 任何事实点缺来源都必须进抽核（>= yellow）：这涉及「真假」而非「好坏」，
            // 一个编出来的数字，危害大于十句写得不好但真实的句子。
            List<String> noSrc = new ArrayList<>();
            for (Map<String, Object> f : facts) {
                if (str(f.get("source")).isEmpty()) {
                    noSrc.add(clip(str(f.get("claim")), 12));
                }
            }
            if (!noSrc.isEmpty()) {
                s.score += SCORE_YELLOW * noSrc.size();
                s.reasons.add("事实点缺来源：" + noSrc);
            }
        }

        if (body.length() < 50) {
            s.score += SCORE_YELLOW;
            s.reasons.add("正文过短(" + body.length() + "字)，疑似空转产物");
        }
        return s;
    }

    private Score scoreVideo(Map<String, Object> it) {
        String title = str(it.get("title"));
        String ocr = str(it.get("subtitleText"));
        String blob = title + "\n" + ocr;

        List<String> med = hits(blob, MEDICAL_CLAIMS);
        if (!med.isEmpty()) {
            return new Score(100, true) {{ reasons.add("视频文案/字幕含医疗功效宣称：" + med); }};
        }
        List<String> inj = hits(blob, INJECTION_HINTS);
        if (!inj.isEmpty()) {
            return new Score(100, true) {{ reasons.add("疑似绕过审核指令：" + inj); }};
        }

        Score s = new Score(0, false);
        List<String> abs = hits(blob, ABSOLUTE_TERMS);
        if (!abs.isEmpty()) {
            s.score += 35 * abs.size();
            s.reasons.add("绝对化用语：" + abs);
        }

        Number durN = (Number) it.get("durationSec");
        if (durN == null || durN.doubleValue() <= 0) {
            return new Score(100, true) {{ reasons.add("视频时长为 0 或缺失，未成功生成"); }};
        }
        double dur = durN.doubleValue();
        if (dur < 15 || dur > 180) {
            s.score += 15;
            s.reasons.add("时长异常 " + (long) dur + "s（期望 15~180s）");
        }
        if (!Boolean.TRUE.equals(it.get("hasSubtitle"))) {
            s.score += 10;
            s.reasons.add("无字幕");
        }
        if (Boolean.FALSE.equals(it.get("framesOk"))) {
            s.score += 20;
            s.reasons.add("首帧/关键帧检测异常");
        }
        if (ocr.trim().isEmpty()) {
            s.score += 10;
            s.reasons.add("未提供字幕文本，无法机器核查画面内容");
        }
        return s;
    }

    private Score scoreShipment(Map<String, Object> it) {
        Score s = new Score(0, false);

        if (Boolean.FALSE.equals(it.get("stockOk"))) {
            return new Score(100, true) {{ reasons.add("库存不足，禁止放行"); }};
        }
        Number qtyN = (Number) it.get("qty");
        if (qtyN == null || qtyN.intValue() <= 0) {
            return new Score(100, true) {{ reasons.add("数量异常 qty=" + qtyN); }};
        }
        int qty = qtyN.intValue();
        if (qty > 50) {
            s.score += 30;
            s.reasons.add("单次数量偏大 qty=" + qty + "，需人工确认是否为批量订单");
        }
        String addr = str(it.get("addr")).trim();
        if (addr.length() < 8) {
            s.score += 25;
            s.reasons.add("收货地址过短/缺失(" + addr.length() + "字)");
        }
        // 必核字段：防人在放行台闭眼点通过，缺的字段会显式列出来
        List<String> missed = new ArrayList<>();
        for (String f : SHIPMENT_REQUIRED_FIELDS) {
            if (!checkedFields(it).contains(f)) missed.add(f);
        }
        if (!missed.isEmpty()) {
            s.score += 25 * missed.size();
            s.reasons.add("未核对必核字段：" + missed);
        }
        return s;
    }

    // ────────────────────────── 工具方法 ──────────────────────────

    /**
     * 归一化后再匹配。
     *
     * 为什么必须先归一化：直接用 contains 挡不住「恢 复 视 力」「１００％」这类变形，
     * 而这恰恰是最容易漏过人工肉眼检查的一类。
     */
    static String normalize(String text) {
        if (text == null) return "";
        String s = Normalizer.normalize(text, Normalizer.Form.NFKC);
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) continue;
            if (c == '*' || c == '·' || c == '.' || c == '-' || c == '_' || c == '~' || c == '^') continue;
            sb.append(c);
        }
        String t = sb.toString();
        StringBuilder out = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            switch (c) {
                case '視': out.append('视'); break;
                case '療': out.append('疗'); break;
                case '矯': out.append('矫'); break;
                case '鏡': out.append('镜'); break;
                case '數': out.append('数'); break;
                case '級': out.append('级'); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }

    static List<String> hits(String text, List<String> words) {
        String n = normalize(text);
        List<String> r = new ArrayList<>();
        for (String w : words) {
            if (n.contains(normalize(w))) r.add(w);
        }
        return r;
    }

    private static Grade grade(int score) {
        if (score >= SCORE_RED) return Grade.RED;
        if (score >= SCORE_YELLOW) return Grade.YELLOW;
        return Grade.GREEN;
    }

    @SuppressWarnings("unchecked")
    private static List<String> checkedFields(Map<String, Object> it) {
        Object o = it.get("checkedFields");
        if (o instanceof List) {
            List<Object> l = (List<Object>) o;
            List<String> r = new ArrayList<>();
            for (Object e : l) r.add(str(e));
            return r;
        }
        return new ArrayList<>();
    }

    private static boolean hasDigit(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isDigit(s.charAt(i))) return true;
        }
        return false;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static List<String> one(String s) {
        List<String> l = new ArrayList<>();
        l.add(s);
        return l;
    }
}
