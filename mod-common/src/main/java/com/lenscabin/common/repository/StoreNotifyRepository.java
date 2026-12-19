package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreNotify;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

/**
 * 门店通知中心 (PH1-21) — lc_notification
 * 广播(userId IS NULL)与定向(userId=某店员)两类查询。
 */
public interface StoreNotifyRepository extends JpaRepository<StoreNotify, Long> {

    /** 门店广播通知(全员可见) */
    List<StoreNotify> findByStoreIdAndUserIdIsNullOrderByCreatedAtDesc(Long storeId);

    /** 指定店员定向通知 */
    List<StoreNotify> findByStoreIdAndUserIdOrderByCreatedAtDesc(Long storeId, Long userId);

    /** 广播未读数 */
    long countByStoreIdAndUserIdIsNullAndReadFlag(Long storeId, Integer readFlag);

    /** 定向未读数 */
    long countByStoreIdAndUserIdAndReadFlag(Long storeId, Long userId, Integer readFlag);

    /** 广播未读列表(全部已读用) */
    List<StoreNotify> findByStoreIdAndUserIdIsNullAndReadFlag(Long storeId, Integer readFlag);

    /** 定向未读列表(全部已读用) */
    List<StoreNotify> findByStoreIdAndUserIdAndReadFlag(Long storeId, Long userId, Integer readFlag);
}
