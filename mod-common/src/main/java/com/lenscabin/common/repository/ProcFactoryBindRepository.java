package com.lenscabin.common.repository;

import com.lenscabin.common.entity.ProcFactoryBind;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProcFactoryBindRepository extends JpaRepository<ProcFactoryBind, Long> {

    List<ProcFactoryBind> findByProcFactoryIdAndStatusOrderByStoreIdAsc(Long procFactoryId, String status);

    /** 对账明细要连已解绑的门店也能查到名字，所以不筛 status */
    List<ProcFactoryBind> findByProcFactoryIdOrderByStoreIdAsc(Long procFactoryId);

    List<ProcFactoryBind> findByStoreIdAndStatusOrderByIsDefaultDesc(Long storeId, String status);

    ProcFactoryBind findFirstByStoreIdAndIsDefaultAndStatus(Long storeId, Integer isDefault, String status);
}
