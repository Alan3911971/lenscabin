package com.lenscabin.common.repository;

import com.lenscabin.common.entity.ProcFactory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProcFactoryRepository extends JpaRepository<ProcFactory, Long> {

    Optional<ProcFactory> findByLoginAccount(String loginAccount);

    Optional<ProcFactory> findByFactoryNo(String factoryNo);
}
