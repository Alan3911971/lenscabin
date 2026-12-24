package com.lenscabin.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.api.service.StoreActivityService;
import com.lenscabin.common.entity.StoreDecoration;
import com.lenscabin.common.repository.StoreDecorationRepository;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * C端装修配置接口：返回门店已发布的装修配置（首页轮播、风格分类等）
 */
@RestController
@RequestMapping("/api/v1/store")
public class StoreDecorationApiController {

    private final StoreDecorationRepository decorationRepo;
    private final StoreActivityService activityService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public StoreDecorationApiController(StoreDecorationRepository decorationRepo,
                                        StoreActivityService activityService) {
        this.decorationRepo = decorationRepo;
        this.activityService = activityService;
    }

    /**
     * 小程序分享卡片封面配置。
     * ★ 微信分享 imageUrl 只认「网络图片 URL」，base64 / 本地临时文件真机转发必失败（规矩 95）。
     * 门店后台「工厂店装修 → 页面装修」里设置，四个分享入口（首页 / 知遇会员邀请 / AI 试戴推广 / 裂变活动）共用一张。
     * 后台没配置时返回空串，小程序各自回退内置常量，不会白图。
     */
    @GetMapping("/share-config")
    public Map<String, Object> shareConfig(@RequestParam(defaultValue = "1") Long storeId) {
        Map<String, Object> resp = new LinkedHashMap<>();
        String cover = "";
        String coverEnabled = "1";
        try {
            List<StoreDecoration> list = decorationRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "PUBLISHED");
            StoreDecoration d = list.isEmpty() ? null : list.get(0);
            if (d == null) {
                // 没有已发布装修方案，退而取最新一条草稿，避免后台刚配完没点发布就看不到
                List<StoreDecoration> all = decorationRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
                d = all.isEmpty() ? null : all.get(0);
            }
            if (d != null && d.getLayoutConfig() != null && !d.getLayoutConfig().isBlank()) {
                JsonNode cfg = objectMapper.readTree(d.getLayoutConfig());
                cover = cfg.path("shareCover").asText("");
                JsonNode en = cfg.get("shareCoverEnabled");
                if (en != null && !en.isNull()) coverEnabled = en.asBoolean(true) ? "1" : "0";
            }
        } catch (Exception ignored) {
        }
        // 停用等同没配，前端一律按空串处理回退默认
        if (!"1".equals(coverEnabled)) cover = "";
        resp.put("success", true);
        resp.put("storeId", storeId);
        resp.put("imageUrl", cover);
        resp.put("enabled", "1".equals(coverEnabled));
        return resp;
    }

    @GetMapping("/decoration")
    public Map<String, Object> decoration(@RequestParam(defaultValue = "1") Long storeId) {
        Map<String, Object> resp = new HashMap<>();
        List<StoreDecoration> list = decorationRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "PUBLISHED");
        StoreDecoration d = list.isEmpty() ? null : list.get(0);

        // 风格分类：优先取装修配置 styleCategories；无配置时回退内置默认（真实图）
        List<Map<String, Object>> styleCategories = new ArrayList<>();
        if (d != null && d.getLayoutConfig() != null && !d.getLayoutConfig().isBlank()) {
            try {
                JsonNode cfg = objectMapper.readTree(d.getLayoutConfig());
                JsonNode cats = cfg.get("styleCategories");
                if (cats != null && cats.isArray()) {
                    for (JsonNode c : cats) {
                        Map<String, Object> m = new HashMap<>();
                        m.put("id", c.path("id").asLong(0));
                        m.put("name", c.path("name").asText(""));
                        m.put("image", c.path("image").asText(""));
                        m.put("sort", c.path("sort").asInt(0));
                        if (m.get("image") != null && !((String) m.get("image")).isEmpty()) {
                            styleCategories.add(m);
                        }
                    }
                    styleCategories.sort(Comparator.comparingInt(m -> (Integer) m.get("sort")));
                }
            } catch (Exception ignored) {
            }
        }
        if (styleCategories.isEmpty()) {
            styleCategories.add(cat(1, "光学镜架", "https://lenscabin.com/uploads/categories/cat_optical.jpg"));
            styleCategories.add(cat(2, "太阳镜", "https://lenscabin.com/uploads/categories/cat_sunglass.jpg"));
            styleCategories.add(cat(3, "蓝光防护", "https://lenscabin.com/uploads/categories/cat_blue.jpg"));
            styleCategories.add(cat(4, "儿童眼镜", "https://lenscabin.com/uploads/categories/cat_kids.jpg"));
        }

        resp.put("success", true);
        resp.put("storeId", storeId);
        resp.put("styleCategories", styleCategories);
        resp.put("bannerImage", d != null ? d.getBannerImage() : "");
        resp.put("primaryColor", d != null ? d.getPrimaryColor() : "#2563EB");
        resp.put("homeModules", d != null ? d.getHomeModules() : null);

        // 首页模块开关：热门推荐、新品上架、首页推荐
        JsonNode layoutCfg = null;
        if (d != null && d.getLayoutConfig() != null && !d.getLayoutConfig().isBlank()) {
            try {
                layoutCfg = objectMapper.readTree(d.getLayoutConfig());
            } catch (Exception ignored) {
            }
        }
        resp.put("showHot", layoutCfg != null && layoutCfg.path("showHot").asBoolean(true));
        resp.put("showNew", layoutCfg != null && layoutCfg.path("showNew").asBoolean(true));
        resp.put("showRecommend", layoutCfg != null && layoutCfg.path("showRecommend").asBoolean(true));
        
        // 轮播图、品牌、服务特点、顾客评价
        resp.put("banners", layoutCfg != null && layoutCfg.has("banners") ? objectMapper.convertValue(layoutCfg.get("banners"), List.class) : new ArrayList<>());
        resp.put("brands", layoutCfg != null && layoutCfg.has("brands") ? objectMapper.convertValue(layoutCfg.get("brands"), List.class) : new ArrayList<>());
        resp.put("features", layoutCfg != null && layoutCfg.has("features") ? objectMapper.convertValue(layoutCfg.get("features"), List.class) : new ArrayList<>());
        resp.put("reviews", layoutCfg != null && layoutCfg.has("reviews") ? objectMapper.convertValue(layoutCfg.get("reviews"), List.class) : new ArrayList<>());
        // 小程序分享封面（与 /store/share-config 同源，一次请求即可拿到）
        boolean coverEnabled = layoutCfg == null || layoutCfg.path("shareCoverEnabled").asBoolean(true);
        resp.put("shareCover", coverEnabled && layoutCfg != null ? layoutCfg.path("shareCover").asText("") : "");

        // 拖拽首页组件：与商家后台「页面装修」共用同一份 layoutConfig.blocks
        resp.put("blocks", layoutCfg != null && layoutCfg.path("blocks").isArray()
                ? objectMapper.convertValue(layoutCfg.get("blocks"), List.class) : new ArrayList<>());

        // ★ 营销活动（秒杀 / 拼团）：后台「营销活动」分组里配的活动，此前没有任何顾客端接口读取，
        //   导致小程序首页完全看不到活动。这里补上，与 PC 官网首页共用 StoreActivityService 同一口径。
        //   没有活动时是空数组，前端不渲染该区块即可，不影响首页其他内容。
        try {
            List<Map<String, Object>> flash = activityService.flashSales(storeId);
            List<Map<String, Object>> group = activityService.groupBuys(storeId);
            resp.put("flashSales", flash);
            resp.put("groupBuys", group);
            resp.put("activityTotal", flash.size() + group.size());
        } catch (Exception e) {
            resp.put("flashSales", new ArrayList<>());
            resp.put("groupBuys", new ArrayList<>());
            resp.put("activityTotal", 0);
        }
        return resp;
    }

    private Map<String, Object> cat(long id, String name, String image) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("image", image);
        m.put("sort", (int) id);
        return m;
    }
}
