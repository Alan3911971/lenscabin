package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MemberTouchService;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.saas.service.AiCreditService;
import com.lenscabin.saas.service.ModelRouterService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 会员分层触达（2026-11-30，P1）
 *
 * <p><b>做什么</b>：把本店会员按「该联系谁」分层，告诉店主每层多少人、都是谁、
 * 上次来是什么时候，再让 AI 写一段可以直接发微信的话。店主自己复制、自己发。</p>
 *
 * <p><b>不做什么</b>：平台不发券、不代发消息。发券通道（{@code issue_coupon}）尚未接入，
 * 任何「送券 / 打折」动作都要店主自己在线下决定，这里只产出人和话术。</p>
 *
 * <p><b>分层口径</b>：见 {@link MemberTouchService}，与首页简报共用同一实现，
 * 保证「今天该联系谁」在两个页面是同一个数。</p>
 *
 * <p><b>计费</b>：查分层、标记已联系都不扣分；只有生成话术扣 {@code MARKETING}，
 * 失败由 {@link ModelRouterService} 自动退分。</p>
 */
@RestController
@RequestMapping("/merchant/api/app/ai")
@RequireAppRole(RequireAppRole.Level.OPERATOR)
public class MerchantAppMemberTouchController {

    private static final Logger log = LoggerFactory.getLogger(MerchantAppMemberTouchController.class);

    private final JdbcTemplate jdbc;
    private final ModelRouterService modelRouter;
    private final AiCreditService creditService;
    private final MemberTouchService touchService;

    public MerchantAppMemberTouchController(JdbcTemplate jdbc,
                                            ModelRouterService modelRouter,
                                            AiCreditService creditService,
                                            MemberTouchService touchService) {
        this.jdbc = jdbc;
        this.modelRouter = modelRouter;
        this.creditService = creditService;
        this.touchService = touchService;
    }

