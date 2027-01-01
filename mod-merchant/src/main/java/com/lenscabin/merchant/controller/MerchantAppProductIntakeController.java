package com.lenscabin.merchant.controller;

import com.lenscabin.ai.agent.ProductNamingRule;
import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.ai.core.AgentRouter;
import com.lenscabin.ai.core.BaseAgentPlugin;
import com.lenscabin.common.entity.Category;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.CategoryRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.merchant.service.StoreShelfService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * App「进销存」AI 屏 —— 商品建档 / 上架（2026-11-24 新增）
 *
 * <p><b>产品口径</b>：用户在「＋」里选了类型「商品上架」后，把镜架照片、品牌样册 PDF
 * 或文字丢进来；服务端把附件交给 {@code PRODUCT_INTAKE} Agent 识别成
 * <b>后台商品表单全字段</b>，回给 App 渲染成一张可改的确认表单。
 * 用户在 App 上点「确认上架」，才走 {@code /confirm} 真正落库并置 ACTIVE。</p>
 *
 * <p><b>为什么分两步</b>：
 * <ol>
 *   <li>识别必然有推断项（价格、库存、安全库存），不能让模型直接写库；</li>
 *   <li>货号/条码重复、必填项缺失要拦在人工确认之前；</li>
 *   <li>上架在本系统就是 {@code lc_product.status=ACTIVE}（{@code lc_store_product} 为空表，
 *       全仓零读取，见 {@link StoreShelfService} 头注释），所以「建档 + ACTIVE」= 真上架，
 *       不需要再造一张门店级货架表。</li>
 * </ol>
 * </p>
 *
 * <p><b>鉴权</b>：类级 {@code @RequireAppRole(OPERATOR)}——店长/店员可建档，导购不可。</p>
 */
@RestController
@RequestMapping("/merchant/api/app/product-intake")
@RequireAppRole(RequireAppRole.Level.OPERATOR)
public class MerchantAppProductIntakeController {

    private static final Logger log = LoggerFactory.getLogger(MerchantAppProductIntakeController.class);

    private final AgentRouter agentRouter;
    private final MerchantProductRepository productRepo;
    private final StoreShelfService shelfService;
    private final CategoryRepository categoryRepo;

    /** lc_category 现有分类都挂在站点 1（MerchantCategoryController 同样硬编码），AI 建档沿用同一口径 */
    private static final long CATEGORY_SITE_ID = 1L;

    /**
     * 「眼镜类型 → 门店分类」的关键词表：AI 给出的分类名不在库里时，用它挑最接近的已有分类给用户选。
     * 键是门店分类名，值是该门类商品的常见词（按命中个数打分）。
     */
    private static final String[][] CATEGORY_HINTS = {
            {"近视镜", "近视,光学,镜框,镜架,全框,半框,无框,板材,TR,titanium,钛,合金,平光,防蓝光,渐进,双光,学生,儿童,青少年,配镜,镜片,单光,非球面,球面"},
            {"太阳镜", "太阳,墨镜,偏光,遮阳,uv,开车,驾驶,时尚,潮"},
            {"老花镜", "老花,老视,中老年,抗疲劳,渐进多焦,看近"},
            {"隐形眼镜", "隐形,美瞳,软性,角膜,硅水凝胶,日抛,月抛,护理液,护理,双氧水,镜布,镜盒,配件"},
            {"运动镜", "运动,骑行,跑步,篮球,足球,游泳,滑雪,钓鱼,户外,防护"},
    };

    @Value("${app.public.base:https://lenscabin.com}")
    private String publicBase;

    public MerchantAppProductIntakeController(AgentRouter agentRouter,
                                              MerchantProductRepository productRepo,
                                              StoreShelfService shelfService,
                                              CategoryRepository categoryRepo) {
        this.agentRouter = agentRouter;
        this.productRepo = productRepo;
        this.shelfService = shelfService;
        this.categoryRepo = categoryRepo;
    }

    /**
     * 识别附件 / 文字 → 后台商品字段草稿（不落库）。
     * <p>body: {@code {text, imageUrl, imageUrls[], pdfUrls[], excelUrls[]}}</p>
     */
    @PostMapping("/draft")
    public Map<String, Object> draft(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        r.put("success", false);
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                r.put("message", "登录态缺失门店");
                return r;
            }

