package com.lenscabin.common.repository;

import com.lenscabin.common.entity.WxContact;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface WxContactRepository extends JpaRepository<WxContact, Long> {
    List<WxContact> findByStoreIdAndAccountIdOrderByIdAsc(Long storeId, Long accountId);
    long countByStoreIdAndAccountId(Long storeId, Long accountId);
    void deleteByStoreIdAndAccountId(Long storeId, Long accountId);
}
