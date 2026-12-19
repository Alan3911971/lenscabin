package com.lenscabin.api.controller;

import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Product;
import com.lenscabin.common.entity.Site;
import com.lenscabin.common.entity.StoreQuotaModel;
import com.lenscabin.common.entity.StoreQuotaTryon;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.SaasConfigRepository;
import com.lenscabin.common.repository.StoreQuotaModelRepository;
import com.lenscabin.common.repository.StoreQuotaTryonRepository;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.SiteProductService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class SiteApiController {

    private final SiteProductService productService;
    private final MerchantProductRepository productRepository;
    private final SaasConfigRepository saasConfigRepository;
    private final StoreQuotaTryonRepository quotaTryonRepository;
    private final StoreQuotaModelRepository quotaModelRepository;

    public SiteApiController(SiteProductService productService,
                             MerchantProductRepository productRepository,
                             SaasConfigRepository saasConfigRepository,
                             StoreQuotaTryonRepository quotaTryonRepository,
                             StoreQuotaModelRepository quotaModelRepository) {
        this.productService = productService;
        this.productRepository = productRepository;
        this.saasConfigRepository = saasConfigRepository;
        this.quotaTryonRepository = quotaTryonRepository;
        this.quotaModelRepository = quotaModelRepository;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> result = new HashMap<>();
        result.put("status", "UP");
        result.put("service", "lenscabin-api");
        result.put("timestamp", System.currentTimeMillis());
        return ResponseEntity.ok(result);
    }

    @GetMapping("/products")
    public ResponseEntity<Map<String, Object>> getProducts(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Long siteId = TenantFilter.getCurrentSiteId();
        if (categoryId != null) {
            return ResponseEntity.ok(productService.getSiteProductsByCategoryMap(siteId, categoryId, page, size));
        }
        return ResponseEntity.ok(productService.getSiteProductsMap(siteId, page, size));
    }

    @GetMapping("/products/{id}")
    public ResponseEntity<Product> getProduct(@PathVariable Long id) {
        Product product = productService.getProductById(id);
        return product != null ? ResponseEntity.ok(product) : ResponseEntity.notFound().build();
    }

    @GetMapping("/categories")
    public ResponseEntity<List<Map<String, Object>>> getCategories() {
        Long siteId = TenantFilter.getCurrentSiteId();
        return ResponseEntity.ok(productService.getRootCategoriesMap(siteId));
    }

    @GetMapping("/search")
    public ResponseEntity<Map<String, Object>> search(
            @RequestParam String keyword,
            @RequestParam(defaultValue = "0") int page) {
        Long siteId = TenantFilter.getCurrentSiteId();
        return ResponseEntity.ok(productService.searchProductsMap(siteId, keyword, page, 20));
    }

    @GetMapping("/bestsellers")
    public ResponseEntity<List<Map<String, Object>>> getBestSellers() {
        Long siteId = TenantFilter.getCurrentSiteId();
        return ResponseEntity.ok(productService.getBestSellersMap(siteId));
    }

    @GetMapping("/store/{storeId}/frames")
    public ResponseEntity<Map<String, Object>> getStoreFrames(@PathVariable Long storeId) {
        List<MerchantProduct> frames = productRepository.findByFactoryIdAndStatus(
                TenantFilter.getCurrentFactoryId() != null ? TenantFilter.getCurrentFactoryId() : 1L, "ACTIVE");
        // 只返回镜框类商品
        frames = frames.stream()
                .filter(p -> "FRAME".equalsIgnoreCase(p.getType())
                        || (p.getType() != null && p.getType().toLowerCase().contains("frame"))
                        || "镜框".equals(p.getProductCategory()))
                .collect(java.util.stream.Collectors.toList());
        Map<String, Object> result = new HashMap<>();
        result.put("frames", frames);
        return ResponseEntity.ok(result);
    }

    /**
     * 站点配置：返回当前 site 的元数据 + SaaS 系统级配置（微信 appid/支付开关/AI 试戴开关 等）
     * GET /api/v1/site-config
     */
    @GetMapping("/site-config")
    public ResponseEntity<Map<String, Object>> getSiteConfig() {
        Map<String, Object> r = new LinkedHashMap<>();
        Site site = TenantFilter.getCurrentSite();
        if (site != null) {
            r.put("id", site.getId());
            r.put("siteName", site.getSiteName());
            r.put("domain", site.getDomain());
            r.put("logo", site.getLogo());
            r.put("description", site.getDescription());
            r.put("template", site.getTemplate());
            r.put("storeId", site.getStoreId());
            r.put("factoryId", site.getFactoryId());
            r.put("status", site.getStatus());
        } else {
            r.put("id", 1L);
            r.put("siteName", "LensCabin");
            r.put("domain", "lenscabin.com");
        }
        // SaaS 配置
        Map<String, String> saas = new HashMap<>();
        for (String k : new String[]{"wechat_appid", "wechat_mini_appid", "wechat_mp_appid",
                                     "payment_enabled", "tryon_enabled", "ai_enabled",
                                     "site_announcement", "site_hotline"}) {
            saasConfigRepository.findByConfigKey(k)
                    .ifPresent(cfg -> saas.put(k, cfg.getConfigValue()));
        }
        r.put("saas", saas);
        return ResponseEntity.ok(r);
    }

    /**
     * 门店额度余额：当前 site 关联门店的试穿/模型 余额
     * GET /api/v1/quota/balance?siteId=1
     */
    @GetMapping("/quota/balance")
    public ResponseEntity<Map<String, Object>> getQuotaBalance(@RequestParam(required = false) Long siteId) {
        Map<String, Object> r = new LinkedHashMap<>();
        Long storeId;
        Site site = TenantFilter.getCurrentSite();
        if (site != null && site.getStoreId() != null && site.getStoreId() > 0) {
            storeId = site.getStoreId();
        } else if (siteId != null) {
            storeId = siteId;
        } else {
            storeId = 1L;
        }
        r.put("storeId", storeId);
        r.put("siteId", site != null ? site.getId() : (siteId != null ? siteId : 1L));

        StoreQuotaTryon tryon = quotaTryonRepository.findByStoreId(storeId).orElse(new StoreQuotaTryon());
        StoreQuotaModel model = quotaModelRepository.findByStoreId(storeId).orElse(new StoreQuotaModel());

        Map<String, Object> tryonMap = new LinkedHashMap<>();
        tryonMap.put("balance", tryon.getBalance() != null ? tryon.getBalance() : 0);
        tryonMap.put("totalRecharged", tryon.getTotalRecharged() != null ? tryon.getTotalRecharged() : 0);
        tryonMap.put("totalConsumed", tryon.getTotalConsumed() != null ? tryon.getTotalConsumed() : 0);
        r.put("tryon", tryonMap);

        Map<String, Object> modelMap = new LinkedHashMap<>();
        modelMap.put("balance", model.getBalance() != null ? model.getBalance() : 0L);
        modelMap.put("totalRecharged", model.getTotalRecharged() != null ? model.getTotalRecharged() : 0L);
        modelMap.put("totalConsumed", model.getTotalConsumed() != null ? model.getTotalConsumed() : 0L);
        r.put("model", modelMap);

        return ResponseEntity.ok(r);
    }
}