            String text = str(body.get("text"));
            List<String> images = urls(body.get("imageUrls"));
            String one = str(body.get("imageUrl"));
            if (!one.isEmpty() && !images.contains(one)) images.add(0, one);
            List<String> pdfs = urls(body.get("pdfUrls"));
            List<String> excels = urls(body.get("excelUrls"));
            /* Word 与 Excel 共用同一条文档解析通道，BaseAgentPlugin 按扩展名分派：
               .docx 走 POI 正文/表格，表格走 Excel 解析，避免 Word 清单被静默丢掉。 */
            excels.addAll(urls(body.get("wordUrls")));
            excels.addAll(urls(body.get("docxUrls")));
            /* 2026-11-24：样册/目录默认走批量（一款一张卡）。前端传 batch=false 可回到单款。
               maxItems 控制一次最多出几款，pdfRasterPages 控制画册渲染页数。 */
            boolean batch = !"false".equals(String.valueOf(body.get("batch")));
            int maxItems = intOf(body.get("maxItems"), 12);
            maxItems = Math.max(1, Math.min(24, maxItems));
            /* 2026-11-25：样册页数多于一批时，前端点「继续识别后面的页」会带 pageFrom（1 起算） */
            int pageFrom = intOf(body.get("pageFrom"), 1);
            if (pageFrom < 1) pageFrom = 1;

            if (text.isEmpty() && images.isEmpty() && pdfs.isEmpty() && excels.isEmpty()) {
                r.put("message", "没有收到图片、文档或文字");
                return r;
            }

            // 模型侧只吃绝对 http(s) 地址，/merchant/ai-files/... 必须补全（坑 #197）
            images = absolutize(images);
            /* PDF/Excel 不进多模态，只由 BaseAgentPlugin#enhanceInputWithPdf 抽文本，
               它按「/merchant/ai-files/」前缀映射本地目录，所以这里必须保持相对路径。 */
            pdfs = relDocPath(pdfs);
            excels = relDocPath(excels);

            /* 2026-11-29：让模型知道本店已有分类，优先归入现成的，减少「又造一个同义分类」 */
            List<Category> cats = liveCategories();
            if (!cats.isEmpty()) {
                StringBuilder names = new StringBuilder();
                for (Category c : cats) {
                    if (names.length() > 0) names.append("、");
                    names.append(c.getName());
                }
                text = text + "\n（本店已有商品分类：" + names
                        + "。categoryName 优先填其中一个；都不合适再给新分类名）";
            }

            AgentRequest ar = new AgentRequest();
            ar.setAgentType("PRODUCT_INTAKE");
            /* 只发附件不带文字时（App 里直接选照片/样册就是这种情况），
               AgentRouter 的 EMPTY_INPUT 闸门会把请求拦掉（实测「请求被拦截：输入内容为空」），
               所以这里补一句默认意图，让边界校验有内容可判。 */
            if (text.isEmpty()) {
                if (!images.isEmpty()) text = "请识别这张商品照片，按后台商品字段整理成建档表单";
                else if (!pdfs.isEmpty()) text = batch
                        ? "请按这份品牌样册逐款识别，每一款商品出一份建档表单"
                        : "请按这份品牌样册给第一款商品建档，按后台商品字段整理成表单";
                else if (!excels.isEmpty()) text = batch
                        ? "请按这份目录/报价表/Word 清单逐款识别，每一款商品出一份建档表单"
                        : "请按这份目录/报价表/Word 清单给第一款商品建档，按后台商品字段整理成表单";
            }
            ar.setUserInput(text);
            ar.setStoreId(storeId);
            ar.setFactoryId(shelfService.factoryIdOf(storeId));
            ar.setUserId(MerchantAppContext.currentStaffId());
            ar.setUsername(MerchantAppContext.currentRealName());
            ar.setUserRole(MerchantAppContext.currentRole());
            ar.setSource("APP");
            /* 2026-11-25：批量一次 12 款、每款二十来个字段，4000 token 会被截断
               （实测 finish_reason=length，JSON 断在半截，解析失败）→ 放到 8000。 */
            ar.setMaxTokens(batch ? 8000 : 1600);
            ar.getContext().put("batch", batch);
            ar.getContext().put("maxItems", maxItems);
            /* 画册一页常有一两款：批量时多渲染几页，否则只出前 4 页那几款。 */
            ar.getContext().put("pdfRasterPages", batch ? Math.min(24, Math.max(6, maxItems)) : 4);
            ar.getContext().put("pdfPageFrom", pageFrom);
            for (String u : images) ar.getImageUrls().add(u);
            for (String u : pdfs) ar.getPdfUrls().add(u);
            for (String u : excels) ar.getExcelUrls().add(u);

