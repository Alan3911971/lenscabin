package com.lenscabin.saas.service;

import com.lenscabin.common.entity.PrintTemplate;
import com.lenscabin.common.repository.PrintTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 打印模板服务
 *
 * 模板管理、变量替换、HTML 渲染、默认模板初始化。
 *
 * 模板使用 {{变量名}} 作为占位符，
 * 渲染时自动替换为传入的数据。
 */
@Service
public class PrintTemplateService {

    private static final Logger log = LoggerFactory.getLogger(PrintTemplateService.class);

    private final PrintTemplateRepository templateRepo;

    /** 占位符正则: {{变量名}} */
    private static final Pattern VAR_PATTERN = Pattern.compile("\\{\\{\\s*(\\w+)\\s*}}");

    /** 各文档类型的默认模板变量 */
    private static final Map<String, String> DOC_TYPE_NAMES = Map.of(
        "SPECTACLE_ORDER", "配镜单",
        "PICKUP_SLIP", "取镜单",
        "PRICE_TAG", "价格标签",
        "MEMBER_CARD", "会员卡",
        "PRESCRIPTION", "验光处置单"
    );

    /** 各文档类型可用变量 */
    private static final Map<String, List<Map<String, String>>> DOC_VARIABLES = Map.of(
        "SPECTACLE_ORDER", List.of(
            Map.of("key", "orderNo", "label", "订单号"),
            Map.of("key", "customerName", "label", "客户姓名"),
            Map.of("key", "customerPhone", "label", "客户电话"),
            Map.of("key", "productName", "label", "商品名称"),
            Map.of("key", "frameName", "label", "镜架名称"),
            Map.of("key", "lensBrand", "label", "镜片品牌"),
            Map.of("key", "lensSpec", "label", "镜片规格"),
            Map.of("key", "lensType", "label", "镜片类型"),
            Map.of("key", "sphLeft", "label", "左眼球镜(SPH)"),
            Map.of("key", "sphRight", "label", "右眼球镜(SPH)"),
            Map.of("key", "cylLeft", "label", "左眼散光(CYL)"),
            Map.of("key", "cylRight", "label", "右眼散光(CYL)"),
            Map.of("key", "axisLeft", "label", "左眼轴位(AXIS)"),
            Map.of("key", "axisRight", "label", "右眼轴位(AXIS)"),
            Map.of("key", "hasAstigmatism", "label", "是否散光"),
            Map.of("key", "pd", "label", "瞳距(PD)"),
            Map.of("key", "totalAmount", "label", "总金额"),
            Map.of("key", "deposit", "label", "定金"),
            Map.of("key", "createdAt", "label", "下单日期"),
            Map.of("key", "storeName", "label", "门店名称"),
            Map.of("key", "storePhone", "label", "门店电话"),
            Map.of("key", "storeAddress", "label", "门店地址")
        ),
        "PICKUP_SLIP", List.of(
            Map.of("key", "customerName", "label", "客户姓名"),
            Map.of("key", "orderNo", "label", "订单号"),
            Map.of("key", "productName", "label", "商品名称"),
            Map.of("key", "storeName", "label", "门店名称"),
            Map.of("key", "storeAddress", "label", "门店地址"),
            Map.of("key", "createdAt", "label", "日期"),
            Map.of("key", "remark", "label", "备注")
        ),
        "PRICE_TAG", List.of(
            Map.of("key", "productName", "label", "商品名称"),
            Map.of("key", "frameName", "label", "镜架名称"),
            Map.of("key", "price", "label", "价格"),
            Map.of("key", "originalPrice", "label", "原价"),
            Map.of("key", "barcode", "label", "条码")
        )
    );

    public PrintTemplateService(PrintTemplateRepository templateRepo) {
        this.templateRepo = templateRepo;
    }

    // ====== 初始化和默认模板 ======

    /**
     * 为门店初始化默认打印模板
     */
    @Transactional
    public void initStoreTemplates(Long storeId) {
        for (String docType : DOC_TYPE_NAMES.keySet()) {
            if (templateRepo.findByStoreIdAndDocTypeAndIsDefaultTrue(storeId, docType).isEmpty()) {
                PrintTemplate t = createDefaultTemplate(storeId, docType);
                templateRepo.save(t);
            }
        }
        log.info("[Print] 门店 {} 默认打印模板初始化完成", storeId);
    }

