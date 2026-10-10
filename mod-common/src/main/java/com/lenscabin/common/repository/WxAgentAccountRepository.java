package com.lenscabin.common.repository;

import com.lenscabin.common.entity.WxAgentAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface WxAgentAccountRepository extends JpaRepository<WxAgentAccount, Long> {
    List<WxAgentAccount> findByStoreIdOrderByIdDesc(Long storeId);
    List<WxAgentAccount> findByStoreIdAndPlatformOrderByIdDesc(Long storeId, String platform);
}