            AgentResponse resp = agentRouter.route(ar);
            if (!resp.isSuccess()) {
                r.put("message", resp.getErrorMessage() != null && !resp.getErrorMessage().isEmpty()
                        ? resp.getErrorMessage() : resp.getMessage());
                return r;
            }

            Map<String, Object> draft = resp.getDraftData() == null ? new HashMap<>() : resp.getDraftData();
            Object fields = draft.get("fields");
            if (!(fields instanceof Map)) {
                r.put("message", "识别结果为空，换个角度重拍或补一句文字说明");
                return r;
            }

            /* 反过来还原每款的正面照：模型只给 imageIndex（图N），这里映射回真实 URL。
               注意 ar.getImageUrls() 在 PDF 渲染兜底后已被追加页图，和模型看到的顺序一致。 */
            List<Map<String, Object>> items = new ArrayList<>();
            Object rawItems = draft.get("items");
            List<?> list = rawItems instanceof List ? (List<?>) rawItems : null;
            /* AgentRouter 会复制请求，PDF 兜底渲染出来的页图不在 ar.imageUrls 里，
               从 BaseAgentPlugin 的线程变量取回来，按「用户图 → 页图」顺序拼成模型看到的完整序列。 */
            List<String> seenUrls = new ArrayList<>();
            if (ar.getImageUrls() != null) seenUrls.addAll(ar.getImageUrls());
            seenUrls.addAll(BaseAgentPlugin.takeLastRasterPages());
            int boxed = 0;
            if (list != null) {
                for (Object o : list) {
                    if (!(o instanceof Map)) continue;
                    Map<String, Object> src = (Map<String, Object>) o;
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("fields", src.get("fields"));
                    item.put("confidence", src.get("confidence"));
                    item.put("missing", src.get("missing"));
                    item.put("notes", src.get("notes"));
                    int idx = 0;
                    Object ii = src.get("imageIndex");
                    if (ii instanceof Number) idx = ((Number) ii).intValue();
                    String url = (idx >= 1 && idx <= seenUrls.size()) ? seenUrls.get(idx - 1) : "";
                    if (url.isEmpty() && list.size() == 1 && !seenUrls.isEmpty()) {
                        url = seenUrls.get(0);   // 只有一款时没给 index 也不至于丢图
                    }
                    item.put("imageUrl", url);
                    item.put("category", categoryOf(item, cats));
                    Object pb = src.get("photoBox");
                    if (pb instanceof List && ((List<?>) pb).size() == 4) {
                        item.put("_box", ((List<?>) pb).stream()
                                .mapToDouble(x -> x instanceof Number ? ((Number) x).doubleValue() : 0d)
                                .toArray());
                        item.put("_pageNo", pageNoOf(url));
                        boxed++;
                    }
                    items.add(item);
                }
            }
            if (items.isEmpty()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("fields", fields);
                item.put("confidence", draft.get("confidence"));
                item.put("missing", draft.get("missing"));
                item.put("notes", draft.get("notes"));
                item.put("imageUrl", seenUrls.isEmpty() ? "" : seenUrls.get(0));
                item.put("category", categoryOf(item, cats));
                items.add(item);
            }

            /* 2026-11-29：按 AI 给的框，从 PDF 原页裁出「正面、镜腿打开」的单款照当主图 */
            log.info("[商品建档] 识别 {} 款，带 photoBox 的 {} 款", items.size(), boxed);
            cropMainShots(items, pdfs);

