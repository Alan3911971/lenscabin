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
 * 4. **发货必核字段走「放行前置」，不走进「评分」**：商品/规格/数量/收件人四项由
 *    `ReleaseDecisionStore` 在签字时强制勾满，勾不满拒绝落库。
 *    **不要把它做成扣分项** —— 评分那一刻必然"未核对"，四项 +25 会算出 100 分红，
 *    等于把"动作还没发生"当成"内容不合格"，发货线就会永远全红、人队列恒等于全部订单。
 *    （2026-10-31 修正过一次，注释留在 scoreShipment 里防止加回。）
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
            Score s = score(it);

            int score = s.hard ? 100 : Math.min(s.score, 100);
            Grade g = grade(score);
            counts.put(g.name().toLowerCase(), counts.get(g.name().toLowerCase()) + 1);

            // 发货线**永远**需要人：商品/规格/数量/收件人是实物核对，机器给不出结论。
            // 它的 green 只表示「内容上没发现问题」，不等于可以自动放行 ——
            // 若把发货单判成「不必人看」，它就会既不在人队列里、也没人签字，永远卡住；
            // 更糟的是批量放行会写出 checked_fields=NULL 的签字，等于替人签"四项已核"。
            boolean forceReview = "shipment".equals(kind(it));

            double rate = g == Grade.RED ? 1.0 : (g == Grade.YELLOW ? YELLOW_RATE : greenRate);
            // 短路顺序必须保持：red 与 forceReview 时不消耗随机数，否则抽核名单不可复现
            boolean needReview;
            if (g == Grade.RED) needReview = true;
            else if (forceReview) needReview = true;
            else needReview = rng.nextDouble() < rate;

            rows.add(new Verdict(str(it.get("id")), kind(it), g, score, s.reasons, needReview));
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

    /**
     * 单条评分结果。
     *
     * <p>对外可见是为了让 score() 能被单测直接调用 —— 评分规则必须可单测锁住，
     * 否则下一次调整参数就是盲改。
     */
    public static class Score {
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

    /**
     * 单条评分入口。
     *
     * <p>对外可见是刻意的：**评分规则的每一条都必须能被单测锁死**。
     * 今天这次改动就是教训 —— 「无字幕」扣分从来不是检测结果而是硬编码假设，
     * 因为没有单测能单独打这一条，它藏了很久。
     */
    public static Score score(Map<String, Object> it) {
        String kind = kind(it);
        if ("content".equals(kind)) return scoreContent(it);
        if ("video".equals(kind)) return scoreVideo(it);
        if ("shipment".equals(kind)) return scoreShipment(it);
        return new Score(100, one("未知产线类型 " + kind), true);
    }

    private static String kind(Map<String, Object> it) {
        return it == null ? "" : str(it.get("kind"));
    }

    private static Score scoreContent(Map<String, Object> it) {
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
            List<String> claims = numericClaims(blob);
            if (!claims.isEmpty()) {
                s.score += SCORE_YELLOW;
                s.reasons.add("功效类数字声称但无来源：" + claims);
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

    private static Score scoreVideo(Map<String, Object> it) {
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
        // 下限从 15s 改成 5s：实测库存视频全是 10.04s 竖屏短视频，
        // 而抖音/视频号/快手的主流完播区就在 7~15s。按 15s 卡会把**所有正常短视频**
        // 判成异常 —— 这正踩规矩 256②「一条规则让全部样本命中时，先怀疑规则」。
        // 低于 5s 基本是废片或首尾帧残留，保留处罚；上限用于挡住超长未剪辑素材。
        if (dur < 5 || dur > 180) {
            s.score += 25;
            s.reasons.add("时长异常 " + (long) dur + "s（期望 5~180s）");
        }

        // 音轨 / 字幕：只有真检测过才判分，没检测过不许当成"没有"（规矩 256）。
        // 探针失败时 detected=false ⇒ 这里只标注、不扣分。
        boolean detected = Boolean.TRUE.equals(it.get("probeDetected"));
        if (!detected) {
            String why = str(it.get("probeNote"));
            s.reasons.add("未完成画面/音轨检测，此项未参与打分"
                    + (why.isEmpty() ? "" : "（" + why + "）"));
        } else {
            boolean sub = Boolean.TRUE.equals(it.get("hasSubtitle"));
            boolean audio = Boolean.TRUE.equals(it.get("hasAudio"));
            if (!sub && !audio) {
                // 既听不到也看不到 —— 观众接收不到任何信息，这是真缺陷
                s.score += 25;
                s.reasons.add("无字幕且无音轨：观众既听不到解说也看不到文案");
            } else if (!sub) {
                s.score += 10;
                s.reasons.add("无字幕（已有配音，影响较小）");
            } else if (!audio) {
                s.score += 5;
                s.reasons.add("无音轨：没有解说配音");
            }
        }

        if (Boolean.FALSE.equals(it.get("framesOk"))) {
            s.score += 20;
            s.reasons.add("首帧/关键帧检测异常");
        }
        return s;
    }

    private static Score scoreShipment(Map<String, Object> it) {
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
        // ── 「未核对必核字段」不再扣分（2026-10-31 修正）─────────────────────
        // 原来的写法是 missed 每项 +25，四项全空 ⇒ 100 分 ⇒ 红。
        // 问题在于：任何新订单在评分这一刻都**必然**处于「还没人核对」状态，
        // 于是发货线 100% 判红，红失去了筛选功能，人队列恒等于全部订单，
        // 自动化率对发货线结构性为 0 —— 这是口径错，不是内容有问题。
        // 归位：「核对四项」是**放行前置条件**，由 ReleaseDecisionStore.validate()
        // 在签字时强制（勾不满直接拒绝落库）。评分只该反映内容本身的风险。
        // 刻意保留下面这段注释，防止后来者又把它加回评分。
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

    /**
     * 「功效类数字声称」识别：只认**比例 / 倍数 / 涨跌**这类既能造假、又直接影响购买决策的数字。
     *
     * <p>为什么不能见数字就扣分（2026-10-31 修正）：原来的实现是 {@code hasDigit} 一律 +20，
     * 结果实测 6 条真实文案全判黄，理由都是「戴眼镜连轴转10小时」「才18g」「200元档」「5副眼镜」
     * —— 这些是场景描述与商品参数，要求「我一天戴 10 小时」提供溯源是荒谬的。
     * 见数字必扣分等于把所有文案按同一个理由判黄，那这个信号就没有任何区分度了。
     *
     * <p>真正该管的是「降低蓝光 90%」「提升 3 倍」这种：它长得像功效宣称，可能踩广告法，
     * 且机器无法验证。命中即黄，要求产线给出检测报告或改成不带数字的表达。
     */
    private static final java.util.regex.Pattern NUM_CLAIM = java.util.regex.Pattern.compile(
            "(\\d+(?:[.,]\\d+)?\\s*(?:%|％|倍|成))"
                    + "|((?:提升|提高|降低|下降|减少|增加|缩短|延长|放大|缩小|改善)[了约达]{0,2}[^。；;\\n]{0,6}?\\d+(?:\\.\\d+)?)"
                    + "|((?:\\d+(?:\\.\\d+)?\\s*[^。；;\\n]{0,4}?)(?:提升|提高|降低|下降|减少|增加|缩短|延长))");

    /** 命中片段，最多给 3 个（再多理由栏也放不下） */
    static List<String> numericClaims(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        java.util.regex.Matcher m = NUM_CLAIM.matcher(normalize(text));
        while (m.find() && out.size() < 3) {
            String g = m.group();
            if (g != null && !g.trim().isEmpty()) out.add(g.trim());
        }
        return out;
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
