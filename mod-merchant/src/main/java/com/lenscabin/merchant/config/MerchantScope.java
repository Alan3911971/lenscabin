package com.lenscabin.merchant.config;

import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.StoreRepository;

import java.util.ArrayList;
import java.util.List;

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
     * 门店层级分组（2026-12-16 新增，供门店列表页按层级展示）。
     *
     * <p><b>为什么要分组</b>：门店列表原先是一张平铺表格，一级店与二级店混在一起，
     * 只能靠类型标签辨认，看不出「谁发展了谁」——而「门店后台管理自己的二级店」
     * 正是这套层级要表达的核心信息。</p>
     *
     * <p><b>从属关系怎么定</b>：{@code lc_store} <b>没有</b> parent_store_id 列
     * （不加列、不改表结构，纯按既有字段推导），所以从属关系由
     * 「同商家内的母店 + 门店类型」共同决定：</p>
     * <ul>
     *   <li><b>一级店</b>：母店（{@code store_type=SELF} 且是同 {@code factory_id} 下最早创建的 SELF 门店）
     *       以及其它 SELF 门店 —— SELF 就是自营一级店；</li>
     *   <li><b>二级店</b>：{@code SUPPLY} / {@code AGENCY} —— 归到本商家母店之下；</li>
     *   <li><b>其他</b>：类型为空或未知（如历史「试镜仓体验店」store_type=NULL），
     *       没有明确层级归属，单列一组，<b>不能悄悄塞进二级店</b>。</li>
     * </ul>
     *
     * <p>判据与 {@link #isMasterStore} / {@link #storeTypeLabel} 同源，
     * 避免「谁能管谁」与「页面怎么显示」两套口径打架。</p>
     */
    public static final class StoreGroup {
        /** 分组标题，如「Demo 门店 · 旗舰店」；其他分组为「其他门店」 */
        public final String title;
        /** 该组的一级店（可能为空 —— 例如商家下没有母店时，只有二级店） */
        public final Store primary;
        /** 该组下挂的二级店 */
        public final List<Store> children;
        /** 分组类型标签：一级店 / 二级店 / 其他门店 */
        public final String kind;
        /** 该组的一级店是否是本商家的母店（最早创建的 SELF 门店） */
        public final boolean master;

        StoreGroup(String title, Store primary, List<Store> children, String kind, boolean master) {
            this.title = title;
            this.primary = primary;
            this.children = children;
            this.kind = kind;
            this.master = master;
        }
    }

    /** 二级店归属的分组标题 —— 没有母店时归到「其他门店」 */
    private static final String ORPHAN_GROUP_TITLE = "其他门店";

    /**
     * 把一批门店按层级分组（一级店在前，二级店挂在其下）。
     *
     * @param storeRepo  门店仓储（用于判定母店）
     * @param stores     待分组的门店（通常是本商家全部门店）
     * @return 分组列表，顺序：一级店组 → 其他门店组
     */
    public static List<StoreGroup> groupStores(StoreRepository storeRepo, List<Store> stores) {
        if (stores == null || stores.isEmpty()) return List.of();
        Long factoryId = stores.get(0).getFactoryId();
        Long masterId = masterStoreId(storeRepo, factoryId);

        List<StoreGroup> groups = new ArrayList<>();
        // 一级店组：母店 + 其它 SELF 门店，各自成组
        for (Store s : stores) {
            if (!"SELF".equalsIgnoreCase(s.getStoreType())) continue;
            List<Store> children = new ArrayList<>();
            // 母店挂全部二级店；非母店 SELF 暂不挂（历史「商家后台新增门店」建的店不是母店）
            if (masterId != null && masterId.equals(s.getId())) {
                for (Store c : stores) {
                    if (isSubStore(c)) children.add(c);
                }
            }
            groups.add(new StoreGroup(s.getStoreName(), s, children, "一级店",
                    masterId != null && masterId.equals(s.getId())));
        }

        // 其它门店组：类型为空/未知的店（如历史试镜仓），单列，不塞进二级店
        List<Store> others = new ArrayList<>();
        for (Store s : stores) {
            if ("SELF".equalsIgnoreCase(s.getStoreType())) continue;
            if (isSubStore(s)) continue;         // 二级店已挂到母店下
            others.add(s);
        }
        if (!others.isEmpty()) {
            groups.add(new StoreGroup(ORPHAN_GROUP_TITLE, null, others, "其他门店", false));
        }
        return groups;
    }

    /** 是否二级店（个人开的分店 / 代理店） */
    public static boolean isSubStore(Store store) {
        if (store == null || store.getStoreType() == null) return false;
        String t = store.getStoreType().toUpperCase();
        return "SUPPLY".equals(t) || "AGENCY".equals(t);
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
