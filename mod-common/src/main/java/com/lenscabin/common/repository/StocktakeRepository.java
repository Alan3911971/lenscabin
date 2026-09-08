package com.lenscabin.common.repository;
import com.lenscabin.common.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*; import java.util.List;
public interface StocktakeRepository extends JpaRepository<Stocktake, Long> {
    List<Stocktake> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    Optional<Stocktake> findByStocktakeNo(String stocktakeNo);
}