            r.put("success", true);
            r.put("fields", fields);
            r.put("items", items);
            r.put("count", items.size());
            /* 2026-11-25：这次读的是第几页到第几页、整册还有没有下一页（「继续识别」按钮要用） */
            int[] win = BaseAgentPlugin.takeLastPdfWindow();
            if (win != null) {
                Map<String, Object> pages = new LinkedHashMap<>();
                pages.put("from", win[0]);
                pages.put("to", win[1]);
                pages.put("total", win[2]);
                boolean hasMore = win[1] < win[2];
                pages.put("hasMore", hasMore);
                if (hasMore) pages.put("nextFrom", win[1] + 1);
                r.put("pages", pages);
            }
            r.put("confidence", draft.get("confidence"));
            r.put("missing", draft.get("missing"));
            r.put("notes", draft.get("notes"));
            r.put("imageUrl", items.get(0).get("imageUrl"));
            r.put("message", resp.getMessage());
            return r;
        } catch (Exception e) {
            log.error("[商品建档] 识别失败", e);
            r.put("message", "识别失败：" + e.getMessage());
            return r;
        }
    }

    /**
     * 用户确认表单 → 建档 + 上架。
     * <p>body: {@code {fields:{...}, shelf:true}}</p>
     */
    @PostMapping("/confirm")
    @SuppressWarnings("unchecked")
    public Map<String, Object> confirm(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        r.put("success", false);
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                r.put("message", "登录态缺失门店");
                return r;
            }
            Object fObj = body.get("fields");
            if (!(fObj instanceof Map)) {
                r.put("message", "表单为空，请重新识别");
                return r;
            }
            Map<String, Object> f = (Map<String, Object>) fObj;

            String name = str(f.get("name"));
            String productNo = str(f.get("productNo"));
            /* 硬规则兜底：用户在确认页手改过名称也不放过，落库前再归一次「型号 编号」；
               没有型号/编号时保留原名，不编造。 */
            String[] naming = ProductNamingRule.apply(
                    str(f.get("model")), str(f.get("code")), name, productNo);
            name = naming[0];
            productNo = naming[1];
            f.put("name", name);
            f.put("productNo", productNo);
            f.put("model", naming[2]);
            f.put("code", naming[3]);
            if (name.isEmpty()) {
                r.put("message", "商品名称不能为空");
                return r;
            }
            BigDecimal retail = dec(f.get("retailPrice"));
            if (retail == null || retail.compareTo(BigDecimal.ZERO) <= 0) {
                r.put("message", "零售价必须大于 0");
                return r;
            }

            Long factoryId = shelfService.factoryIdOf(storeId);
            if (!productNo.isEmpty()) {
                for (MerchantProduct p : productRepo.findByFactoryId(factoryId)) {
                    if (productNo.equalsIgnoreCase(nz(p.getProductNo()))) {
                        r.put("message", "货号已存在：商品 #" + p.getId() + " " + nz(p.getName()) + "，换个货号或直接改那款商品");
                        r.put("existingProductId", p.getId());
                        return r;
                    }
                }
            }

            /* 2026-11-29：分类落库。body 带 categoryId＝用户选已有分类；
               带 createCategory＝用户同意把 AI 判断出来的新分类建到店里。 */
            Long categoryId = longOf(body.get("categoryId"));
            String createCategory = str(body.get("createCategory"));
            String categoryName = "";
            boolean categoryCreated = false;
            if (categoryId != null) {
                Category exist = categoryRepo.findById(categoryId).orElse(null);
                if (exist == null) categoryId = null;
                else categoryName = exist.getName();
            }
            if (categoryId == null && !createCategory.isEmpty()) {
                Category hit = findCategoryByName(createCategory);
                if (hit != null) {
                    categoryId = hit.getId();
                    categoryName = hit.getName();
                } else {
                    Category c = new Category();
                    c.setSiteId(CATEGORY_SITE_ID);
                    c.setName(createCategory.length() > 100 ? createCategory.substring(0, 100) : createCategory);
                    c.setCategoryType(categoryTypeOf(normalizeType(str(f.get("type")))));
                    c.setStatus("ACTIVE");
                    c.setSortOrder(nextCategorySort());
                    c.setNeedProcessing(true);
                    c.setDescription("AI 建档时自动创建");
                    categoryRepo.save(c);
                    categoryId = c.getId();
                    categoryName = c.getName();
                    categoryCreated = true;
                }
            }

            MerchantProduct p = new MerchantProduct();
            p.setFactoryId(factoryId);
            // 2027-01-01 门店隔离：拍照/录入建档商品归属当前门店，其它门店不可见
            p.setSourceStoreId(storeId);
            p.setName(name);
            p.setBrand(str(f.get("brand")));
            p.setType(normalizeType(str(f.get("type"))));
            p.setProductCategory(str(f.get("productCategory")));
            if (categoryId != null) p.setCategoryId(categoryId);
            p.setProductNo(productNo.isEmpty() ? null : productNo);
            p.setProductCode(productNo.isEmpty() ? "P" + System.currentTimeMillis() : productNo);
            p.setBarcode(emptyToNull(str(f.get("barcode"))));
            p.setMaterial(emptyToNull(str(f.get("material"))));
            p.setLensRefractiveIndex(emptyToNull(str(f.get("lensRefractiveIndex"))));
            p.setLensFunction(emptyToNull(str(f.get("lensFunction"))));
            p.setDegreeRange(emptyToNull(str(f.get("degreeRange"))));
            p.setUnit(defaultStr(str(f.get("unit")), "副"));
            p.setDescription(emptyToNull(str(f.get("description"))));
            p.setSeoKeywords(emptyToNull(str(f.get("seoKeywords"))));

            BigDecimal supply = dec(f.get("supplyPrice"));
            BigDecimal cost = dec(f.get("costPrice"));
            BigDecimal market = dec(f.get("marketPrice"));
            p.setSupplyPrice(supply == null ? BigDecimal.ZERO : supply);
            p.setCostPrice(cost == null ? (supply == null ? BigDecimal.ZERO : supply) : cost);
            p.setRetailPrice(retail);
            p.setMarketPrice(market == null ? retail : market);

            Integer stock = intv(f.get("stock"), 0);
            p.setStock(stock);
            p.setSafetyStock(intv(f.get("safetyStock"), 5));
            BigDecimal weight = dec(f.get("weight"));
            p.setWeight(weight == null ? BigDecimal.ZERO : weight);

            String scope = str(f.get("goodsScope"));
            p.setGoodsScope("shop_only".equals(scope) || "mall_only".equals(scope) ? scope : "both");
            Object need = f.get("needProcessing");
            p.setNeedProcessing(need instanceof Boolean ? (Boolean) need : true);

            // 颜色/尺寸没有独立列，按后台习惯进 specJson；京东类目属性也全部落这里，
            // 字段名与 product-form.html / admin frames form 的 spec_json 完全一致。
            Map<String, Object> spec = new LinkedHashMap<>();
            for (String k : new String[]{"gender", "face_shape", "scenario", "frame_feature",
                    "lens_shape", "frame_shape", "frame_style", "frame_material", "kind", "style", "crowd",
                    "sun_type", "rim", "lens_material", "reading_power", "lens_width", "bridge_width",
                    "temple_length", "frame_width", "lens_height"}) {
                String v = str(f.get(k));
                if (!v.isEmpty()) spec.put(k, v);
            }
            String color = str(f.get("color"));
            String size = str(f.get("size"));
            if (!color.isEmpty()) spec.put("color", color);
            if (!size.isEmpty()) spec.put("size", size);
            String refractive = str(f.get("lensRefractiveIndex"));
            if (!refractive.isEmpty()) spec.put("refractiveIndex", refractive);
            String lensFunc = str(f.get("lensFunction"));
            if (!lensFunc.isEmpty()) spec.put("lens_function", lensFunc);
            if (!spec.isEmpty()) p.setSpecJson(com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
                    .writeValueAsString(spec));
            if (!color.isEmpty()) p.setSeoKeywords(joinKeywords(p.getSeoKeywords(), color));

            String img = str(f.get("mainImage"));
            if (img.isEmpty()) img = str(body.get("imageUrl"));
            if (!img.isEmpty()) {
                p.setMainImage(img);
                p.setImages(img);
            }

            boolean shelf = !(body.get("shelf") instanceof Boolean) || Boolean.TRUE.equals(body.get("shelf"));
            p.setStatus(shelf ? StoreShelfService.STATUS_ACTIVE : StoreShelfService.STATUS_INACTIVE);
            p.setSortOrder(0);
            productRepo.save(p);

            r.put("success", true);
            r.put("productId", p.getId());
            r.put("status", p.getStatus());
            r.put("shelf", shelf);
            r.put("scopeNotice", shelfService.scopeNotice(factoryId));
            r.put("categoryId", categoryId);
            r.put("categoryName", categoryName);
            r.put("categoryCreated", categoryCreated);
            String catTxt = categoryName.isEmpty() ? ""
                    : "（分类：" + categoryName + (categoryCreated ? "，本次新建" : "") + "）";
            r.put("message", shelf
                    ? "已建档并上架：商品 #" + p.getId() + " " + p.getName() + catTxt
                    : "已建档（未上架）：商品 #" + p.getId() + " " + p.getName() + catTxt);
            log.info("[商品建档] 确认落库 store={} product={} name={} shelf={}", storeId, p.getId(), name, shelf);
            return r;
        } catch (Exception e) {
            log.error("[商品建档] 确认失败", e);
            r.put("message", "保存失败：" + e.getMessage());
            return r;
        }
    }

    // ==================== 小工具 ====================

    private List<String> absolutize(List<String> urls) {
        List<String> out = new ArrayList<>();
        for (String u : urls) {
            if (u == null || u.isEmpty()) continue;
            out.add(u.startsWith("/") ? publicBase + u : u);
        }
        return out;
    }

    /** 文档地址统一成 {@code /merchant/ai-files/...} 相对路径，Agent 才能定位本地文件抽文本 */
    private List<String> relDocPath(List<String> urls) {
        List<String> out = new ArrayList<>();
        for (String u : urls) {
            if (u == null || u.isEmpty()) continue;
            int idx = u.indexOf("/merchant/ai-files/");
            out.add(idx >= 0 ? u.substring(idx) : u);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private List<String> urls(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof List) {
            for (Object x : (List<?>) o) {
                String s = str(x);
                if (!s.isEmpty()) out.add(s);
            }
        } else {
            String s = str(o);
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private String normalizeType(String t) {
        String u = t == null ? "" : t.trim().toUpperCase();
        return switch (u) {
            case "FRAME", "LENS", "SUNGLASSES", "KIDS", "SPORTS", "READING", "OTHER" -> u;
            default -> MerchantProduct.TYPE_FRAME;
        };
    }

    // ==================== 眼镜类型 → 门店分类（2026-11-29） ====================

    /** 库里在用的分类（status 为空的老数据也算在用） */
    private List<Category> liveCategories() {
        List<Category> all = categoryRepo.findBySiteId(CATEGORY_SITE_ID);
        List<Category> out = new ArrayList<>();
        for (Category c : all) {
            if (c == null || c.getName() == null || c.getName().trim().isEmpty()) continue;
            String st = c.getStatus();
            if (st != null && !"ACTIVE".equalsIgnoreCase(st.trim())) continue;
            out.add(c);
        }
        return out;
    }

    private Category findCategoryByName(String name) {
        String n = norm(name);
        if (n.isEmpty()) return null;
        for (Category c : liveCategories()) {
            if (n.equals(norm(c.getName()))) return c;
        }
        return null;
    }

    /** 精确优先，其次互相包含（「太阳镜/偏光」能命中「太阳镜」） */
    private Category fuzzyCategory(String guess, List<Category> cats) {
        String g = norm(guess);
        if (g.isEmpty()) return null;
        for (Category c : cats) if (g.equals(norm(c.getName()))) return c;
        Category best = null;
        int bestLen = 0;
        for (Category c : cats) {
            String n = norm(c.getName());
            if (n.length() < 2 || g.length() < 2) continue;
            if (g.contains(n) || n.contains(g)) {
                if (n.length() > bestLen) { best = c; bestLen = n.length(); }
            }
        }
        return best;
    }

    /**
     * 分类不存在时给 1-2 个「放哪个分类更合适」的建议。
     * 先按关键词命中打分（看 AI 给的分类名 + 商品名称 + 镜片功能），全 0 时按类型兜底。
     */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> categorySuggestions(String guess, Map<String, Object> f, List<Category> cats) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (cats.isEmpty()) return out;
        String text = norm(guess + " " + str(f.get("name")) + " " + str(f.get("lensFunction"))
                + " " + str(f.get("description")) + " " + str(f.get("material")));

        List<Object[]> scored = new ArrayList<>();       // [score, category, 命中的词]
        for (Category c : cats) {
            String cn = norm(c.getName());
            int score = 0;
            String hitWords = "";
            for (String[] row : CATEGORY_HINTS) {
                if (!norm(row[0]).equals(cn)) continue;
                for (String kw : row[1].split(",")) {
                    String k = norm(kw);
                    if (k.isEmpty() || !text.contains(k)) continue;
                    score++;
                    hitWords = hitWords.isEmpty() ? kw : hitWords + "、" + kw;
                }
            }
            /* 分类名本身出现在 AI 判断或商品名里，加权重 */
            if (text.contains(cn)) { score += 3; }
            scored.add(new Object[]{score, c, hitWords});
        }
        scored.sort((a, b) -> ((Integer) b[0]).compareTo((Integer) a[0]));

        int take = 0;
        for (Object[] row : scored) {
            if (take >= 2) break;
            int score = (Integer) row[0];
            if (take > 0 && score == 0) break;          // 第一个之后不再凑数
            Category c = (Category) row[1];
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", c.getId());
            o.put("name", c.getName());
            String words = (String) row[2];
            o.put("reason", score > 0
                    ? (words.isEmpty() ? "门类相近" : "命中：" + words)
                    : fallbackReason(guess));
            out.add(o);
            take++;
        }
        if (out.isEmpty()) {                              // 关键词全不中：给一个兜底分类
            Category c = fallbackCategory(guess, cats);
            if (c != null) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", c.getId());
                o.put("name", c.getName());
                o.put("reason", fallbackReason(guess));
                out.add(o);
            }
        }
        return out;
    }

    private Category fallbackCategory(String guess, List<Category> cats) {
        String want = switch (norm(guess)) {
            case "太阳镜", "墨镜" -> "太阳镜";
            case "老花镜" -> "老花镜";
            case "隐形眼镜", "护理" -> "隐形眼镜";
            case "运动镜" -> "运动镜";
            default -> "近视镜";
        };
        for (Category c : cats) if (norm(c.getName()).equals(norm(want))) return c;
        return cats.get(0);
    }

    private String fallbackReason(String guess) {
        return guess.isEmpty() ? "同类商品，门店一般放这里" : "「" + guess + "」门类相近，门店一般放这里";
    }

    /** 把 AI 的 type 映射成 lc_category.categoryType（FRAME/LENS，其余按镜架算） */
    private String categoryTypeOf(String type) {
        return "LENS".equals(type) ? "LENS" : "FRAME";
    }

    private int nextCategorySort() {
        int max = 0;
        for (Category c : liveCategories()) {
            Integer s = c.getSortOrder();
            if (s != null && s > max) max = s;
        }
        return max + 1;
    }

    /** AI 的 type 兜底成眼镜类型（模型没给 wearType 时用） */
    private String wearTypeOf(String type) {
        return switch (type == null ? "" : type.toUpperCase()) {
            case "SUNGLASSES" -> "太阳镜";
            case "READING" -> "老花镜";
            case "KIDS" -> "儿童镜";
            case "SPORTS" -> "运动镜";
            case "LENS" -> "镜片";
            default -> "近视镜";
        };
    }

    /**
     * 给一款商品算出分类结论：
     * <p>{@code {wearType, guess, exists, id, name, options[]}}——
     * exists=true 表示店里已有同名分类，直接归入；false 表示缺这个分类，
     * options 是「不新建时放哪个已有分类」的建议。</p>
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> categoryOf(Map<String, Object> item, List<Category> cats) {
        Map<String, Object> f = item.get("fields") instanceof Map
                ? (Map<String, Object>) item.get("fields") : new LinkedHashMap<>();
        String wear = str(f.get("wearType"));
        if (wear.isEmpty()) wear = wearTypeOf(str(f.get("type")));
        String guess = str(f.get("categoryName"));
        if (guess.isEmpty()) guess = wear;

        Map<String, Object> c = new LinkedHashMap<>();
        c.put("wearType", wear);
        c.put("guess", guess);
        Category hit = fuzzyCategory(guess, cats);
        if (hit != null) {
            c.put("exists", true);
            c.put("id", hit.getId());
            c.put("name", hit.getName());
            c.put("options", new ArrayList<>());
            return c;
        }
        c.put("exists", false);
        c.put("id", null);
        c.put("name", guess);
        List<Map<String, Object>> opts = categorySuggestions(guess, f, cats);
        c.put("options", opts);
        if (!opts.isEmpty()) {
            c.put("suggestId", opts.get(0).get("id"));
            c.put("suggestName", opts.get(0).get("name"));
        }
        return c;
    }

    private String norm(String s) {
        if (s == null) return "";
        return s.replace(" ", "").replace("\u3000", "").replace("\n", "").toLowerCase();
    }

    private Long longOf(Object o) {
        BigDecimal d = dec(o);
        return d == null ? null : d.longValue();
    }

    // ==================== 单款正面照裁切（2026-11-29） ====================

    /**
     * 用 AI 给的归一化框，把每款从 PDF 原页裁出来当主图。
     * <p>用户要求：主图必须是「正面、镜腿打开」的那一副，不能再拿整页图（一页三款会串款）。
     * 渲染按 200DPI 重做一页，裁出来单款宽 600-900px，够小程序试戴用。</p>
     */
    private void cropMainShots(List<Map<String, Object>> items, List<String> pdfs) {
        String pdfLocal = pdfLocalPath(pdfs);
        java.util.Map<Integer, List<Map<String, Object>>> byPage = new java.util.LinkedHashMap<>();
        if (pdfLocal != null) {
            for (Map<String, Object> it : items) {
                Object pn = it.get("_pageNo");
                if (pn instanceof Number && ((Number) pn).intValue() > 0 && it.get("_box") instanceof double[]) {
                    byPage.computeIfAbsent(((Number) pn).intValue(), k -> new ArrayList<>()).add(it);
                }
            }
        }
        int ok = 0, seq = 0;
        for (Map.Entry<Integer, List<Map<String, Object>>> e : byPage.entrySet()) {
            /* 一页一页渲染：大画册 200DPI 整页位图很占堆，逐个裁完就释放（实测一次多页会 OOM） */
            java.awt.image.BufferedImage page = BaseAgentPlugin.renderPdfPageCapped(pdfLocal, e.getKey(), 1400);
            if (page == null) continue;
            for (Map<String, Object> it : e.getValue()) {
                seq++;
                double[] box = clampBox((double[]) it.get("_box"));
                if (!boxOk(box)) {
                    /* 框越界/尺寸离谱（模型偶尔会把某款放到页面外）→ 宁可不裁，留整页图让人工换 */
                    log.info("[商品建档] 框不合理跳过裁图: {}", java.util.Arrays.toString((double[]) it.get("_box")));
                    continue;
                }
                java.awt.image.BufferedImage raw = BaseAgentPlugin.cropByBox(page, box);
                java.awt.image.BufferedImage crop = BaseAgentPlugin.tidyShot(raw);
                /* 收拾完比原框小了一大圈，说明主体没量准（可能只圈到一片镜片），退回原框，宁带背景不切坏 */
                if (raw != null && crop != null
                        && (crop.getWidth() < raw.getWidth() * 0.6 || crop.getHeight() < raw.getHeight() * 0.5)) {
                    crop = raw;
                }
                if (crop == null) continue;
                String rel = BaseAgentPlugin.saveProductShot(crop, "shot", "p" + e.getKey() + "_" + seq);
                if (rel.isEmpty()) continue;
                it.put("imageUrl", publicBase + "/merchant/ai-files/" + rel);
                it.put("imageCropped", true);
                ok++;
            }
            page = null;
        }
        if (!byPage.isEmpty()) log.info("[商品建档] 裁图页={}，成功 {} 款", byPage.keySet(), ok);
        for (Map<String, Object> it : items) {
            it.remove("_box");
            it.remove("_pageNo");
        }
    }

    /** 把 AI 给的归一化框收回页面内；框明显不合法（越界、过大过小）时由 boxOk 判掉 */
    private static double[] clampBox(double[] b) {
        if (b == null || b.length != 4) return null;
        double x = Math.max(0, Math.min(0.98, b[0]));
        double y = Math.max(0, Math.min(0.98, b[1]));
        double w = Math.max(0.02, Math.min(0.98 - x, b[2]));
        double h = Math.max(0.02, Math.min(0.98 - y, b[3]));
        return new double[]{x, y, w, h};
    }

    /**
     * 2026-11-29：框合法性。单副眼镜在样册页上大约占宽 0.25-0.6、高 0.12-0.35；
     * 超出这个范围（例如模型把某款放到 y=0.85、直接把框顶到页脚外）就不裁，宁可整页留给人看。
     */
    private static boolean boxOk(double[] b) {
        if (b == null) return false;
        if (b[2] < 0.12 || b[2] > 0.80) return false;
        if (b[3] < 0.06 || b[3] > 0.50) return false;
        if (b[0] + b[2] > 0.995 || b[1] + b[3] > 0.995) return false;
        return true;
    }

    /** 从页图 URL 里取页码：..._p12.jpg → 12；不是页图返回 0 */
    private int pageNoOf(String url) {
        if (url == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("_p(\\d+)\\.jpg").matcher(url);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** /merchant/ai-files/... 或 app/... → 服务器本地 PDF 路径（不存在返回 null） */
    private String pdfLocalPath(List<String> pdfs) {
        if (pdfs == null) return null;
        for (String p : pdfs) {
            if (p == null || p.isEmpty()) continue;
            int i = p.indexOf("/merchant/ai-files/");
            String rel = i >= 0 ? p.substring(i + "/merchant/ai-files/".length())
                    : (p.startsWith("app/") || p.startsWith("docs/") ? p : "");
            if (rel.isEmpty()) continue;
            java.io.File f = new java.io.File("/opt/lenscabin/uploads/ai/" + rel);
            if (f.exists()) return f.getAbsolutePath();
        }
        return null;
    }

    private String joinKeywords(String a, String b) {
        if (a == null || a.isEmpty()) return b;
        return a.contains(b) ? a : a + "," + b;
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private String nz(String s) {
        return s == null ? "" : s.trim();
    }

    private String emptyToNull(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    private String defaultStr(String s, String d) {
        return s == null || s.isEmpty() ? d : s;
    }

    private BigDecimal dec(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return new BigDecimal(o.toString());
        try {
            String s = String.valueOf(o).trim();
            return s.isEmpty() ? null : new BigDecimal(s);
        } catch (Exception e) {
            return null;
        }
    }

    private Integer intv(Object o, int def) {
        BigDecimal d = dec(o);
        return d == null ? def : d.intValue();
    }

    private int intOf(Object o, int def) {
        Integer v = intv(o, def);
        return v == null ? def : v;
    }
}
