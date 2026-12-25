package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lenscabin.common.entity.StoreDecoration;
import com.lenscabin.common.repository.StoreDecorationRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 门店后台 — 页面装修
 *
 * 2026-10-22 改造：从「裸 JSON 输入框」升级为可视化「首页轮播图 + 小程序分享封面」管理。
 *
 * ★★ 核心红线：layoutConfig 是一个 JSON，里面同时住着 banners / brands / features / reviews /
 *    showHot / showNew / showRecommend / shareCover 等多个键。保存时必须「读旧值 → 只覆盖本次改的键 →
 *    写回」的**合并**方式，绝不能 new 一个空 JSON 整体覆盖，否则 brand / reviews 等未在表单里出现的配置
 *    会被静默清空（下次打开小程序首页品牌墙就空了）。
 */
@Controller
@RequestMapping("/merchant/decorations")
public class MerchantDecorationController {

    private final StoreDecorationRepository decorationRepo;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public MerchantDecorationController(StoreDecorationRepository decorationRepo) {
        this.decorationRepo = decorationRepo;
    }

    /** 取本店「当前生效」的装修方案：优先已发布，没有则取最新一条（草稿也算，避免刚配完看不到） */
    private StoreDecoration currentDecoration(Long storeId) {
        if (storeId == null) return null;
        List<StoreDecoration> pub = decorationRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "PUBLISHED");
        if (!pub.isEmpty()) return pub.get(0);
        List<StoreDecoration> all = decorationRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        return all.isEmpty() ? null : all.get(0);
    }

    private ObjectNode readConfig(StoreDecoration d) {
        ObjectNode node = objectMapper.createObjectNode();
        if (d != null && d.getLayoutConfig() != null && !d.getLayoutConfig().isBlank()) {
            try {
                JsonNode parsed = objectMapper.readTree(d.getLayoutConfig());
                if (parsed instanceof ObjectNode) node = (ObjectNode) parsed;
            } catch (Exception ignored) {
            }
        }
        return node;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<StoreDecoration> decorations = storeId != null
                ? decorationRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();

        StoreDecoration cur = currentDecoration(storeId);
        ObjectNode cfg = readConfig(cur);

        // 轮播图：直接给模板一个 List<Map>，Thymeleaf 渲染成可编辑行
        List<BannerRow> banners = new ArrayList<>();
        JsonNode arr = cfg.get("banners");
        if (arr != null && arr.isArray()) {
            for (JsonNode b : arr) {
                BannerRow r = new BannerRow();
                r.setId(b.path("id").asLong(0));
                r.setImage(b.path("image").asText(""));
                r.setTitle(b.path("title").asText(""));
                r.setDesc(b.path("desc").asText(""));
                banners.add(r);
            }
        }
        // 一条都没有时给 1 行空行，避免页面一片空白无从下手
        if (banners.isEmpty()) banners.add(new BannerRow());

        model.addAttribute("decorations", decorations);
        model.addAttribute("current", cur);
        model.addAttribute("banners", banners);
        model.addAttribute("shareCover", cfg.path("shareCover").asText(""));
        model.addAttribute("shareCoverEnabled", cfg.path("shareCoverEnabled").asBoolean(true));
        model.addAttribute("showHot", cfg.path("showHot").asBoolean(true));
        model.addAttribute("showNew", cfg.path("showNew").asBoolean(true));
        model.addAttribute("showRecommend", cfg.path("showRecommend").asBoolean(true));
        model.addAttribute("pageTitle", "页面装修");
        return "decorations";
    }

    /**
     * 保存首页装修：轮播图 + 分享封面 + 模块开关。
     *
     * 参数用「平行数组」而不是拼接 JSON 字符串，是为了让前端表单能直接 POST（不依赖 JS 序列化）：
     * bannerImage[] / bannerTitle[] / bannerDesc[] 三组等长数组，按下标对应；空 image 的行自动丢弃。
     */
    @PostMapping("/save")
    public Object save(@RequestParam(required = false) Long id,
                       @RequestParam(required = false) String templateName,
                       @RequestParam(required = false, defaultValue = "") String shareCover,
                       @RequestParam(required = false, defaultValue = "1") String shareCoverEnabled,
                       @RequestParam(required = false) List<String> bannerImage,
                       @RequestParam(required = false) List<String> bannerTitle,
                       @RequestParam(required = false) List<String> bannerDesc,
                       @RequestParam(required = false, defaultValue = "1") String showHot,
                       @RequestParam(required = false, defaultValue = "1") String showNew,
                       @RequestParam(required = false, defaultValue = "1") String showRecommend,
                       @RequestParam(required = false) String layoutConfig,
                       @RequestParam(required = false) String blocks,
                       HttpServletRequest req,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();

        // 定位要保存的那条：优先用传入 id，否则当前生效方案，都没有就新建
        StoreDecoration d;
        if (id != null) {
            d = decorationRepo.findById(id).orElse(new StoreDecoration());
        } else {
            StoreDecoration cur = currentDecoration(storeId);
            d = cur != null ? cur : new StoreDecoration();
        }
        if (d.getStoreId() == null) d.setStoreId(storeId);
        if (d.getTemplateName() == null || d.getTemplateName().isBlank()) {
            d.setTemplateName(templateName != null && !templateName.isBlank() ? templateName : "首页装修");
        } else if (templateName != null && !templateName.isBlank()) {
            d.setTemplateName(templateName);
        }

        // ★ 合并而非覆盖：先读旧 JSON，再逐键覆盖
        ObjectNode cfg = readConfig(d);

        // 1) 轮播图
        if (bannerImage != null) {
            ArrayNode out = objectMapper.createArrayNode();
            long seq = 0;
            for (int i = 0; i < bannerImage.size(); i++) {
                String img = bannerImage.get(i) == null ? "" : bannerImage.get(i).trim();
                if (img.isEmpty()) continue;                     // 空图行丢弃
                ObjectNode b = out.addObject();
                b.put("id", ++seq);                              // 重排 id，保证顺序即展示顺序
                b.put("image", normalizeUrl(img));
                b.put("title", pick(bannerTitle, i));
                b.put("desc", pick(bannerDesc, i));
            }
            cfg.set("banners", out);
        }

        // 2) 分享封面（规矩 95：只接受网络 URL，base64 / 本地临时文件真机必失败）
        String cover = shareCover == null ? "" : shareCover.trim();
        if (cover.startsWith("data:")) {
            String msg = "分享封面不能用 base64，请上传图片或填写 https:// 开头的网络图片地址";
            if (isAjax(req)) return jsonError(msg);
            ra.addFlashAttribute("error", msg);
            return "redirect:/merchant/decorations";
        }
        cfg.put("shareCover", normalizeUrl(cover));
        cfg.put("shareCoverEnabled", !"0".equals(shareCoverEnabled));

        // 3) 模块开关
        cfg.put("showHot", !"0".equals(showHot));
        cfg.put("showNew", !"0".equals(showNew));
        cfg.put("showRecommend", !"0".equals(showRecommend));

        // 4) 拖拽首页组件：白名单 + 数量/长度上限，防止脏配置写进 TEXT 列
        if (blocks != null && !blocks.isBlank()) {
            try {
                JsonNode arr = objectMapper.readTree(blocks);
                cfg.set("blocks", sanitizeBlocks(arr));
            } catch (Exception e) {
                String msg = "首页组件配置格式有误，请刷新后重试";
                if (isAjax(req)) return jsonError(msg);
                ra.addFlashAttribute("error", msg);
                return "redirect:/merchant/decorations";
            }
        }

        // 5) 高级：手填 JSON 只在不含上述键时补充，防止把界面改的覆盖掉
        String jsonWarn = null;
        if (layoutConfig != null && !layoutConfig.isBlank()) {
            try {
                JsonNode adv = objectMapper.readTree(layoutConfig);
                if (adv instanceof ObjectNode) {
                    ObjectNode a = (ObjectNode) adv;
                    a.fieldNames().forEachRemaining(k -> {
                        if (!cfg.has(k)) cfg.set(k, a.get(k));
                    });
                }
            } catch (Exception e) {
                jsonWarn = "高级 JSON 格式有误，已忽略该项：" + e.getMessage();
            }
        }

        d.setLayoutConfig(cfg.toString());
        if (d.getStatus() == null) d.setStatus("PUBLISHED");     // 保存即生效，避免「存了没点发布看不到」
        decorationRepo.save(d);

        String okMsg = "已保存：轮播图 " + cfg.path("banners").size() + " 张"
                + (cfg.path("shareCover").asText("").isEmpty() ? "，分享封面未设置" : "，分享封面已更新");
        if (isAjax(req)) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("success", true);
            res.put("message", okMsg);
            res.put("warning", jsonWarn);
            res.put("id", d.getId());
            res.put("bannerCount", cfg.path("banners").size());
            return ResponseEntity.ok(res);
        }
        if (jsonWarn != null) ra.addFlashAttribute("error", jsonWarn);
        ra.addFlashAttribute("success", okMsg);
        return "redirect:/merchant/decorations";
    }

    /** v9 工作台只读状态接口：当前生效方案的配置概览 */
    @GetMapping("/api/state")
    @ResponseBody
    public Map<String, Object> stateApi() {
        Long storeId = MerchantSessionUtils.currentStoreId();
        StoreDecoration cur = currentDecoration(storeId);
        ObjectNode cfg = readConfig(cur);
        List<Map<String, Object>> banners = new ArrayList<>();
        JsonNode arr = cfg.get("banners");
        if (arr != null && arr.isArray()) {
            for (JsonNode b : arr) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", b.path("id").asLong(0));
                o.put("image", b.path("image").asText(""));
                o.put("title", b.path("title").asText(""));
                o.put("desc", b.path("desc").asText(""));
                banners.add(o);
            }
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("id", cur == null ? null : cur.getId());
        res.put("templateName", cur == null || cur.getTemplateName() == null ? "首页装修" : cur.getTemplateName());
        res.put("status", cur == null ? null : cur.getStatus());
        res.put("banners", banners);
        res.put("shareCover", cfg.path("shareCover").asText(""));
        res.put("shareCoverEnabled", cfg.path("shareCoverEnabled").asBoolean(true));
        res.put("showHot", cfg.path("showHot").asBoolean(true));
        res.put("showNew", cfg.path("showNew").asBoolean(true));
        res.put("showRecommend", cfg.path("showRecommend").asBoolean(true));
        res.put("blocks", cfg.path("blocks").isArray() ? cfg.get("blocks") : new ArrayList<>());
        return res;
    }

    /** 拖拽组件白名单与上限：类型固定、块数与字段长度受限，非法项直接丢弃 */
    private ArrayNode sanitizeBlocks(JsonNode src) {
        ArrayNode out = objectMapper.createArrayNode();
        if (src == null || !src.isArray()) return out;
        // 10 类组件库类型 + 小程序首页详情拖拽的 7 类真实区块（LC-MP-HOME-DETAIL-1225）
        java.util.Set<String> allow = new java.util.HashSet<>(java.util.Arrays.asList(
                "banner", "imageAd", "title", "notice", "products",
                "flashSale", "category", "brands", "features", "reviews",
                "entryStore", "activityBanner", "search", "hero", "stats", "categories", "tryon"));
        for (int i = 0; i < Math.min(src.size(), 30); i++) {
            JsonNode n = src.get(i);
            if (n == null || !n.isObject()) continue;
            String type = n.path("t").asText("");
            if (!allow.contains(type)) continue;
            ObjectNode o = out.addObject();
            if (n.path("id").isTextual()) {
                o.put("id", clip(n.path("id").asText(""), 40));
            } else {
                o.put("id", Math.max(1, Math.min(100000, n.path("id").asInt(i + 1))));
            }
            o.put("t", type);
            copyText(n, o, "name", 60);
            if (n.has("hidden")) o.put("hidden", n.path("hidden").asBoolean(false));
            if (n.has("sort")) o.put("sort", Math.max(0, Math.min(100, n.path("sort").asInt(i))));
            if (n.has("html")) o.put("html", clip(safeHtml(n.path("html").asText("")), 65536));
            JsonNode imgs = n.get("images");
            if (imgs != null && imgs.isArray()) {
                ArrayNode ia = o.putArray("images");
                for (int j = 0; j < Math.min(imgs.size(), 30); j++) {
                    JsonNode u = imgs.get(j);
                    if (u != null && u.isTextual()) ia.add(clip(u.asText(), 500));
                }
            }
            copyText(n, o, "tag", 60);
            copyText(n, o, "title", 120);
            copyText(n, o, "desc", 300);
            copyText(n, o, "sub", 300);
            copyText(n, o, "more", 60);
            copyText(n, o, "text", 500);
            copyText(n, o, "image", 500);
            copyText(n, o, "cd", 60);
            if (n.has("cols")) o.put("cols", Math.max(2, Math.min(4, n.path("cols").asInt(4))));
            JsonNode items = n.get("items");
            if (items != null && items.isArray()) {
                ArrayNode ia = o.putArray("items");
                for (int j = 0; j < Math.min(items.size(), 12); j++) {
                    JsonNode it = items.get(j);
                    if (it == null) continue;
                    if (it.isTextual()) {
                        ia.add(clip(it.asText(), 120));
                    } else if (it.isObject()) {
                        ObjectNode io = ia.addObject();
                        copyText(it, io, "ic", 10);
                        copyText(it, io, "t", 120);
                        copyText(it, io, "d", 200);
                        copyText(it, io, "n", 120);
                        copyText(it, io, "p", 40);
                        copyText(it, io, "u", 80);
                        /* 分类数量（如「246 款」）：小程序首页 categories 区块按 c 渲染（LC-MP-FIELD-1225） */
                        copyText(it, io, "c", 40);
                    }
                }
            }
        }
        return out;
    }

    /** 详情区块 HTML 基础消毒：去 script 与内联事件属性（后台编辑模板仅用于渲染与图片替换） */
    private String safeHtml(String html) {
        if (html == null || html.isEmpty()) return "";
        String t = html.replaceAll("(?is)<script[^>]*>.*?</script>", "")
                .replaceAll("(?is)<script[^>]*/?>", "")
                .replaceAll("(?i)\\son[a-z]+\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|[^\\s>]+)", "");
        return t;
    }

    private void copyText(JsonNode from, ObjectNode to, String key, int max) {
        if (from.hasNonNull(key)) to.put(key, clip(from.path(key).asText(""), max));
    }

    private String clip(String s, int max) {
        String t = s == null ? "" : s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private boolean isAjax(HttpServletRequest req) {
        return "XMLHttpRequest".equals(req.getHeader("X-Requested-With"));
    }

    private ResponseEntity<Map<String, Object>> jsonError(String msg) {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", false);
        res.put("message", msg);
        return ResponseEntity.ok(res);
    }

    /** 兼容老表单（只传 templateName / bannerImage / layoutConfig 的裸接口） */
    @PostMapping("/publish/{id}")
    public String publish(@PathVariable Long id, RedirectAttributes ra) {
        decorationRepo.findById(id).ifPresent(d -> {
            d.setStatus("PUBLISHED");
            decorationRepo.save(d);
        });
        ra.addFlashAttribute("success", "装修方案已发布");
        return "redirect:/merchant/decorations";
    }

    private String pick(List<String> list, int i) {
        if (list == null || i >= list.size()) return "";
        String v = list.get(i);
        return v == null ? "" : v.trim();
    }

    /** 相对路径 /uploads/xx 补成绝对 https，微信分享与小程序 image 都要求完整 URL */
    private String normalizeUrl(String url) {
        if (url == null || url.isBlank()) return "";
        String u = url.trim();
        if (u.startsWith("/")) return "https://lenscabin.com" + u;
        return u;
    }

    /** 模板用的轮播行 */
    public static class BannerRow {
        private long id;
        private String image;
        private String title;
        private String desc;
        public long getId() { return id; }
        public void setId(long id) { this.id = id; }
        public String getImage() { return image; }
        public void setImage(String image) { this.image = image; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getDesc() { return desc; }
        public void setDesc(String desc) { this.desc = desc; }
    }
}
