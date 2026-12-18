package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.AiContentWeek;
import com.lenscabin.common.repository.AiContentWeekRepository;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.saas.service.AiCreditService;
import com.lenscabin.saas.service.ModelRouterService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一周内容包（2026-11-30）
 *
 * <p>给店主「这一周发什么」：7 条可直接发的文案，按天排好，覆盖朋友圈 / 小红书 / 抖音。
 * 店主复制走自己账号发，<b>不接自动发布</b>——账号掉线、平台限流、内容违规的责任都落在店主身上，
 * 平台不替人发。</p>
 *
 * <p><b>不编造</b>：AI 只写场景与体验，禁止出现价格、折扣、疗效承诺；没有商品数据就不编商品名。</p>
 *
 * <p><b>省钱</b>：一周一份，本周首次生成扣 {@code CONTENT_PIPELINE} 积分，之后读缓存。
 * 失败退分并由规则模板兜底。</p>
 */
@RestController
@RequestMapping("/merchant/api/app/ai")
@RequireAppRole(RequireAppRole.Level.OPERATOR)
public class MerchantAppAiContentController {

    private static final Logger log = LoggerFactory.getLogger(MerchantAppAiContentController.class);
    private static final ZoneId SH = ZoneId.of("Asia/Shanghai");
    private static final String[] DAY_CN = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    private final JdbcTemplate jdbc;
    private final AiContentWeekRepository weekRepo;
    private final ModelRouterService modelRouter;
    private final AiCreditService creditService;
    private final ObjectMapper mapper = new ObjectMapper();

    public MerchantAppAiContentController(JdbcTemplate jdbc,
                                          AiContentWeekRepository weekRepo,
                                          ModelRouterService modelRouter,
                                          AiCreditService creditService) {
        this.jdbc = jdbc;
        this.weekRepo = weekRepo;
        this.modelRouter = modelRouter;
        this.creditService = creditService;
    }

    /**
     * GET /merchant/api/app/ai/content/week?refresh=1
     * → {success, weekStart, weekLabel, cached, aiUsed, credits, items[], storeQrUrl, balance}
     */
    @GetMapping("/content/week")
    public Map<String, Object> week(@RequestParam(value = "refresh", required = false) Integer refresh) {
        Long storeId = MerchantAppContext.currentStoreId();
        Map<String, Object> r = new LinkedHashMap<>();
        if (storeId == null) {
            r.put("success", false);
            r.put("message", "未登录或门店信息缺失");
            return r;
        }
        LocalDate monday = LocalDate.now(SH).with(DayOfWeek.MONDAY);
        boolean force = refresh != null && refresh == 1;

        if (!force) {
            AiContentWeek cached = weekRepo.findByStoreIdAndWeekStart(storeId, monday).orElse(null);
            if (cached != null) return render(storeId, cached, true);
        }

        List<Map<String, Object>> items = null;
        boolean aiUsed = false;
        int credits = 0;
        try {
            String ai = modelRouter.chatCompletion(storeId, "CONTENT_PIPELINE",
                    systemPrompt(), userPrompt(storeId), null, 1800, null);
            items = parseItems(ai);
            if (items != null && !items.isEmpty()) {
                aiUsed = true;
                credits = creditService.creditsOf("CONTENT_PIPELINE");
            }
        } catch (Exception e) {
            log.warn("[周内容] AI 生成失败，转模板 storeId={} err={}", storeId, e.getMessage());
        }
        if (items == null || items.isEmpty()) {
            items = fallbackItems();
            aiUsed = false;
            credits = 0;
        }

        AiContentWeek row = weekRepo.findByStoreIdAndWeekStart(storeId, monday).orElseGet(AiContentWeek::new);
        row.setStoreId(storeId);
        row.setWeekStart(monday);
        try {
            row.setItemsJson(mapper.writeValueAsString(items));
        } catch (Exception ignore) {
        }
        row.setAiUsed(aiUsed ? 1 : 0);
        row.setCredits(credits);
        try {
            weekRepo.save(row);
        } catch (Exception e) {
            log.warn("[周内容] 缓存写入失败（不影响本次展示）storeId={}", storeId, e);
        }
        return render(storeId, row, false);
    }

