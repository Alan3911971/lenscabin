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
        // 2026-10-22：颜色加 DB 字段兜底。原逻辑 color 只从 specJson 取，但约 2/3 商品
        // 的 specJson 没填 color（DB frame_color 却有值：黑/银/粉白/金），导致 PC 站商品卡
        // 颜色空白、而小程序有颜色。改为 DB frame_color 兜底 + specJson 优先覆盖，
        // 与上方 material 的处理方式对齐。
        String color = p.getFrameColor() != null ? p.getFrameColor() : "";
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
                if (spec.has("material")) material = spec.get("material").asText();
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