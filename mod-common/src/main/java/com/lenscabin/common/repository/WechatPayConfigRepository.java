package com.lenscabin.common.repository;

import com.lenscabin.common.entity.WechatPayConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface WechatPayConfigRepository extends JpaRepository<WechatPayConfig, Long> {
    Optional<WechatPayConfig> findByEnabledTrue();
    Optional<WechatPayConfig> findByMchId(String mchId);
}
