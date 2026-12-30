package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.LensProduct;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Product;
import com.lenscabin.common.repository.LensProductRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.ProductRepository;
import com.lenscabin.common.repository.StoreProductRepository;
import com.lenscabin.common.repository.CategoryRepository;
import com.lenscabin.common.entity.Category;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import jakarta.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import com.lenscabin.common.audit.AuditLogger;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 商家后台 — 商品管理
 * 方案A(2026-08-03): 统一商品表 lc_merchant_product, type 字段区分
 * FRAME(镜架)/LENS(镜片)/SUNGLASSES(墨镜)/KIDS(儿童镜)/SPORTS(运动镜)/READING(老花镜)/OTHER(其他)
 * 旧 /frames /lenses 路由保留兼容
 */
@Controller
@RequestMapping("/merchant")
public class MerchantProductController {

    private final LensProductRepository lensRepo;
    private final MerchantProductRepository productRepo;
    private final StoreProductRepository storeProductRepo;
    private final CategoryRepository categoryRepo;
    private final ProductRepository siteProductRepo;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 商品类型: 值 -> 中文名 */
    public static final Map<String, String> PRODUCT_TYPES = new LinkedHashMap<>();
    static {
        PRODUCT_TYPES.put(MerchantProduct.TYPE_FRAME, "镜架");
        PRODUCT_TYPES.put(MerchantProduct.TYPE_LENS, "镜片");
        // 2026-12-30（LC-PROD-KIND-1230）：商品列表必须区分 成品 / 套餐 / 镜架 / 镜片。
        // 成品与套餐是新增的两个 type 值，存量 7 类不动、零数据迁移。
        PRODUCT_TYPES.put(MerchantProduct.TYPE_FINISHED, "成品");
        PRODUCT_TYPES.put(MerchantProduct.TYPE_PACKAGE, "套餐");
        PRODUCT_TYPES.put(MerchantProduct.TYPE_SUNGLASSES, "墨镜");
        PRODUCT_TYPES.put(MerchantProduct.TYPE_KIDS, "儿童镜");
        PRODUCT_TYPES.put(MerchantProduct.TYPE_SPORTS, "运动镜");
        PRODUCT_TYPES.put(MerchantProduct.TYPE_READING, "老花镜");
        PRODUCT_TYPES.put(MerchantProduct.TYPE_OTHER, "其他");
        // 抽屉里早已能选的 CARE / SERVICE 此前不在本表，列表会直接显示英文枚举值。
        // 补进来只为「不显示裸枚举」，不改变任何存量数据的 type 取值。
        PRODUCT_TYPES.put("CARE", "护理液");
        PRODUCT_TYPES.put("SERVICE", "服务");
    }

    public MerchantProductController(LensProductRepository lensRepo,
                                    MerchantProductRepository productRepo,
                                    StoreProductRepository storeProductRepo,
                                    CategoryRepository categoryRepo,
                                    ProductRepository siteProductRepo) {
        this.lensRepo = lensRepo;
        this.productRepo = productRepo;
        this.storeProductRepo = storeProductRepo;
        this.categoryRepo = categoryRepo;
        this.siteProductRepo = siteProductRepo;
    }


    // ═══ 统一商品列表（方案A）═══

