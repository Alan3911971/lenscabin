package com.lenscabin.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
    private final ObjectMapper objectMapper = new ObjectMapper();

    public StoreDecorationApiController(StoreDecorationRepository decorationRepo) {
        this.decorationRepo = decorationRepo;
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
