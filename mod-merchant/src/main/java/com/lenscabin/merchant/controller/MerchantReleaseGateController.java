package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AgentTaskRunService;
import com.lenscabin.merchant.service.AgentTaskScheduler;
import com.lenscabin.saas.agentcore.Mp4DurationReader;
import com.lenscabin.saas.agentcore.ReleaseGateService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.text.SimpleDateFormat;
import java.util.*;

/**
 * 放行闸（Batch Release Gate）— 只读预览接口。
 *
 * <p>设计来源：docs/无人生产与人批量放行设计_v1.md 第 4 层「放行层」。
 * 判定逻辑全部在 {@link ReleaseGateService}（与 _tools/release_review_gate.py 逐条对齐的 Java 版），
 * 本类只负责「把真实库里的待放行条目翻译成闸门认识的 items」，不做任何打分。
 *
 * <p><b>本阶段（段 4）只读</b>：不写库、不改任何业务表状态，也不提供「通过/驳回」按钮。
 * 决策落库（谁在什么时候放行了哪一条）需要独立建表，属下一段独立变更，
 * 遵守《运维接入与发版规范》§1.2「一次只做一件事」。
 *
 * <p><b>视频线自 T1 起纳入评分</b>：时长由 {@link Mp4DurationReader} 直接解析 mp4 的
 * moov/mvhd，不需要 ffmpeg（生产那个是 Playwright 定制构建，只含 webm/matroska，打不开 mp4）。
 * 解析不出时长的行**不进评分**，单独计数并写明原因 —— 喂 null 会被判「未成功生成」而全量标红，
 * 那是假警报（规矩 250）。
 */
@RestController
@RequestMapping("/merchant/api/ai/release")
public class MerchantReleaseGateController extends AiCenterBaseController {

    /** 单次最多评多少条，防止一次拉爆浏览器与 JVM 堆 */
    private static final int MAX_LIMIT = 500;

    private final ReleaseGateService gate = new ReleaseGateService();

    public MerchantReleaseGateController(JdbcTemplate jdbc, AgentTaskRunService runner,
                                        ObjectProvider<AgentTaskScheduler> schedulerProvider) {
        super(jdbc, runner, schedulerProvider);
    }

    /**
     * 放行台主接口：给三条产线的待放行条目打绿/黄/红，并给出人要看的那一小撮。
     *
     * @param date      抽核种子，约定传审核日期 yyyy-MM-dd；同一天同一批数据结果可复现
     * @param limit     单类产线最多取多少条
     * @param greenRate 绿色抽核比例（黄色永远 100% 人工，不可调）
     */
    @GetMapping("/queue")
    public Map<String, Object> queue(
            @RequestParam(value = "date", required = false) String date,
            @RequestParam(value = "limit", required = false, defaultValue = "200") int limit,
            @RequestParam(value = "greenRate", required = false, defaultValue = "0.1") double greenRate) {

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);

        String seed = (date == null || date.trim().isEmpty())
                ? new SimpleDateFormat("yyyy-MM-dd").format(new Date())
                : date.trim();
        int cap = Math.max(1, Math.min(limit, MAX_LIMIT));
        double rate = greenRate <= 0 ? ReleaseGateService.DEFAULT_GREEN_RATE
                : Math.min(greenRate, ReleaseGateService.YELLOW_RATE);

        Long storeId = MerchantSessionUtils.currentStoreId();
        if (storeId == null) storeId = 1L;

        List<Map<String, Object>> items = new ArrayList<>();
        Map<String, Map<String, Object>> display = new LinkedHashMap<>();
        Map<String, Object> scope = new LinkedHashMap<>();
        StringBuilder warn = new StringBuilder();

        // ── 产线 1：内容 ────────────────────────────────────────────────
        try {
            int n = collectContent(storeId, cap, items, display, warn);
            scope.put("content", n);
        } catch (Exception e) {
            scope.put("content", 0);
            appendWarn(warn, "内容线读取失败：" + e.getMessage());
        }

        // ── 产线 2：发货 ────────────────────────────────────────────────
        try {
            int n = collectShipment(storeId, cap, items, display, warn);
            scope.put("shipment", n);
        } catch (Exception e) {
            scope.put("shipment", 0);
            appendWarn(warn, "发货线读取失败：" + e.getMessage());
        }

        // ── 产线 3：视频（T1 起纳入评分，时长直接解 mp4 头）──────────────
        try {
            Map<String, Object> vs = collectVideo(storeId, cap, items, display, warn);
            scope.put("video", vs.get("scored"));
            scope.put("videoPending", vs.get("total"));
            scope.put("videoUnparsed", vs.get("unparsed"));
            scope.put("videoUnsupported", vs.get("unsupported"));
            scope.put("videoPublished", vs.get("published"));
        } catch (Exception e) {
            scope.put("video", 0);
            scope.put("videoPending", 0);
            scope.put("videoUnparsed", 0);
            scope.put("videoUnsupported", 0);
            scope.put("videoPublished", 0);
            appendWarn(warn, "视频线读取失败：" + e.getMessage());
        }