    @GetMapping("/products")
    public String products(@RequestParam(required = false) String type,
                         @RequestParam(required = false) String status,
                         @RequestParam(required = false) String keyword,
                         @RequestParam(required = false) String scope,
                         @RequestParam(required = false) Long categoryId,
                         @RequestParam(required = false) String style,
                         @RequestParam(required = false, defaultValue = "1") int page,
                         @RequestParam(required = false, defaultValue = "20") int size,
                         Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<MerchantProduct> products = productRepo.findByFactoryId(factoryId);

        // Combined filter: scope + categoryId + status + keyword + style in a single pass
        final String fScope = (scope != null && !scope.isEmpty()) ? scope : null;
        final String fStatus = (status != null && !status.isEmpty()) ? status : null;
        final String fKeyword = (keyword != null && !keyword.isEmpty()) ? keyword.trim().toLowerCase() : null;
        final String fStyle = (style != null && !style.isEmpty()) ? style.trim() : null;
        // 2026-12-30（LC-PROD-KIND-1230）：type 此前只收不用 —— 参数进了 model 却从未参与过滤，
        // 页面选「镜架」列表照样全量，属于「界面在骗人」。本轮按四类区分商品，必须真过滤。
        final String fType = (type != null && !type.isEmpty()) ? type.trim().toUpperCase() : null;
        if (fScope != null || categoryId != null || fStatus != null || fKeyword != null || fStyle != null || fType != null) {
            products = products.stream()
                .filter(p -> (fScope == null || fScope.equals(p.getGoodsScope() != null ? p.getGoodsScope() : "both")))
                .filter(p -> (categoryId == null || categoryId.equals(p.getCategoryId())))
                .filter(p -> (fStatus == null || fStatus.equals(p.getStatus())))
                .filter(p -> (fType == null || fType.equals(p.getType() == null ? "" : p.getType().trim().toUpperCase())))
                .filter(p -> (fKeyword == null ||
                    (p.getName() != null && p.getName().toLowerCase().contains(fKeyword)) ||
                    (p.getProductCode() != null && p.getProductCode().toLowerCase().contains(fKeyword)) ||
                    (p.getSeoKeywords() != null && p.getSeoKeywords().toLowerCase().contains(fKeyword))))
                .filter(p -> {
                    if (fStyle == null) return true;
                    String name = p.getName() != null ? p.getName() : "";
                    String mat = p.getMaterial() != null ? p.getMaterial() : "";
                    String spec = p.getSpecJson() != null ? p.getSpecJson() : "";
                    // 材质类风格直接匹配material字段
                    if ("金属".equals(fStyle) || "板材".equals(fStyle) || "TR90".equals(fStyle) || "钛合金".equals(fStyle)) {
                        return mat.contains(fStyle) || name.contains(fStyle) || spec.contains(fStyle);
                    }
                    // 框型/风格类匹配名称或specJson
                    return name.contains(fStyle) || spec.contains(fStyle);
                })
                .collect(java.util.stream.Collectors.toList());
        }

        // pagination
        int total = products.size();

        // 商品统计数据
        // 2026-11-18 修复：以前数 ON_SALE/OFF_SALE —— 但本表状态的真实写入口只有
        // ACTIVE/INACTIVE（toggle-status 白名单、App shelf 端点、quick-create 默认值），
        // ON_SALE/OFF_SALE 是历史遗留取值（toggle 不接受、写入即对消费者不可见），
        // 按它们统计导致生产永远显示「在售 0 / 下架 0」，界面在骗人（坑 2026-11-18-04）。
        long onSaleCount = products.stream().filter(p -> "ACTIVE".equals(p.getStatus())).count();
        long offSaleCount = products.stream().filter(p -> p != null && p.getStatus() != null
                && !"ACTIVE".equals(p.getStatus())).count();
        long totalStock = products.stream()
                .filter(p -> p.getStock() != null)
                .mapToLong(MerchantProduct::getStock)
                .sum();
        long lowStockCount = products.stream()
                .filter(p -> p.getStock() != null && p.getStock() < 10)
                .count();
        long categoryCount = products.stream()
                .filter(p -> p.getCategoryId() != null)
                .map(MerchantProduct::getCategoryId)
                .distinct()
                .count();

        int pageSize = size;
        int totalPages = (total + pageSize - 1) / pageSize;
        if (totalPages < 1) totalPages = 1;
        if (page < 1) page = 1;
        if (page > totalPages) page = totalPages;
        int fromIndex = (page - 1) * pageSize;
        int toIndex = Math.min(fromIndex + pageSize, total);
        if (fromIndex < total) {
            // 复制一份：subList 是视图，后面还要逐条 set 库存字段
            products = new java.util.ArrayList<>(products.subList(fromIndex, toIndex));
        } else {
            products = new java.util.ArrayList<>();
        }

        // 补充门店二级库库存 —— 只补当前页
        // 2026-11-09：原来在分页之前对「过滤后的全部商品」逐个查一次，工厂 300 个商品就是 300 次查询。
        // 现在只对本页 ID 做一次 IN 查询，库存字段口径不变（无记录则三项清零）。
        if (storeId != null) {
            Map<Long, com.lenscabin.common.entity.StoreProduct> spMap = products.isEmpty()
                    ? Map.of()
                    : storeProductRepo.findByStoreIdAndMerchantProductIdIn(
                            storeId, products.stream().map(MerchantProduct::getId).toList())
                            .stream()
                            .collect(java.util.stream.Collectors.toMap(
                                    com.lenscabin.common.entity.StoreProduct::getMerchantProductId,
                                    sp -> sp, (a, b) -> a));
            for (MerchantProduct p : products) {
                com.lenscabin.common.entity.StoreProduct sp = spMap.get(p.getId());
                if (sp != null) {
                    p.setStoreTotalStock(sp.getTotalStock());
                    p.setStoreAvailableStock(sp.getAvailableStock());
                    p.setStoreLockedStock(sp.getLockedStock());
                } else {
                    p.setStoreTotalStock(0);
                    p.setStoreAvailableStock(0);
                    p.setStoreLockedStock(0);
                }
            }
        }

        model.addAttribute("size", size);

        // categories for dropdown
        List<com.lenscabin.common.entity.Category> categories = categoryRepo.findAll();

        // categories as JSON for the category tree
        ObjectMapper mapper = new ObjectMapper();
        String categoriesJson = "[]";
        try {
            // 安全：该 JSON 会被 th:utext 输出到 <script type="application/json"> 内（RAWTEXT 上下文）。
            // Jackson 默认不转义 < > & ，若分类名含 </script> 即可闭合标签形成存储型 XSS。
            // 统一转成 JSON 的 unicode 转义序列（反斜杠 u 加四位十六进制，见 escapeForScriptContext）：
            // JSON.parse 后原样还原为 < > & ，功能不变，但无法再闭合标签。
            categoriesJson = escapeForScriptContext(mapper.writeValueAsString(categories));
        } catch (Exception e) {
            categoriesJson = "[]";
        }

        // populate categoryName
        Map<Long, String> catMap = new HashMap<>();
        for (com.lenscabin.common.entity.Category c : categories) {
            catMap.put(c.getId(), c.getName());
        }
        for (MerchantProduct p : products) {
            if (p.getCategoryId() != null) {
                p.setCategoryName(catMap.get(p.getCategoryId()));
            }
        }
        model.addAttribute("products", products);
        model.addAttribute("productTypes", PRODUCT_TYPES);
        model.addAttribute("selectedType", type == null ? "" : type);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("scope", scope);
        model.addAttribute("categoryId", categoryId);
        model.addAttribute("style", style);
        model.addAttribute("categories", categories);
        model.addAttribute("categoriesJson", categoriesJson);
        model.addAttribute("totalCount", total);
        model.addAttribute("onSaleCount", onSaleCount);
        model.addAttribute("offSaleCount", offSaleCount);
        model.addAttribute("totalStock", totalStock);
        model.addAttribute("lowStockCount", lowStockCount);
        model.addAttribute("categoryCount", categoryCount);
        model.addAttribute("currentPage", page);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("pageTitle", "商品管理");
        return "products";
    }