    private PrintTemplate createDefaultTemplate(Long storeId, String docType) {
        PrintTemplate t = new PrintTemplate();
        t.setStoreId(storeId);
        t.setDocType(docType);
        t.setTemplateName(DOC_TYPE_NAMES.getOrDefault(docType, docType) + "（默认）");
        t.setDescription("系统默认" + DOC_TYPE_NAMES.getOrDefault(docType, docType) + "模板");
        t.setPageWidth(210);
        t.setPageHeight(297);
        t.setDefault(true);
        t.setHtmlContent(getDefaultHtml(docType));
        t.setCssContent(getDefaultCss());
        t.setAvailableVariables(getVariablesJson(docType));
        return t;
    }

    // ====== 模板管理 ======

    public List<PrintTemplate> getTemplates(Long storeId, String docType) {
        if (docType != null && !docType.isBlank()) {
            return templateRepo.findByStoreIdAndDocTypeOrderByCreatedAtDesc(storeId, docType);
        }
        return templateRepo.findByStoreIdOrderByDocTypeAsc(storeId);
    }

    @Transactional
    public PrintTemplate saveTemplate(PrintTemplate template) {
        if (template.getId() == null) {
            template.setAvailableVariables(getVariablesJson(template.getDocType()));
        }
        return templateRepo.save(template);
    }

    @Transactional
    public void deleteTemplate(Long id) {
        templateRepo.deleteById(id);
    }

    @Transactional
    public PrintTemplate setDefault(Long storeId, String docType, Long templateId) {
        // 清除该类型的默认标记
        List<PrintTemplate> existing = templateRepo.findByStoreIdAndDocTypeOrderByCreatedAtDesc(storeId, docType);
        for (PrintTemplate t : existing) {
            t.setDefault(t.getId().equals(templateId));
            templateRepo.save(t);
        }
        return templateRepo.findById(templateId).orElse(null);
    }

    // ====== 模板渲染 ======

    /**
     * 渲染模板 -- 将数据填充到模板 HTML
     *
     * @param templateId 模板ID
     * @param data       数据 map
     * @return 完整的打印 HTML
     */
    public String render(Long templateId, Map<String, String> data) {
        PrintTemplate t = templateRepo.findById(templateId).orElse(null);
        if (t == null) return "<p>模板不存在</p>";

        String html = t.getHtmlContent();
        String css = t.getCssContent() != null ? t.getCssContent() : "";

        // 替换占位符
        Matcher m = VAR_PATTERN.matcher(html);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String varName = m.group(1);
            String value = data != null ? data.getOrDefault(varName, "") : "";
            m.appendReplacement(sb, Matcher.quoteReplacement(escapeHtml(value)));
        }
        m.appendTail(sb);
        String rendered = sb.toString();