    /**
     * GET /merchant/api/app/ai/member-touch
     * → {success, storeId, total{members,withPhone,withOrder,noContact},
     *    segments[{key,title,desc,count,avgAmount,avgDays,sample[]}], creditPrice, note}
     */
    @GetMapping("/member-touch")
    public Map<String, Object> segments() {
        Map<String, Object> r = new LinkedHashMap<>();
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("success", false);
            r.put("message", "未登录或门店信息缺失");
            return r;
        }
        try {
            List<Map<String, Object>> rows = touchService.rows(storeId);

            int withPhone = 0;
            int withOrder = 0;
            int noContact = 0;
            for (Map<String, Object> x : rows) {
                if (x.get("phone") != null && !String.valueOf(x.get("phone")).trim().isEmpty()) withPhone++;
                if (x.get("orderCount") instanceof Number && ((Number) x.get("orderCount")).intValue() > 0) withOrder++;
                if (Boolean.FALSE.equals(x.get("_hasContact"))) noContact++;
            }

            Map<String, List<Map<String, Object>>> buckets = touchService.buckets(storeId);

            List<Object> segs = new ArrayList<>();
            for (String key : MemberTouchService.SEG_KEYS) {
                List<Map<String, Object>> list = buckets.get(key);
                if (list == null) list = new ArrayList<>();
                Map<String, Object> s = new LinkedHashMap<>();
                s.put("key", key);
                s.put("title", touchService.titleOf(key));
                s.put("desc", touchService.descOf(key));
                s.put("count", list.size());
                s.put("avgAmount", touchService.avgAmount(list));
                s.put("avgDays", touchService.avgDays(list));
                s.put("sample", list.size() > 12 ? new ArrayList<>(list.subList(0, 12)) : list);
                segs.add(s);
            }

            Map<String, Object> total = new LinkedHashMap<>();
            total.put("members", rows.size());
            total.put("withPhone", withPhone);
            total.put("withOrder", withOrder);
            total.put("noContact", noContact);

            r.put("success", true);
            r.put("storeId", storeId);
            r.put("total", total);
            r.put("segments", segs);
            r.put("creditPrice", creditService.creditsOf("MARKETING"));
            r.put("note", "名单只含本店会员；发券与群发不在平台侧执行，话术复制后你自己发。");
            return r;
        } catch (Exception e) {
            log.error("[会员触达] 分层失败 storeId={}", storeId, e);
            r.put("success", false);
            r.put("message", "读取会员失败：" + e.getMessage());
            return r;
        }
    }

    /**
     * POST /merchant/api/app/ai/member-touch/script
     * body: {@code {segmentKey:"SLEEP_180"}}
     * → {success, segmentKey, segmentTitle, script, count, credit, members[], message}
     */
    @PostMapping("/member-touch/script")
    public Map<String, Object> script(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("message", "未登录或门店信息缺失");
            return r;
        }
        String key = str(body.get("segmentKey"));
        if (!touchService.isSegKey(key)) {
            r.put("message", "未知的会员分层：" + key);
            return r;
        }
        try {
            List<Map<String, Object>> all = touchService.buckets(storeId).get(key);
            List<Map<String, Object>> list = all == null ? new ArrayList<>() : all;
            if (list.isEmpty()) {
                r.put("message", "这一层现在没有需要联系的会员，不用生成话术");
                r.put("segmentKey", key);
                return r;
            }

            String user = "分层：" + touchService.titleOf(key) + "（" + touchService.descOf(key) + "）。\n"
                    + "这一层共 " + list.size() + " 人，平均 " + touchService.avgDays(list) + " 天没来，"
                    + "平均累计消费 " + touchService.avgAmount(list) + " 元。\n"
                    + "请写一条店主本人发到微信的话术。";

            String ai = modelRouter.chatCompletion(storeId, "MARKETING", systemPrompt(), user, null, 600, null);
            String text = ai == null ? "" : ai.trim();
            if (text.startsWith("\"") && text.endsWith("\"") && text.length() > 2) {
                text = text.substring(1, text.length() - 1).trim();
            }
            if (text.isEmpty()) {
                r.put("message", "这次没生成出来，换个说法再试一次");
                return r;
            }

            r.put("success", true);
            r.put("segmentKey", key);
            r.put("segmentTitle", touchService.titleOf(key));
            r.put("count", list.size());
            r.put("script", text);
            r.put("credit", creditService.creditsOf("MARKETING"));
            r.put("members", list.size() > 30 ? new ArrayList<>(list.subList(0, 30)) : list);
            r.put("message", "话术已生成，复制后自己发；平台不代发、也不发券。");
            return r;
        } catch (Exception e) {
            log.error("[会员触达] 话术生成失败 storeId={} key={}", storeId, key, e);
            r.put("message", "生成失败：" + e.getMessage() + "（已自动退分）");
            return r;
        }
    }

    /**
     * POST /merchant/api/app/ai/member-touch/mark
     * body: {@code {memberIds:[1,2,3]}}
     * 标记这批人已联系 → 写 last_touch_at，当天起算最近接触，名单自动下沉
     */
    @PostMapping("/member-touch/mark")
    public Map<String, Object> mark(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("message", "未登录或门店信息缺失");
            return r;
        }
        Object raw = body.get("memberIds");
        List<Long> ids = new ArrayList<>();
        if (raw instanceof List) {
            for (Object o : (List<?>) raw) {
                long v = -1L;
                try {
                    v = Long.parseLong(str(o));
                } catch (Exception ignore) {
                }
                if (v > 0) ids.add(v);
            }
        }
        if (ids.isEmpty()) {
            r.put("message", "没有要标记的会员");
            return r;
        }
        if (ids.size() > 200) ids = new ArrayList<>(ids.subList(0, 200));

        StringBuilder ph = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) ph.append(i == 0 ? "?" : ",?");
        List<Object> args = new ArrayList<>();
        args.add(java.sql.Timestamp.valueOf(LocalDateTime.now()));
        args.add(storeId);
        args.addAll(ids);
        try {
            int n = jdbc.update("UPDATE lc_store_member SET last_touch_at = ? "
                    + "WHERE store_id = ? AND id IN (" + ph + ")", args.toArray());
            r.put("success", true);
            r.put("marked", n);
            r.put("message", "已记下今天联系过这 " + n + " 位");
        } catch (Exception e) {
            log.error("[会员触达] 标记联系失败 storeId={} ids={}", storeId, ids.size(), e);
            r.put("message", "标记失败：" + e.getMessage());
        }
        return r;
    }

    // ==================== 话术 prompt ====================

    private String systemPrompt() {
        return "你是一个开眼镜店的店主，正在给老顾客发微信。"
                + "写一条可以直接发出去的微信消息，90-140 字，口语，像真人说话，不要客套头衔。"
                + "硬规则："
                + "1. 不许出现具体价格、折扣、满减、赠品、限时活动的承诺；"
                + "2. 不许出现疗效宣称（治疗、恢复视力、降度数）；"
                + "3. 不许编造顾客姓名、上次买的具体款式、度数；"
                + "4. 只写你确定知道的场景（配镜多久了、眼睛该复查了、镜架该调了）；"
                + "5. 结尾给一个自然的到店理由，不要说「回复 1」「点击链接」。"
                + "只输出消息正文，不要标题、不要引号、不要解释。";
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }
}