    /**
     * 导出商品数据 Excel(CSV), 遵循当前全部筛选条件
     */
    @GetMapping("/products/export")
    public void exportProducts(@RequestParam(required = false) String type,
                               @RequestParam(required = false) String status,
                               @RequestParam(required = false) String keyword,
                               @RequestParam(required = false) String scope,
                               @RequestParam(required = false) Long categoryId,
                               HttpServletResponse response) throws Exception {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<MerchantProduct> products = productRepo.findByFactoryId(factoryId);

        // 筛选
        final String fScope = (scope != null && !scope.isEmpty()) ? scope : null;
        final String fStatus = (status != null && !status.isEmpty()) ? status : null;
        final String fKeyword = (keyword != null && !keyword.isEmpty()) ? keyword.trim().toLowerCase() : null;
        if (fScope != null || categoryId != null || fStatus != null || fKeyword != null) {
            products = products.stream()
                .filter(p -> (fScope == null || fScope.equals(p.getGoodsScope() != null ? p.getGoodsScope() : "both")))
                .filter(p -> (categoryId == null || categoryId.equals(p.getCategoryId())))
                .filter(p -> (fStatus == null || fStatus.equals(p.getStatus())))
                .filter(p -> (fKeyword == null ||
                    (p.getName() != null && p.getName().toLowerCase().contains(fKeyword)) ||
                    (p.getProductCode() != null && p.getProductCode().toLowerCase().contains(fKeyword))))
                .collect(java.util.stream.Collectors.toList());
        }

        // 分类名称
        List<com.lenscabin.common.entity.Category> categories = categoryRepo.findAll();
        Map<Long, String> catMap = new HashMap<>();
        for (com.lenscabin.common.entity.Category c : categories) {
            catMap.put(c.getId(), c.getName());
        }

        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=products_export.csv");
        PrintWriter writer = new PrintWriter(new java.io.OutputStreamWriter(response.getOutputStream(), "UTF-8"));
        writer.write("\uFEFF");
        writer.write("商品编码,商品名称,商品类型,分类,销售价,市场价,库存,状态,上架范围,创建时间\n");

        for (MerchantProduct p : products) {
            writer.write(String.valueOf(p.getProductCode() != null ? p.getProductCode() : "") + ",");
            writer.write(String.valueOf(p.getName() != null ? p.getName() : "") + ",");
            writer.write(String.valueOf(p.getType() != null ? p.getType() : "") + ",");
            writer.write(String.valueOf(p.getCategoryId() != null ? catMap.getOrDefault(p.getCategoryId(), "") : "") + ",");
            writer.write(String.valueOf(p.getRetailPrice() != null ? p.getRetailPrice() : "0") + ",");
            writer.write(String.valueOf(p.getMarketPrice() != null ? p.getMarketPrice() : "0") + ",");
            writer.write(String.valueOf(p.getStock() != null ? p.getStock() : "0") + ",");
            writer.write(String.valueOf(p.getStatus() != null ? p.getStatus() : "") + ",");
            writer.write(String.valueOf(p.getGoodsScope() != null ? p.getGoodsScope() : "") + ",");
            writer.write(String.valueOf(p.getCreatedAt() != null ? p.getCreatedAt() : "") + "\n");
        }
        writer.flush();
    }

