package com.lenscabin.common.repository;

import com.lenscabin.common.entity.Frame;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.util.List;

public interface FrameRepository extends JpaRepository<Frame, Long>, JpaSpecificationExecutor<Frame> {
    List<Frame> findByFactoryId(Long factoryId);
    List<Frame> findByFactoryIdAndStatus(Long factoryId, String status);
}
