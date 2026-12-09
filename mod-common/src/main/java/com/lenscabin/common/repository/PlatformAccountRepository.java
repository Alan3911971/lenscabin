package com.lenscabin.common.repository;

import com.lenscabin.common.entity.PlatformAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PlatformAccountRepository extends JpaRepository<PlatformAccount, Long> {
    Optional<PlatformAccount> findByStoreIdAndPlatform(Long storeId, String platform);

    /** 多账户（2026-10-10）：某门店某平台下的全部账号记录（含 UNBOUND）。
     *  不用 findByStoreIdAndPlatformAndAccountKey 直接查 key，是因为历史行的 account_key 为 NULL，
     *  等值查询匹配不到；统一取列表后在内存里按 key（NULL 视为 default）筛选更稳。 */
    List<PlatformAccount> findByStoreIdAndPlatformOrderByIdAsc(Long storeId, String platform);

    /** 按账号标识全局取（发布器心跳用：多门店后 accountKey 已唯一，
     *  不能再用 storeId=1 硬编码，否则别家店主的登录态永远被判过期） */
    List<PlatformAccount> findByAccountKeyOrderByIdDesc(String accountKey);

    List<PlatformAccount> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<PlatformAccount> findByStoreIdOrderByPlatformAsc(Long storeId);
    List<PlatformAccount> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}
