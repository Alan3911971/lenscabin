package com.lenscabin.common.repository;

import com.lenscabin.common.entity.Factory;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface FactoryRepository extends JpaRepository<Factory, Long> {
    List<Factory> findByStatus(String status);
    Optional<Factory> findByLoginAccount(String loginAccount);
    Optional<Factory> findByBindDomain(String bindDomain);
}