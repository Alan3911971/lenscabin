package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 商家后台 — 多平台开店
 *
 * <p>2026-12-03：店主把 LensCabin 的商品搬到淘宝 / 京东 / 拼多多 / 抖店卖。
 *
 * <p>现实边界（不粉饰）：
 * <ul>
 *   <li>开店：四个平台都是资质审核制（营业执照、法人、类目资质、保证金），第三方系统无法代开，
 *       这里只给官方入驻入口和资料清单，不伪造“一键开店成功”。</li>
 *   <li>授权：真正的店铺授权需要各平台开放平台应用（AppKey/AppSecret）+ 商家 OAuth，
 *       没有应用就调不了商品发布接口，所以卡在「待接入」。</li>
 *   <li>发布：当前提供真实可用的商品包导出（xlsx），在平台商家后台用「批量发布/批量导入」上传；
 *       等 AppKey 到位再换成接口直发。</li>
 * </ul>
 */
@Controller
@RequestMapping("/merchant")
public class PlatformShopController {

    private final MerchantProductRepository productRepo;

    public PlatformShopController(MerchantProductRepository productRepo) {
        this.productRepo = productRepo;
    }

    /** 平台清单：编码、名称、图标、主题色、一句话定位、入驻入口、商家后台、发布方式 */
    private List<Map<String, Object>> platformCatalog() {
        List<Map<String, Object>> list = new ArrayList<>();
        list.add(platform("TAOBAO", "淘宝", "fa-solid fa-bag-shopping", "#ff5000",
                "综合货架电商 · 搜索流量与店铺沉淀",
                "https://ishop.taobao.com/", "https://myseller.taobao.com/",
                "卖家中心 → 宝贝管理 → 批量发布"));
        list.add(platform("JD", "京东", "fa-solid fa-dog", "#e1251b",
                "品质与品牌心智 · 客单价偏高",
                "https://shop.jd.com/", "https://shop.jd.com/",
                "商家后台 → 商品管理 → 批量导入"));
        list.add(platform("PDD", "拼多多", "fa-solid fa-basket-shopping", "#e02e24",
                "性价比走量 · 社交裂变入口",
                "https://mms.pinduoduo.com/", "https://mms.pinduoduo.com/",
                "商家后台 → 商品管理 → 批量发布"));
        list.add(platform("DOUYIN", "抖音小店", "fa-brands fa-tiktok", "#161823",
                "内容带货 · 与抖音小程序同一生态",
                "https://fxg.jinritemai.com/", "https://fxg.jinritemai.com/",
                "抖店后台 → 商品 → 批量发布"));
        return list;
    }

