package com.lenscabin.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.MerchantProductRepository;
import org.springframework.http.ResponseEntity;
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
        list = list.stream().filter(PublicProductController::mallVisible).collect(java.util.stream.Collectors.toList());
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

    /** 2026-12-21：C 端商城只展示「通用 / 仅商城」，`shop_only`（仅店内）商品不上商城。 */
    private static boolean mallVisible(MerchantProduct p) {
        return !"shop_only".equals(p.getGoodsScope());
    }

    @GetMapping("/products/hot")
    public Map<String, Object> hotProducts() {
        List<MerchantProduct> list = productRepository.findByIsHotAndStatusOrderBySortOrderAsc(1, "ACTIVE");
        list = list.stream().filter(PublicProductController::mallVisible).collect(java.util.stream.Collectors.toList());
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
        list = list.stream().filter(PublicProductController::mallVisible).collect(java.util.stream.Collectors.toList());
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
        list = list.stream().filter(PublicProductController::mallVisible).collect(java.util.stream.Collectors.toList());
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
        // shape / material 取值优先级：
        //   1) lc_merchant_product.material 列（独立字段，后台"材质"输入框维护，最权威）
        //   2) spec_json 里的 material（后台按镜架规格录入，可能是旧值如"钛合金"）
        //   3) 按 product_category / type 兜底推断
        // 注意：旧逻辑对任何解析不到 shape 的商品一律回落 "圆形"，导致猫眼/飞行员全被当成圆形、
        //      材质恒为空（前端筛选项因此永远 0 结果）。
        String shape = "";
        String material = "";
        if (p.getSpecJson() != null && !p.getSpecJson().isEmpty()) {
            try {
                JsonNode spec = objectMapper.readTree(p.getSpecJson());
                if (spec.hasNonNull("shape")) shape = spec.get("shape").asText("");
                if (spec.hasNonNull("material")) material = spec.get("material").asText("");
            } catch (Exception e) {
                // spec 非法 JSON 时忽略，走下面的兜底
            }
        }
        // material 列优先于 spec_json（见上方优先级说明）
        if (p.getMaterial() != null && !p.getMaterial().isEmpty()) {
            material = p.getMaterial();
        }
        // spec 里的 "-" 是镜片的占位值，不当作形状
        if (shape == null || shape.isEmpty() || "-".equals(shape)) {
            String cat = p.getProductCategory() != null ? p.getProductCategory() : p.getType();
            if ("FRAME".equals(cat)) shape = "圆形";
            else if ("FINISHED".equals(cat)) shape = "方形";
            else shape = "-";   // 镜片/护理液等，没有镜框形状
        }
        // 按商品名兜底识别形状（线上 7 件商品没有 spec_json）
        // 注意：「半框」描述的是框型结构不是形状，不能当成方形；没有依据就保持上面的兜底值
        if (p.getName() != null) {
            String nm = p.getName();
            if (nm.contains("猫眼")) shape = "猫眼";
            else if (nm.contains("飞行员")) shape = "飞行员";
            else if (nm.contains("方形")) shape = "方形";
            else if (nm.contains("圆")) shape = "圆形";
        }
        m.put("shape", shape);
        m.put("material", material);
        m.put("category", p.getProductCategory() != null ? p.getProductCategory() : "");
        // 2026-12-21：v3 页面新增落地字段，随列表下发
        m.put("serviceTags", p.getServiceTags() != null ? p.getServiceTags() : "");
        m.put("virtualSales", p.getVirtualSales() != null ? p.getVirtualSales() : 0);
        m.put("isLimitBuy", p.getIsLimitBuy() != null && p.getIsLimitBuy());
        m.put("limitNum", p.getLimitNum());
        return m;
    }

    /**
     * 公开商品详情。列表页点开商品卡时调用。
     * 原先前端请求 /api/v1/public/products/{id}，后端从未实现 → Spring 当静态资源找不到，
     * 抛 NoResourceFoundException 被全局异常处理器包成 500，详情弹窗永远空白。
     */
    @GetMapping("/products/{id}")
    public ResponseEntity<Map<String, Object>> productDetail(@PathVariable Long id) {
        Map<String, Object> resp = new HashMap<>();
        Optional<MerchantProduct> opt = productRepository.findById(id);
        if (!opt.isPresent() || !"ACTIVE".equals(opt.get().getStatus())
                || "shop_only".equals(opt.get().getGoodsScope())) {
            resp.put("code", 404);
            resp.put("msg", "商品不存在或已下架");
            resp.put("success", false);
            return ResponseEntity.status(404).body(resp);
        }
        MerchantProduct p = opt.get();
        Map<String, Object> item = toProductMap(p);
        // 详情额外字段
        item.put("images", p.getImages() != null ? p.getImages() : "");
        item.put("stock", p.getStock());
        item.put("market_price", p.getMarketPrice() != null
                ? p.getMarketPrice().multiply(new BigDecimal("100")).longValue() : null);
        item.put("weight", p.getWeight());
        item.put("video", p.getVideo() != null ? p.getVideo() : "");
        item.put("spec_json", p.getSpecJson() != null ? p.getSpecJson() : "");
        // 2026-12-21：详情补充图文详情与履约信息（v3 页面落地字段）
        item.put("detailContent", p.getDetailContent() != null ? p.getDetailContent() : "");
        item.put("supportExpress", p.getSupportExpress() == null || p.getSupportExpress());
        item.put("supportPickup", p.getSupportPickup() == null || p.getSupportPickup());
        item.put("supportLocalDelivery", p.getSupportLocalDelivery() != null && p.getSupportLocalDelivery());
        item.put("expressType", p.getExpressType() != null ? p.getExpressType() : "fixed");
        item.put("fixedFreight", p.getFixedFreight());
        resp.put("data", item);
        resp.put("code", 0);
        resp.put("msg", "success");
        resp.put("success", true);
        return ResponseEntity.ok(resp);
    }
}