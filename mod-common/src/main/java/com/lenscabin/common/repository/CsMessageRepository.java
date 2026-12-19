package com.lenscabin.common.repository;

import com.lenscabin.common.entity.CsMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;

public interface CsMessageRepository extends JpaRepository<CsMessage, Long> {
    List<CsMessage> findBySessionIdOrderByCreatedAtAsc(Long sessionId);
    List<CsMessage> findBySessionIdAndCreatedAtAfterOrderByCreatedAtAsc(Long sessionId, LocalDateTime after);
}
