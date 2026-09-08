package com.lenscabin.saas.service;

import com.lenscabin.common.entity.CartItem;
import com.lenscabin.common.entity.Product;
import com.lenscabin.common.repository.CartItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class CartService {

    private final CartItemRepository cartItemRepository;
    private final SiteProductService productService;

    public CartService(CartItemRepository cartItemRepository,
                       SiteProductService productService) {
        this.cartItemRepository = cartItemRepository;
        this.productService = productService;
    }

    /**
     * 添加商品到购物车
     */
    @Transactional
    public CartItem addItem(Long siteId, Long userId, Long productId, int quantity) {
        Optional<CartItem> existing = cartItemRepository
                .findBySiteIdAndUserIdAndProductId(siteId, userId, productId);

        if (existing.isPresent()) {
            CartItem item = existing.get();
            item.setQuantity(item.getQuantity() + quantity);
            return cartItemRepository.save(item);
        }

        Product product = productService.getProductById(productId);
        if (product == null) {
            throw new RuntimeException("商品不存在");
        }

        CartItem item = new CartItem();
        item.setSiteId(siteId);
        item.setUserId(userId);
        item.setProductId(productId);
        item.setProductName(product.getName());
        item.setProductImage(product.getMainImage());
        item.setPrice(product.getPrice());
        item.setQuantity(quantity);
        item.setCreatedAt(LocalDateTime.now());
        return cartItemRepository.save(item);
    }

    /**
     * 更新数量
     */
    @Transactional
    public CartItem updateQuantity(Long itemId, int quantity) {
        CartItem item = cartItemRepository.findById(itemId)
                .orElseThrow(() -> new RuntimeException("购物车项不存在"));
        if (quantity <= 0) {
            cartItemRepository.delete(item);
            return null;
        }
        item.setQuantity(quantity);
        return cartItemRepository.save(item);
    }

    /**
     * 删除购物车项
     */
    @Transactional
    public void removeItem(Long itemId) {
        cartItemRepository.deleteById(itemId);
    }

    /**
     * 获取用户购物车
     */
    public List<CartItem> getCart(Long siteId, Long userId) {
        return cartItemRepository.findBySiteIdAndUserIdOrderByCreatedAtDesc(siteId, userId);
    }

    /**
     * 清空购物车
     */
    @Transactional
    public void clearCart(Long siteId, Long userId) {
        cartItemRepository.deleteBySiteIdAndUserId(siteId, userId);
    }

    /**
     * 获取购物车商品总数
     */
    public int getCartCount(Long siteId, Long userId) {
        return cartItemRepository.countBySiteIdAndUserId(siteId, userId);
    }

    /**
     * 计算购物车总价
     */
    public BigDecimal getTotal(List<CartItem> items) {
        return items.stream()
                .map(item -> item.getPrice().multiply(BigDecimal.valueOf(item.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
