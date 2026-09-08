package com.lenscabin.common.repository;

import com.lenscabin.common.entity.SysLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface SysLogRepository extends JpaRepository<SysLog, Long> {
    List<SysLog> findTop100ByOrderByCreatedAtDesc();
    List<SysLog> findByUsernameOrderByCreatedAtDesc(String username);
    List<SysLog> findByModuleOrderByCreatedAtDesc(String module);
}