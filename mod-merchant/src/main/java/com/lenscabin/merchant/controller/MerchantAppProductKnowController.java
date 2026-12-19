package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.saas.service.AiCreditService;
import com.lenscabin.saas.service.ModelRouterService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 认货卡 —— 教店主认识自己店里的每一款眼镜（2026-11-30）
 *
 * <p><b>为什么做这个</b>：个人开店的小店主不一定是眼镜科班出身。店里几十款，
 * 顾客问「这个和那个差在哪」答不上来，就只能报个价。会认货的人，同一副镜架能多卖 100。</p>
 *
 * <p><b>怎么教（三步，顺序不能换）</b>
 * <ol>
 *   <li><b>认出它</b>：到底是什么东西（太阳镜？儿童架？镜框？还是配好的成镜），型号编码怎么读</li>
 *   <li><b>知道它解决什么</b>：材质决定轻不轻、扛不扛造、过不过敏；镜片决定看什么场景舒服</li>
 *   <li><b>跟朋友怎么说</b>：不推销、不背参数，讲一句别人听得懂的话（这一段才用 AI，生成一次存一次）</li>
 * </ol>
 * 前两步是本类的知识库，纯本地计算、秒开、不扣分；第三步扣 {@code MARKETING} 一次，
 * 同一款同店只扣一次，之后读缓存。</p>
 *
 * <p><b>数据口径</b>：只读 {@code lc_merchant_product}，与 APP 商品页同源。
 * 品类以 {@code type}（FRAME/KIDS/SUNGLASSES/FINISHED/LENS）为准 —— {@code product_category}
 * 这个中文列历史上填得乱（偏光太阳镜被标成「成镜」），按它会教错人。
 * 名称里带 E2E/测试/待补充/礼包 的脏数据不出现在清单里。</p>
 */
@RestController
@RequestMapping("/merchant/api/app/ai")
@RequireAppRole(RequireAppRole.Level.OPERATOR)
public class MerchantAppProductKnowController {

    private static final Logger log = LoggerFactory.getLogger(MerchantAppProductKnowController.class);

    /** 脏数据关键词：名称里带这些就不出现在认货清单里 */
    private static final String[] JUNK = {"E2E", "测试", "待补充", "礼包", "验收", "test", "TEST"};

    /** 分组展示顺序：顾客最常问的先出现 */
    private static final String[] GROUP_ORDER = {
            "SUNGLASS", "KIDS", "TITANIUM", "PLATE", "METAL", "TR90", "OTHER", "LENS", "FINISHED"
    };

    /** CP-201-C01-17 → 型号 CP-201 + 编号 C01-17 */
    private static final Pattern NO_LETTER = Pattern.compile("^([A-Za-z]{1,4}-\\d{2,5})-(.+)$");
    /** 1807-C7-1 → 型号 1807 + 编号 C7-1 */
    private static final Pattern NO_DIGIT = Pattern.compile("^(\\d{3,5})-(.+)$");

    private final JdbcTemplate jdbc;
    private final ModelRouterService modelRouter;
    private final AiCreditService creditService;

    public MerchantAppProductKnowController(JdbcTemplate jdbc,
                                            ModelRouterService modelRouter,
                                            AiCreditService creditService) {
        this.jdbc = jdbc;
        this.modelRouter = modelRouter;
        this.creditService = creditService;
    }

    // ==================== 清单 ====================

