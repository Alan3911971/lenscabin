package com.lenscabin.common.repository;
import com.lenscabin.common.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*; import java.util.List;
public interface TransferOrderRepository extends JpaRepository<TransferOrder, Long> {
    List<TransferOrder> findByFromStoreIdOrToStoreIdOrderByCreatedAtDesc(Long fromStoreId, Long toStoreId);
}