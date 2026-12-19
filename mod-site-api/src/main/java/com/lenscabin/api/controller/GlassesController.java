package com.lenscabin.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.MerchantProductRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/v1/glasses")
public class GlassesController {

    private final MerchantProductRepository productRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public GlassesController(MerchantProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    @GetMapping("/frames")
    public Map<String, Object> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Boolean isHot,
            @RequestParam(required = false) Boolean isNew,
            @RequestParam(required = false) Boolean isRecommend) {
        
        List<MerchantProduct> productList;
        
        // 根据筛选条件查询
        if (isHot != null && isHot) {
            productList = productRepository.findByIsHotAndStatusOrderBySortOrderAsc(1, "ACTIVE");
        } else if (isNew != null && isNew) {
            productList = productRepository.findByIsNewAndStatusOrderBySortOrderAsc(1, "ACTIVE");
        } else if (isRecommend != null && isRecommend) {
            productList = productRepository.findByIsRecommendAndStatusOrderBySortOrderAsc(1, "ACTIVE");
        } else {
            PageRequest pageable = PageRequest.of(page - 1, limit, Sort.by(Sort.Direction.DESC, "id"));
            Page<MerchantProduct> result;
            if (type != null && !type.isEmpty()) {
                result = productRepository.findByTypeAndStatus(type, "ACTIVE", pageable);
            } else {
                result = productRepository.findByStatus("ACTIVE", pageable);
            }
            productList = result.getContent();
        }
        
        // 2026-11-11：小程序产品页一直传 categoryId，此前后端忽略该参数，
        // 分类筛选只在前端已取回的若干条内生效（静默漏商品）。四个查询分支统一在这里过滤。
        if (categoryId != null) {
            List<MerchantProduct> filtered = new ArrayList<>();
            for (MerchantProduct p : productList) {
                if (categoryId.equals(p.getCategoryId())) filtered.add(p);
            }
            productList = filtered;
        }

        List<Map<String, Object>> items = new ArrayList<>();
        for (MerchantProduct p : productList) {
            items.add(toGlassesMap(p));
        }
        Map<String, Object> resp = new HashMap<>();
        resp.put("items", items);
        resp.put("total", items.size());
        resp.put("page", page);
        resp.put("limit", limit);
        resp.put("totalPages", 1);
        return resp;
    }

    @GetMapping("/all")
    public List<Map<String, Object>> all() {
        List<MerchantProduct> all = productRepository.findByStatus("ACTIVE");
        List<Map<String, Object>> items = new ArrayList<>();
        for (MerchantProduct p : all) {
            items.add(toGlassesMap(p));
        }
        return items;
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        MerchantProduct p = productRepository.findById(id).orElse(null);
        if (p == null) {
            Map<String, Object> err = new HashMap<>();
            err.put("error", "商品不存在");
            return err;
        }
        return toGlassesMap(p);
    }

    /**
     * 2026-11-11：小程序 detail.js 一直调用 /glasses/frames/{id}（生产 404），
     * 只能靠 loadProductFromList(limit=50) 兜底，商品超过 50 条就真的打不开。
     * 这里补详情映射，保留 /{id} 原路由与前端兜底逻辑不动。
     * /frames 是精确匹配、/frames/{id} 是两段路径，彼此不冲突。
     */
    @GetMapping("/frames/{id}")
    public Map<String, Object> detailByFramesPath(@PathVariable Long id) {
        return detail(id);
    }

    @GetMapping("/featured")
    public List<Map<String, Object>> featured() {
        List<MerchantProduct> list = productRepository.findTop10ByStatusOrderByIdDesc("ACTIVE");
        List<Map<String, Object>> items = new ArrayList<>();
        for (MerchantProduct p : list) {
            items.add(toGlassesMap(p));
        }
        return items;
    }