    /**
     * GET /merchant/api/app/ai/friend-talk?target=friend&budget=mid&care=price
     *
     * <p>「帮朋友配镜」：顾客是外行、替亲友来配镜。产出四段可直接用的内容——
     * 现场问答、微信话术、短视频脚本、六平台发布包。</p>
     *
     * <p><b>不代发</b>：账号授权、平台限流、内容违规的责任都在发布人身上，
     * 这里只交成稿，发不发、发到哪由店主自己决定。</p>
     *
     * <p>失败不兜底假内容：直接返回 success=false，客户端保留本地精编版。</p>
     */
    @GetMapping("/friend-talk")
    public Map<String, Object> friendTalk(
            @RequestParam(value = "target", required = false) String target,
            @RequestParam(value = "budget", required = false) String budget,
            @RequestParam(value = "care", required = false) String care) {
        Long storeId = MerchantAppContext.currentStoreId();
        Map<String, Object> r = new LinkedHashMap<>();
        if (storeId == null) {
            r.put("success", false);
            r.put("message", "未登录或门店信息缺失");
            return r;
        }
        r.put("success", false);
        try {
            String ai = modelRouter.chatCompletion(storeId, "CONTENT_PIPELINE",
                    talkSystemPrompt(), talkUserPrompt(target, budget, care), null, 2400, null);
            Map<String, Object> parsed = parseTalk(ai);
            if (parsed == null) {
                r.put("message", "AI 返回格式异常，已保留本地精编版");
                return r;
            }
            parsed.put("success", true);
            parsed.put("aiUsed", true);
            parsed.put("credits", creditService.creditsOf("CONTENT_PIPELINE"));
            parsed.put("target", target == null ? "" : target);
            parsed.put("budget", budget == null ? "" : budget);
            parsed.put("care", care == null ? "" : care);
            return parsed;
        } catch (Exception e) {
            log.warn("[帮朋友配镜] AI 生成失败 storeId={} err={}", storeId, e.getMessage());
            r.put("message", "AI 暂时不可用，已保留本地精编版：" + e.getMessage());
            return r;
        }
    }

    private String talkSystemPrompt() {
        return "你是眼镜店的销售教练，也是短视频编导。店主要接待一位完全不懂眼镜的顾客，"
                + "这位顾客是替朋友／家人来配镜的。\n"
                + "只输出一个 JSON 对象，不要 markdown、不要解释。字段必须完全按下面的结构与名称：\n"
                + "{\"qa\":[{\"q\":\"顾客的原话（外行口吻，带引号）\",\"pts\":[\"要点1\",\"要点2\"],\"say\":\"店员可以直接说的一句话\"}],"
                + "\"wx\":[{\"tag\":\"场景名\",\"text\":\"可以直接复制到微信的话术\"}],"
                + "\"video\":{\"title\":\"视频标题\",\"dur\":\"时长与画幅\",\"lines\":[\"口播逐句\"],"
                + "\"shots\":[{\"t\":\"0-3s\",\"shot\":\"镜头怎么拍\",\"line\":\"这一镜的口播\"}],\"prod\":\"拍摄要点\"},"
                + "\"packs\":[{\"name\":\"平台名\",\"title\":\"标题\",\"body\":\"正文\",\"tags\":\"话题\",\"tip\":\"发布要点\"}]}\n"
                + "硬规则：\n"
                + "1. qa 5 组、wx 4 条、packs 6 个（微信视频号、抖音、快手、小红书、哔哩哔哩、今日头条，顺序固定）、video.shots 4-6 格。\n"
                + "2. 严禁出现具体价格、折扣、满减、赠品、限时活动承诺；严禁医疗宣称（治疗近视、降度数、恢复视力、包治）。\n"
                + "3. 不要编造商品型号、品牌、顾客姓名、销量数字、门店地址电话。\n"
                + "4. 微信话术像真人聊天，40-90 字，不要营销腔，不要说「亲」。\n"
                + "5. 六平台语气要不同：视频号温和口语、抖音快节奏抛冲突、快手接地气讲避坑、小红书分点讲体验、哔哩哔哩偏科普、今日头条资讯体。\n"
                + "6. video 是一条 30-45 秒竖屏短视频的分镜，开头 3 秒必须抓人。\n"
                + "7. 全部简体中文，不要 emoji。";
    }

