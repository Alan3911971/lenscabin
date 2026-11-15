package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.support.AppErrorText;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App — AI 发布监控（只读，2026-11-13 新建）。
 *
 * <p><b>数据口径</b>：发布台账 {@code lc_ai_publish_task}（不是 PC 端
 * {@code MerchantAiMonitorController} 的 {@code /monitor} 那套基于
 * {@code lc_ai_content_pipeline} 的口径——那个接口无前端调用方，且口径与
 * 台账不一致，App 不复用也不修改它）。App 只看「真发到平台上了没有」，
 * 而这件事的唯一事实源是发布器回填的台账 status，所以直接查台账。
 *
 * <p><b>为什么直接 JdbcTemplate 不建 JPA 实体</b>：本接口纯只读聚合，
 * 项目 App 侧已有直接用 JdbcTemplate 的先例；为 3 条只读 SQL 复制一份
 * 实体映射只会多一个同步点（表结构变更时 mod-common 实体和这里要一起改）。
 *
 * <p><b>鉴权</b>：整类限 {@code MANAGER}（店长及以上）。发布台账涉及对外
 * 发布内容与账号名，普通店员/导购不放开。
 * 门店隔离：storeId 只从 {@link MerchantAppContext} 取（App 是单店视角，
 * 不接受前端传参）；每条 SQL 都带 {@code store_id = ?} 参数绑定，
 * 取不到 storeId 直接失败，<b>绝不回落默认门店、绝不查全表</b>。
 *
 * <p><b>路径</b>：{@code /merchant/api/app/**} 前缀，由
 * {@code MerchantAppAuthInterceptor} 统一做 token 解析与
 * {@code @RequireAppRole} 校验。
 */
@RestController
@RequestMapping("/merchant/api/app/ai")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppAiMonitorController {

    private final JdbcTemplate jdbc;

    public MerchantAppAiMonitorController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 台账 platform 的中文名映射（映射不到时原样返回，见 {@link #zhPlatform}）。
     *
     * <p><b>来源（查证于 2026-11-13，均为已有代码，未新编 code）</b>：
     * <ul>
     *   <li>台账当前写入路径 {@code ContentPipelineService#personalAccounts} 落库的是
     *       {@code AiSimulatePublishService#PLATFORM_CODE}（mod-ai-agent）的中文 key：
     *       抖音/快手/小红书/哔哩哔哩/头条号/视频号 —— 即 <b>当前台账 platform 存中文平台名</b>；</li>
     *   <li>历史数据混有英文 code 与其它平台
     *       （{@code MerchantReleaseGateController} 的 SUPPORTED_PLATFORMS
     *       同时列了中英文两套，注释明言台账里混着历史灌入的其它平台），
     *       英文→中文取 {@code MerchantPlatformAccountController#PLATFORMS}
     *       （DOUYIN→抖音…）与 {@code AiCenterBaseController#zhPlatform}
     *       （BILIBILI→B站）的同一套映射；</li>
     *   <li>中文值本身即展示名，不需要映射；这里只为英文 code 建条目。</li>
     * </ul>
     */
    private static final Map<String, String> PLATFORM_ZH = new LinkedHashMap<>() {{
        put("DOUYIN", "抖音");
        put("KUAISHOU", "快手");
        put("XIAOHONGSHU", "小红书");
        put("BILIBILI", "哔哩哔哩");
        put("B站", "哔哩哔哩");       // 历史别名：AiCenterBaseController.zhPlatform 用的是「B站」
        put("TOUTIAO", "头条号");
        put("CHANNELS", "视频号");
    }};

    /**
     * 当前支持的发布通道（产品红线：只有抖音/快手/小红书/哔哩哔哩/头条号/视频号 6 个）。
     *
     * <p>台账里混着蚁小二时代灌入的 26 个其它通道（钉钉/陌陌/Soul/梨视频…），每行 1 条，
     * 2026-11-15 真机实测「按平台」列出 32 个平台，店员会以为这些还能发。
     * App 侧只统计这 6 个；历史其它通道的数据仍在库里，不删不改。
     * 中英文两套写法都认（台账历史上两种都写过）。
     */
    private static final String SUPPORTED_PLATFORM_IN =
            "'抖音','快手','小红书','哔哩哔哩','B站','头条号','视频号',"
            + "'DOUYIN','KUAISHOU','XIAOHONGSHU','BILIBILI','TOUTIAO','CHANNELS'";

    /**
     * 台账 status 的中文说明。语义来源：db/alter_publish_task.sql status 列注释
     * （PENDING待执行/UPLOADED已上传/AWAIT_CONFIRM待确认/PUBLISHED已发布/FAILED失败）
     * 与 distribute.html 的状态标签（已发布/发布失败/待发布）；SKIPPED 见状态机。
     */
    private static final Map<String, String> STATUS_ZH = new LinkedHashMap<>() {{
        put("PENDING", "待执行");
        put("UPLOADED", "已上传");
        put("AWAIT_CONFIRM", "待确认");
        put("PUBLISHED", "已发布");
        put("FAILED", "发布失败");
        put("SKIPPED", "已跳过");
    }};

    /**
     * 发布监控总览（只读）
     * GET /merchant/api/app/ai/monitor
     *
     * <p>返回 {@code {summary, byPlatform, recent, caliber, appStoreId, appRole}}，
     * 全部只统计当前门店的台账。
     */
    @GetMapping("/monitor")
    public Map<String, Object> monitor() {
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                return fail("登录态缺失门店");
            }

            // ① summary：一店一行的全量聚合（store_id 参数绑定）
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT COUNT(*) AS total"
                            + ", SUM(CASE WHEN status = 'PUBLISHED' THEN 1 ELSE 0 END) AS published"
                            + ", SUM(CASE WHEN status = 'FAILED' THEN 1 ELSE 0 END) AS failed"
                            + ", SUM(CASE WHEN status IN ('PENDING','UPLOADED','AWAIT_CONFIRM') THEN 1 ELSE 0 END) AS pending"
                            + ", COUNT(DISTINCT platform) AS platformCount"
                            + " FROM lc_ai_publish_task WHERE store_id = ? AND platform IN (" + SUPPORTED_PLATFORM_IN + ")",
                    storeId);
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("total", num(row.get("total")));
            summary.put("published", num(row.get("published")));
            summary.put("failed", num(row.get("failed")));
            summary.put("pending", num(row.get("pending")));
            summary.put("platformCount", num(row.get("platformCount")));

            // ② byPlatform：按平台分组，total 倒序（store_id 参数绑定）
            List<Map<String, Object>> byPlatform = new ArrayList<>();
            for (Map<String, Object> p : jdbc.queryForList(
                    "SELECT platform"
                            + ", COUNT(*) AS total"
                            + ", SUM(CASE WHEN status = 'PUBLISHED' THEN 1 ELSE 0 END) AS published"
                            + ", SUM(CASE WHEN status = 'FAILED' THEN 1 ELSE 0 END) AS failed"
                            + " FROM lc_ai_publish_task WHERE store_id = ? AND platform IN (" + SUPPORTED_PLATFORM_IN + ")"
                            + " GROUP BY platform ORDER BY total DESC",
                    storeId)) {
                String platform = String.valueOf(p.get("platform"));
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("platform", platform);
                m.put("platformZh", zhPlatform(platform));
                m.put("total", num(p.get("total")));
                m.put("published", num(p.get("published")));
                m.put("failed", num(p.get("failed")));
                byPlatform.add(m);
            }

            // ③ recent：最近 20 条台账（store_id 参数绑定）
            //    只选 alter_publish_task.sql 里确有定义的列：account_name 在 db 脚本里没有对应
            //    ALTER，只在 JPA 实体上出现过，不能假定生产库一定有这列（选了就是 500）。
            List<Map<String, Object>> recent = new ArrayList<>();
            for (Map<String, Object> t : jdbc.queryForList(
                    "SELECT id, task_id, platform, title, status, result, created_at"
                            + " FROM lc_ai_publish_task WHERE store_id = ? AND platform IN (" + SUPPORTED_PLATFORM_IN + ")"
                            + " ORDER BY id DESC LIMIT 20",
                    storeId)) {
                String platform = String.valueOf(t.get("platform"));
                String status = String.valueOf(t.get("status"));
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", t.get("id"));
                m.put("taskId", t.get("task_id"));
                m.put("platform", platform);
                m.put("platformZh", zhPlatform(platform));
                m.put("title", t.get("title"));
                m.put("status", status);
                m.put("statusZh", STATUS_ZH.getOrDefault(status, status));
                m.put("result", t.get("result"));
                m.put("createdAt", ft(t.get("created_at")));
                recent.add(m);
            }

            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("summary", summary);
            r.put("byPlatform", byPlatform);
            r.put("recent", recent);
            r.put("caliber", "发布口径：只统计本店、且只统计当前支持的 6 个平台"
                    + "（抖音/快手/小红书/哔哩哔哩/头条号/视频号），早期其它通道的历史记录不计入；"
                    + "待执行/已上传/待确认都算未完成，已发布为发布器执行回填的成功，失败为发布器报错；"
                    + "数据由发布器执行后回写，执行中的发布可能还没落到记录里");
            r.put("appStoreId", storeId);
            r.put("appRole", MerchantAppContext.currentRole());
            return r;
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "内容监测", "内容监测数据读取失败，请稍后重试"));
        }
    }

    /** platform → 中文展示名；映射不到（含本身就是中文的当前口径值）原样返回 */
    private static String zhPlatform(String p) {
        if (p == null) return "";
        return PLATFORM_ZH.getOrDefault(p, p);
    }

    /**
     * 聚合值兜底：无行时 SUM 为 NULL，按 0 报（规矩：不喂 null 给前端）。
     * 同 {@code MerchantAppAiWxController#num}：BIT 列是 byte[]，不能直接 (Number) 强转。
     */
    private static long num(Object o) {
        if (o == null) return 0L;
        if (o instanceof Number) return ((Number) o).longValue();
        if (o instanceof Boolean) return ((Boolean) o) ? 1L : 0L;
        if (o instanceof byte[]) {
            byte[] b = (byte[]) o;
            return (b.length > 0 && b[b.length - 1] != 0) ? 1L : 0L;
        }
        try {
            return Long.parseLong(String.valueOf(o).trim());
        } catch (NumberFormatException ignore) {
            return 0L;
        }
    }

    /** 时间格式化 yyyy-MM-dd HH:mm —— 照抄 AiAutomationQueryService#ft 的写法 */
    private String ft(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o).replace('T', ' ');
        return s.length() >= 16 ? s.substring(0, 16) : s;
    }

    /** 统一失败体：App 端只认 success/message，不外抛异常（外抛会被拦截器包成 500） */
    private Map<String, Object> fail(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        /* 异常可能没有 message（如 NPE）：null 会原样发到前端变成「没拉到」而看不到原因 */
        r.put("message", message == null || message.isEmpty() ? "读取失败（后端未返回具体原因）" : message);
        return r;
    }
}
