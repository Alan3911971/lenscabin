package com.lenscabin.common.repository;

import com.lenscabin.common.entity.VoiceCallBlacklist;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VoiceCallBlacklistRepository extends JpaRepository<VoiceCallBlacklist, Long> {

    Optional<VoiceCallBlacklist> findByStoreIdAndPhone(Long storeId, String phone);

    boolean existsByStoreIdAndPhone(Long storeId, String phone);

    List<VoiceCallBlacklist> findByStoreIdOrderByCreatedAtDesc(Long storeId);

    void deleteByStoreIdAndPhone(Long storeId, String phone);
}
