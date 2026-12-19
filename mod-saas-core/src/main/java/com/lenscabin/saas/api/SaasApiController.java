package com.lenscabin.saas.api;

import com.lenscabin.common.entity.AiCallLog;
import com.lenscabin.common.entity.Product;
import com.lenscabin.common.entity.Site;
import com.lenscabin.common.entity.SiteBalance;
import com.lenscabin.common.repository.AiCallLogRepository;
import com.lenscabin.common.repository.SiteBalanceRepository;
import com.lenscabin.common.repository.SiteRepository;
import com.lenscabin.saas.dto.SiteBalanceDTO;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.AiModelService;
import com.lenscabin.saas.service.BalanceService;
import com.lenscabin.saas.service.SiteProductService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/v1/saas")
public class SaasApiController {

    private final AiModelService aiModelService;
    private final BalanceService balanceService;
    private final SiteProductService productService;
    private final SiteBalanceRepository balanceRepository;
    private final SiteRepository siteRepository;
    private final AiCallLogRepository aiCallLogRepository;

    public SaasApiController(AiModelService aiModelService,
                             BalanceService balanceService,
                             SiteProductService productService,
                             SiteBalanceRepository balanceRepository,
                             SiteRepository siteRepository,
                             AiCallLogRepository aiCallLogRepository) {
        this.aiModelService = aiModelService;
        this.balanceService = balanceService;
        this.productService = productService;
        this.balanceRepository = balanceRepository;
        this.siteRepository = siteRepository;
        this.aiCallLogRepository = aiCallLogRepository;
    }

    /**
     * AI 试戴接口 - 上传照片 + 产品ID
     */
    @PostMapping("/tryon")
    public ResponseEntity<Map<String, Object>> tryon(
            @RequestParam Long productId,
            @RequestParam("photo") MultipartFile photo,
            @RequestParam(required = false) String model) {

        Long siteId = TenantFilter.getCurrentSiteId();
        Product product = productService.getProductById(productId);
        if (product == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "产品不存在"));
        }

        String productImage = product.getMainImage() != null ? product.getMainImage() : "";
        String photoBase64 = "";
        try {
            if (photo != null && !photo.isEmpty()) {
                photoBase64 = Base64.getEncoder().encodeToString(photo.getBytes());
            }
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "照片上传失败"));
        }

        Map<String, Object> result = aiModelService.tryOn(siteId, productId, productImage,
                photoBase64, model != null ? model : "default-tryon");
        return ResponseEntity.ok(result);
    }

    /**
     * 获取当前站点余额
     */
    @GetMapping("/balance")
    public ResponseEntity<Map<String, Object>> getBalance() {
        Long siteId = TenantFilter.getCurrentSiteId();
        Site site = TenantFilter.getCurrentSite();
        BigDecimal balance = balanceService.getBalance(siteId);

        return ResponseEntity.ok(Map.of(
            "siteId", siteId,
            "siteName", site.getSiteName(),
            "balance", balance,
            "tryonCost", AiModelService.getTryonCost(),
            "recommendCost", AiModelService.getRecommendCost()
        ));
    }

    /**
     * 充值（管理用，需要管理员权限）
     */
    @PostMapping("/balance/recharge")
    public ResponseEntity<Map<String, Object>> recharge(
            @RequestParam Long siteId,
            @RequestParam BigDecimal amount) {

        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "充值金额必须大于0"));
        }
        balanceService.recharge(siteId, amount);
        return ResponseEntity.ok(Map.of("success", true, "message", "充值成功", "amount", amount));
    }

    /**
     * AI 调用日志
     */
    @GetMapping("/call-logs")
    public ResponseEntity<Map<String, Object>> getCallLogs(
            @RequestParam(defaultValue = "20") int limit) {
        Long siteId = TenantFilter.getCurrentSiteId();
        List<AiCallLog> logs = aiCallLogRepository.findBySiteIdOrderByCreatedAtDesc(siteId);
        if (logs.size() > limit) logs = logs.subList(0, limit);

        List<Map<String, Object>> logList = new ArrayList<>();
        for (AiCallLog log : logs) {
            logList.add(Map.of(
                "id", log.getId(),
                "type", log.getCallType(),
                "model", log.getModelName(),
                "cost", log.getCost(),
                "status", log.getStatus(),
                "time", log.getCreatedAt() != null ? log.getCreatedAt().toString() : ""
            ));
        }

        return ResponseEntity.ok(Map.of(
            "success", true,
            "logs", logList,
            "total", logs.size()
        ));
    }

    /**
     * 所有站点余额概览（管理员用）
     */
    @GetMapping("/admin/balances")
    public ResponseEntity<List<SiteBalanceDTO>> getAllBalances() {
        List<Site> sites = siteRepository.findAll();
        List<SiteBalanceDTO> result = new ArrayList<>();

        for (Site site : sites) {
            SiteBalance balance = balanceRepository.findBySiteId(site.getId()).orElse(null);
            result.add(new SiteBalanceDTO(
                site.getId(), site.getSiteName(),
                balance != null ? balance.getBalance() : BigDecimal.ZERO,
                balance != null ? balance.getTotalRecharged() : BigDecimal.ZERO,
                balance != null ? balance.getTotalConsumed() : BigDecimal.ZERO,
                balance != null ? balance.getUpdatedAt() : null
            ));
        }
        return ResponseEntity.ok(result);
    }
}
