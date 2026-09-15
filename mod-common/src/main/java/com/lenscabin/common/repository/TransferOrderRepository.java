package com.lenscabin.common.repository;

import com.lenscabin.common.entity.TransferOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TransferOrderRepository extends JpaRepository<TransferOrder, Long> {

    /** 查询调出门店的调拨单 */
    List<TransferOrder> findByFromStoreIdOrderByCreatedAtDesc(Long fromStoreId);

    /** 查询调入门店的调拨单 */
    List<TransferOrder> findByToStoreIdOrderByCreatedAtDesc(Long toStoreId);

    /** 查询调入门店待确认的调拨单 */
    List<TransferOrder> findByToStoreIdAndStatusOrderByCreatedAtDesc(Long toStoreId, String status);

    /** 查询调出门店的调拨单（按状态） */
    List<TransferOrder> findByFromStoreIdAndStatusOrderByCreatedAtDesc(Long fromStoreId, String status);

    /** 根据调拨单号查询 */
    TransferOrder findByTransferNo(String transferNo);

    /** 查询所有调拨单（商家后台） */
    List<TransferOrder> findAllByOrderByCreatedAtDesc();
}
