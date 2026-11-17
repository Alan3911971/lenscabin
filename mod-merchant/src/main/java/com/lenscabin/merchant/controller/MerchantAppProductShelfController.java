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

            List<MerchantProduct> all = productRepo.findByFactoryId(factoryId);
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

    private Map<String, Object> fail(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("message", message == null || message.isEmpty() ? "操作失败（后端未返回具体原因）" : message);
        return r;
    }
}
