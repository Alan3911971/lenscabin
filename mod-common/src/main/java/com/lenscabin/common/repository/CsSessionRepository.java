package com.lenscabin.common.repository;

import com.lenscabin.common.entity.CsSession;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CsSessionRepository extends JpaRepository<CsSession, Long> {
    List<CsSession> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<CsSession> findByStatusOrderByUpdatedAtDesc(String status);
    Optional<CsSession> findTopByUserIdAndStatusOrderByCreatedAtDesc(Long userId, String status);
    List<CsSession> findAllByOrderByUpdatedAtDesc();
}
