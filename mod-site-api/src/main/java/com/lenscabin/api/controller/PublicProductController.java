package com.lenscabin.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.MerchantProductRepository;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/v1/public")
public class PublicProductController {

    private final MerchantProductRepository productRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public PublicProductController(MerchantProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    @GetMapping("/products")
    public Map<String, Object> products(
            @RequestParam(required = false) String type) {
        List<MerchantProduct> list;
        if (type != null && !type.isEmpty()) {
            list = productRepository.findByFactoryIdAndTypeAndStatus(1L, type, "ACTIVE");
        } else {
            list = productRepository.findByStatus("ACTIVE");
        }
        List<Map<String, Object>> data = new ArrayList<>();
        for (MerchantProduct p : list) {
            data.add(toProductMap(p));
        }
        Map<String, Object> resp = new HashMap<>();
        resp.put("data", data);
        resp.put("code", 0);
        resp.put("msg", "success");
        return resp;
    }

    @GetMapping("/products/hot")
    public Map<String, Object> hotProducts() {
        List<MerchantProduct> list = productRepository.findByIsHotAndStatusOrderBySortOrderAsc(1, "ACTIVE");
        List<Map<String, Object>> data = new ArrayList<>();
        for (MerchantProduct p : list) {
            data.add(toProductMap(p));
        }
        Map<String, Object> resp = new HashMap<>();
        resp.put("data", data);
        resp.put("code", 0);
        resp.put("msg", "success");
        return resp;
    }

    @GetMapping("/products/new")
    public Map<String, Object> newProducts() {
        List<MerchantProduct> list = productRepository.findByIsNewAndStatusOrderBySortOrderAsc(1, "ACTIVE");
        List<Map<String, Object>> data = new ArrayList<>();
        for (MerchantProduct p : list) {
            data.add(toProductMap(p));
        }
        Map<String, Object> resp = new HashMap<>();
        resp.put("data", data);
        resp.put("code", 0);
        resp.put("msg", "success");
        return resp;
    }

    @GetMapping("/products/recommend")
    public Map<String, Object> recommendProducts() {
        List<MerchantProduct> list = productRepository.findByIsRecommendAndStatusOrderBySortOrderAsc(1, "ACTIVE");
        List<Map<String, Object>> data = new ArrayList<>();
        for (MerchantProduct p : list) {
            data.add(toProductMap(p));
        }
        Map<String, Object> resp = new HashMap<>();
        resp.put("data", data);
        resp.put("code", 0);
        resp.put("msg", "success");
        return resp;
    }

    private Map<String, Object> toProductMap(MerchantProduct p) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", p.getId());
        m.put("name", p.getName());
        m.put("image", p.getMainImage() != null ? p.getMainImage() : "");
        m.put("main_image", p.getMainImage() != null ? p.getMainImage() : "");
        long priceFen = 0;
        if (p.getRetailPrice() != null) {
            priceFen = p.getRetailPrice().multiply(new BigDecimal("100")).longValue();
        }
        m.put("price", priceFen);
        m.put("type", p.getType());
        m.put("brand", p.getBrand());
        m.put("description", p.getDescription() != null ? p.getDescription() : "");
        m.put("isHot", p.getIsHot() != null && p.getIsHot() == 1);
        m.put("isNew", p.getIsNew() != null && p.getIsNew() == 1);
        m.put("isRecommend", p.getIsRecommend() != null && p.getIsRecommend() == 1);
        // 从specJson解析shape
        String shape = "圆形";
        String material = "";
        if (p.getSpecJson() != null && !p.getSpecJson().isEmpty()) {
            try {
                JsonNode spec = objectMapper.readTree(p.getSpecJson());
                if (spec.has("shape")) shape = spec.get("shape").asText();
                if (spec.has("material")) material = spec.get("material").asText();
            } catch (Exception e) {
            }
        }
        // 根据商品类型推断形状
        if ("圆形".equals(shape) || shape.isEmpty()) {
            String t = p.getType();
            if ("SUNGLASSES".equals(t)) shape = "飞行员";
            else if ("KIDS".equals(t)) shape = "圆形";
            else if ("READING".equals(t)) shape = "方形";
            else shape = "圆形";
        }
        m.put("shape", shape);
        m.put("material", material);
        return m;
    }
}