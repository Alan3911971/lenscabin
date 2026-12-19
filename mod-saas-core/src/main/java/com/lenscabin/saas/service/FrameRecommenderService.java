package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.MerchantProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 眼镜推荐服务
 *
 * 根据脸型分析结果 + 用户已选人群/镜种，从商家商品库（lc_merchant_product）中推荐适合的眼镜。
 * 推荐逻辑:
 *   0. 先按「可试戴性 + 人群 + 镜种」硬过滤（见 {@link #accepts}），不符合的直接不进候选池
 *   1. 再按 spec_json.shape（中文形状）映射为英文形状，匹配 FaceAnalyzerService.FACE_TO_FRAME
 *   2. 按匹配度排序返回
 *
 * 2026-12-13 修复缺陷：原实现只判 type=FRAME 或 product_category=镜框，导致
 *   - type=KIDS 且 category=镜框 的儿童镜被放行，成人也会被推荐儿童镜；
 *   - type 为空的太阳镜（如「时尚猫眼太阳镜」type 为空、category=FRAME）与普通镜框无法区分，
 *     选墨镜同样推近视镜；
 *   - 镜片 / 礼包等非镜框商品可能被补位逻辑塞进列表。
 * 现改为统一解析「商品类别 kind」后再按已选条件过滤；type 为空的商品用名称/品类关键词兜底识别。
 */
@Service
public class FrameRecommenderService {

    private static final Logger log = LoggerFactory.getLogger(FrameRecommenderService.class);

    private final MerchantProductRepository productRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 静态判定用（kindOf 需在无实例场景下解析 spec_json） */
    private static final ObjectMapper KIND_OM = new ObjectMapper();

    /** 商品类别（由 type / product_category / 名称 归一化得出，比裸 type 可靠） */
    public static final String KIND_FRAME = "FRAME";           // 成人镜框
    public static final String KIND_KIDS = "KIDS";             // 儿童镜
    public static final String KIND_SUNGLASSES = "SUNGLASSES"; // 墨镜/太阳镜
    public static final String KIND_SPORTS = "SPORTS";         // 运动镜/泳镜
    public static final String KIND_READING = "READING";       // 老花镜
    public static final String KIND_LENS = "LENS";             // 镜片（不可试戴）
    public static final String KIND_OTHER = "OTHER";           // 礼包/服务/其他（不可试戴）

    /** 允许出现在试戴推荐里的类别；镜片、礼包、服务一律排除 */
    private static final Set<String> TRYABLE = Set.of(
            KIND_FRAME, KIND_KIDS, KIND_SUNGLASSES, KIND_SPORTS, KIND_READING);

    private static final String[] KW_KIDS = {"儿童", "小孩", "宝宝", "青少年"};
    private static final String[] KW_SUN = {"墨镜", "太阳镜", "偏光", "遮阳", "蛤蟆镜"};
    private static final String[] KW_SPORTS = {"泳镜", "运动镜", "骑行镜", "篮球镜"};
    private static final String[] KW_READING = {"老花", "渐进多焦点", "阅读镜"};
    /** 非实物商品（礼包/服务/券），不可试戴 */
    private static final String[] KW_NOT_GOODS = {"礼包", "赠品", "服务", "护理", "代金券", "验光券", "套餐"};

    /** 中文镜框形状 → 英文形状（FACE_TO_FRAME 使用英文） */
    private static final Map<String, String> SHAPE_EN = new HashMap<>();

    static {
        SHAPE_EN.put("方形", "SQUARE");
        SHAPE_EN.put("方框", "SQUARE");
        SHAPE_EN.put("方", "SQUARE");
        SHAPE_EN.put("矩形", "RECTANGLE");
        SHAPE_EN.put("圆框", "ROUND");
        SHAPE_EN.put("圆形", "ROUND");
        SHAPE_EN.put("圆", "ROUND");
        SHAPE_EN.put("椭圆", "OVAL");
        SHAPE_EN.put("猫眼", "CAT_EYE");
        SHAPE_EN.put("飞行员", "PILOT");
        SHAPE_EN.put("半框", "RECTANGLE");
        SHAPE_EN.put("眉线", "BROWLINE");
    }

    public FrameRecommenderService(MerchantProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    /**
     * 推荐眼镜（不带人群/镜种过滤，保持旧调用方兼容）
     */
    public List<Map<String, Object>> recommend(String faceShape, Long factoryId, int limit) {
        return recommend(faceShape, factoryId, limit, null, null);
    }

    /**
     * 推荐眼镜
     *
     * @param faceShape   脸型 (OVAL/ROUND/SQUARE/HEART/DIAMOND)
     * @param factoryId   商家ID（对应商品所属商家）
     * @param limit       返回数量上限
     * @param age         已选人群：children / adult / elder（可空，空=不限）
     * @param glassesType 已选镜种：myopia / sunglasses / swimming / children（可空，空=不限）
     * @return 推荐列表, 每项包含 frameId/frameName/mainImage/retailPrice + matchReason + score
     */
    public List<Map<String, Object>> recommend(String faceShape, Long factoryId, int limit,
                                               String age, String glassesType) {
        if (factoryId == null) return List.of();

        List<MerchantProduct> products = productRepository.findByFactoryIdAndStatus(factoryId, "ACTIVE");
        if (products == null || products.isEmpty()) {
            return List.of();
        }

        String ageKey = normalizeAge(age);
        String typeKey = normalizeType(glassesType);

        // 获取该脸型推荐的镜框形状
        List<String> recommendedShapes = FaceAnalyzerService.FACE_TO_FRAME
                .getOrDefault(faceShape == null ? "" : faceShape.toUpperCase(), List.of());

        List<ScoredProduct> scored = new ArrayList<>();
        int filteredOut = 0;

        for (MerchantProduct p : products) {
            // 0. 硬过滤：不可试戴 / 人群不符 / 镜种不符 → 不进候选池
            if (!accepts(p, ageKey, typeKey)) {
                filteredOut++;
                continue;
            }

            JsonNode spec = parseSpec(p.getSpecJson());
            String shapeCn = spec != null && spec.has("shape") ? spec.get("shape").asText() : "";
            String shapeEn = shapeCn != null ? SHAPE_EN.get(shapeCn.trim()) : null;

            int score = 0;
            List<String> reasons = new ArrayList<>();

            // 1. 镜框形状匹配该脸型的推荐形状
            if (shapeEn != null && recommendedShapes.contains(shapeEn)) {
                score += 30;
                reasons.add("适合" + FaceAnalyzerService.FACE_NAMES.getOrDefault(
                        faceShape == null ? "" : faceShape.toUpperCase(), "你的") + "脸型");
            }

            // 2. 有试戴图加分
            if (p.getMainImage() != null && !p.getMainImage().isEmpty()) {
                score += 10;
            }

            // 3. 有库存加分
            if (p.getStock() != null && p.getStock() > 0) {
                score += 10;
                reasons.add("有现货");
            }

            if (score > 0) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("frameId", p.getId());
                item.put("frameName", p.getName());
                item.put("frameShape", shapeCn);
                item.put("brand", p.getBrand());
                item.put("frameMaterial", spec != null && spec.has("material") ? spec.get("material").asText() : "");
                item.put("frameColor", spec != null && spec.has("color") ? spec.get("color").asText() : "");
                item.put("mainImage", p.getMainImage());
                item.put("retailPrice", p.getRetailPrice());
                item.put("kind", kindOf(p));
                item.put("matchReason", String.join("、", reasons));
                item.put("score", score);
                scored.add(new ScoredProduct(p, score, item));
            }
        }

        log.debug("推荐过滤 factoryId={} age={} type={} 候选{} 命中{} 排除{}",
                factoryId, ageKey, typeKey, products.size(), scored.size(), filteredOut);

        // 按评分降序排列
        scored.sort((a, b) -> Integer.compare(b.score, a.score));

        return scored.stream()
                .limit(limit > 0 ? limit : 10)
                .map(s -> s.item)
                .collect(Collectors.toList());
    }

    /**
     * 单个商品是否可进入本次推荐候选池。
     *
     * @param ageKey  已归一化人群（children/adult/elder/""）
     * @param typeKey 已归一化镜种（myopia/sunglasses/swimming/children/""）
     */
    public boolean accepts(MerchantProduct p, String ageKey, String typeKey) {
        String kind = kindOf(p);
        if (!TRYABLE.contains(kind)) return false;

        String a = ageKey == null ? "" : ageKey;
        String t = typeKey == null ? "" : typeKey;

        // 镜种选「儿童镜」等价于人群选儿童
        if ("children".equals(t)) a = "children";

        // 人群：儿童只要儿童镜；成人/老人不要儿童镜
        if ("children".equals(a) && !KIND_KIDS.equals(kind)) return false;
        if (("adult".equals(a) || "elder".equals(a)) && KIND_KIDS.equals(kind)) return false;

        // 镜种
        switch (t) {
            case "sunglasses":
                return KIND_SUNGLASSES.equals(kind);
            case "myopia":
                // 近视镜不推墨镜、不推老花
                return !KIND_SUNGLASSES.equals(kind) && !KIND_READING.equals(kind);
            case "children":
                return KIND_KIDS.equals(kind);
            case "swimming":
                return KIND_SPORTS.equals(kind);
            case "reading":
                return KIND_READING.equals(kind);
            case "":
                return true;
            default:
                // 后台自定义了未知类型：宁可空列表（前端提示暂无可试戴），也不拿错误品类凑数
                log.warn("未知镜种类型 [{}]，按无匹配处理", t);
                return false;
        }
    }

    /**
     * 归一化商品类别：type 优先，type 为空/不可靠时用 spec_json.age_group、品类与名称关键词兜底。
     * 真实数据里 type 可能为空（如「时尚猫眼太阳镜」type 为空、category=FRAME），
     * 仅靠 type 会把墨镜当普通镜框推荐。
     */
    public static String kindOf(MerchantProduct p) {
        String type = upper(p.getType());
        String category = p.getProductCategory() == null ? "" : p.getProductCategory().trim();
        String name = p.getName() == null ? "" : p.getName().trim();
        String hay = name + " " + category;
        String specAge = specAgeGroup(p.getSpecJson());

        // 1. 镜片 / 非实物先排除（礼包、服务、套餐），避免被当成镜框
        if (MerchantProduct.TYPE_LENS.equals(type) || category.contains("镜片")) return KIND_LENS;
        if (MerchantProduct.TYPE_OTHER.equals(type)) return KIND_OTHER;
        if (containsAny(hay, KW_NOT_GOODS)) return KIND_OTHER;

        // 2. 人群：spec_json.age_group 最权威，其次 type=KIDS，最后名称/品类关键词
        if (specAge.contains("儿童") || specAge.toLowerCase().contains("kid")) return KIND_KIDS;
        if (MerchantProduct.TYPE_KIDS.equals(type)) return KIND_KIDS;
        if (containsAny(hay, KW_KIDS)) return KIND_KIDS;

        // 3. 镜种：类型枚举优先，其次名称关键词（覆盖 type 为空的历史脏数据）
        if (MerchantProduct.TYPE_SUNGLASSES.equals(type)) return KIND_SUNGLASSES;
        if (containsAny(hay, KW_SUN)) return KIND_SUNGLASSES;
        if (MerchantProduct.TYPE_SPORTS.equals(type)) return KIND_SPORTS;
        if (containsAny(hay, KW_SPORTS)) return KIND_SPORTS;
        if (MerchantProduct.TYPE_READING.equals(type)) return KIND_READING;
        if (containsAny(hay, KW_READING)) return KIND_READING;

        // 4. 普通镜框
        if (MerchantProduct.TYPE_FRAME.equals(type)
                || "镜框".equals(category) || "FRAME".equalsIgnoreCase(category)) {
            return KIND_FRAME;
        }
        return KIND_OTHER;
    }

    /** 从 spec_json 读 age_group（取不到返回空串） */
    private static String specAgeGroup(String specJson) {
        if (specJson == null || specJson.isBlank()) return "";
        try {
            JsonNode spec = KIND_OM.readTree(specJson);
            return spec != null && spec.has("age_group") ? spec.get("age_group").asText("") : "";
        } catch (Exception e) {
            return "";
        }
    }

    /** 镜种归一化：同时接受前端 value（myopia/sunglasses…）与后台中文标签（近视镜/太阳镜…） */
    public static String normalizeType(String raw) {
        if (raw == null) return "";
        String v = raw.trim().toLowerCase();
        switch (v) {
            case "myopia": case "近视": case "近视镜": case "近视眼镜": return "myopia";
            case "sunglasses": case "sun": case "太阳镜": case "墨镜": return "sunglasses";
            case "swimming": case "泳镜": case "游泳镜": return "swimming";
            case "children": case "kids": case "儿童": case "儿童镜": return "children";
            case "reading": case "老花": case "老花镜": return "reading";
            default: return v;
        }
    }

    /** 人群归一化：children/adult/elder，兼容中文标签 */
    public static String normalizeAge(String raw) {
        if (raw == null) return "";
        String v = raw.trim().toLowerCase();
        switch (v) {
            case "children": case "child": case "kids": case "儿童": case "小孩": return "children";
            case "adult": case "成人": case "成年人": return "adult";
            case "elder": case "老人": case "老年": case "中老年": return "elder";
            default: return v;
        }
    }

    private static String upper(String s) {
        return s == null ? "" : s.trim().toUpperCase();
    }

    private static boolean containsAny(String hay, String[] kws) {
        for (String kw : kws) {
            if (hay.contains(kw)) return true;
        }
        return false;
    }

    /**
     * 获取推荐理由文案（前端展示用）
     */
    public String getRecommendationAdvice(String faceShape) {
        return FaceAnalyzerService.FACE_ADVICE.getOrDefault(faceShape.toUpperCase(),
                "选择适合您脸型的镜框，佩戴更舒适美观。");
    }

    private JsonNode parseSpec(String specJson) {
        if (specJson == null || specJson.isBlank()) return null;
        try {
            return objectMapper.readTree(specJson);
        } catch (Exception e) {
            return null;
        }
    }

    // 内部辅助类
    private static class ScoredProduct {
        final MerchantProduct product;
        final int score;
        final Map<String, Object> item;

        ScoredProduct(MerchantProduct product, int score, Map<String, Object> item) {
            this.product = product;
            this.score = score;
            this.item = item;
        }
    }
}
