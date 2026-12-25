package com.lenscabin.api.controller;

import com.lenscabin.common.entity.ShopTemplate;
import com.lenscabin.common.repository.ShopTemplateRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

/**
 * C端 PC 官网首页模板消费接口（LC-SHOP-TPL-RENDER-1223，动态反代式）。
 *
 * 顾客访问 https://lenscabin.com/ 时，nginx 的 location = / 反代到本接口；
 * 只读取主店（storeId=1）已启用（ACTIVE）的最新 HOME 模板 html_content 原样输出。
 * 没有启用模板或内容为空时返回 404 + X-LensCabin-Home-Fallback: static，
 * 由 nginx proxy_intercept_errors + error_page 404 = @static_home 回退磁盘静态 index.html，
 * 保证「已部署 jar 但尚未启用模板」期间线上首页零变化、不白屏。
 *
 * 不接收 storeId 参数：顾客端无商家会话，避免任意传参跨店读取模板；
 * 未来多门店按域名映射时再在此处扩展解析。
 */
@RestController
@RequestMapping("/api/v1/store")
public class StoreHomeHtmlApiController {

    public static final long MAIN_STORE_ID = 1L;

    private final ShopTemplateRepository templateRepo;

    public StoreHomeHtmlApiController(ShopTemplateRepository templateRepo) {
        this.templateRepo = templateRepo;
    }

    @GetMapping(value = "/home-html", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> homeHtml() {
        ShopTemplate active = null;
        try {
            List<ShopTemplate> list = templateRepo.findByStoreIdAndTemplateType(MAIN_STORE_ID, "HOME");
            active = list.stream()
                    .filter(t -> t != null && "ACTIVE".equalsIgnoreCase(String.valueOf(t.getStatus())))
                    .max(Comparator.comparing(
                            (ShopTemplate t) -> t.getCreatedAt() == null ? LocalDateTime.MIN : t.getCreatedAt()
                    ).thenComparing(ShopTemplate::getId))
                    .orElse(null);
        } catch (Exception ignored) {
            // 读库异常一律回退静态首页，不影响顾客访问
        }
        String html = active == null ? null : active.getHtmlContent();
        if (html == null || html.trim().isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .header("X-LensCabin-Home-Fallback", "static")
                    .cacheControl(CacheControl.noStore())
                    .<String>build();
        }
        return ResponseEntity.ok()
                .header("X-LensCabin-Template-Id", String.valueOf(active.getId()))
                .header("X-LensCabin-Home-Source", "db")
                .cacheControl(CacheControl.noCache())
                .body(html);
    }
}