    private String talkUserPrompt(String target, String budget, String care) {
        String who = target == null || target.isEmpty() ? "朋友" : target;
        String bud = budget == null || budget.isEmpty() ? "没提预算" : budget;
        String cr = care == null || care.isEmpty() ? "没说最在意什么" : care;
        return "场景：顾客是外行，要帮「" + who + "」配一副眼镜。\n"
                + "预算： " + bud + "。\n"
                + "顾客最在意： " + cr + "。\n"
                + "工厂店：城市里的实体眼镜店，做验光、配镜（近视镜、防蓝光、渐进多焦）、试戴和镜架调校。\n"
                + "请按上面的 JSON 结构输出一整套内容。";
    }

    /** 把 AI 的 JSON 映射成客户端直接可渲染的结构；结构不全返回 null，不猜补 */
    private Map<String, Object> parseTalk(String ai) {
        if (ai == null) return null;
        int a = ai.indexOf('{');
        int b = ai.lastIndexOf('}');
        if (a < 0 || b <= a) return null;
        try {
            JsonNode root = mapper.readTree(ai.substring(a, b + 1));

            List<Map<String, Object>> qa = new ArrayList<>();
            for (JsonNode n : root.path("qa")) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", "q" + (qa.size() + 1));
                m.put("q", n.path("q").asText(""));
                List<String> pts = new ArrayList<>();
                for (JsonNode p : n.path("pts")) {
                    String s = p.asText("");
                    if (!s.isEmpty()) pts.add(s);
                }
                m.put("pts", pts);
                m.put("say", n.path("say").asText(""));
                if (!String.valueOf(m.get("q")).isEmpty()) qa.add(m);
            }

            List<Map<String, Object>> wx = new ArrayList<>();
            for (JsonNode n : root.path("wx")) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", "w" + (wx.size() + 1));
                m.put("tag", n.path("tag").asText(""));
                m.put("text", n.path("text").asText(""));
                if (!String.valueOf(m.get("text")).isEmpty()) wx.add(m);
            }