        // 组装完整 HTML
        return "<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"UTF-8\">"
                + "<style>" + css + "@media print{body{width:" + t.getPageWidth()
                + "mm;margin:0 auto;padding:10mm;}}</style></head><body>" + rendered + "</body></html>";
    }

    /**
     * 获取模板可用变量列表
     */
    public List<Map<String, String>> getVariables(String docType) {
        return DOC_VARIABLES.getOrDefault(docType, List.of());
    }

    public static Map<String, String> getDocTypeNames() {
        return DOC_TYPE_NAMES;
    }

    // ====== 默认模板 HTML ======

    private String getDefaultHtml(String docType) {
        return switch (docType) {
            case "SPECTACLE_ORDER" -> """
                <div class="print-header">
                    <h1>{{storeName}}</h1>
                    <h2>配镜单</h2>
                    <p class="order-no">订单号: {{orderNo}}</p>
                </div>
                <div class="print-body">
                    <table class="info-table">
                        <tr><td class="label">客户姓名</td><td>{{customerName}}</td><td class="label">电话</td><td>{{customerPhone}}</td></tr>
                        <tr><td class="label">商品</td><td>{{productName}}</td><td class="label">镜架</td><td>{{frameName}}</td></tr>
                        <tr><td class="label">镜片品牌</td><td>{{lensBrand}}</td><td class="label">镜片规格</td><td>{{lensSpec}}</td></tr>
                        <tr><td class="label">镜片类型</td><td colspan="3">{{lensType}}</td></tr>
                    </table>
                    <table class="prescription-table">
                        <thead><tr><th></th><th>球镜(SPH)</th><th>散光(CYL)</th><th>轴位(AXIS)</th></tr></thead>
                        <tbody>
                            <tr><td class="label">左眼</td><td>{{sphLeft}}</td><td>{{cylLeft}}</td><td>{{axisLeft}}</td></tr>
                            <tr><td class="label">右眼</td><td>{{sphRight}}</td><td>{{cylRight}}</td><td>{{axisRight}}</td></tr>
                        </tbody>
                    </table>
                    <table class="info-table">
                        <tr><td class="label">是否散光</td><td>{{hasAstigmatism}}</td><td class="label">瞳距(PD)</td><td>{{pd}}</td></tr>
                    </table>
                    <table class="amount-table">
                        <tr><td class="label">总金额</td><td class="value">{{totalAmount}}</td></tr>
                        <tr><td class="label">定金</td><td class="value">{{deposit}}</td></tr>
                    </table>
                    <p class="date">日期: {{createdAt}}</p>
                </div>
                <div class="print-footer">
                    <p>{{storeName}} | {{storePhone}} | {{storeAddress}}</p>
                </div>
                """;
            case "PICKUP_SLIP" -> """
                <div class="print-header">
                    <h1>{{storeName}}</h1>
                    <h2>取镜单</h2>
                </div>
                <div class="print-body">
                    <p>尊敬的 <strong>{{customerName}}</strong>，您的眼镜已配好，请凭此单到店取镜。</p>
                    <table class="info-table">
                        <tr><td class="label">订单号</td><td>{{orderNo}}</td></tr>
                        <tr><td class="label">商品</td><td>{{productName}}</td></tr>
                        <tr><td class="label">门店</td><td>{{storeName}}</td></tr>
                        <tr><td class="label">地址</td><td>{{storeAddress}}</td></tr>
                        <tr><td class="label">日期</td><td>{{createdAt}}</td></tr>
                    </table>
                    <p class="remark">{{remark}}</p>
                </div>
                <div class="print-footer">
                    <p>{{storeName}} | {{storePhone}}</p>
                </div>
                """;
            case "PRICE_TAG" -> """
                <div class="price-tag">
                    <h3>{{productName}}</h3>
                    <p class="frame-name">{{frameName}}</p>
                    <p class="original-price" th:if="{{originalPrice}}">原价: ¥{{originalPrice}}</p>
                    <p class="price">¥{{price}}</p>
                    <p class="barcode">{{barcode}}</p>
                </div>
                """;
            default -> "<div><h2>" + DOC_TYPE_NAMES.getOrDefault(docType, "文档") + "</h2><p>内容{{content}}</p></div>";
        };
    }

    private String getDefaultCss() {
        return """
            body { font-family: 'Noto Sans SC', 'Microsoft YaHei', sans-serif; color: #333; line-height: 1.6; }
            .print-header { text-align: center; margin-bottom: 20px; padding-bottom: 15px; border-bottom: 2px solid #333; }
            .print-header h1 { font-size: 18px; margin: 0; }
            .print-header h2 { font-size: 16px; margin: 5px 0; }
            .order-no { font-size: 12px; color: #666; }
            .print-body { margin-bottom: 20px; }
            .print-footer { text-align: center; font-size: 11px; color: #999; border-top: 1px solid #ddd; padding-top: 10px; }
            table { width: 100%; border-collapse: collapse; margin: 10px 0; }
            table.info-table td { padding: 6px 8px; border: 1px solid #ddd; font-size: 13px; }
            .label { font-weight: bold; background: #f9f9f9; width: 80px; }
            .value { font-weight: bold; font-size: 15px; }
            .prescription-table th, .prescription-table td { padding: 6px 8px; border: 1px solid #ddd; text-align: center; font-size: 13px; }
            .amount-table td { padding: 8px; border: 1px solid #ddd; }
            .date { text-align: right; font-size: 12px; color: #999; margin-top: 15px; }
            .remark { font-size: 12px; color: #666; margin-top: 10px; padding: 8px; background: #f5f5f5; border-radius: 4px; }
            .price-tag { text-align: center; padding: 20px; }
            .price-tag h3 { font-size: 14px; }
            .frame-name { font-size: 12px; color: #666; }
            .price { font-size: 24px; font-weight: bold; color: #e74c3c; }
            .original-price { font-size: 12px; color: #999; text-decoration: line-through; }
            .barcode { font-size: 10px; color: #999; margin-top: 5px; }
            @media print { .no-print { display: none; } }
            """;
    }

    private String getVariablesJson(String docType) {
        List<Map<String, String>> vars = DOC_VARIABLES.get(docType);
        if (vars == null) return "[]";
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(vars);
        } catch (Exception e) {
            return "[]";
        }
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace("\"", "&quot;");


    }
}
