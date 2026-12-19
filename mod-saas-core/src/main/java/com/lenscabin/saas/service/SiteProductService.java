package com.lenscabin.saas.service;

import com.lenscabin.common.entity.Product;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Category;
import com.lenscabin.common.repository.ProductRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.CategoryRepository;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class SiteProductService {

    private final ProductRepository productRepository;
    private final MerchantProductRepository merchantProductRepository;
    private final CategoryRepository categoryRepository;

    public SiteProductService(ProductRepository productRepository,
                              MerchantProductRepository merchantProductRepository,
                              CategoryRepository categoryRepository) {
        this.productRepository = productRepository;
        this.merchantProductRepository = merchantProductRepository;
        this.categoryRepository = categoryRepository;
    }

    /** MerchantProduct 转 Product */
    private Product toProduct(MerchantProduct mp) {
        Product p = new Product();
        p.setId(mp.getId());
        p.setSiteId(mp.getFactoryId() != null ? mp.getFactoryId() : 1L);
        p.setName(mp.getName());
        p.setBrand(mp.getBrand());
        p.setPrice(mp.getRetailPrice());
        p.setOriginalPrice(mp.getMarketPrice());
        p.setCostPrice(mp.getCostPrice());
        p.setStock(mp.getStock());
        p.setStatus(mp.getStatus());
        p.setDescription(mp.getDescription());
        p.setMainImage(mp.getMainImage());
        p.setImages(mp.getImages());
        p.setProductCode(mp.getProductCode());
        p.setCategoryId(mp.getCategoryId());
        p.setProductType(mp.getType());
        p.setLensRefractiveIndex(mp.getLensRefractiveIndex());
        p.setLensFunction(mp.getLensFunction());
        p.setDegreeRange(mp.getDegreeRange());
        p.setSupplier(mp.getSupplier());
        p.setSafetyStock(mp.getSafetyStock());
        p.setSalesCount(0);
        p.setAiTryon(false);
        return p;
    }

    private List<Product> toProductList(List<MerchantProduct> list) {
        return list.stream().map(this::toProduct).collect(Collectors.toList());
    }

    public Map<String, Object> getSiteProductsMap(Long siteId, int page, int size) {
        Pageable pageable = org.springframework.data.domain.PageRequest.of(page, size);
        Page<MerchantProduct> result = merchantProductRepository.findByStatus("ACTIVE", pageable);
        List<Product> products = toProductList(result.getContent());
        Page<Product> productPage = new PageImpl<>(products, pageable, result.getTotalElements());
        return toMap(productPage);
    }

    public Map<String, Object> getSiteProductsByCategoryMap(Long siteId, Long categoryId, int page, int size) {
        Pageable pageable = org.springframework.data.domain.PageRequest.of(page, size);
        Page<MerchantProduct> result = merchantProductRepository.findByCategoryIdAndStatus(categoryId, "ACTIVE", pageable);
        List<Product> products = toProductList(result.getContent());
        Page<Product> productPage = new PageImpl<>(products, pageable, result.getTotalElements());
        return toMap(productPage);
    }

    public Map<String, Object> searchProductsMap(Long siteId, String keyword, int page, int size) {
        Pageable pageable = org.springframework.data.domain.PageRequest.of(page, size);
        // 简单实现：从所有商品中过滤
        Page<MerchantProduct> result = merchantProductRepository.findByStatus("ACTIVE", pageable);
        List<Product> products = toProductList(result.getContent()).stream()
            .filter(p -> p.getName() != null && p.getName().contains(keyword))
            .collect(Collectors.toList());
        Page<Product> productPage = new PageImpl<>(products, pageable, products.size());
        return toMap(productPage);
    }

    @Cacheable(value = "bestsellers", key = "#siteId")
    public List<Map<String, Object>> getBestSellersMap(Long siteId) {
        List<MerchantProduct> products = merchantProductRepository.findTop10ByStatusOrderByIdDesc("ACTIVE");
        return toList(toProductList(products));
    }

    @Cacheable(value = "categories", key = "#siteId")
    public List<Map<String, Object>> getSiteCategoriesMap(Long siteId) {
        List<Category> cats = categoryRepository.findAll();
        return toList(cats);
    }

    @Cacheable(value = "categories", key = "#siteId + '-root'")
    public List<Map<String, Object>> getRootCategoriesMap(Long siteId) {
        List<Category> cats = categoryRepository.findAll();
        return toList(cats);
    }

    public Product getProductById(Long id) {
        MerchantProduct mp = merchantProductRepository.findById(id).orElse(null);
        return mp != null ? toProduct(mp) : null;
    }

    public Page<Product> getSiteProducts(Long siteId, Pageable pageable) {
        Page<MerchantProduct> result = merchantProductRepository.findByStatus("ACTIVE", pageable);
        List<Product> products = toProductList(result.getContent());
        return new PageImpl<>(products, pageable, result.getTotalElements());
    }

    public Page<Product> getSiteProductsByCategory(Long siteId, Long categoryId, Pageable pageable) {
        Page<MerchantProduct> result = merchantProductRepository.findByCategoryIdAndStatus(categoryId, "ACTIVE", pageable);
        List<Product> products = toProductList(result.getContent());
        return new PageImpl<>(products, pageable, result.getTotalElements());
    }

    public Page<Product> searchProducts(Long siteId, String keyword, Pageable pageable) {
        Page<MerchantProduct> result = merchantProductRepository.findByStatus("ACTIVE", pageable);
        List<Product> products = toProductList(result.getContent()).stream()
            .filter(p -> p.getName() != null && p.getName().contains(keyword))
            .collect(Collectors.toList());
        return new PageImpl<>(products, pageable, products.size());
    }

    public List<Category> getRootCategories(Long siteId) {
        return categoryRepository.findAll();
    }

    public List<Product> getBestSellers(Long siteId) {
        List<MerchantProduct> products = merchantProductRepository.findTop10ByStatusOrderByIdDesc("ACTIVE");
        return toProductList(products);
    }

    public Category getCategoryById(Long id) {
        return categoryRepository.findById(id).orElse(null);
    }

    private Map<String, Object> toMap(Page<Product> p) {
        Map<String, Object> m = new HashMap<>();
        m.put("content", toList(p.getContent()));
        m.put("totalElements", p.getTotalElements());
        m.put("totalPages", p.getTotalPages());
        m.put("page", p.getNumber());
        m.put("size", p.getSize());
        return m;
    }

    private List<Map<String, Object>> toList(List<?> entities) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object e : entities) {
            result.add(toMap(e));
        }
        return result;
    }

    private Map<String, Object> toMap(Object e) {
        Map<String, Object> m = new HashMap<>();
        try {
            for (java.lang.reflect.Field f : e.getClass().getDeclaredFields()) {
                f.setAccessible(true);
                m.put(f.getName(), f.get(e));
            }
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
        return m;
    }
}
