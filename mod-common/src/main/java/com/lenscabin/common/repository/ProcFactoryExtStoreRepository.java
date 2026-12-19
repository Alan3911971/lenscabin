package com.lenscabin.common.repository;

import com.lenscabin.common.entity.ProcFactoryExtStore;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * 加工厂外协门店（平台外的送镜店）。
 *
 * <p>所有查询都带 {@code procFactoryId}：这张表是多厂共用一张，
 * 少一个厂 id 就可能把别家的店读出来。</p>
 */
public interface ProcFactoryExtStoreRepository extends JpaRepository<ProcFactoryExtStore, Long> {

    List<ProcFactoryExtStore> findByProcFactoryIdAndStatusOrderByIdAsc(Long procFactoryId, String status);

    List<ProcFactoryExtStore> findByProcFactoryIdOrderByIdAsc(Long procFactoryId);

    ProcFactoryExtStore findByProcFactoryIdAndStoreName(Long procFactoryId, String storeName);

    ProcFactoryExtStore findByIdAndProcFactoryId(Long id, Long procFactoryId);
}