            JsonNode v = root.path("video");
            Map<String, Object> video = new LinkedHashMap<>();
            video.put("title", v.path("title").asText(""));
            video.put("dur", v.path("dur").asText(""));
            List<String> lines = new ArrayList<>();
            for (JsonNode l : v.path("lines")) {
                String s = l.asText("");
                if (!s.isEmpty()) lines.add(s);
            }
            video.put("lines", lines);
            List<Map<String, Object>> shots = new ArrayList<>();
            for (JsonNode s : v.path("shots")) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("t", s.path("t").asText(""));
                m.put("shot", s.path("shot").asText(""));
                m.put("line", s.path("line").asText(""));
                shots.add(m);
            }
            video.put("shots", shots);
            video.put("prod", v.path("prod").asText(""));

            List<Map<String, Object>> packs = new ArrayList<>();
            for (JsonNode n : root.path("packs")) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", "p" + (packs.size() + 1));
                m.put("name", n.path("name").asText(""));
                m.put("title", n.path("title").asText(""));
                m.put("body", n.path("body").asText(""));
                m.put("tags", n.path("tags").asText(""));
                m.put("tip", n.path("tip").asText(""));
                if (!String.valueOf(m.get("name")).isEmpty()) packs.add(m);
            }

            if (qa.isEmpty() && wx.isEmpty() && packs.isEmpty()) return null;

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("qa", qa);
            out.put("wx", wx);
            out.put("video", video);
            out.put("packs", packs);
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private String systemPrompt() {
        return "你是一名给眼镜店写社交媒体内容的文案，服务对象是个人开的小眼镜店店主。\n" +
                "只输出一个 JSON 对象，不要 markdown、不要解释。格式：\n" +
                "{\"items\":[{\"channel\":\"朋友圈|小红书|抖音\",\"title\":\"标题\",\"body\":\"正文\",\"tips\":\"配图建议\"}]}\n" +
                "硬规则：\n" +
                "1. 必须正好 7 条，对应周一到周日（数组顺序即星期顺序）。渠道安排：朋友圈 3 条、小红书 2 条、抖音 2 条，同渠道不要连排两天。\n" +
                "2. 朋友圈像店主本人说话，80-120 字，口语，可以带一点生活感；小红书 120-180 字，开头一句钩子，分点讲体验；抖音是口播脚本，100-150 字，含开头 3 秒抓人和一个镜头提示。\n" +
                "3. 严禁出现：具体价格、折扣、满减、赠品、限时活动的承诺；严禁医疗宣称（如治疗近视、降度数、恢复视力、包治）。只能写验光流程、试戴体验、场景需求、日常护理提醒。\n" +
                "4. 不要编造具体商品型号、品牌、顾客姓名、销量数字。没有数据就不写数字。\n" +
                "5. 每条结尾自然引导到店或在评论区问一句，不要硬广。\n" +
                "6. tips 写一条配图建议（拍什么、怎么拍），不超过 30 字。\n" +
                "7. 用简体中文，语气真诚，不要夸张营销词（如「爆款」「必买」「最后一天」）。";
    }

    private String userPrompt(Long storeId) {
        String code = "";
        try {
            code = jdbc.queryForObject("SELECT store_code FROM lc_store WHERE id = ?", String.class, storeId);
        } catch (Exception ignore) {
        }
        return "工厂店情况：一家开在城市的实体眼镜店，个人经营，主要做配镜（近视镜、防蓝光、渐进多焦）、验光和试戴服务。"
                + (code == null || code.isEmpty() ? "" : "店里有专属小程序码，顾客扫码可以直接进店看商品。")
                + "\n这周的内容主题请覆盖：学生用眼、上班族屏幕疲劳、长辈看近看远、验光流程科普、试戴体验、镜架保养、换季换镜。"
                + "\n现在请给这一周（周一到周日）的 7 条内容。";
    }

    private List<Map<String, Object>> parseItems(String ai) {
        if (ai == null) return null;
        int a = ai.indexOf('{');
        int b = ai.lastIndexOf('}');
        if (a < 0 || b <= a) return null;
        try {
            JsonNode root = mapper.readTree(ai.substring(a, b + 1));
            JsonNode arr = root.path("items");
            if (!arr.isArray() || arr.size() == 0) return null;
            List<Map<String, Object>> list = new ArrayList<>();
            int i = 0;
            for (JsonNode n : arr) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("day", i + 1);
                m.put("dayCn", i < 7 ? DAY_CN[i] : ("第" + (i + 1) + "天"));
                m.put("channel", n.path("channel").asText("朋友圈"));
                m.put("title", n.path("title").asText(""));
                m.put("body", n.path("body").asText(""));
                m.put("tips", n.path("tips").asText(""));
                if (!String.valueOf(m.get("body")).isEmpty()) list.add(m);
                i++;
                if (list.size() >= 7) break;
            }
            return list;
        } catch (Exception e) {
            return null;
        }
    }

    /** AI 不可用时的兜底：真实可用的通用文案，不编数据、不承诺价格 */
    private List<Map<String, Object>> fallbackItems() {
        List<Map<String, Object>> list = new ArrayList<>();
        add(list, "朋友圈", "周一，从一副合适的眼镜开始",
                "周一上班盯屏幕一整天，眼睛干、太阳穴发紧，很多时候不是累，是度数或者镜片不合适了。配镜不用急着换贵的，先做一次完整验光，把度数、散光、瞳距量准，再决定要不要换。店里有验光，随时来。",
                "拍柜台验光仪和测瞳距的瞬间");
        add(list, "小红书", "配眼镜前，这 4 件事一定要问清楚",
                "1. 验光做了哪几项？只测度数不做瞳距和散光的，直接换一家。2. 镜片是什么折射率？度数不同，1.56 和 1.67 的厚薄差很多。3. 镜架能不能试戴十分钟？鼻托压不压、夹不夹头，当场才知道。4. 配完多久能取？能不能免费调校？这四件事问明白，基本不会踩坑。",
                "拍镜架陈列墙，从低角度");
        add(list, "抖音", "戴了三年眼镜，居然一直戴错",
                "开头：你戴眼镜是不是总往下滑？镜头：拿起一副镜架，指向鼻托。解说：镜架下滑，八成不是镜架松了，是鼻托角度不对，或者镜腿没贴住耳朵。这两个地方调一调就好了，不用换新的。结尾：镜架戴着难受，拿来我帮你调，不收费。",
                "口播加手部特写，光线要亮");
        add(list, "朋友圈", "孩子说看不清黑板，先别急着配镜",
                "小朋友说看不清，第一件事是验光，不是马上去店里配一副。先确认是真性还是假性，度数是真需要还是用眼习惯问题。验完再决定配不配、配多少度，这一步省不得。周末带过来看看，我帮你把该测的都测了。",
                "拍孩子坐在验光椅上的背影，不露脸");
        add(list, "小红书", "上班族护眼，能做的其实就三件",
                "第一，屏幕亮度跟环境别差太多，晚上关灯刷手机最伤。第二，防蓝光不是万能，但长时间盯屏幕的人戴着确实会舒服一些，尤其下午。第三，每小时抬头看远处二十秒，比任何眼药水都管用。配镜的时候跟验光师说清楚你一天盯屏幕几小时，镜片会配得不一样。",
                "拍办公桌加电脑屏幕虚化背景");
        add(list, "抖音", "长辈配渐进多焦，最容易踩的坑",
                "开头：爸妈配了渐进镜片，说头晕？解说：渐进多焦不是戴上就适应，头三天要走楼梯慢一点、下楼梯低头看。验光时瞳高量不准，也会晕。结尾：给长辈配镜，一定要本人到店试戴，别拿着旧度数直接配。",
                "口播为主，配镜片分区示意");
        add(list, "朋友圈", "周日，聊聊镜架保养这件小事",
                "很多人镜架变形不是因为质量差，是单手摘戴、随手放包里压的。摘眼镜用双手，放的时候镜片朝上，一个月来店里调一次，镜架能多用两年。这周有空过来，顺手帮你调一下。",
                "拍清洗镜片、擦拭的动作特写");
        return list;
    }

    private void add(List<Map<String, Object>> list, String channel, String title, String body, String tips) {
        int i = list.size();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("day", i + 1);
        m.put("dayCn", i < 7 ? DAY_CN[i] : "");
        m.put("channel", channel);
        m.put("title", title);
        m.put("body", body);
        m.put("tips", tips);
        list.add(m);
    }

    private Map<String, Object> render(Long storeId, AiContentWeek row, boolean cached) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("weekStart", row.getWeekStart() == null ? "" : row.getWeekStart().toString());
        r.put("weekLabel", weekLabel(row.getWeekStart()));
        r.put("cached", cached);
        r.put("aiUsed", row.getAiUsed() != null && row.getAiUsed() == 1);
        r.put("credits", row.getCredits() == null ? 0 : row.getCredits());
        List<Map<String, Object>> items = new ArrayList<>();
        if (row.getItemsJson() != null) {
            try {
                JsonNode arr = mapper.readTree(row.getItemsJson());
                if (arr.isArray()) {
                    for (JsonNode n : arr) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("day", n.path("day").asInt());
                        m.put("dayCn", n.path("dayCn").asText(""));
                        m.put("channel", n.path("channel").asText(""));
                        m.put("title", n.path("title").asText(""));
                        m.put("body", n.path("body").asText(""));
                        m.put("tips", n.path("tips").asText(""));
                        items.add(m);
                    }
                }
            } catch (Exception ignore) {
            }
        }
        r.put("items", items);
        r.put("storeQrUrl", storeQrUrl(storeId));
        r.put("balance", creditService.readBalance(storeId));
        return r;
    }

    private String weekLabel(LocalDate monday) {
        if (monday == null) return "";
        LocalDate sunday = monday.plusDays(6);
        return monday.getMonthValue() + "月" + monday.getDayOfMonth() + "日 - "
                + sunday.getMonthValue() + "月" + sunday.getDayOfMonth() + "日";
    }

    /** 工厂店码（扫码进店），没有码就返回空，不拼假地址 */
    private String storeQrUrl(Long storeId) {
        try {
            String code = jdbc.queryForObject("SELECT store_code FROM lc_store WHERE id = ?", String.class, storeId);
            if (code == null || code.trim().isEmpty()) return "";
            return "/uploads/storecode/store-" + code.trim() + ".png";
        } catch (Exception e) {
            return "";
        }
    }
}
