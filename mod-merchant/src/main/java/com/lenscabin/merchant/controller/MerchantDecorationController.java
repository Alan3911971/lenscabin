package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lenscabin.common.entity.StoreDecoration;
import com.lenscabin.common.repository.StoreDecorationRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.List;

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
    public String save(@RequestParam(required = false) Long id,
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
            ra.addFlashAttribute("error", "分享封面不能用 base64，请上传图片或填写 https:// 开头的网络图片地址");
            return "redirect:/merchant/decorations";
        }
        cfg.put("shareCover", normalizeUrl(cover));
        cfg.put("shareCoverEnabled", !"0".equals(shareCoverEnabled));

        // 3) 模块开关
        cfg.put("showHot", !"0".equals(showHot));
        cfg.put("showNew", !"0".equals(showNew));
        cfg.put("showRecommend", !"0".equals(showRecommend));

        // 4) 高级：手填 JSON 只在不含上述键时补充，防止把界面改的覆盖掉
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
                ra.addFlashAttribute("error", "高级 JSON 格式有误，已忽略该项：" + e.getMessage());
            }
        }

        d.setLayoutConfig(cfg.toString());
        if (d.getStatus() == null) d.setStatus("PUBLISHED");     // 保存即生效，避免「存了没点发布看不到」
        decorationRepo.save(d);

        ra.addFlashAttribute("success", "已保存：轮播图 " + cfg.path("banners").size() + " 张"
                + (cfg.path("shareCover").asText("").isEmpty() ? "，分享封面未设置" : "，分享封面已更新"));
        return "redirect:/merchant/decorations";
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
