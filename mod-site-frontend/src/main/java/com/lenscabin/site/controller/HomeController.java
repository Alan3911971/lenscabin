package com.lenscabin.site.controller;

import com.lenscabin.common.entity.Category;
import com.lenscabin.common.entity.Product;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.SiteProductService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@Controller
public class HomeController {

    private final SiteProductService productService;

    public HomeController(SiteProductService productService) {
        this.productService = productService;
    }

    @GetMapping("/")
    public String index(Model model) {
        Long siteId = TenantFilter.getCurrentSiteId();
        List<Category> rootCategories = productService.getRootCategories(siteId);
        List<Product> bestSellers = productService.getBestSellers(siteId);
        Page<Product> newArrivals = productService.getSiteProducts(siteId, PageRequest.of(0, 12));

        model.addAttribute("rootCategories", rootCategories);
        model.addAttribute("bestSellers", bestSellers);
        model.addAttribute("newArrivals", newArrivals.getContent());
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/index";
    }

    @GetMapping("/products")
    public String products(@RequestParam(required = false) Long categoryId,
                           @RequestParam(defaultValue = "0") int page,
                           @RequestParam(defaultValue = "20") int size,
                           Model model) {
        // page<0 / size<1 会触发 PageRequest 抛 IllegalArgumentException -> 500，做兜底 (HOMECONTROLLER-PAGE-GUARD-001)
        page = Math.max(0, page);
        size = Math.max(1, size);
        Long siteId = TenantFilter.getCurrentSiteId();
        Page<Product> productPage;
        if (categoryId != null && categoryId > 0) {
            productPage = productService.getSiteProductsByCategory(siteId, categoryId, PageRequest.of(page, size));
            model.addAttribute("currentCategory", productService.getCategoryById(categoryId));
        } else {
            productPage = productService.getSiteProducts(siteId, PageRequest.of(page, size));
        }

        model.addAttribute("products", productPage.getContent());
        model.addAttribute("currentPage", page);
        model.addAttribute("totalPages", productPage.getTotalPages());
        model.addAttribute("totalCount", productPage.getTotalElements());
        model.addAttribute("rootCategories", productService.getRootCategories(siteId));
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/products";
    }

    @GetMapping("/product/{id}")
    public String productDetail(@PathVariable Long id, Model model) {
        Product product = productService.getProductById(id);
        if (product == null) return "redirect:/";

        Long siteId = TenantFilter.getCurrentSiteId();
        model.addAttribute("product", product);
        model.addAttribute("category", productService.getCategoryById(product.getCategoryId()));
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/product-detail";
    }

    @GetMapping("/discover")
    public String discover(Model model) {
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/discover";
    }

    @GetMapping("/history")
    public String history(Model model) {
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/history";
    }

    @GetMapping("/member")
    public String member(Model model) {
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/member";
    }

    @GetMapping("/search")
    public String search(@RequestParam(required = false) String keyword,
                         @RequestParam(required = false) String q,
                         @RequestParam(required = false) Long categoryId,
                         @RequestParam(required = false) String sort,
                         @RequestParam(defaultValue = "0") int page,
                         Model model) {
        if (keyword == null || keyword.isEmpty()) keyword = q;
        if (keyword == null) keyword = "";
        Long siteId = TenantFilter.getCurrentSiteId();

        Page<Product> results;
        if (categoryId != null && categoryId > 0) {
            results = productService.getSiteProductsByCategory(siteId, categoryId, PageRequest.of(page, 20));
        } else if (!keyword.isEmpty()) {
            results = productService.searchProducts(siteId, keyword, PageRequest.of(page, 20));
        } else {
            results = productService.getSiteProducts(siteId, PageRequest.of(page, 20));
        }

        // Simple sort (client-side in template for now)
        List<Product> sortedProducts = new java.util.ArrayList<>(results.getContent());
        if ("price_asc".equals(sort)) sortedProducts.sort((a,b) -> {
            if (a.getPrice() == null) return 1; if (b.getPrice() == null) return -1;
            return a.getPrice().compareTo(b.getPrice());
        });
        else if ("price_desc".equals(sort)) sortedProducts.sort((a,b) -> {
            if (a.getPrice() == null) return 1; if (b.getPrice() == null) return -1;
            return b.getPrice().compareTo(a.getPrice());
        });
        else if ("sales".equals(sort)) sortedProducts.sort((a,b) -> {
            int sa = a.getSalesCount() != null ? a.getSalesCount() : 0;
            int sb = b.getSalesCount() != null ? b.getSalesCount() : 0;
            return sb - sa;
        });

        model.addAttribute("products", sortedProducts);
        model.addAttribute("keyword", keyword);
        model.addAttribute("categoryId", categoryId);
        model.addAttribute("sort", sort);
        model.addAttribute("currentPage", page);
        model.addAttribute("totalPages", results.getTotalPages());
        model.addAttribute("rootCategories", productService.getRootCategories(siteId));
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/search";
    }


    @GetMapping("/api/search/suggest")
    @ResponseBody
    public java.util.List<String> suggest(@RequestParam String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) return java.util.Collections.emptyList();
        Long siteId = TenantFilter.getCurrentSiteId();
        org.springframework.data.domain.Page<Product> results = productService.searchProducts(siteId, keyword.trim(), org.springframework.data.domain.PageRequest.of(0, 5));
        return results.getContent().stream().map(Product::getName).collect(java.util.stream.Collectors.toList());
    }
}