    private Map<String, Object> platform(String code, String name, String icon, String color,
                                         String tagline,
                                         String entryUrl, String sellerUrl, String publishHint) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("name", name);
        m.put("icon", icon);
        m.put("color", color);
        m.put("tagline", tagline);
        m.put("entryUrl", entryUrl);
        m.put("sellerUrl", sellerUrl);
        m.put("publishHint", publishHint);
        return m;
    }

    @GetMapping("/platform-shop")
    public String page(Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<MerchantProduct> products = factoryId == null ? List.of() : productRepo.findByFactoryId(factoryId);
        long onSale = products.stream()
                .filter(p -> "ACTIVE".equals(p.getStatus()))
                .filter(p -> p.getStock() != null && p.getStock() > 0)
                .count();
        model.addAttribute("platforms", platformCatalog());
        model.addAttribute("productCount", products.size());
        model.addAttribute("onSaleCount", onSale);
        model.addAttribute("pageTitle", "多平台开店");
        return "platform-shop";
    }

    /**
     * 导出指定平台的商品包（xlsx）。
     * 字段是通用批量发布字段，不是平台私有模板：各平台后台下载的模板列名会不一样，
     * 所以页面上明说了「按平台模板对一遍列」。
     */
    @GetMapping("/platform-shop/export")
    public void export(@RequestParam(defaultValue = "TAOBAO") String platform,
                       HttpServletResponse response) throws Exception {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<MerchantProduct> products = factoryId == null ? List.of() : productRepo.findByFactoryId(factoryId);

        String platformName = platformCatalog().stream()
                .filter(p -> platform.equals(p.get("code")))
                .map(p -> String.valueOf(p.get("name")))
                .findFirst().orElse("平台");

        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("商品");
            String[] head = {"商品编码", "商品标题", "商品类型", "品牌", "销售价", "划线价",
                    "库存", "主图链接", "图片链接(逗号分隔)", "规格JSON", "商品描述", "备注"};
            Row h = sheet.createRow(0);
            for (int i = 0; i < head.length; i++) {
                h.createCell(i).setCellValue(head[i]);
                sheet.setColumnWidth(i, i == 1 || i == 10 ? 8000 : 4500);
            }

            DateTimeFormatter dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
            int r = 1;
            for (MerchantProduct p : products) {
                Row row = sheet.createRow(r++);
                int c = 0;
                set(row, c++, p.getProductCode());
                set(row, c++, p.getName());
                set(row, c++, typeName(p.getType()));
                set(row, c++, p.getBrand());
                set(row, c++, p.getRetailPrice());
                set(row, c++, p.getMarketPrice());
                set(row, c++, p.getStock() == null ? BigDecimal.ZERO : BigDecimal.valueOf(p.getStock()));
                set(row, c++, absolute(p.getMainImage()));
                set(row, c++, absoluteImages(p.getImages()));
                set(row, c++, p.getSpecJson());
                set(row, c++, stripHtml(p.getDescription()));
                set(row, c++, "库存 " + (p.getStock() == null ? 0 : p.getStock())
                        + "；" + (p.getCreatedAt() == null ? "" : p.getCreatedAt().format(dtf)));
            }

            String fileName = "LensCabin-" + platformName + "-商品包-"
                    + java.time.LocalDate.now() + ".xlsx";
            response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''"
                    + URLEncoder.encode(fileName, StandardCharsets.UTF_8));
            try (OutputStream os = response.getOutputStream()) {
                wb.write(os);
                os.flush();
            }
        }
    }

    private String typeName(String type) {
        if (type == null) return "";
        return switch (type) {
            case "FRAME" -> "镜架";
            case "LENS" -> "镜片";
            case "SUNGLASSES" -> "墨镜";
            case "KIDS" -> "儿童镜";
            case "SPORTS" -> "运动镜";
            case "READING" -> "老花镜";
            case "FINISHED" -> "成镜";
            default -> "其他";
        };
    }

    private String absolute(String path) {
        if (path == null || path.isBlank()) return "";
        if (path.startsWith("http")) return path;
        return "https://lenscabin.com" + (path.startsWith("/") ? path : "/" + path);
    }

    private String absoluteImages(String images) {
        if (images == null || images.isBlank()) return "";
        // 库里 images 有两种存法：JSON 数组字符串 ["a","b"] 和老数据的逗号分隔，两种都要认
        String s = images.trim();
        StringBuilder sb = new StringBuilder();
        if (s.startsWith("[")) {
            try {
                List<?> arr = new com.fasterxml.jackson.databind.ObjectMapper()
                        .readValue(s, List.class);
                for (Object o : arr) {
                    String u = o == null ? "" : String.valueOf(o).trim();
                    if (u.isEmpty()) continue;
                    if (sb.length() > 0) sb.append(',');
                    sb.append(absolute(u));
                }
                return sb.toString();
            } catch (Exception ignore) {
                // 解析不了就按逗号分隔继续
            }
        }
        for (String part : s.split(",")) {
            String u = part.trim();
            if (u.isEmpty()) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(absolute(u));
        }
        return sb.toString();
    }

    /** 平台标题/描述里不要带 HTML 标签 */
    private String stripHtml(String html) {
        if (html == null) return "";
        return html.replaceAll("<[^>]+>", "").replace("&nbsp;", " ").trim();
    }

    private void set(Row row, int col, Object v) {
        Cell cell = row.createCell(col);
        if (v == null) {
            cell.setCellValue("");
        } else if (v instanceof BigDecimal bd) {
            cell.setCellValue(bd.doubleValue());
        } else if (v instanceof Number n) {
            cell.setCellValue(n.doubleValue());
        } else {
            cell.setCellValue(String.valueOf(v));
        }
    }
}
