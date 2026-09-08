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
            @RequestParam(required = false) String type) {
        PageRequest pageable = PageRequest.of(page - 1, limit, Sort.by(Sort.Direction.DESC, "id"));
        Page<MerchantProduct> result;
        if (type != null && !type.isEmpty()) {
            result = productRepository.findByTypeAndStatus(type, "ACTIVE", pageable);
        } else {
            result = productRepository.findByStatus("ACTIVE", pageable);
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (MerchantProduct p : result.getContent()) {
            items.add(toGlassesMap(p));
        }
        Map<String, Object> resp = new HashMap<>();
        resp.put("items", items);
        resp.put("total", result.getTotalElements());
        resp.put("page", page);
        resp.put("limit", limit);
        resp.put("totalPages", result.getTotalPages());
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
        String material = "";
        String shape = "";
        String color = "";
        if (p.getSpecJson() != null && !p.getSpecJson().isEmpty()) {
            try {
                JsonNode spec = objectMapper.readTree(p.getSpecJson());
                if (spec.has("material")) material = spec.get("material").asText();
                if (spec.has("shape")) shape = spec.get("shape").asText();
                if (spec.has("color")) color = spec.get("color").asText();
            } catch (Exception e) {
            }
        }
        m.put("material", material);
        m.put("shape", shape);
        m.put("color", color);
        m.put("specJson", p.getSpecJson());
        m.put("lensRefractiveIndex", p.getLensRefractiveIndex());
        m.put("lensFunction", p.getLensFunction());
        m.put("degreeRange", p.getDegreeRange());
        return m;
    }
}