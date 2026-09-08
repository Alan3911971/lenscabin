package com.lenscabin.saas.service;

import com.lenscabin.common.entity.StoreContent;
import com.lenscabin.common.entity.StoreDecoration;
import com.lenscabin.common.entity.StorePromotion;
import com.lenscabin.common.repository.StoreContentRepository;
import com.lenscabin.common.repository.StoreDecorationRepository;
import com.lenscabin.common.repository.StorePromotionRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Store frontend data service — provides decoration, content, and promotion
 * data for the consumer-facing site (mod-site-frontend).
 */
@Service
public class StoreFrontService {

    private final StoreDecorationRepository decorationRepo;
    private final StoreContentRepository contentRepo;
    private final StorePromotionRepository promotionRepo;

    public StoreFrontService(StoreDecorationRepository decorationRepo,
                             StoreContentRepository contentRepo,
                             StorePromotionRepository promotionRepo) {
        this.decorationRepo = decorationRepo;
        this.contentRepo = contentRepo;
        this.promotionRepo = promotionRepo;
    }

    /** Get the published decoration for a store, or null */
    public StoreDecoration getPublishedDecoration(Long storeId) {
        if (storeId == null) return null;
        var list = decorationRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "PUBLISHED");
        return list.isEmpty() ? null : list.get(0);
    }

    /** Get published content for a store */
    public List<StoreContent> getPublishedContent(Long storeId) {
        if (storeId == null) return List.of();
        return contentRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "PUBLISHED");
    }

    /** Get active promotions for a store (ACTIVE status + within time window) */
    public List<StorePromotion> getActivePromotions(Long storeId) {
        if (storeId == null) return List.of();
        var now = LocalDateTime.now();
        var all = promotionRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "ACTIVE");
        return all.stream()
                .filter(p -> p.getStartTime() == null || !p.getStartTime().isAfter(now))
                .filter(p -> p.getEndTime() == null || !p.getEndTime().isBefore(now))
                .toList();
    }

    /** Get a single content by ID */
    public StoreContent getContentById(Long id) {
        if (id == null) return null;
        return contentRepo.findById(id).orElse(null);
    }
}