    @GetMapping("/products/search-json")
    @ResponseBody
    public List<Map<String, Object>> searchProductsJson(@RequestParam(required = false) String keyword) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<MerchantProduct> products = productRepo.findByFactoryId(factoryId);
        // filter: shop_only + both only (exclude mall_only for store orders)
        products = products.stream()
            .filter(p -> !"mall_only".equals(p.getGoodsScope()))
            .collect(java.util.stream.Collectors.toList());
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            products = products.stream()
                .filter(p -> (p.getName() != null && p.getName().toLowerCase().contains(kw)) ||
                             (p.getProductCode() != null && p.getProductCode().toLowerCase().contains(kw)))
                .collect(java.util.stream.Collectors.toList());
        }
        List<Map<String, Object>> result = new java.util.ArrayList<>();
        for (MerchantProduct p : products) {
            Map<String, Object> m = new HashMap<>();
            m.put("id", p.getId());
            m.put("name", p.getName());
            m.put("price", p.getRetailPrice());
            m.put("stock", p.getStock());
            m.put("productCode", p.getProductCode());
            m.put("mainImage", p.getMainImage());
            m.put("goodsScope", p.getGoodsScope() != null ? p.getGoodsScope() : "both");
            m.put("status", p.getStatus());
            m.put("notDiscountable", p.getNotDiscountable() != null && p.getNotDiscountable());
            result.add(m);
        }
        return result;
    }

    @GetMapping("/products/{id}/json")
    @ResponseBody
    public Map<String, Object> productJson(@PathVariable Long id) {
        Map<String, Object> result = new HashMap<>();
        MerchantProduct p = productRepo.findById(id).orElse(null);
        if (p == null) { result.put("success", false); result.put("error", "商品不存在"); return result; }
        result.put("success", true);
        result.put("id", p.getId());
        result.put("name", p.getName());
        result.put("price", p.getRetailPrice());
        result.put("stock", p.getStock());
        result.put("productCode", p.getProductCode());
        result.put("goodsScope", p.getGoodsScope() != null ? p.getGoodsScope() : "both");
        result.put("categoryId", p.getCategoryId());
        result.put("brand", p.getBrand());
        result.put("material", p.getMaterial());
        result.put("mainImage", p.getMainImage());
        result.put("images", p.getImages());
        result.put("status", p.getStatus());
        result.put("description", p.getDescription());
        result.put("originalPrice", p.getMarketPrice());
        // 2026-12-03：门店端看到的「成本价」是总部给店主的结算价（supply_price）。
        // 总部自己的进货成本（cost_price）只在总部后台出现，尽量不要下发；未设置结算价时返回 null。
        result.put("costPrice", p.getSupplyPrice());
        result.put("productType", p.getType());
        result.put("productCategory", p.getProductCategory());
        result.put("lensRefractiveIndex", p.getLensRefractiveIndex());
        result.put("weight", p.getWeight());
        result.put("barcode", p.getBarcode());
        result.put("seoKeywords", p.getSeoKeywords());
        result.put("material", p.getMaterial());
        result.put("specJson", p.getSpecJson());
        result.put("video", p.getVideo());
        // 2026-12-21：v3 页面录入项回填（此前未返回，编辑时这些控件会被重置）
        result.put("isLimitBuy", p.getIsLimitBuy() != null && p.getIsLimitBuy());
        result.put("limitNum", p.getLimitNum());
        result.put("supportExpress", p.getSupportExpress() == null || p.getSupportExpress());
        result.put("supportPickup", p.getSupportPickup() == null || p.getSupportPickup());
        result.put("supportLocalDelivery", p.getSupportLocalDelivery() != null && p.getSupportLocalDelivery());
        result.put("expressType", p.getExpressType() != null ? p.getExpressType() : "fixed");
        result.put("fixedFreight", p.getFixedFreight());
        result.put("detailContent", p.getDetailContent());
        result.put("serviceTags", p.getServiceTags());
        result.put("virtualSales", p.getVirtualSales() != null ? p.getVirtualSales() : 0);
        result.put("needProcessing", p.getNeedProcessing() != null ? p.getNeedProcessing() : true);
        result.put("isCustom", p.getIsCustom() != null && p.getIsCustom());
        // 2026-12-30（LC-PROD-KIND-1230）：套餐组成回填，缺了它编辑套餐会把组成清空。
        result.put("packageItemsJson", p.getPackageItemsJson());
        result.put("infoIncomplete", p.getInfoIncomplete() != null && p.getInfoIncomplete());
        // 开单页的试戴预填要靠这个字段决定是否套用整体折扣（guide-orders.html 的
        // applyTryonPrefill 会读它）。缺了它，限制打折的商品会被多算折扣 —— 金额直接算错。
        result.put("notDiscountable", p.getNotDiscountable() != null && p.getNotDiscountable());
        // 返回推荐标签
        String recommendTags = "";
        if (p.getIsHot() != null && p.getIsHot() == 1) recommendTags += "热销,";
        if (p.getIsNew() != null && p.getIsNew() == 1) recommendTags += "新品,";
        if (p.getIsRecommend() != null && p.getIsRecommend() == 1) recommendTags += "精品,";
        if (recommendTags.endsWith(",")) recommendTags = recommendTags.substring(0, recommendTags.length() - 1);
        result.put("recommendTags", recommendTags);
        return result;
    }

    /**
     * 商品详情分析页
     * GET /merchant/products/detail/{id}
     */
    @GetMapping("/products/detail/{id}")
    public String productDetail(@PathVariable Long id, Model model) {
        MerchantProduct p = productRepo.findById(id).orElse(null);
        if (p == null) {
            return "redirect:/merchant/products";
        }
        model.addAttribute("product", p);
        model.addAttribute("pageTitle", "商品分析 - " + p.getName());

        String categoryName = "-";
        if (p.getCategoryId() != null) {
            Category cat = categoryRepo.findById(p.getCategoryId()).orElse(null);
            if (cat != null) categoryName = cat.getName();
        }
        model.addAttribute("categoryName", categoryName);

        String scopeName = "通用";
        if ("shop_only".equals(p.getGoodsScope())) scopeName = "仅店内";
        else if ("mall_only".equals(p.getGoodsScope())) scopeName = "仅商城";
        model.addAttribute("scopeName", scopeName);

        BigDecimal retail = p.getRetailPrice() != null ? p.getRetailPrice() : BigDecimal.ZERO;
        // 门店端毛利率按结算价算（店主视角）；没设结算价就按 0 处理，绝不回退到总部进货成本
        BigDecimal cost = p.getSupplyPrice() != null ? p.getSupplyPrice() : BigDecimal.ZERO;
        BigDecimal margin = BigDecimal.ZERO;
        if (retail.compareTo(BigDecimal.ZERO) > 0 && cost.compareTo(BigDecimal.ZERO) > 0) {
            margin = retail.subtract(cost).divide(retail, 4, BigDecimal.ROUND_HALF_UP).multiply(new BigDecimal("100"));
        }
        model.addAttribute("marginRate", margin.setScale(1, BigDecimal.ROUND_HALF_UP));
        model.addAttribute("specMap", parseSpecJson(p.getSpecJson()));

        // 指标卡（2026-12-17 列表页标准块）：本页是商品详情/分析页，口径为当前商品的单品指标。
        // 数值与原先页面顶部那四张色块卡完全同源同值（零售价 / 结算价 / 毛利率 / 当前库存），
        // 只是换成标准块外壳，避免同屏两套 KPI 口径。
        int stock = p.getStock() != null ? p.getStock() : 0;
        boolean lowStock = stock < 20;
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("零售价", "¥" + retail.setScale(2, RoundingMode.HALF_UP), "accent"),
                ListStats.stat("结算价", "¥" + cost.setScale(2, RoundingMode.HALF_UP)),
                ListStats.stat("毛利率", margin.setScale(1, RoundingMode.HALF_UP).toPlainString() + "%", "ok"),
                ListStats.stat("当前库存", stock, lowStock ? "danger" : "",
                        lowStock ? "库存不足，请及时补货" : "", "")
        ));

        return "product-detail";
    }

    /**
     * 分类详情JSON（用于添加商品时根据分类自动设置是否加工）
     */
    @GetMapping("/products/category/{id}/json")
    @ResponseBody
    public Map<String, Object> categoryJson(@PathVariable Long id) {
        Map<String, Object> result = new HashMap<>();
        com.lenscabin.common.entity.Category cat = categoryRepo.findById(id).orElse(null);
        if (cat == null) {
            result.put("success", false);
            result.put("needProcessing", true);
            return result;
        }
        result.put("success", true);
        result.put("id", cat.getId());
        result.put("name", cat.getName());
        result.put("needProcessing", cat.getNeedProcessing() != null ? cat.getNeedProcessing() : true);
        return result;
    }

    @PostMapping("/products/save")
    @ResponseBody
    public Map<String, Object> saveProductJson(@RequestParam(required = false) Long id,
                                                @RequestParam String name,
                                                @RequestParam(required = false) String goodsScope,
                                                @RequestParam(required = false) Long categoryId,
                                                @RequestParam(required = false) String productCode,
                                                @RequestParam(required = false) String brand,
                                                @RequestParam(required = false) String material,
                                                @RequestParam(required = false) String description,
                                                @RequestParam(required = false) String mainImage,
                                                @RequestParam(required = false) String images,
                                                @RequestParam(required = false) BigDecimal price,
                                                @RequestParam(required = false) Integer stock,
                                                @RequestParam(required = false) BigDecimal originalPrice,
                                                @RequestParam(required = false) BigDecimal costPrice,
                                                @RequestParam(required = false) String productType,
                                                @RequestParam(required = false) String status,
                                                @RequestParam(required = false) String keywords,
                                                @RequestParam(required = false) String barcode,
                                                @RequestParam(required = false) java.math.BigDecimal weight,
                                                @RequestParam(required = false) String specJson,
                                                @RequestParam(required = false) Boolean needProcessing,
                                                @RequestParam(required = false) Boolean isCustom,
                                                @RequestParam(required = false) String recommendTags) {
        Map<String, Object> result = new HashMap<>();
        MerchantProduct p;
        if (id != null && id > 0) {
            p = productRepo.findById(id).orElse(new MerchantProduct());
        } else {
            p = new MerchantProduct();
            p.setFactoryId(MerchantSessionUtils.currentFactoryId());
            p.setNeedProcessing(true);
        }
        p.setName(name);
        if (goodsScope != null && !goodsScope.isEmpty()) p.setGoodsScope(goodsScope);
        if (categoryId != null) p.setCategoryId(categoryId);
        if (productCode != null && !productCode.isEmpty()) p.setProductCode(productCode);
        else if (p.getProductCode() == null || p.getProductCode().isEmpty()) p.setProductCode("P" + System.currentTimeMillis());
        if (brand != null) p.setBrand(brand);
        if (material != null) p.setMaterial(material);
        if (description != null) p.setDescription(description);
        if (mainImage != null) p.setMainImage(mainImage);
        if (images != null) p.setImages(images);
        if (price != null) p.setRetailPrice(price);
        if (stock != null) p.setStock(stock);
        if (originalPrice != null) p.setMarketPrice(originalPrice);
        // 门店端只维护结算价，总部进货成本 cost_price 不动
        if (costPrice != null) p.setSupplyPrice(costPrice);
        if (productType != null && !productType.isEmpty()) p.setType(productType);
        else if (p.getType() == null || p.getType().isEmpty()) p.setType(MerchantProduct.TYPE_FRAME);
        // 2026-12-30（LC-PROD-KIND-1230）：待补全商品禁止上架。
        // 这是第四个能改已有商品状态的写入口（/products/save），漏了它闸门就形同虚设。
        if ("ACTIVE".equals(status) && Boolean.TRUE.equals(p.getInfoIncomplete())) {
            result.put("success", false);
            result.put("error", "该商品信息待补全，不能上架商城。请先在店员端 App 补全商品信息。");
            return result;
        }
        if (status != null && !status.isEmpty()) p.setStatus(status);
        if (keywords != null) p.setSeoKeywords(keywords);
        if (barcode != null) p.setBarcode(barcode);
        if (weight != null) p.setWeight(weight);
        if (specJson != null && !specJson.isEmpty()) p.setSpecJson(specJson);
        if (needProcessing != null) p.setNeedProcessing(needProcessing);
        if (isCustom != null) p.setIsCustom(isCustom);
        // 处理推荐标签
        if (recommendTags != null) {
            p.setIsHot(recommendTags.contains("热销") ? 1 : 0);
            p.setIsNew(recommendTags.contains("新品") ? 1 : 0);
            p.setIsRecommend(recommendTags.contains("精品") ? 1 : 0);
        }
        productRepo.save(p);
        result.put("success", true);
        result.put("id", p.getId());
        result.put("message", "保存成功");
        return result;
    }

    @PostMapping("/products/category/save")
    @ResponseBody
    public Map<String, Object> saveCategory(@RequestParam(required = false) Long id,
                                              @RequestParam String name,
                                              @RequestParam(required = false) Long parentId,
                                              @RequestParam(required = false) Boolean needProcessing) {
        Map<String, Object> result = new HashMap<>();
        com.lenscabin.common.entity.Category cat;
        if (id != null && id > 0) {
            cat = categoryRepo.findById(id).orElse(new com.lenscabin.common.entity.Category());
        } else {
            cat = new com.lenscabin.common.entity.Category();
            cat.setSiteId(MerchantSessionUtils.currentFactoryId());
            cat.setCategoryType("PRODUCT");
            cat.setSortOrder(0);
            cat.setNeedProcessing(true);
        }
        cat.setName(name);
        if (parentId != null) cat.setParentId(parentId);
        if (needProcessing != null) cat.setNeedProcessing(needProcessing);
        cat.setStatus("ACTIVE");
        categoryRepo.save(cat);
        result.put("success", true);
        result.put("id", cat.getId());
        return result;
    }

    @PostMapping("/products/category/{id}/delete")
    @ResponseBody
    public Map<String, Object> deleteCategory(@PathVariable Long id) {
        Map<String, Object> result = new HashMap<>();
        categoryRepo.findById(id).ifPresent(categoryRepo::delete);
        result.put("success", true);
        return result;
    }

    @GetMapping("/products/create")
    public String createProduct(Model model) {
        model.addAttribute("product", new MerchantProduct());
        model.addAttribute("productTypes", PRODUCT_TYPES);
        model.addAttribute("specMap", new java.util.HashMap<>());
        model.addAttribute("pageTitle", "新增商品");
        return "product-form";
    }

    @PostMapping("/products/toggle-recommend")
    @ResponseBody
    public Map<String, Object> toggleRecommend(@RequestParam Long productId,
                                               @RequestParam String field,
                                               @RequestParam Integer value) {
        Map<String, Object> result = new HashMap<>();
        try {
            MerchantProduct p = productRepo.findById(productId).orElse(null);
            if (p == null) {
                result.put("success", false);
                result.put("error", "商品不存在");
                return result;
            }

            // 单选模式：设置一个标签为1时，其他自动设为0
            if (value == 1) {
                p.setIsHot(0);
                p.setIsNew(0);
                p.setIsRecommend(0);
            }

            if ("isHot".equals(field)) {
                p.setIsHot(value);
            } else if ("isNew".equals(field)) {
                p.setIsNew(value);
            } else if ("isRecommend".equals(field)) {
                p.setIsRecommend(value);
            } else {
                result.put("success", false);
                result.put("error", "无效的字段");
                return result;
            }

            productRepo.save(p);
            result.put("success", true);
        } catch (Exception e) {
            result.put("success", false);
            result.put("error", e.getMessage());
        }
        return result;
    }

    @PostMapping("/products/ajax-save")
    @ResponseBody
    public Map<String, Object> saveProduct(@RequestParam(required = false) Long id,
                                           @RequestParam(required = false) String productType,
                                           @RequestParam(required = false) String type,
                                           @RequestParam String name,
                                           @RequestParam(required = false) String brand,
                                           @RequestParam(required = false) String material,
                                           @RequestParam(required = false) BigDecimal price,
                                           @RequestParam(required = false) BigDecimal retailPrice,
                                           @RequestParam(required = false) BigDecimal costPrice,
                                           @RequestParam(required = false) BigDecimal supplyPrice,
                                           @RequestParam(required = false) BigDecimal originalPrice,
                                           @RequestParam(required = false) BigDecimal marketPrice,
                                           @RequestParam(required = false) Integer stock,
                                           @RequestParam(required = false) String description,
                                           @RequestParam(required = false) String specJson,
                                           @RequestParam(required = false) Boolean needProcessing,
                                           @RequestParam(required = false) String status,
                                           @RequestParam(required = false) Long categoryId,
                                           @RequestParam(required = false) String barcode,
                                           @RequestParam(required = false) String productCode,
                                           @RequestParam(required = false) String goodsScope,
                                           @RequestParam(required = false) String mainImage,
                                           @RequestParam(required = false) String images,
                                           @RequestParam(required = false) String recommendTags,
                                           // 2026-12-21：补齐新增商品页已提供、但此前未绑定的字段（重量 / 关键词 / 折射率）
                                           @RequestParam(required = false) BigDecimal weight,
                                           @RequestParam(required = false) String keywords,
                                           @RequestParam(required = false) String lensRefractiveIndex,
                                           // 2026-12-21：v3 页面已有录入项、实体此前无列的字段，本次一并落地
                                           @RequestParam(required = false) Boolean isLimitBuy,
                                           @RequestParam(required = false) Integer limitNum,
                                           @RequestParam(required = false) Boolean supportExpress,
                                           @RequestParam(required = false) Boolean supportPickup,
                                           @RequestParam(required = false) Boolean supportLocalDelivery,
                                           @RequestParam(required = false) String expressType,
                                           @RequestParam(required = false) BigDecimal fixedFreight,
                                           @RequestParam(required = false) String detailContent,
                                           @RequestParam(required = false) String serviceTags,
                                           @RequestParam(required = false) Integer virtualSales,
                                           @RequestParam(required = false) String video,
                                           // 定制眼镜：按门店顾客订单逐单生产
                                           @RequestParam(required = false) Boolean isCustom,
                                           // 2026-12-30（LC-PROD-KIND-1230）：套餐组成 JSON（仅 type=PACKAGE 有意义）
                                           @RequestParam(required = false) String packageItemsJson) {
        Map<String, Object> result = new HashMap<>();
        try {
            String actualType = productType != null ? productType : (type != null ? type : MerchantProduct.TYPE_OTHER);
            BigDecimal actualRetailPrice = price != null ? price : retailPrice;
            // 2026-12-03：门店后台填的这个「成本价」= 总部给店主的结算价，只写 supply_price。
            // 总部真实进货成本 cost_price 由总部维护，门店端既看不到也不覆盖（改价不能把总部底价冲掉）。
            BigDecimal actualSettlePrice = costPrice != null ? costPrice : supplyPrice;
            BigDecimal actualMarketPrice = originalPrice != null ? originalPrice : marketPrice;

            MerchantProduct p;
            boolean isUpdate = id != null;
            if (isUpdate) {
                p = productRepo.findById(id).orElse(null);
                if (p == null) {
                    result.put("success", false);
                    result.put("error", "商品不存在");
                    return result;
                }
            } else {
                p = new MerchantProduct();
                p.setFactoryId(MerchantSessionUtils.currentFactoryId());
            }
            p.setType(actualType);
            p.setName(name);
            p.setBrand(brand);
            // 2026-12-21：本页表单没有「材质 / 规格」录入项，未提交时不能把已有值冲成 null，
            // 否则每次在新增/编辑页保存都会清空材质与 spec_json，PC 商城/小程序的材质筛选与形状展示随之失效。
            if (material != null) p.setMaterial(material);
            p.setRetailPrice(actualRetailPrice);
            if (actualSettlePrice != null) p.setSupplyPrice(actualSettlePrice);
            p.setMarketPrice(actualMarketPrice);
            p.setStock(stock != null ? stock : 0);
            p.setDescription(description);
            if (specJson != null) p.setSpecJson(specJson);
            if (weight != null) p.setWeight(weight);
            if (keywords != null) p.setSeoKeywords(keywords);
            if (lensRefractiveIndex != null) p.setLensRefractiveIndex(lensRefractiveIndex);
            if (isLimitBuy != null) p.setIsLimitBuy(isLimitBuy);
            if (limitNum != null) p.setLimitNum(limitNum);
            if (supportExpress != null) p.setSupportExpress(supportExpress);
            if (supportPickup != null) p.setSupportPickup(supportPickup);
            if (supportLocalDelivery != null) p.setSupportLocalDelivery(supportLocalDelivery);
            if (expressType != null) p.setExpressType(expressType);
            if (fixedFreight != null) p.setFixedFreight(fixedFreight);
            if (detailContent != null) p.setDetailContent(detailContent);
            if (serviceTags != null) p.setServiceTags(serviceTags);
            if (virtualSales != null) p.setVirtualSales(virtualSales);
            if (video != null) p.setVideo(video);
            p.setNeedProcessing(needProcessing != null ? needProcessing : true);
            if (isCustom != null) p.setIsCustom(isCustom);
            // 2026-12-30（LC-PROD-KIND-1230）：套餐组成只在 type=PACKAGE 时保留，
            // 其它类型一律清空 —— 避免改类型后残留旧组成，开单时展开出错误明细。
            if (MerchantProduct.TYPE_PACKAGE.equals(actualType)) {
                if (packageItemsJson != null) p.setPackageItemsJson(packageItemsJson);
            } else {
                p.setPackageItemsJson(null);
            }
            // 待补全商品禁止上架：补全入口只在 App 端，商家后台这条路径既不清标记也不放行。
            if ("ACTIVE".equals(status) && Boolean.TRUE.equals(p.getInfoIncomplete())) {
                result.put("success", false);
                result.put("error", "该商品信息待补全，不能上架商城。请先在店员端 App 补全商品信息。");
                return result;
            }
            if (status != null) p.setStatus(status);
            if (categoryId != null) p.setCategoryId(categoryId);
            if (barcode != null) p.setBarcode(barcode);
            if (productCode != null) p.setProductCode(productCode);
            if (goodsScope != null) p.setGoodsScope(goodsScope);
            if (mainImage != null) p.setMainImage(mainImage);
            if (images != null) p.setImages(images);
            // 处理推荐标签
            if (recommendTags != null) {
                p.setIsHot(recommendTags.contains("热销") ? 1 : 0);
                p.setIsNew(recommendTags.contains("新品") ? 1 : 0);
                p.setIsRecommend(recommendTags.contains("精品") ? 1 : 0);
            }
            productRepo.save(p);
            AuditLogger.audit(AuditLogger.Module.MERCHANT, isUpdate ? "product.update" : "product.create",
                    MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                    AuditLogger.Result.SUCCESS, null, "product", String.valueOf(p.getId()),
                    null, "{\"name\":\"" + p.getName() + "\"}");
            result.put("success", true);
            result.put("id", p.getId());
        } catch (Exception e) {
            result.put("success", false);
            result.put("error", e.getMessage());
        }
        return result;
    }

    @GetMapping("/products/edit/{id}")
    public String editProduct(@PathVariable Long id, Model model) {
        MerchantProduct p = productRepo.findById(id).orElse(null);
        model.addAttribute("product", p);
        model.addAttribute("productTypes", PRODUCT_TYPES);
        model.addAttribute("specMap", parseSpecJson(p != null ? p.getSpecJson() : null));
        model.addAttribute("pageTitle", "编辑商品");
        return "product-form";
    }

    /** 解析 specJson 为 Map, 供表单回显 */
    private Map<String, String> parseSpecJson(String specJson) {
        if (specJson == null || specJson.isBlank()) return new HashMap<>();
        try {
            ObjectMapper om = new ObjectMapper();
            return om.readValue(specJson, new TypeReference<Map<String, String>>() {});
        } catch (Exception e) {
            return new HashMap<>();
        }
    }

    /**
     * 将 JSON 字符串中可闭合标签的字符转成 JSON unicode 转义序列，用于安全地嵌入 {@code <script>} 上下文。
     * <p>背景：{@code products.html} 用 {@code th:utext="${categoriesJson}"} 输出到
     * {@code <script type="application/json">}。该处是 RAWTEXT 上下文，不能用 th:text
     * （HTML 实体不会被解码，数据会被破坏），所以只能从内容本身做转义。
     * Jackson 默认不转义 {@code < > &}，分类名里含 {@code </script>} 即可闭合标签 → 存储型 XSS。
     * <p>{@code < > &} 不会出现在 JSON 语法结构里，只可能出现在字符串值中，因此整体替换是安全的；
     * {@code JSON.parse} 会把该转义序列原样还原为 {@code <}，前端取值不受影响。
     * <p>注意：源码里不要直接书写"反斜杠 u 加四位十六进制"以外的形式 —— Java 编译器在词法层就处理
     * unicode 转义（注释里同样生效），写成非法十六进制会直接编译失败。
     */
    private static String escapeForScriptContext(String json) {
        if (json == null || json.isEmpty()) return json;
        return json.replace("<", "\\u003C")
                   .replace(">", "\\u003E")
                   .replace("&", "\\u0026");
    }

    @PostMapping("/products/update/{id}")
    public String updateProduct(@PathVariable Long id,
                                @RequestParam String type,
                                @RequestParam String name,
                                @RequestParam(required = false) String brand,
                                @RequestParam(required = false) String material,
                                @RequestParam(required = false) BigDecimal supplyPrice,
                                @RequestParam(required = false) BigDecimal retailPrice,
                                @RequestParam(required = false) Integer stock,
                                @RequestParam(required = false) String description,
                                @RequestParam(required = false) String specJson,
                                RedirectAttributes ra) {
        MerchantProduct p = productRepo.findById(id).orElse(null);
        if (p != null) {
            p.setType(type);
            p.setName(name);
            p.setBrand(brand);
            p.setMaterial(material);
            p.setSupplyPrice(supplyPrice);
            p.setRetailPrice(retailPrice);
            p.setStock(stock != null ? stock : 0);
            p.setDescription(description);
            p.setSpecJson(specJson);
            productRepo.save(p);
            AuditLogger.audit(AuditLogger.Module.MERCHANT, "product.update",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "product", String.valueOf(id),
                null, "{\"name\":\"" + p.getName() + "\"}");
            ra.addFlashAttribute("success", "商品已更新");
        }
        return "redirect:/merchant/products?type=" + type;
    }

    @PostMapping("/products/delete/{id}")
    public String deleteProduct(@PathVariable Long id, RedirectAttributes ra) {
        productRepo.deleteById(id);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "product.delete",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "product", String.valueOf(id), null, null);
        ra.addFlashAttribute("success", "商品已删除");
        return "redirect:/merchant/products";
    }

    /**
     * MERCH-PRODUCT-TIG-002: 上下架开关切换
     * POST /merchant/products/toggle-status/{id}?status=ACTIVE|INACTIVE
     * 仅允许同一个 factoryId 的用户操作 (跨商家越权防护)
     */
    @PostMapping(value = "/products/toggle-status/{id}", produces = "application/json;charset=UTF-8")
    @ResponseBody
    public Map<String, Object> toggleProductStatus(@PathVariable Long id,
                                                  @RequestParam("status") String status) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", id);
        if (status == null || (!"ACTIVE".equals(status) && !"INACTIVE".equals(status))) {
            r.put("success", false);
            r.put("error", "状态参数不合法");
            return r;
        }
        MerchantProduct p = productRepo.findById(id).orElse(null);
        if (p == null) {
            r.put("success", false);
            r.put("error", "商品不存在");
            return r;
        }
        // 2026-12-30（LC-PROD-KIND-1230）：待补全商品禁止上架。
        // 自定义商品只有单据上的名称与单价，规格/品牌/成本/图片全未知，
        // 放上商城等于把半成品卖给顾客。补全入口只在 App 端（用户 2026-12-30 明确），
        // 商家后台这条路径既不清标记也不放行，避免绕过闸门。
        if ("ACTIVE".equals(status) && Boolean.TRUE.equals(p.getInfoIncomplete())) {
            r.put("success", false);
            r.put("error", "该商品信息待补全，不能上架商城。请先在店员端 App 补全商品信息。");
            AuditLogger.audit(AuditLogger.Module.MERCHANT, "product.toggle-status.blocked-incomplete",
                    MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                    AuditLogger.Result.FAIL, null, "product", String.valueOf(id),
                    null, "{\"reason\":\"info_incomplete\",\"status\":\"" + status + "\"}");
            return r;
        }
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (factoryId == null || !factoryId.equals(p.getFactoryId())) {
            r.put("success", false);
            r.put("error", "无权操作此商品");
            AuditLogger.audit(AuditLogger.Module.MERCHANT, "product.toggle-status.forbidden",
                    MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                    AuditLogger.Result.FAIL, null, "product", String.valueOf(id),
                    null, "{\"reason\":\"factory_mismatch\",\"status\":\"" + status + "\"}");
            return r;
        }
        p.setStatus(status);
        productRepo.save(p);
        r.put("success", true);
        r.put("status", status);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "product.toggle-status",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "product", String.valueOf(id),
                null, "{\"status\":\"" + status + "\"}");
        return r;
    }

    // ─── 旧路由: 镜架（兼容保留）───

    @GetMapping("/frames/create")
    public String createFrame(Model model) {
        return "frame-form";
    }

    @PostMapping("/frames/save")
    public String saveFrame(@RequestParam String name,
                            @RequestParam(required = false) String brand,
                            @RequestParam(required = false) String frameMaterial,
                            @RequestParam(required = false) String frameColor,
                            @RequestParam(required = false) String frameShape,
                            @RequestParam(required = false) String recommendedFaceShapes,
                            @RequestParam(required = false) String source,
                            @RequestParam(required = false) BigDecimal supplyPrice,
                            @RequestParam(required = false) BigDecimal retailPrice,
                            @RequestParam(required = false) Integer stock,
                            RedirectAttributes ra) {
        MerchantProduct f = new MerchantProduct();
        f.setFactoryId(MerchantSessionUtils.currentFactoryId());
        f.setType(MerchantProduct.TYPE_FRAME);
        f.setProductCategory("镜框");
        f.setName(name);
        f.setBrand(brand);
        f.setSupplyPrice(supplyPrice);
        f.setRetailPrice(retailPrice);
        f.setStock(stock != null ? stock : 0);
        try {
            Map<String, Object> spec = new HashMap<>();
            spec.put("material", frameMaterial);
            spec.put("color", frameColor);
            spec.put("shape", frameShape);
            spec.put("source", source);
            spec.put("recommended_face_shapes", recommendedFaceShapes);
            f.setSpecJson(objectMapper.writeValueAsString(spec));
        } catch (Exception ignored) {}
        productRepo.save(f);
        ra.addFlashAttribute("success", "镜架已添加");
        return "redirect:/merchant/products";
    }

    @GetMapping("/frames/edit/{id}")
    public String editFrame(@PathVariable Long id, Model model) {
        model.addAttribute("frame", productRepo.findById(id).orElse(null));
        return "frame-form";
    }

    @PostMapping("/frames/update/{id}")
    public String updateFrame(@PathVariable Long id,
                              @RequestParam String name,
                              @RequestParam(required = false) String brand,
                              @RequestParam(required = false) String frameMaterial,
                              @RequestParam(required = false) String frameColor,
                              @RequestParam(required = false) String frameShape,
                              @RequestParam(required = false) String recommendedFaceShapes,
                              @RequestParam(required = false) String source,
                              @RequestParam(required = false) BigDecimal supplyPrice,
                              @RequestParam(required = false) BigDecimal retailPrice,
                              @RequestParam(required = false) Integer stock,
                              RedirectAttributes ra) {
        MerchantProduct f = productRepo.findById(id).orElse(null);
        if (f != null) {
            f.setName(name);
            f.setBrand(brand);
            f.setSupplyPrice(supplyPrice);
            f.setRetailPrice(retailPrice);
            if (stock != null) f.setStock(stock);
            try {
                Map<String, Object> spec = new HashMap<>();
                spec.put("material", frameMaterial);
                spec.put("color", frameColor);
                spec.put("shape", frameShape);
                spec.put("source", source);
                spec.put("recommended_face_shapes", recommendedFaceShapes);
                f.setSpecJson(objectMapper.writeValueAsString(spec));
            } catch (Exception ignored) {}
            productRepo.save(f);
            ra.addFlashAttribute("success", "镜架已更新");
        }
        return "redirect:/merchant/products";
    }

    @PostMapping("/frames/delete/{id}")
    public String deleteFrame(@PathVariable Long id, RedirectAttributes ra) {
        productRepo.deleteById(id);
        ra.addFlashAttribute("success", "镜架已删除");
        return "redirect:/merchant/products";
    }

    // ─── 旧路由: 镜片（兼容保留）───

    @GetMapping("/lenses/create")
    public String createLens(Model model) {
        return "lens-form";
    }

    @PostMapping("/lenses/save")
    public String saveLens(@RequestParam String name,
                           @RequestParam(required = false) String brand,
                           @RequestParam(required = false) String refractiveIndex,
                           @RequestParam(required = false) String features,
                           @RequestParam(required = false) BigDecimal supplyPrice,
                           @RequestParam(required = false) BigDecimal retailPrice,
                           RedirectAttributes ra) {
        LensProduct l = new LensProduct();
        l.setFactoryId(MerchantSessionUtils.currentFactoryId());
        l.setName(name);
        l.setBrand(brand);
        l.setRefractiveIndex(refractiveIndex);
        l.setFeatures(features);
        l.setSupplyPrice(supplyPrice);
        l.setRetailPrice(retailPrice);
        lensRepo.save(l);
        ra.addFlashAttribute("success", "镜片已添加");
        return "redirect:/merchant/products";
    }

    @GetMapping("/lenses/edit/{id}")
    public String editLens(@PathVariable Long id, Model model) {
        model.addAttribute("lens", lensRepo.findById(id).orElse(null));
        return "lens-form";
    }

    @PostMapping("/lenses/update/{id}")
    public String updateLens(@PathVariable Long id,
                             @RequestParam String name,
                             @RequestParam(required = false) String brand,
                             @RequestParam(required = false) String refractiveIndex,
                             @RequestParam(required = false) String features,
                             @RequestParam(required = false) BigDecimal supplyPrice,
                             @RequestParam(required = false) BigDecimal retailPrice,
                             RedirectAttributes ra) {
        LensProduct l = lensRepo.findById(id).orElse(null);
        if (l != null) {
            l.setName(name);
            l.setBrand(brand);
            l.setRefractiveIndex(refractiveIndex);
            l.setFeatures(features);
            l.setSupplyPrice(supplyPrice);
            l.setRetailPrice(retailPrice);
            lensRepo.save(l);
            ra.addFlashAttribute("success", "镜片已更新");
        }
        return "redirect:/merchant/products";
    }

    @PostMapping("/lenses/delete/{id}")
    public String deleteLens(@PathVariable Long id, RedirectAttributes ra) {
        lensRepo.deleteById(id);
        ra.addFlashAttribute("success", "镜片已删除");
        return "redirect:/merchant/products";
    }
}




