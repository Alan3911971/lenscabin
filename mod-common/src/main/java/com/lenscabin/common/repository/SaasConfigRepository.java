package com.lenscabin.common.repository;

import com.lenscabin.common.entity.SaasConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface SaasConfigRepository extends JpaRepository<SaasConfig, Long> {
    Optional<SaasConfig> findByConfigKey(String configKey);
}
