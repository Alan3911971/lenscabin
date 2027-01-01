package com.lenscabin.merchant.service;

import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.StoreRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 店员端「商品上架/下架」执行体（2026-11-18 新建）。
 *
 * <p><b>「商城」指平台商城</b>（消费者小程序/官网能看到的那批），落点是
 * {@code lc_merchant_product.status}：上架 = {@code INACTIVE → ACTIVE}，下架反之。
 *
 * <p><b>为什么只写这一个字段</b>（2026-11-18 架构师实证）：
 * <ul>
 *   <li>{@code lc_store_online_shop.product_ids} —— 消费端<b>零读取</b>（只有 admin 自己 CRUD），写它等于没写；</li>
 *   <li>{@code MerchantProduct.goodsScope} —— 消费端<b>零过滤</b>，改它对消费者可见性毫无影响；</li>
 *   <li>{@code lc_store_product.shelfStatus} —— 全仓零读取且表为空。</li>
 * </ul>
 * 所以「让顾客看到」这件事只有 status 一个开关。本类<b>只写 status</b>，
 * goodsScope / product_ids / 任何其它字段一律不碰。
 *
 * <p><b>状态值纪律</b>：只写 {@code ACTIVE} / {@code INACTIVE}。
 * 消费者端四个查询全部硬编码 {@code status="ACTIVE"}，
 * 所以 {@code ON_SALE} / {@code OFF_SALE} 写进去反而<b>让消费者看不见</b>。
 * 本类不写这两个值，也不归一任何存量脏值（历史脏数据归一是另一个专项，须用户书面批准）。
 *
 * <p><b>爆炸半径</b>：商城商品是<b>厂家级</b>可见的 —— 一个商家名下全部门店的顾客都能看到。
 * 这与 PC 现状一致（PC 店长 session 带 factoryId，今天就能上下架厂家商品），
 * 确认文案必须写明这一点，见 {@link #shelf} 返回的 {@code scopeNotice}。
 *
 * <p><b>校验顺序固定、先全量校验再统一赋值</b>：任何一步不过，一个字段都不写。
 */
@Service
public class StoreShelfService {

    private static final Logger log = LoggerFactory.getLogger(StoreShelfService.class);

    /** 商城可见 = 在架。消费端只认这一个值。 */
    public static final String STATUS_ACTIVE = "ACTIVE";
    /** 商城不可见 = 已下架。 */
    public static final String STATUS_INACTIVE = "INACTIVE";

    private final MerchantProductRepository productRepo;
    private final StoreRepository storeRepo;

    @Autowired
    public StoreShelfService(MerchantProductRepository productRepo, StoreRepository storeRepo) {
        this.productRepo = productRepo;
        this.storeRepo = storeRepo;
    }

    /**
     * 上架/下架一个商品。
     *
     * @param productId        商品 ID
     * @param targetStatus     目标状态，只允许 {@code ACTIVE} / {@code INACTIVE}
     * @param storeId          操作门店（来自 token，不接受前端传参）
     * @param expectedFromStatus 期望的当前状态；不匹配则拒绝（乐观并发，防「看到的是旧状态」）
     * @return 结果 Map；失败时带 {@code success=false} 与人话 {@code message}
     */
    @Transactional
    public Map<String, Object> shelf(Long productId, String targetStatus, Long storeId,
                                      String expectedFromStatus) {
        // ① 商品存在？
        if (productId == null) {
            return fail("商品不存在");
        }
        MerchantProduct p = productRepo.findById(productId).orElse(null);
        if (p == null) {
            return fail("商品不存在");
        }

        // ② 归属校验：商品 factoryId 必须等于本店 factoryId
        Long factoryId = factoryIdOf(storeId);
        if (factoryId == null) {
            return fail("登录态缺失门店");
        }
        if (p.getFactoryId() == null || !p.getFactoryId().equals(factoryId)) {
            return fail("无权操作其它商家的商品");
        }
        // 跨门店越权：商家库同步商品（sourceStoreId=null）全店可操作，
        // 门店自建商品只允许归属门店上架/下架（2027-01-01，LC-APP-GOODS-STORE-SCOPE-0101）
        if (p.getSourceStoreId() != null && !p.getSourceStoreId().equals(storeId)) {
            return fail("无权操作其它门店新建的商品");
        }

        // ③ 目标状态合法？
        String target = targetStatus == null ? "" : targetStatus.trim().toUpperCase();
        if (!STATUS_ACTIVE.equals(target) && !STATUS_INACTIVE.equals(target)) {
            return fail("不支持的状态值");
        }

        // ③' 待补全商品禁止上架（2026-12-30，LC-PROD-KIND-1230）。
        // 自定义商品由 AI 开单自动建档，只有单据上的名称与单价，规格/品牌/成本/图片全未知。
        // 放上商城等于把半成品卖给顾客。补全入口只在 App 端，补全后 infoIncomplete=false 才放行。
        if (STATUS_ACTIVE.equals(target) && Boolean.TRUE.equals(p.getInfoIncomplete())) {
            return fail("该商品信息待补全，不能上架商城。请先补全商品信息后再上架。");
        }

        // ④ 乐观并发：期望的当前状态必须与库里一致
        String current = p.getStatus() == null ? "" : p.getStatus().trim().toUpperCase();
        if (expectedFromStatus != null && !expectedFromStatus.trim().isEmpty()) {
            String expect = expectedFromStatus.trim().toUpperCase();
            if (!expect.equals(current)) {
                return fail("商品状态已变化，请重新让 Agent 生成一次");
            }
        }
        // 已经是目标状态：幂等，不重复写、不重复记日志
        if (target.equals(current)) {
            Map<String, Object> ok = new LinkedHashMap<>();
            ok.put("success", true);
            ok.put("productId", p.getId());
            ok.put("name", p.getName());
            ok.put("status", current);
            ok.put("message", STATUS_ACTIVE.equals(current)
                    ? "已在架，无需重复上架" : "已下架，无需重复下架");
            return ok;
        }

        // ⑤ 只写一个字段
        p.setStatus(target);
        productRepo.save(p);

        // ⑥ 审计日志：谁、哪店、哪个商品、从什么状态到什么状态
        log.info("[App 商品上架] operator={} storeId={} factoryId={} productId={} {} -> {}",
                currentStaffName(), storeId, factoryId, p.getId(), current, target);

        Map<String, Object> ok = new LinkedHashMap<>();
        ok.put("success", true);
        ok.put("productId", p.getId());
        ok.put("name", p.getName());
        ok.put("status", target);
        ok.put("fromStatus", current);
        ok.put("scopeNotice", scopeNotice(factoryId));
        ok.put("message", STATUS_ACTIVE.equals(target)
                ? "已上架，顾客端立即可见" : "已下架，顾客端不再展示");
        return ok;
    }

    /** 本店所属商家；取不到返回 null（绝不回落默认商家） */
    public Long factoryIdOf(Long storeId) {
        if (storeId == null) return null;
        Store s = storeRepo.findById(storeId).orElse(null);
        return s == null ? null : s.getFactoryId();
    }

    /**
     * 爆炸半径文案：商城是厂家级可见，写清楚「本厂家下全部门店的顾客都能看到」。
     * 门店数按 factoryId 数，数不出就写全称，不编数字。
     */
    public String scopeNotice(Long factoryId) {
        if (factoryId == null) return "本商品属于本商家，商城消费者可见。";
        int storeCount = 0;
        try {
            storeCount = storeRepo.findByFactoryId(factoryId).size();
        } catch (Exception e) {
            log.warn("[App 商品上架] 统计门店数失败 factoryId={}", factoryId, e);
        }
        if (storeCount > 0) {
            return "注意：商城是本厂家统一可见，本次上架后本厂家下 " + storeCount
                    + " 家门店的顾客都能看到。";
        }
        return "注意：商城是本厂家统一可见，本次上架后本厂家下全部门店的顾客都能看到。";
    }

    private String currentStaffName() {
        String n = MerchantAppContext.currentRealName();
        return n == null || n.isEmpty() ? "店员" : n;
    }

    private Map<String, Object> fail(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("message", message);
        return r;
    }
}
