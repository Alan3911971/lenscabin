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
            data.add(m);
        }
        Map<String, Object> resp = new HashMap<>();
        resp.put("data", data);
        resp.put("code", 0);
        resp.put("msg", "success");
        return resp;
    }
}