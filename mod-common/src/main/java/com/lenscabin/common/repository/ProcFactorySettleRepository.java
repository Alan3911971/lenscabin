package com.lenscabin.common.repository;

import com.lenscabin.common.entity.ProcFactorySettle;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProcFactorySettleRepository extends JpaRepository<ProcFactorySettle, Long> {

    List<ProcFactorySettle> findByProcFactoryIdAndSettleMonth(Long procFactoryId, String settleMonth);

    ProcFactorySettle findByProcFactoryIdAndStoreIdAndSettleMonth(Long procFactoryId, Long storeId, String settleMonth);

    /** 平台门店 / 外协门店分开查：两类店的 id 各自一套，混查会串账。 */
    List<ProcFactorySettle> findByProcFactoryIdAndStoreTypeAndSettleMonth(
            Long procFactoryId, String storeType, String settleMonth);

    ProcFactorySettle findByProcFactoryIdAndStoreTypeAndStoreIdAndSettleMonth(
            Long procFactoryId, String storeType, Long storeId, String settleMonth);

    List<ProcFactorySettle> findByProcFactoryIdOrderBySettleMonthDescIdAsc(Long procFactoryId);
}