    private Map<String, Object> toGlassesMap(MerchantProduct p) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", p.getId());
        m.put("name", p.getName());
        m.put("main_image", p.getMainImage() != null ? p.getMainImage() : "");
        m.put("images", p.getImages() != null ? p.getImages() : "");
        long priceFen = 0;
        if (p.getRetailPrice() != null) {
            priceFen = p.getRetailPrice().multiply(new BigDecimal("100")).longValue();
        }
        m.put("price", priceFen);
        m.put("retailPrice", p.getRetailPrice());
        m.put("marketPrice", p.getMarketPrice());
        m.put("originalPrice", p.getMarketPrice());
        m.put("costPrice", p.getCostPrice());
        m.put("stock", p.getStock());
        m.put("brand", p.getBrand());
        m.put("type", p.getType());
        m.put("productCategory", p.getProductCategory());
        m.put("description", p.getDescription() != null ? p.getDescription() : "");
        m.put("productNo", p.getProductNo());
        m.put("barcode", p.getBarcode());
        m.put("unit", p.getUnit());
        m.put("isHot", p.getIsHot());
        m.put("isNew", p.getIsNew());
        m.put("isRecommend", p.getIsRecommend());
        m.put("needProcessing", p.getNeedProcessing());
        m.put("categoryId", p.getCategoryId());
        String material = p.getMaterial() != null ? p.getMaterial() : "";
        String shape = "";
        // 2026-10-22：★注意本接口数据源是 lc_merchant_product（MerchantProduct），该表
        // 【没有 frame_color 列】，颜色只能来自 spec_json。当前 15 个门店商品里 11 个
        // spec_json 为空、仅 4 个填了 color —— 颜色缺失是数据未录入，不是代码漏取，
        // 因此这里【不能】写 p.getFrameColor()（MerchantProduct 无此方法，会编译失败）。
        // （lc_product 平台表才有 frame_color，但那是另一套数据：同 id 商品材质值都不同，
        //   如 id=1 平台"板材" vs 门店"钛金属"，严禁混用。）
        String color = "";
        String gender = "";
        String ageGroup = "";
        String prescription = "";
        String pd = "";
        String sports = "";
        String lensWidth = "";
        String lensHeight = "";
        String frameWidth = "";
        String bridgeWidth = "";
        String templeLength = "";
        String faceShapes = "";
        if (p.getSpecJson() != null && !p.getSpecJson().isEmpty()) {
            try {
                JsonNode spec = objectMapper.readTree(p.getSpecJson());
                // 2026-10-22 口径统一：material 列优先（后台"材质"输入框维护的权威值），
                // spec_json 仅作兜底 —— 与 PublicProductController.toProductMap() 保持一致。
                // （id=2 的 spec_json 里是旧值"钛合金"，会与筛选项"钛金属"对不上，故列优先。）
                if (material.isEmpty() && spec.has("material")) material = spec.get("material").asText();
                if (spec.has("shape")) shape = spec.get("shape").asText();
                if (spec.has("color")) color = spec.get("color").asText();
                if (spec.has("gender")) gender = spec.get("gender").asText();
                if (spec.has("age_group")) ageGroup = spec.get("age_group").asText();
                if (spec.has("ageGroup")) ageGroup = spec.get("ageGroup").asText();
                if (spec.has("prescription")) prescription = spec.get("prescription").asText();
                if (spec.has("pd")) pd = spec.get("pd").asText();
                if (spec.has("pupillary_distance")) pd = spec.get("pupillary_distance").asText();
                if (spec.has("sports")) sports = spec.get("sports").asText();
                if (spec.has("activity")) sports = spec.get("activity").asText();
                if (spec.has("lens_width")) lensWidth = spec.get("lens_width").asText();
                if (spec.has("lens_height")) lensHeight = spec.get("lens_height").asText();
                if (spec.has("frame_width")) frameWidth = spec.get("frame_width").asText();
                if (spec.has("bridge_width")) bridgeWidth = spec.get("bridge_width").asText();
                if (spec.has("temple_length")) templeLength = spec.get("temple_length").asText();
                if (spec.has("suitable_face_shapes")) faceShapes = spec.get("suitable_face_shapes").asText();
            } catch (Exception e) {
            }
        }
        m.put("material", material);
        m.put("shape", shape);
        m.put("color", color);
        m.put("gender", gender);
        m.put("age_group", ageGroup);
        m.put("prescription", prescription);
        m.put("pd", pd);
        m.put("sports", sports);
        m.put("lens_width", lensWidth);
        m.put("lens_height", lensHeight);
        m.put("frame_width", frameWidth);
        m.put("bridge_width", bridgeWidth);
        m.put("temple_length", templeLength);
        m.put("suitable_face_shapes", faceShapes);
        m.put("weight", p.getWeight());
        m.put("specJson", p.getSpecJson());
        m.put("lensRefractiveIndex", p.getLensRefractiveIndex());
        m.put("lensFunction", p.getLensFunction());
        m.put("degreeRange", p.getDegreeRange());
        return m;
    }
}