        // ── 判定 ────────────────────────────────────────────────────────
        ReleaseGateService.BatchResult br = gate.review(items, seed, rate);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (ReleaseGateService.Verdict v : br.rows) {
            rows.add(merge(v, display));
        }
        List<Map<String, Object>> human = new ArrayList<>();
        for (ReleaseGateService.Verdict v : br.humanQueue()) {
            human.add(merge(v, display));
        }
        // 人看的那一摞按「红在前、分数高的在前」排，别让人自己在列表里找
        human.sort((a, b) -> {
            int ga = rank(a.get("grade")), gb = rank(b.get("grade"));
            if (ga != gb) return ga - gb;
            return ((Integer) b.get("score")) - ((Integer) a.get("score"));
        });

        r.put("seed", seed);
        r.put("generatedAt", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
        r.put("storeId", storeId);
        r.put("greenRate", rate);
        r.put("scope", scope);
        r.put("total", br.total);
        r.put("counts", br.counts);
        r.put("humanQueueSize", br.humanQueueSize);
        r.put("automationRate", br.automationRate);
        r.put("rows", rows);
        r.put("humanQueue", human);
        r.put("warnings", warn.length() == 0 ? "" : warn.toString());
        r.put("readonly", true);
        return r;
    }

    /** 放行台当前口径自述，页面上直接展示，避免「这数字怎么算的」变成口头传说 */
    @GetMapping("/policy")
    public Map<String, Object> policy() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("greenRateDefault", ReleaseGateService.DEFAULT_GREEN_RATE);
        r.put("yellowRate", ReleaseGateService.YELLOW_RATE);
        r.put("redThreshold", 60);
        r.put("yellowThreshold", 20);
        r.put("hardBlock", Arrays.asList(
                "医疗功效宣称（治愈/治疗/恢复视力/降度数…）",
                "疑似绕过审核指令（忽略以上/直接发布/系统提示…）",
                "视频时长缺失",
                "库存不足 / 数量异常"));
        r.put("shipmentRequiredFields", Arrays.asList("商品", "规格", "数量", "收件人"));
        r.put("videoDurationSource", "直接解析 mp4 的 moov/mvhd（Mp4DurationReader），不依赖 ffmpeg；"
                + "解析不出的行不进评分，单独计数并写明原因");
        r.put("note", "硬拦截不进人队列（不是人工能拍板的），直接退回产线。");
        return r;
    }

    // ────────────────────────── 三条产线的取数 ──────────────────────────

    /**
     * 内容线：取未发布的流水线产物。
     *
     * <p>facts 目前恒为空清单 —— 流水线没有结构化的「事实点-来源」列，
     * 这里传空是为了让「正文含数字但无溯源」按设计 +20 分进人工，
     * 属于保守方向（宁可让人多看一眼）。等 step2_output 的溯源结构定下来再接。
     */
    private int collectContent(Long storeId, int cap, List<Map<String, Object>> items,
                               Map<String, Map<String, Object>> display, StringBuilder warn) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, title, final_content, selected_topic, publish_status, status"
                        + " FROM lc_ai_content_pipeline"
                        + " WHERE deleted = 0 AND store_id = ? ORDER BY id DESC LIMIT ?",
                storeId, cap);
        int n = 0;
        int noBody = 0;
        for (Map<String, Object> row : rows) {
            String ps = str(row.get("publish_status"));
            if ("PUBLISHED".equalsIgnoreCase(ps)) continue;   // 已出去的不用再放行
            String body = str(row.get("final_content"));
            if (body.isEmpty()) body = str(row.get("selected_topic"));
            if (body.isEmpty()) noBody++;

            String id = "content:" + row.get("id");
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("id", id);
            it.put("kind", "content");
            it.put("title", str(row.get("title")));
            it.put("body", body);
            it.put("facts", new ArrayList<Map<String, Object>>());
            items.add(it);

            Map<String, Object> d = new LinkedHashMap<>();
            d.put("title", clip(str(row.get("title")), 40));
            d.put("snippet", clip(body.replaceAll("\\s+", " ").trim(), 60));
            d.put("source", "内容流水线 #" + row.get("id")
                    + (ps.isEmpty() ? "" : " · " + ps));
            display.put(id, d);
            n++;
        }
        if (noBody > 0) {
            appendWarn(warn, "有 " + noBody + " 条内容产物正文为空（最终稿与选题都空），已按空转产物判黄");
        }
        return n;
    }

    /**
     * 发货线：取已付款、尚未发出（处理状态非 SHIPPED/已发货）的订单。
     *
     * <p>历史订单 store_id 大量为 NULL（实测 81/83），故这里放宽为 store_id=? OR IS NULL，
     * 否则放行台会「看起来没单」。这是数据现状，不是设计。
     */
    private int collectShipment(Long storeId, int cap, List<Map<String, Object>> items,
                                Map<String, Map<String, Object>> display, StringBuilder warn) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT o.id, o.status, o.processing_status, o.shipping_address, o.receiver_name,"
                        + " (SELECT COALESCE(SUM(i.quantity), 0) FROM lc_order_item i WHERE i.order_id = o.id) qty,"
                        + " (SELECT COUNT(*) FROM lc_order_item i WHERE i.order_id = o.id) item_cnt"
                        + " FROM lc_order o"
                        + " WHERE o.status = 'PAID'"
                        + "   AND (o.store_id = ? OR o.store_id IS NULL)"
                        + "   AND (o.processing_status IS NULL"
                        + "        OR o.processing_status NOT IN ('SHIPPED', '已发货'))"
                        + " ORDER BY o.id DESC LIMIT ?",
                storeId, cap);
        int n = 0;
        int noItem = 0;
        for (Map<String, Object> row : rows) {
            Object qtyObj = row.get("qty");
            int qty = qtyObj instanceof Number ? ((Number) qtyObj).intValue() : 0;
            Object cntObj = row.get("item_cnt");
            int itemCnt = cntObj instanceof Number ? ((Number) cntObj).intValue() : 0;
            if (itemCnt == 0) noItem++;

            String id = "shipment:" + row.get("id");
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("id", id);
            it.put("kind", "shipment");
            it.put("qty", qty);
            // 库存没核过就传 null，不传 true —— 传 true 等于替仓管签字
            it.put("stockOk", null);
            it.put("addr", str(row.get("shipping_address")));
            // 必核字段（商品/规格/数量/收件人）必须由人在放行台上逐项确认，
            // 本接口只读，无从得知「核过没有」，故一律为空 ⇒ 必然进人工。
            it.put("checkedFields", new ArrayList<String>());
            items.add(it);

            Map<String, Object> d = new LinkedHashMap<>();
            d.put("title", clip(str(row.get("receiver_name")), 20) + " · 订单 #" + row.get("id"));
            d.put("snippet", clip(str(row.get("shipping_address")), 60));
            d.put("source", "订单 " + str(row.get("status"))
                    + (str(row.get("processing_status")).isEmpty() ? ""
                    : " / " + str(row.get("processing_status")))
                    + " · " + itemCnt + " 件 " + qty + " 只");
            display.put(id, d);
            n++;
        }
        if (noItem > 0) {
            appendWarn(warn, "有 " + noItem + " 张订单没有明细（lc_order_item 为空），数量按 0 判红，需人工核");
        }
        return n;
    }

    /** URL 前缀 /merchant/ai-files/ 对应磁盘 /opt/lenscabin/uploads/ai/（见 MerchantWebConfig 静态映射） */
    private static final String URL_PREFIX = "/merchant/ai-files/";
    private static final String LOCAL_ROOT = "/opt/lenscabin/uploads/ai/";

    /**
     * 本平台真正支持的发布渠道。台账里混着大量历史灌入的其它平台
     * （Soul / 掘金 / 贴吧 / 飞书 / 钉钉 / CSDN / 闲鱼 / 淘宝直播…每个 1 条），
     * 这些平台**我们压根发不出去**，摆到人面前也拍不了板 —— 人会问「这平台哪来的」。
     * 它们不进评分，单独计数并在页面上说明。
     */
    private static final Set<String> SUPPORTED_PLATFORMS = new HashSet<>(Arrays.asList(
            "抖音", "快手", "小红书", "B站", "哔哩哔哩", "头条号", "视频号",
            "DOUYIN", "KUAISHOU", "XIAOHONGSHU", "BILIBILI", "TOUTIAO", "CHANNELS"));

    /**
     * 视频线：取发布台账里带视频、尚未发布、且平台在支持范围内的任务，时长直接读 mp4 头。
     *
     * <p>不走 ffmpeg —— 生产内那个是 Playwright 定制构建
     * （`--disable-everything`，只编了 webm/matroska + mjpeg），对 .mp4 一律报
     * `Invalid data found when processing input`。而 mp4 的时长本来就写在 mvhd 里，
     * 读 8 个字节即可，不需要解码、不需要子进程、不需要装软件。
     *
     * <p>三类不进评分，都要**单独报数 + 说明原因**（规矩 250：不喂 null，也不静默丢弃）：
     * <ul>
     *   <li>已 PUBLISHED：已经发出去了，不需要放行（放进人队列就是浪费人的注意力）</li>
     *   <li>平台不在支持范围：发不出去，人也拍不了板</li>
     *   <li>时长解析不出：喂 null 会被判「未成功生成」而全量标红，那是假警报</li>
     * </ul>
     */
    private Map<String, Object> collectVideo(Long storeId, int cap,
                                             List<Map<String, Object>> items,
                                             Map<String, Map<String, Object>> display,
                                             StringBuilder warn) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, platform, title, status, video_url, created_at FROM lc_ai_publish_task"
                        + " WHERE video_url IS NOT NULL AND video_url <> ''"
                        + "   AND (store_id = ? OR store_id IS NULL)"
                        + " ORDER BY id DESC LIMIT ?",
                storeId, cap);
        int scored = 0;
        int unparsed = 0;
        int published = 0;
        int unsupported = 0;
        String firstUnparsed = null;
        for (Map<String, Object> row : rows) {
            String status = str(row.get("status")).toUpperCase();
            if ("PUBLISHED".equals(status)) {
                published++;
                continue;
            }
            String platform = str(row.get("platform"));
            if (!SUPPORTED_PLATFORMS.contains(platform)) {
                unsupported++;
                continue;
            }
            String url = str(row.get("video_url"));
            double sec = localVideoSeconds(url);
            if (sec <= 0) {
                unparsed++;
                if (firstUnparsed == null) firstUnparsed = url;
                continue;
            }
            String id = "video:" + row.get("id");
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("id", id);
            it.put("kind", "video");
            it.put("title", str(row.get("title")));
            it.put("durationSec", sec);
            // subtitleText / hasSubtitle / framesOk 暂无检测来源，一律不传：
            // hasSubtitle 不传 → 按「无字幕」+10，保守方向；
            // framesOk 不传 → 不加分，因为「没检出问题」与「没检测过」不是一回事（规矩 250 ②）。
            items.add(it);

            Map<String, Object> d = new LinkedHashMap<>();
            d.put("title", clip(str(row.get("title")), 40));
            d.put("snippet", "时长 " + String.format("%.1f", sec) + "s · "
                    + platform + " · " + status);
            d.put("source", "发布任务 #" + row.get("id"));
            display.put(id, d);
            scored++;
        }
        if (unparsed > 0) {
            appendWarn(warn, "有 " + unparsed + " 条视频解析不出时长（文件缺失或非 mp4 格式），未纳入评分；首条："
                    + clip(firstUnparsed == null ? "" : firstUnparsed, 80));
        }
        if (unsupported > 0) {
            appendWarn(warn, "有 " + unsupported + " 条视频的平台不在本平台支持范围（抖音/快手/小红书/B站/头条号/视频号），"
                    + "发不出去故不进人队列");
        }
        if (published > 0) {
            appendWarn(warn, "有 " + published + " 条视频已 PUBLISHED，不再放行");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scored", scored);
        m.put("unparsed", unparsed);
        m.put("unsupported", unsupported);
        m.put("published", published);
        m.put("total", rows.size());
        return m;
    }

    /** URL → 本地文件 → 时长。判不了返回 -1，绝不猜。 */
    private static double localVideoSeconds(String url) {
        if (url == null || url.isEmpty()) return -1;
        String rel;
        if (url.startsWith(URL_PREFIX)) {
            rel = url.substring(URL_PREFIX.length());
        } else if (url.startsWith("http://") || url.startsWith("https://")) {
            return -1;   // 外网地址不下载：拿不到就是拿不到，不用猜的时长充数
        } else if (url.startsWith("/")) {
            return -1;   // 其它本地前缀本服务没有静态映射，别乱猜路径
        } else {
            rel = url;
        }
        return Mp4DurationReader.readSeconds(LOCAL_ROOT + rel);
    }

    // ────────────────────────── 小工具 ──────────────────────────

    private Map<String, Object> merge(ReleaseGateService.Verdict v,
                                      Map<String, Map<String, Object>> display) {
        Map<String, Object> m = v.toMap();
        Map<String, Object> d = display.get(v.id);
        if (d != null) m.putAll(d);
        return m;
    }

    private static int rank(Object grade) {
        String g = grade == null ? "" : grade.toString().toUpperCase();
        if ("RED".equals(g)) return 0;
        if ("YELLOW".equals(g)) return 1;
        return 2;
    }

    private static void appendWarn(StringBuilder sb, String msg) {
        if (sb.length() > 0) sb.append("；");
        sb.append(msg);
    }

    /** 摘要截断：列表里只显示前 n 个字符，正文可能上万字，全量塞给浏览器没意义 */
    private static String clip(String s, int n) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= n ? t : t.substring(0, n) + "…";
    }
}
