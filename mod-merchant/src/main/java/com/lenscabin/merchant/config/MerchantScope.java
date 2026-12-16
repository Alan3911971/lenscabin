package com.lenscabin.merchant.config;

import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.StoreRepository;

/**
 * 商家后台的数据可见范围判定（门店维度）。
 *
 * <p>2026-12-02 立：一级店 / 二级分店的权限分两层——
 * <ul>
 *   <li>厂商管理员（FACTORY_ADMIN）：本工厂下所有门店；</li>
 *   <li>母店（store_type=SELF，如 865 Demo门店-旗舰店）：本工厂下所有门店，
 *       包括个人开的二级分店（866 这类 SUPPLY/AGENCY），可以进二级店后台、管二级店员工与店主账号；</li>
 *   <li>二级分店自己：只有自己这一家。</li>
 * </ul>
 *
 * <p>判据一律看门店类型，不写死门店编号，避免以后加店要改代码。
 */
public final class MerchantScope {

    private MerchantScope() {}

    /** 当前登录账号能否管理 targetStoreId 这家店。 */
    public static boolean canManageStore(StoreRepository storeRepo, Long targetStoreId) {
        if (targetStoreId == null) return false;

        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Long myStoreId = MerchantSessionUtils.currentStoreId();
        String role = MerchantSessionUtils.currentRole();

        Store target = storeRepo.findById(targetStoreId).orElse(null);
        if (target == null) return false;

        // 厂商管理员：本工厂内所有门店
        if ("FACTORY_ADMIN".equals(role)) {
            return factoryId != null && factoryId.equals(target.getFactoryId());
        }

        if (myStoreId == null) return false;
        if (myStoreId.equals(targetStoreId)) return true;

        Store mine = storeRepo.findById(myStoreId).orElse(null);
        if (mine == null) return false;
        boolean sameFactory = mine.getFactoryId() != null && mine.getFactoryId().equals(target.getFactoryId());
        return isMasterStore(storeRepo, mine) && sameFactory;
    }

    /**
     * 是否「母店」（一级店）。
     *
     * <p>不能只看 store_type=SELF：商家后台「新增门店」入口建的店历史上就是 SELF，
     * 一旦被误设成 SELF，那家店就会拿到全商家的视野。所以再加一条硬约束——
     * 同一商家下**最早创建的那家 SELF 门店**才算母店，其余 SELF 一律按普通门店处理。
     * 865 是 2026 年前建的主店，天然满足；以后误建的 SELF 不会顶替它。
     */
    public static boolean isMasterStore(StoreRepository storeRepo, Store store) {
        if (store == null || !"SELF".equalsIgnoreCase(store.getStoreType())) return false;
        if (store.getFactoryId() == null) return false;
        Long masterId = masterStoreId(storeRepo, store.getFactoryId());
        return masterId != null && masterId.equals(store.getId());
    }

    /**
     * 门店类型的中文名（唯一映射口径）。
     *
     * <p>2026-12-16：原先 {@code MerchantStoreRankingController} 与
     * {@code MerchantStoreShareController} 各写了一份一模一样的 typeLabel，
     * 门店列表页又直接显示 SELF/SUPPLY 原文。这里收敛到本类，三处共用，
     * 避免以后加一种门店类型要改三个地方。</p>
     */
    public static String storeTypeLabel(Store store) {
        String t = store == null || store.getStoreType() == null ? "" : store.getStoreType().toUpperCase();
        switch (t) {
            case "SELF": return "自营";
            case "SUPPLY": return "二级店";
            case "AGENCY": return "代理店";
            default: return "其他";
        }
    }

    /**
     * 本商家的母店 id（最早创建的 SELF 门店），没有则 null。
     *
     * <p>2026-12-02：会员归属总店。二级店不建自己的会员池，查会员时一律回落到母店档案。
     */
    public static Long masterStoreId(StoreRepository storeRepo, Long factoryId) {
        if (factoryId == null) return null;
        return storeRepo.findByFactoryId(factoryId).stream()
                .filter(s -> "SELF".equalsIgnoreCase(s.getStoreType()))
                .map(Store::getId)
                .min(Long::compare)
                .orElse(null);
    }
}
