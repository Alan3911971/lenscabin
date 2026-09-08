package com.lenscabin.common.repository;

import com.lenscabin.common.audit.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    List<AuditLog> findTop100ByOrderByCreateTimeDesc();
    List<AuditLog> findByUsernameOrderByCreateTimeDesc(String username);
    List<AuditLog> findByModuleOrderByCreateTimeDesc(String module);
}
