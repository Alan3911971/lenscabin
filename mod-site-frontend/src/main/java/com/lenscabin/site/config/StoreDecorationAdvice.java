package com.lenscabin.site.config;

import com.lenscabin.common.entity.StoreDecoration;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.StoreFrontService;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Injects store decoration data into all site-frontend views,
 * so the consumer-facing site reflects the store's decoration settings.
 */
@ControllerAdvice
public class StoreDecorationAdvice {

    private final StoreFrontService storeFrontService;

    public StoreDecorationAdvice(StoreFrontService storeFrontService) {
        this.storeFrontService = storeFrontService;
    }

    @ModelAttribute("storeDecoration")
    public StoreDecoration storeDecoration() {
        Long storeId = TenantFilter.getCurrentStoreId();
        if (storeId == null) return null;
        return storeFrontService.getPublishedDecoration(storeId);
    }
}
