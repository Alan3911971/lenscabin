package com.lenscabin.common.repository;

import com.lenscabin.common.entity.VoiceCallTask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface VoiceCallTaskRepository extends JpaRepository<VoiceCallTask, Long> {

    List<VoiceCallTask> findByStoreIdOrderByCreatedAtDesc(Long storeId);

    List<VoiceCallTask> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);

    List<VoiceCallTask> findByStatusAndNextRetryAtBeforeOrNextRetryAtIsNullOrderByCreatedAtAsc(
            String status, LocalDateTime now);

    @Query("SELECT COUNT(t) FROM VoiceCallTask t WHERE t.storeId = :storeId AND t.status = :status")
    long countByStoreIdAndStatus(@Param("storeId") Long storeId, @Param("status") String status);

    @Query("SELECT t FROM VoiceCallTask t WHERE t.status IN :statuses ORDER BY t.createdAt ASC")
    List<VoiceCallTask> findByStatusIn(@Param("statuses") List<String> statuses);

    Optional<VoiceCallTask> findByCallId(String callId);
}
