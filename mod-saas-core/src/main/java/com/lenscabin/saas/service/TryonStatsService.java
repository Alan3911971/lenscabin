package com.lenscabin.saas.service;

import com.lenscabin.common.repository.TryonRecordRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 试戴数据统计服务
 *
 * 为管理后台看板提供聚合统计数据
 */
@Service
public class TryonStatsService {

    private final TryonRecordRepository recordRepo;

    private static final List<String> FACE_SHAPES = List.of("OVAL", "ROUND", "SQUARE", "HEART", "DIAMOND");

    public TryonStatsService(TryonRecordRepository recordRepo) {
        this.recordRepo = recordRepo;
    }

    /**
     * 获取门店试戴统计数据
     */
    public Map<String, Object> getStoreStats(Long storeId) {
        Map<String, Object> stats = new LinkedHashMap<>();
        long total = recordRepo.countByStoreId(storeId);
        long today = recordRepo.countByStoreIdAndCreatedAtAfter(storeId, LocalDateTime.of(LocalDate.now(), LocalTime.MIDNIGHT));
        Map<String, Long> faceDistribution = new LinkedHashMap<>();
        for (String shape : FACE_SHAPES) {
            long count = recordRepo.countByStoreIdAndFaceData(storeId, shape);
            if (count > 0) faceDistribution.put(shape, count);
        }
        stats.put("totalRecords", total);
        stats.put("todayCount", today);
        stats.put("faceShapeCount", faceDistribution);
        return stats;
    }
}
