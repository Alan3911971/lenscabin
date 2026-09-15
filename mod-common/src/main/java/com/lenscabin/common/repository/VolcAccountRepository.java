package com.lenscabin.common.repository;

import com.lenscabin.common.entity.VolcAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 火山引擎账号配置Repository
 */
@Repository
public interface VolcAccountRepository extends JpaRepository<VolcAccount, Long> {

    /**
     * 查询所有账号，按创建时间倒序
     */
    List<VolcAccount> findAllByOrderByCreatedAtDesc();

    /**
     * 查询当前激活的账号
     */
    Optional<VolcAccount> findByActiveTrue();

    /**
     * 根据账号名称查询
     */
    Optional<VolcAccount> findByAccountName(String accountName);

    /**
     * 根据账号类型查询
     */
    List<VolcAccount> findByAccountTypeOrderByCreatedAtDesc(String accountType);

    /**
     * 根据状态查询
     */
    List<VolcAccount> findByStatusOrderByCreatedAtDesc(String status);

    /**
     * 检查账号名称是否已存在（排除指定ID）
     */
    boolean existsByAccountNameAndIdNot(String accountName, Long id);

    /**
     * 检查账号名称是否已存在
     */
    boolean existsByAccountName(String accountName);
}
