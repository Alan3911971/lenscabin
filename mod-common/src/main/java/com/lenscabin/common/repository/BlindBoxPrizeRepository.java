package com.lenscabin.common.repository;

import com.lenscabin.common.entity.BlindBoxPrize;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface BlindBoxPrizeRepository extends JpaRepository<BlindBoxPrize, Long> {
    List<BlindBoxPrize> findByBlindBoxId(Long blindBoxId);
    List<BlindBoxPrize> findByBlindBoxIdAndStatus(Long blindBoxId, String status);
}
