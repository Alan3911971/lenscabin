package com.lenscabin.merchant.config;

import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.StoreRepository;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 门店范围与门店名映射的公用工具（LC-INV-MENU-1226）。
 *
 * <p>2026-12-26：商家管理员（FACTORY_ADMIN）登录时 session.storeId 的初值是 factoryId，
 * 进销存页面用它取数会被当成「某一家门店」，但顶部却显示「全部门店」。这里把
 * 「范围判定」与「门店名映射」抽出来，四个进销存页面共用，避免各写一遍。</p>
 */
@Component
public class MerchantStoreScope {

    private final StoreRepository storeRepo;

    public MerchantStoreScope(StoreRepository storeRepo) {
        this.storeRepo = storeRepo;
    }

    /** 当前是否为「全部门店」视角 */
    public boolean viewAll() {
        return MerchantSessionUtils.viewAllStores();
    }

    /**
     * 按单据里的 storeId 集合批量取门店名。
     * 查不到时回退为「门店 #id」，不让名称缺失影响列表渲染。
     */
    public Map<Long, String> namesOf(Collection<Long> storeIds) {
        Map<Long, String> map = new LinkedHashMap<>();
        if (storeIds == null) return map;
        for (Long sid : storeIds) {
            if (sid == null || map.containsKey(sid)) continue;
            map.put(sid, nameOf(sid));
        }
        return map;
    }

    public String nameOf(Long storeId) {
        if (storeId == null) return "未归属门店";
        try {
            return storeRepo.findById(storeId).map(Store::getStoreName).orElse("门店 #" + storeId);
        } catch (Exception e) {
            return "门店 #" + storeId;
        }
    }
}
