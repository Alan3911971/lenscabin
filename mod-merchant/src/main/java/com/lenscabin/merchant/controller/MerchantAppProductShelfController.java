package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.merchant.service.StoreShelfService;
import com.lenscabin.merchant.support.AppErrorText;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App — 商品上架/下架到商城（2026-11-18 新建）。
 *
 * <p><b>与既有 {@code GET /merchant/api/app/products} 的关系</b>：
 * 那个端点被 <b>6 个屏</b>共用（商品屏 / 开单选品 / 扫码建单 / 进销存两个屏 / 商城选品），
 * 它内部是 {@code findByStatus("ACTIVE")}，只给在架商品 —— 这是营收关键路径，
 * 混入已下架商品会让店员给已下架商品开单。
 * <b>本控制器不动它一行</b>；已下架商品只从下面的 {@code /shelf-list} 走。
 *
 * <p><b>鉴权</b>：类级 {@code @RequireAppRole(OPERATOR)}（店长 + 店员，导购除外），
 * 与 App 既有 quick-create 建档同档。路径挂在 {@code /merchant/api/app/**} 下，
 * 由 {@code MerchantAppAuthInterceptor} 统一做 token 鉴权。
 *
 * <p><b>门店隔离</b>：storeId 只从 {@link MerchantAppContext} 取（App 是单店视角，
 * 不接受前端传参）；取不到直接失败，绝不回落默认门店。
 * 商品归属另有一道校验：商品 factoryId 必须等于本店 factoryId（跨商家越权）。
 *
 * <p><b>计费</b>：本类<b>不注入 ModelRouterService</b> —— 执行一个上架动作不扣模型额度。
 */
@RestController
@RequestMapping("/merchant/api/app/products")
@RequireAppRole(RequireAppRole.Level.OPERATOR)
public class MerchantAppProductShelfController {

    private final StoreShelfService shelfService;
    private final MerchantProductRepository productRepo;

    @Autowired
    public MerchantAppProductShelfController(StoreShelfService shelfService,
                                             MerchantProductRepository productRepo) {
        this.shelfService = shelfService;
        this.productRepo = productRepo;
    }

    /**
     * 上架/下架：POST /merchant/api/app/products/shelf
     *
     * <p>请求 {@code {productId, action:"ON"|"OFF"}}；ON 写 ACTIVE，OFF 写 INACTIVE。
     */
    @PostMapping("/shelf")
    public Map<String, Object> shelf(@RequestBody Map<String, Object> body) {
        try {
            Map<String, Object> b = body == null ? new LinkedHashMap<>() : body;
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                return fail("登录态缺失门店");
            }
            Long productId = null;
            Object pid = b.get("productId");
            if (pid != null) {
                try {
                    productId = Long.valueOf(String.valueOf(pid).trim());
                } catch (NumberFormatException e) {
                    return fail("商品不存在");
                }
            }
            String action = b.get("action") == null ? "" : String.valueOf(b.get("action")).trim();
            String target;
            if ("ON".equalsIgnoreCase(action)) {
                target = StoreShelfService.STATUS_ACTIVE;
            } else if ("OFF".equalsIgnoreCase(action)) {
                target = StoreShelfService.STATUS_INACTIVE;
            } else {
                return fail("不支持的状态值");
            }
            // 不接前端传的 expectedFromStatus：App 端是「此刻看到的状态就是当下」，
            // 乐观并发由 Agent 侧（shelf_goods 登记时读到的状态）承担。
            return shelfService.shelf(productId, target, storeId, null);
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "商品上架", "上架失败，请稍后重试"));
        }
    }

    /**
     * 在架 + 已下架商品清单：GET /merchant/api/app/products/shelf-list
     *
     * <p>{@code shelfLabel} 只有两种说法：ACTIVE→「在架」，其余一律「已下架」，
     * 不暴露第三种状态说法（库里存在历史脏值，不能让店员看到没定义过的词）。
     */
    @GetMapping("/shelf-list")
    public Map<String, Object> shelfList(@RequestParam(required = false) String keyword,
                                         @RequestParam(defaultValue = "200") int size) {
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                return fail("登录态缺失门店");
            }
            Long factoryId = shelfService.factoryIdOf(storeId);
            if (factoryId == null) {
                return fail("登录态缺失门店");
            }
            String kw = keyword == null ? "" : keyword.trim().toLowerCase();
            int limit = Math.min(Math.max(size, 1), 500);

            // 2027-01-01 门店隔离：商家商品库同步（source_store_id IS NULL）+ 本店新建，
            // 不含其它门店新建的商品（LC-APP-GOODS-STORE-SCOPE-0101）
            List<MerchantProduct> all = productRepo.findByFactoryVisibleToStore(factoryId, storeId);
            List<Map<String, Object>> list = new ArrayList<>();
            for (MerchantProduct p : all) {
                if (list.size() >= limit) break;
                if (!kw.isEmpty()) {
                    String hay = (p.getName() == null ? "" : p.getName())
                            + " " + (p.getBrand() == null ? "" : p.getBrand())
                            + " " + (p.getProductCode() == null ? "" : p.getProductCode())
                            + " " + (p.getProductNo() == null ? "" : p.getProductNo());
                    if (!hay.toLowerCase().contains(kw)) continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", p.getId());
                m.put("name", p.getName());
                m.put("brand", p.getBrand());
                m.put("retailPrice", p.getRetailPrice());
                m.put("stock", p.getStock());
                m.put("categoryId", p.getCategoryId());
                m.put("goodsScope", p.getGoodsScope());
                m.put("factoryId", p.getFactoryId());
                m.put("status", p.getStatus());
                m.put("shelfLabel", isActive(p.getStatus()) ? "在架" : "已下架");
                /* 以下 5 个是商品屏原本就展示的字段（列表副标题 + 详情卡），
                   不补的话换端点会把条码/货号/分类/折扣/加工这些信息从屏上抹掉。
                   与既有 /products 的字段口径保持一致。 */
                m.put("productCategory", p.getProductCategory());
                m.put("barcode", p.getBarcode());
                m.put("productNo", p.getProductNo());
                m.put("notDiscountable", p.getNotDiscountable());
                m.put("needProcessing",
                        p.getNeedProcessing() == null ? null : p.getNeedProcessing());
                list.add(m);
            }

            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("list", list);
            r.put("total", list.size());
            r.put("scopeNotice", shelfService.scopeNotice(factoryId));
            return r;
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "商品上架", "商品列表读取失败，请稍后重试"));
        }
    }

    private static boolean isActive(String status) {
        return status != null && StoreShelfService.STATUS_ACTIVE.equalsIgnoreCase(status.trim());
    }

    /* ======================================================================
     * 2026-12-30 待补全商品（LC-PROD-KIND-1230）
     * 用户口径：自定义商品开单完成后要求补全信息，正式进商品列表库；
     *          补全入口只做 App 端（用户 2026-12-30 明确「app要做，商家后台不做」）。
     * ====================================================================== */

    /**
     * 本店待补全商品清单：GET /merchant/api/app/products/incomplete
     *
     * <p>来源是 AI 开单时自动建档的自定义商品（{@code info_incomplete=1}）。
     * 这些商品只有单据上的名称与单价，规格/品牌/成本/图片全未知，
     * 在补全前<b>禁止上架商城</b>。</p>
     */
    @GetMapping("/incomplete")
    public Map<String, Object> incomplete() {
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) return fail("登录态缺失门店");
            Long factoryId = shelfService.factoryIdOf(storeId);
            if (factoryId == null) return fail("登录态缺失门店");

            List<Map<String, Object>> list = new ArrayList<>();
            for (MerchantProduct p : productRepo.findByFactoryVisibleToStore(factoryId, storeId)) {
                if (!Boolean.TRUE.equals(p.getInfoIncomplete())) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", p.getId());
                m.put("name", p.getName());
                m.put("type", p.getType());
                m.put("retailPrice", p.getRetailPrice());
                m.put("brand", p.getBrand());
                m.put("productCode", p.getProductCode());
                m.put("material", p.getMaterial());
                m.put("lensRefractiveIndex", p.getLensRefractiveIndex());
                m.put("mainImage", p.getMainImage());
                m.put("sourceOrderNo", p.getSourceOrderNo());
                m.put("createdAt", p.getCreatedAt() == null ? null : p.getCreatedAt().toString());
                list.add(m);
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("list", list);
            r.put("total", list.size());
            return r;
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "待补全商品", "待补全商品读取失败，请稍后重试"));
        }
    }

    /**
     * 补全商品信息：POST /merchant/api/app/products/complete
     *
     * <p>请求 {@code {productId, name?, brand?, productCode?, retailPrice?, material?,
     * lensRefractiveIndex?, mainImage?}}。补全后 {@code info_incomplete=0}，才允许上架商城。</p>
     *
     * <p><b>不自动上架</b>：补全只是把信息补齐，是否上架仍由店员单独点「上架」决定。
     * 补全即自动上架会把没核对过的商品直接推给顾客。</p>
     */
    @PostMapping("/complete")
    public Map<String, Object> complete(@RequestBody Map<String, Object> body) {
        try {
            Map<String, Object> b = body == null ? new LinkedHashMap<>() : body;
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) return fail("登录态缺失门店");
            Long factoryId = shelfService.factoryIdOf(storeId);
            if (factoryId == null) return fail("登录态缺失门店");

            Long productId;
            try {
                productId = Long.valueOf(String.valueOf(b.get("productId")).trim());
            } catch (Exception e) {
                return fail("商品不存在");
            }
            MerchantProduct p = productRepo.findById(productId).orElse(null);
            if (p == null) return fail("商品不存在");
            // 跨商家越权：商品必须属于本店所属商家
            if (p.getFactoryId() == null || !p.getFactoryId().equals(factoryId)) {
                return fail("无权操作其它商家的商品");
            }
            // 跨门店越权：其它门店新建的商品本店不可见、不可补全
            if (p.getSourceStoreId() != null && !p.getSourceStoreId().equals(storeId)) {
                return fail("无权操作其它门店新建的商品");
            }

            // 只覆盖本次真正传了的字段，没传的一律保持原值 —— 补全表单是部分提交
            String name = str(b.get("name"));
            if (!name.isEmpty()) p.setName(name);
            String brand = str(b.get("brand"));
            if (!brand.isEmpty()) p.setBrand(brand);
            String code = str(b.get("productCode"));
            if (!code.isEmpty()) p.setProductCode(code);
            String material = str(b.get("material"));
            if (!material.isEmpty()) p.setMaterial(material);
            String ri = str(b.get("lensRefractiveIndex"));
            if (!ri.isEmpty()) p.setLensRefractiveIndex(ri);
            String img = str(b.get("mainImage"));
            if (!img.isEmpty()) p.setMainImage(img);
            Object price = b.get("retailPrice");
            if (price != null && !String.valueOf(price).trim().isEmpty()) {
                try {
                    p.setRetailPrice(new java.math.BigDecimal(String.valueOf(price).trim()));
                } catch (NumberFormatException e) {
                    return fail("售价必须是数字");
                }
            }

            // 补全完成：清除待补全标记，此后允许上架
            p.setInfoIncomplete(Boolean.FALSE);
            productRepo.save(p);

            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("productId", p.getId());
            r.put("name", p.getName());
            r.put("infoIncomplete", false);
            r.put("message", "商品信息已补全，现在可以上架商城");
            return r;
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "补全商品信息", "补全失败，请稍后重试"));
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private Map<String, Object> fail(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("message", message == null || message.isEmpty() ? "操作失败（后端未返回具体原因）" : message);
        return r;
    }
}