    /**
     * GET /merchant/api/app/ai/product-know
     * → {success, total, groups[{key,title,tip,count,items[{id,no,name,price,stock,material,cat,image,tagline,pitched}]}]}
     */
    @GetMapping("/product-know")
    public Map<String, Object> list() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("message", "未登录或门店信息缺失");
            return r;
        }
        try {
            List<Map<String, Object>> rows = loadProducts();
            Map<Long, String> pitched = pitchedIds(storeId);

            Map<String, List<Map<String, Object>>> g = new LinkedHashMap<>();
            for (String k : GROUP_ORDER) g.put(k, new ArrayList<>());

            int total = 0;
            for (Map<String, Object> x : rows) {
                String name = str(x.get("name"));
                if (isJunk(name)) continue;
                String cat = catOf(x, name);
                String mat = materialOf(x, name);
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", x.get("id"));
                item.put("no", displayNo(x));
                item.put("name", name);
                item.put("price", money(x.get("retail_price")));
                item.put("stock", intOf(x.get("stock")));
                item.put("material", matZh(mat));
                item.put("cat", catZh(cat));
                item.put("image", str(x.get("main_image")));
                item.put("tagline", tagline(cat, mat, name));
                item.put("pitched", pitched.containsKey(((Number) x.get("id")).longValue()));
                g.get(groupKey(cat, mat)).add(item);
                total++;
            }

            List<Object> groups = new ArrayList<>();
            for (String key : GROUP_ORDER) {
                List<Map<String, Object>> items = g.get(key);
                if (items.isEmpty()) continue;
                // 同款不同色排一起：按型号字母序，再按编号
                items.sort((a, b) -> str(a.get("no")).compareToIgnoreCase(str(b.get("no"))));
                Map<String, Object> grp = new LinkedHashMap<>();
                grp.put("key", key);
                grp.put("title", groupTitle(key));
                grp.put("tip", groupTip(key));
                grp.put("count", items.size());
                grp.put("items", items);
                groups.add(grp);
            }

            r.put("success", true);
            r.put("total", total);
            r.put("groups", groups);
            r.put("creditPrice", creditService.creditsOf("MARKETING"));
            r.put("note", "前两步（认货、识功能）不扣积分；「跟朋友怎么说」每款扣一次，生成后永久保留。");
            return r;
        } catch (Exception e) {
            log.error("[认货] 清单失败 storeId={}", storeId, e);
            r.put("message", "读取商品失败：" + e.getMessage());
            return r;
        }
    }

    // ==================== 单款知识卡 ====================

    /**
     * GET /merchant/api/app/ai/product-know/{id}
     * → {success, product{...}, card{oneLine, what, codes[], function[], suits[], selling[], howToTell[], pitch, pitched}, creditPrice}
     */
    @GetMapping("/product-know/{id}")
    public Map<String, Object> detail(@PathVariable("id") Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("message", "未登录或门店信息缺失");
            return r;
        }
        try {
            Map<String, Object> x = loadOne(id);
            if (x == null) {
                r.put("message", "这款商品不存在或已下架");
                return r;
            }
            String name = str(x.get("name"));
            String cat = catOf(x, name);
            String mat = materialOf(x, name);

            Map<String, Object> p = new LinkedHashMap<>();
            p.put("id", x.get("id"));
            p.put("no", displayNo(x));
            p.put("name", name);
            p.put("price", money(x.get("retail_price")));
            p.put("stock", intOf(x.get("stock")));
            p.put("material", matZh(mat));
            p.put("cat", catZh(cat));
            p.put("image", str(x.get("main_image")));
            p.put("degree", str(x.get("degree_range")));
            p.put("lensFn", str(x.get("lens_function")));

            Map<String, Object> card = new LinkedHashMap<>();
            card.put("oneLine", oneLine(cat, mat, name, x));
            card.put("what", whatItIs(cat, mat, name, x));
            card.put("codes", codes(displayNo(x)));
            card.put("function", functions(cat, mat, name, x));
            card.put("suits", suits(cat, mat, name));
            card.put("selling", selling(cat, mat, name, x));
            card.put("howToTell", howToTell(cat, mat, name));

            String pitch = pitchOf(storeId, id);
            card.put("pitch", pitch);
            card.put("pitched", pitch != null && !pitch.isEmpty());

            r.put("success", true);
            r.put("product", p);
            r.put("card", card);
            r.put("creditPrice", creditService.creditsOf("MARKETING"));
            return r;
        } catch (Exception e) {
            log.error("[认货] 详情失败 storeId={} id={}", storeId, id, e);
            r.put("message", "读取失败：" + e.getMessage());
            return r;
        }
    }

    // ==================== 跟朋友怎么说 ====================

    /**
     * POST /merchant/api/app/ai/product-know/{id}/pitch
     * 生成/重新生成「跟朋友怎么说」，扣 {@code MARKETING} 一次，落库后同店同款不再扣
     */
    @PostMapping("/product-know/{id}/pitch")
    public Map<String, Object> pitch(@PathVariable("id") Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("message", "未登录或门店信息缺失");
            return r;
        }
        try {
            Map<String, Object> x = loadOne(id);
            if (x == null) {
                r.put("message", "这款商品不存在或已下架");
                return r;
            }
            String name = str(x.get("name"));
            String no = displayNo(x);
            String cat = catOf(x, name);
            String mat = materialOf(x, name);

            String user = "商品：" + (no.isEmpty() ? name : no + "（" + name + "）") + "\n"
                    + "品类：" + catZh(cat) + "，材质：" + matZh(mat) + "，零售价 " + money(x.get("retail_price")) + " 元。\n"
                    + "这东西到底是什么：" + whatItIs(cat, mat, name, x) + "\n"
                    + "这款的特点：" + String.join("；", selling(cat, mat, name, x)) + "\n"
                    + "适合：" + String.join("；", suits(cat, mat, name)) + "\n"
                    + "请写一段店主发朋友圈、或者跟朋友聊天时能直接说的话。";

            String ai = modelRouter.chatCompletion(storeId, "MARKETING", systemPrompt(), user, null, 420, null);
            String text = ai == null ? "" : ai.trim();
            if (text.startsWith("\"") && text.endsWith("\"") && text.length() > 2) {
                text = text.substring(1, text.length() - 1).trim();
            }
            if (text.isEmpty()) {
                r.put("message", "这次没生成出来，再点一次试试（本次不扣分）");
                return r;
            }

            jdbc.update("INSERT INTO lc_ai_product_pitch (store_id, product_id, product_no, pitch, model_name, created_at) "
                            + "VALUES (?,?,?,?,?,NOW()) "
                            + "ON DUPLICATE KEY UPDATE pitch = VALUES(pitch), model_name = VALUES(model_name), created_at = NOW()",
                    storeId, id, no, text, "default");

            r.put("success", true);
            r.put("pitch", text);
            r.put("credit", creditService.creditsOf("MARKETING"));
            r.put("message", "已存下，以后打开这款直接看得到");
            return r;
        } catch (Exception e) {
            log.error("[认货] 话术生成失败 storeId={} id={}", storeId, id, e);
            r.put("message", "生成失败：" + e.getMessage() + "（已自动退分）");
            return r;
        }
    }

    // ==================== 取数 ====================

    private List<Map<String, Object>> loadProducts() {
        return jdbc.queryForList("SELECT id, name, product_no, product_category, type, material, "
                + "retail_price, stock, main_image, degree_range, lens_function, brand, description "
                + "FROM lc_merchant_product "
                + "WHERE (status IS NULL OR status <> 'INACTIVE') AND retail_price > 0 "
                + "ORDER BY id");
    }

    private Map<String, Object> loadOne(Long id) {
        List<Map<String, Object>> ls = jdbc.queryForList("SELECT id, name, product_no, product_category, type, material, "
                + "retail_price, stock, main_image, degree_range, lens_function, brand, description "
                + "FROM lc_merchant_product WHERE id = ?", id);
        return ls.isEmpty() ? null : ls.get(0);
    }

    private Map<Long, String> pitchedIds(Long storeId) {
        Map<Long, String> m = new LinkedHashMap<>();
        try {
            for (Map<String, Object> x : jdbc.queryForList(
                    "SELECT product_id, pitch FROM lc_ai_product_pitch WHERE store_id = ?", storeId)) {
                Object pid = x.get("product_id");
                if (pid instanceof Number) m.put(((Number) pid).longValue(), str(x.get("pitch")));
            }
        } catch (Exception ignore) {
        }
        return m;
    }

    private String pitchOf(Long storeId, Long productId) {
        try {
            List<Map<String, Object>> ls = jdbc.queryForList(
                    "SELECT pitch FROM lc_ai_product_pitch WHERE store_id = ? AND product_id = ?", storeId, productId);
            return ls.isEmpty() ? null : str(ls.get(0).get("pitch"));
        } catch (Exception e) {
            return null;
        }
    }

    // ==================== 判定：品类 / 材质 / 分组 ====================

    private String catOf(Map<String, Object> x, String name) {
        String type = str(x.get("type")).toUpperCase();
        String pc = str(x.get("product_category")).toUpperCase();
        String fn = str(x.get("lens_function"));
        if (type.contains("LENS") || pc.contains("LENS") || name.contains("镜片")) return "LENS";
        if (type.contains("SUN") || name.contains("墨镜") || name.contains("太阳镜") || fn.contains("偏光")) return "SUNGLASS";
        if (type.contains("KID") || name.contains("儿童") || name.contains("孩子")) return "KIDS";
        if (type.contains("FINISHED") || pc.contains("FINISHED") || pc.contains("成镜")
                || name.contains("套餐") || name.contains("成镜") || name.contains("渐进") || name.contains("老花")) return "FINISHED";
        return "FRAME";
    }

    private String materialOf(Map<String, Object> x, String name) {
        String m = (str(x.get("material")) + " " + name).toUpperCase();
        if (m.contains("钛") || m.contains("TITAN")) return "TITANIUM";
        if (m.contains("TR90") || m.contains("TR-90") || m.contains("TR ")) return "TR90";
        if (m.contains("板材") || m.contains("醋酸") || m.contains("ACETATE")) return "PLATE";
        if (m.contains("树脂")) return "RESIN";
        if (m.contains("硅胶")) return "SILICONE";
        if (m.contains("金属") || m.contains("钢") || m.contains("合金")) return "METAL";
        if (m.contains("竹") || m.contains("木")) return "WOOD";
        return "UNKNOWN";
    }

    private String groupKey(String cat, String mat) {
        if ("LENS".equals(cat)) return "LENS";
        if ("SUNGLASS".equals(cat)) return "SUNGLASS";
        if ("KIDS".equals(cat)) return "KIDS";
        if ("FINISHED".equals(cat)) return "FINISHED";
        switch (mat) {
            case "TITANIUM": return "TITANIUM";
            case "PLATE": return "PLATE";
            case "METAL": return "METAL";
            case "TR90": return "TR90";
            default: return "OTHER";
        }
    }

    private String groupTitle(String key) {
        switch (key) {
            case "SUNGLASS": return "偏光太阳镜 · 开车不刺眼";
            case "KIDS": return "儿童镜框 · 摔不坏";
            case "TITANIUM": return "钛架 · 轻不过敏";
            case "PLATE": return "板材 · 有质感";
            case "METAL": return "金属细架 · 商务";
            case "TR90": return "TR90 · 轻韧耐造";
            case "LENS": return "镜片 · 看场景";
            case "FINISHED": return "成镜/套餐 · 直接戴走";
            default: return "其他镜架";
        }
    }

    private String groupTip(String key) {
        switch (key) {
            case "SUNGLASS": return "顾客说「开车晃眼」「钓鱼看不清水面」「夏天出门」→ 先拿这组，别当普通墨镜卖";
            case "KIDS": return "顾客带孩子来、说「老摔」「戴不住」→ 先拿这组，让家长看镜子弯一下";
            case "TITANIUM": return "顾客说「想要轻的」「皮肤爱过敏」「度数高怕压」→ 先拿这组";
            case "PLATE": return "顾客说「想要有质感」「想遮脸型」「拍照好看」→ 先拿这组";
            case "METAL": return "顾客说「上班戴」「别太张扬」「细边显精神」→ 先拿这组";
            case "TR90": return "顾客说「孩子戴」「打球运动」「怕压坏」→ 先拿这组";
            case "LENS": return "顾客说「看电脑多」「要薄」「室内外切换」→ 按功能选，不按价格选";
            case "FINISHED": return "顾客说「懒得配」「今天就要戴走」→ 直接拿，但先说清度数范围";
            default: return "材质没登记的款，先看实物再讲";
        }
    }

    private String catZh(String cat) {
        switch (cat) {
            case "LENS": return "镜片";
            case "SUNGLASS": return "太阳镜";
            case "KIDS": return "儿童镜框";
            case "FINISHED": return "成镜/套餐";
            default: return "镜框";
        }
    }

    private String matZh(String mat) {
        switch (mat) {
            case "TITANIUM": return "纯钛/钛合金";
            case "TR90": return "TR90 记忆塑料";
            case "PLATE": return "板材";
            case "METAL": return "金属";
            case "RESIN": return "树脂";
            case "SILICONE": return "硅胶";
            case "WOOD": return "竹木";
            default: return "未登记";
        }
    }

    /** 显示用货号：统一成「型号 编号」（1807 C7-1 / CP-201 C01-17），不出现横杠连写 */
    private String displayNo(Map<String, Object> x) {
        String raw = str(x.get("product_no"));
        if (raw.isEmpty()) return "未编号";
        Matcher a = NO_LETTER.matcher(raw);
        if (a.matches()) return a.group(1) + " " + a.group(2);
        Matcher b = NO_DIGIT.matcher(raw);
        if (b.matches()) return b.group(1) + " " + b.group(2);
        if (!raw.contains(" ") && raw.contains("-")) {
            // TR-88051 / LC-009 这种型号自带横杠，原样保留
            return raw;
        }
        return raw;
    }

    // ==================== 知识库（核心） ====================

    /** 一句话记住：店长脑子里先存这一句，别的都是展开 */
    private String oneLine(String cat, String mat, String name, Map<String, Object> x) {
        if ("SUNGLASS".equals(cat)) return "偏光镜片，滤的是反光不是光——开车、钓鱼最有用";
        if ("KIDS".equals(cat)) return "给孩子的：轻、软、摔不坏，先说给家长听";
        if ("LENS".equals(cat)) {
            if (name.contains("防蓝光")) return "盯屏幕的人的镜片";
            if (name.contains("变色")) return "一副顶两副，室内外自动切";
            if (name.contains("渐进") || name.contains("多焦点")) return "看远看近一片搞定，40 岁往上";
            if (name.contains("超薄") || name.contains("1.74")) return "高度数专用，薄三成";
            return "按用眼场景挑，不按价格推";
        }
        if ("FINISHED".equals(cat)) {
            if (name.contains("渐进") || name.contains("老花")) return "老花渐进，一副不再来回摘";
            return "镜架+镜片打包，当天戴走";
        }
        switch (mat) {
            case "TITANIUM": return "轻、不过敏、不变形——贵有贵的道理，一句「不到 10 克」就够";
            case "TR90": return "轻又韧，压不坏——学生和第二副首选";
            case "PLATE": return "厚实有质感，靠框型修脸——「摸一下这个厚度」";
            case "METAL": return "细边显精神，商务不张扬";
            case "SILICONE": return "软的，孩子摔不坏";
            default: return "先上手掂重量，再讲话";
        }
    }

    private String whatItIs(String cat, String mat, String name, Map<String, Object> x) {
        if ("LENS".equals(cat)) {
            String fn = str(x.get("lens_function"));
            if (name.contains("防蓝光")) return "一片防蓝光的近视镜片：把屏幕里那段刺眼的蓝光滤掉一部分，看电脑久了眼睛没那么干涩。";
            if (name.contains("变色")) return "一片会随紫外线变深的镜片：室内是透明的，走到太阳底下变墨镜，一副顶两副。";
            if (name.contains("渐进") || name.contains("多焦点")) return "一片渐进多焦点镜片：上半区看远、中间过渡、下半区看近，老花和近视能一起解决，不用来回换眼镜。";
            if (name.contains("超薄") || name.contains("1.74")) return "一片高折射率超薄镜片：同样度数比普通镜片薄三成左右，高度数的人戴上不会显得眼睛缩小。";
            if (name.contains("1.67")) return "一片 1.67 折射率镜片：中高度数常用，比 1.56 薄，比 1.74 便宜，性价比档。";
            return "一片近视镜片" + (fn.isEmpty() ? "" : "，功能标注为「" + fn + "」") + "。";
        }
        if ("SUNGLASS".equals(cat)) {
            return "一副偏光太阳镜：镜架是 " + matZh(mat) + "，镜片里有一层偏光膜。"
                    + "它跟普通墨镜不一样——普通墨镜是把整个世界调暗，偏光是专门把水面、路面、前车玻璃反过来的那种横着走的眩光掐掉。";
        }
        if ("KIDS".equals(cat)) {
            return "一副儿童镜框（" + matZh(mat) + "）：尺寸按孩子脸型做的，轻、软、能弯，"
                    + "摔一下掰回来还能用，鼻托贴住不会往下滑。";
        }
        if ("FINISHED".equals(cat)) {
            if (name.contains("渐进") || name.contains("老花")) {
                return "一副配好的渐进多焦点老花镜：上半区看远、下半区看近，看报、看电视不用来回摘。";
            }
            return "一个配镜套餐：镜架 + 镜片打包一个价，比分开买省一笔，配好就能拿走。";
        }
        switch (mat) {
            case "TITANIUM":
                return "一副纯钛镜框：整副通常只有 8-12 克，靠鼻托和镜腿挂住，戴一整天鼻梁不怎么压。"
                        + "钛本身不生锈、不容易让皮肤发红。注意——这是框，报价不含镜片。";
            case "TR90":
                return "一副 TR90 记忆塑料镜框：轻，而且能弯——不小心坐一下、压一下，掰回来还能用，不容易断。"
                        + "这是框，要另配镜片。";
            case "PLATE":
                return "一副板材镜框：厚实、有光泽、颜色和花纹多，戴上存在感强，适合想修饰脸型的人。"
                        + "这是框，要另配镜片。";
            case "METAL":
                return "一副金属细框：边框细，看着斯文，重量介于钛和板材之间，商务场合不抢眼。"
                        + "这是框，要另配镜片。";
            case "SILICONE":
                return "一副硅胶镜框：软、贴脸、摔不坏，主要给小朋友和运动场景用。";
            default:
                return "一副" + name + "，材质还没登记，拿到手先看镜腿内侧的标识再跟顾客讲。";
        }
    }

    /** 型号编码怎么读：这是店主最容易在顾客面前露怯的地方 */
    private List<String> codes(String no) {
        List<String> out = new ArrayList<>();
        if (no == null || no.isEmpty() || "未编号".equals(no)) {
            out.add("这款还没编号，建议先按「型号+编号」补上，卖货时报价不会串款");
            return out;
        }
        out.add("「" + no + "」= 型号 + 编号，同一串字符就是同一款，报价、调货、售后都认它");
        String[] parts = no.split("\\s+");
        if (parts.length >= 2) {
            out.add("前半段「" + parts[0] + "」是型号——决定框型和价位，同型号价格基本一样");
            String second = parts[1];
            if (second.toUpperCase().startsWith("C")) {
                out.add("后半段「" + second + "」是色号/版本——同一型号换个颜色，别报成两款、更别报两个价");
            } else {
                out.add("后半段「" + second + "」是规格编号（配色或尺寸），别和型号搞混");
            }
            if (parts[1].contains("-")) {
                out.add("色号后面再带一小段（本款是「" + parts[1].substring(parts[1].indexOf('-')) + "」）多半是同色的不同尺寸或批次，顾客试戴时按实际尺寸说");
            }
        } else {
            out.add("这是单型号款，没有色号后缀");
        }
        out.add("顾客问「有没有别的颜色」，先看同型号后面的编号，别重新推荐一款");
        return out;
    }

    private List<String> functions(String cat, String mat, String name, Map<String, Object> x) {
        List<String> out = new ArrayList<>();
        if ("LENS".equals(cat)) {
            String fn = str(x.get("lens_function"));
            String deg = str(x.get("degree_range"));
            if (name.contains("防蓝光")) {
                out.add("挡掉一部分屏幕蓝光，长时间看电脑、刷手机的人，眼睛干涩和发胀会轻一些");
                out.add("室内日常戴最合适；晚上看手机也能用");
            } else if (name.contains("变色")) {
                out.add("紫外线一照自动变深，回到室内慢慢变透明");
                out.add("适合经常在室内外跑、又不想带两副眼镜的人");
            } else if (name.contains("渐进") || name.contains("多焦点")) {
                out.add("一副镜片同时解决看远（走路开车）和看近（看手机看书）");
                out.add("第一次戴有 3-7 天适应期，要提前讲清楚，不然顾客会以为配错了");
            } else if (name.contains("超薄") || name.contains("1.74")) {
                out.add("同样度数更薄更轻，高度数不会出现「酒瓶底」的圈");
                out.add("镜片薄了，镜架也不会被压得往下滑");
            } else {
                out.add("基础近视矫正，度数范围按商品标注为准" + (deg.isEmpty() ? "" : "（" + deg + "）"));
            }
            if (!fn.isEmpty() && !name.contains(fn)) out.add("商品登记的功能：" + fn);
            return out;
        }
        if ("SUNGLASS".equals(cat)) {
            out.add("滤眩光：开车时前车玻璃、路面的反光不刺眼，进出隧道眼睛不用重新适应");
            out.add("挡紫外线：户外待久了眼睛不发酸，比不戴强很多");
            out.add("偏光还能「看穿水面」：钓鱼的人戴了能看清水下，这是普通墨镜做不到的");
            out.add("注意：太阳镜是成镜，不能配度数；要度数得单独定制染色/偏光片");
            return out;
        }
        if ("KIDS".equals(cat)) {
            out.add("轻：整副十几克，孩子鼻梁还没长好，重的戴不住、会老往下滑");
            out.add("软：镜腿能弯，摔了、被同学压了不会断，也不会硌到脸");
            out.add("贴：鼻托是软胶，出汗不乱跑，写作业不用一直推眼镜");
            return out;
        }
        if ("FINISHED".equals(cat)) {
            if (name.contains("渐进") || name.contains("老花")) {
                out.add("看远看近一副搞定：看报、看电视、出门都不用换");
                out.add("有 3-7 天适应期，下楼梯要先低头看，这些要提前交代");
            } else {
                out.add("镜架+镜片打包一个价，不用自己算两项");
                out.add("配好就能拿走，省一趟");
            }
            return out;
        }
        switch (mat) {
            case "TITANIUM":
                out.add("轻：整副 8-12 克，长时间戴鼻梁不压出红印");
                out.add("不过敏：钛是亲肤金属，出汗、贴着皮肤也不容易发红发痒");
                out.add("不变形不生锈：用两三年还是原样，售后少");
                break;
            case "TR90":
                out.add("轻：比板材轻一半，孩子和运动的人戴着不容易滑");
                out.add("韧：可以弯，压不坏，摔地上也不容易断");
                out.add("便宜耐用：适合学生党、第二副备用");
                break;
            case "PLATE":
                out.add("质感：厚实有光泽，拍照、见人有面儿");
                out.add("修饰脸型：框型大、颜色多，能挡一挡脸宽、颧骨");
                out.add("颜色选择多：同型号多个色号，好搭衣服");
                break;
            case "METAL":
                out.add("细边显斯文，上班、开会不抢眼");
                out.add("比板材轻，比纯钛稍重，价格通常更亲民");
                break;
            case "SILICONE":
                out.add("软、贴脸，摔不坏，小朋友戴着安全");
                out.add("运动时不硌脸，出汗也不滑");
                break;
            default:
                out.add("材质信息不全，先把实物拿出来让顾客上手感受重量");
        }
        return out;
    }

    private List<String> suits(String cat, String mat, String name) {
        List<String> out = new ArrayList<>();
        if ("LENS".equals(cat)) {
            if (name.contains("防蓝光")) {
                out.add("上班盯电脑 6 小时以上的人");
                out.add("学生、程序员、剪辑、财务这类长期看屏幕的");
            } else if (name.contains("变色")) {
                out.add("经常骑车、跑外勤、接送孩子的人");
                out.add("懒得换太阳镜的人");
            } else if (name.contains("渐进")) {
                out.add("40 岁以上，看远清楚、看近吃力的");
                out.add("不想随身带两副眼镜的人");
            } else if (name.contains("超薄") || name.contains("1.74")) {
                out.add("度数 600 度以上，怕镜片厚、怕显眼睛小的人");
            } else {
                out.add("常规近视人群，按度数和预算选");
            }
            return out;
        }
        if ("SUNGLASS".equals(cat)) {
            out.add("天天开车、跑高速、跑网约车的");
            out.add("钓鱼、露营、海边、骑车这些户外场景");
            out.add("夏天怕晒、眼睛一见太阳就流泪的");
            return out;
        }
        if ("KIDS".equals(cat)) {
            out.add("6-14 岁，第一次配镜或换镜的小朋友");
            out.add("在学校爱跑爱闹、镜架经常被压坏的");
            out.add("家长嫌「上一副戴三个月就歪了」的");
            return out;
        }
        if ("FINISHED".equals(cat)) {
            if (name.contains("渐进") || name.contains("老花")) {
                out.add("45 岁以上看近吃力、又不想戴两副的");
                out.add("经常看报、看手机、看电视的中老年人");
            } else {
                out.add("想一次配齐、不想分开算镜架和镜片的");
                out.add("赶时间、当天想取镜的");
            }
            return out;
        }
        switch (mat) {
            case "TITANIUM":
                out.add("皮肤敏感、戴金属会红会痒的人");
                out.add("度数高（600 度以上），镜片重，需要轻架子扛");
                out.add("一天戴 10 小时以上的");
                break;
            case "TR90":
                out.add("学生、孩子（学校要求不能戴金属框的也有）");
                out.add("打球、跑步、经常出汗的人");
                out.add("想买第二副备用的");
                break;
            case "PLATE":
                out.add("脸偏宽、颧骨高，想靠大框修饰的");
                out.add("注重穿搭、喜欢有存在感的");
                out.add("度数不高、不追求极致轻的");
                break;
            case "METAL":
                out.add("上班族、需要显得稳重斯文的");
                out.add("度数中等、想控制预算的");
                break;
            case "SILICONE":
                out.add("3-12 岁小朋友");
                out.add("爱跑爱跳、眼镜经常摔的");
                break;
            default:
                out.add("先问清顾客最在意什么：轻、结实、还是好看");
        }
        return out;
    }

    private List<String> selling(String cat, String mat, String name, Map<String, Object> x) {
        List<String> out = new ArrayList<>();
        if ("LENS".equals(cat)) {
            if (name.contains("防蓝光")) out.add("「不是防辐射那种噱头，就是把屏幕刺眼的那段蓝光滤掉一部分」");
            else if (name.contains("变色")) out.add("「出门自动变墨镜，进屋又变回来，等于一副眼镜顶两副」");
            else if (name.contains("渐进")) out.add("「看远看近一片搞定，不用摘下换上，出门只带一副」");
            else if (name.contains("超薄")) out.add("「同样度数，这片薄三成，戴上眼睛不会缩得很小」");
            else out.add("「平时怎么用眼，我们按场景挑镜片，不按价格推」");
            return out;
        }
        if ("SUNGLASS".equals(cat)) {
            out.add("「你戴上往前面那辆车看——玻璃上的那层白光没了，不是变黑，是没了」");
            out.add("「开长途的人为什么爱配偏光，就是眼睛不容易累」");
            out.add("「这不是化妆品式的墨镜，镜片里那层膜是真花钱的地方」");
            out.add("（同型号还有别的色，先让试，颜色定了再谈价）");
            return out;
        }
        if ("KIDS".equals(cat)) {
            out.add("「你捏一下这个镜腿，能弯对吧——孩子压一下不会断，掰回来还能戴」");
            out.add("「孩子鼻梁软，重的一定往下滑，他自己就一直推，越推越不想戴」");
            out.add("「这副轻，一天下来鼻梁上没有印子」");
            int stock = intOf(x.get("stock"));
            if (stock > 0 && stock <= 3) out.add("（库存只有 " + stock + " 副，可以说「这个色就剩最后几副」）");
            return out;
        }
        if ("FINISHED".equals(cat)) {
            if (name.contains("渐进") || name.contains("老花")) {
                out.add("「看报、看电视一副就行，出门不用兜里揣两副」");
                out.add("「头几天有点晕是正常的，走两天就顺了，我留电话给你」");
            } else {
                out.add("「架子加镜片一个价，不用分开算」");
                out.add("「配好就能拿走，不用等」");
            }
            return out;
        }
        switch (mat) {
            case "TITANIUM":
                out.add("「整副不到 10 克，戴一天鼻梁不留印子」");
                out.add("「钛不过敏，出汗贴皮肤也不红，用两三年还是这样」");
                out.add("「度数高的时候，架子轻一点，镜片才不会往下滑」");
                break;
            case "TR90":
                out.add("「这种材料能弯，孩子压一下掰回来就行，不容易断」");
                out.add("「比板材轻一半，戴着跑跳不往下掉」");
                break;
            case "PLATE":
                out.add("「摸一下这个厚度和光泽，跟那种一捏就软的塑料不是一个东西」");
                out.add("「框大一点，脸会显得小，这个是很多人试完才发现的」");
                break;
            case "METAL":
                out.add("「边细，戴上显得人精神，不像大黑框那么压脸」");
                break;
            case "SILICONE":
                out.add("「软的，孩子摔了也不硌脸，摔不坏」");
                break;
            default:
                out.add("「这款你上手掂一下，比看着轻」");
        }
        out.add("（先讲框，再问「镜片想配哪种」——镜片才是这单的利润）");
        int stock = intOf(x.get("stock"));
        if (stock > 0 && stock <= 3) {
            out.add("（库存只有 " + stock + " 副，可以自然地说「这个色就剩最后几副」）");
        }
        return out;
    }

    private List<String> howToTell(String cat, String mat, String name) {
        List<String> out = new ArrayList<>();
        if ("LENS".equals(cat)) {
            out.add("镜片包装袋上有折射率和功能标识，拿给顾客看，比嘴上说可信");
            out.add("同样度数比厚度：薄的那片贵，是因为材料折射率高，不是店家想多收");
            return out;
        }
        if ("SUNGLASS".equals(cat)) {
            out.add("最快一招：把两片镜片叠成十字（转 90 度），会明显变黑——说明是偏光；普通墨镜不会");
            out.add("或者拿它对着手机屏幕慢慢转，屏幕会先变暗再变亮，也是偏光");
            out.add("看镜腿有没有 UV400 标识，有就是能挡紫外线");
            out.add("镜框和镜片是一体的，别答成「可以配度数」——要度数得另做");
            return out;
        }
        if ("KIDS".equals(cat)) {
            out.add("当家长面弯一下镜腿，让它自己弹回来——这一下比说十句「结实」有用");
            out.add("看鼻托是不是软胶，硬塑料的磨鼻梁，孩子会抗拒");
            out.add("量一下瞳距（儿童多在 50-58mm），架子太宽孩子戴不住");
            return out;
        }
        if ("FINISHED".equals(cat)) {
            out.add("问一句「您平常看远多还是看近多」，答案决定推哪副");
            out.add("渐进款一定要让顾客戴上看远处走两步，转转眼，当场问晕不晕");
            return out;
        }
        switch (mat) {
            case "TITANIUM":
                out.add("看镜腿内侧：纯钛一般有 Ti / Titanium 字样");
                out.add("上手掂：同样大小，钛明显比板材轻");
                out.add("磁铁吸不住（不锈钢能吸住）——这是最直观的一招");
                break;
            case "TR90":
                out.add("轻轻弯一下镜腿，TR90 有回弹、不会白化开裂；普通塑料会留白痕");
                out.add("看表面：TR90 多是哑光，板材是亮的");
                break;
            case "PLATE":
                out.add("看侧面截面：板材是一层层压出来的花纹，塑料是通体一色");
                out.add("闻味道：板材基本没味，劣质塑料有刺鼻味");
                break;
            case "METAL":
                out.add("看焊点：好的金属架焊点是饱满的，便宜的有毛刺");
                break;
            default:
                out.add("先把镜腿内侧的标识念一遍，型号、材质、产地都在上面");
        }
        out.add("不管哪款，先让顾客上手摸、上脸试——这是店里比网店唯一强的地方");
        return out;
    }

    private String tagline(String cat, String mat, String name) {
        if ("LENS".equals(cat)) {
            if (name.contains("防蓝光")) return "盯屏幕的人先看这片";
            if (name.contains("变色")) return "室内透明，出门变墨镜";
            if (name.contains("渐进")) return "看远看近一副搞定";
            if (name.contains("超薄")) return "高度数不显厚";
            return "按用眼场景选";
        }
        if ("SUNGLASS".equals(cat)) return "开车不刺眼";
        if ("KIDS".equals(cat)) return "摔不坏、不压鼻梁";
        if ("FINISHED".equals(cat)) {
            if (name.contains("渐进") || name.contains("老花")) return "一副看清远和近";
            return "打包价，当天戴走";
        }
        switch (mat) {
            case "TITANIUM": return "轻到忘了戴";
            case "TR90": return "压不坏、摔不断";
            case "PLATE": return "有质感、能修饰脸型";
            case "METAL": return "细边显精神";
            case "SILICONE": return "孩子摔不坏";
            default: return "上手比看着轻";
        }
    }

    // ==================== 话术 prompt ====================

    private String systemPrompt() {
        return "你是一个自己开眼镜店的店主，现在要发一条朋友圈、或者跟朋友聊天时提到店里这副眼镜。"
                + "写 80-130 字，口语，像跟熟人说话，不要广告腔、不要感叹号堆砌。"
                + "硬规则："
                + "1. 不许写具体价格、折扣、满减、限时；"
                + "2. 不许写疗效（治近视、恢复视力、降度数）；"
                + "3. 不许编造品牌故事、进口产地、检测报告；"
                + "4. 只讲这东西到底是什么、戴着什么感受、适合什么场景，让人听懂「好在哪」；"
                + "5. 品类别讲错：太阳镜就是太阳镜，不要写成「配好度数能直接戴走」；镜框就是框，不要写成含镜片；"
                + "6. 结尾自然收一句，不要「欢迎进店」「私信我」这种推销话。"
                + "只输出正文，不要标题、不要引号、不要解释。";
    }

    // ==================== 小工具 ====================

    private boolean isJunk(String name) {
        if (name == null || name.trim().isEmpty()) return true;
        for (String k : JUNK) {
            if (name.contains(k)) return true;
        }
        return false;
    }

    private String money(Object o) {
        BigDecimal d;
        if (o == null) d = BigDecimal.ZERO;
        else if (o instanceof BigDecimal) d = (BigDecimal) o;
        else {
            try {
                d = new BigDecimal(String.valueOf(o));
            } catch (Exception e) {
                d = BigDecimal.ZERO;
            }
        }
        return d.setScale(0, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private int intOf(Object o) {
        if (o == null) return 0;
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            return Integer.parseInt(String.valueOf(o).trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }
}
