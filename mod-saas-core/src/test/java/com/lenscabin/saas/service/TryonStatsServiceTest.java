package com.lenscabin.saas.service;

import com.lenscabin.common.repository.TryonRecordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TryonStatsServiceTest {

    private TryonRecordRepository mockRepo;
    private TryonStatsService service;

    @BeforeEach
    void setUp() {
        mockRepo = mock(TryonRecordRepository.class);
        service = new TryonStatsService(mockRepo);
    }

    @Test
    void testGetStoreStatsReturnsAllFields() {
        when(mockRepo.countByStoreId(1L)).thenReturn(100L);
        when(mockRepo.countByStoreIdAndCreatedAtAfter(eq(1L), any())).thenReturn(10L);
        when(mockRepo.countByStoreIdAndFaceData(1L, "OVAL")).thenReturn(40L);
        when(mockRepo.countByStoreIdAndFaceData(1L, "ROUND")).thenReturn(30L);
        when(mockRepo.countByStoreIdAndFaceData(1L, "SQUARE")).thenReturn(20L);
        when(mockRepo.countByStoreIdAndFaceData(1L, "HEART")).thenReturn(10L);
        when(mockRepo.countByStoreIdAndFaceData(1L, "DIAMOND")).thenReturn(0L);

        Map<String, Object> stats = service.getStoreStats(1L);

        assertEquals(100L, stats.get("totalRecords"));
        assertEquals(10L, stats.get("todayCount"));

        Map<String, Long> faceDist = (Map<String, Long>) stats.get("faceShapeCount");
        assertNotNull(faceDist);
        assertTrue(faceDist.containsKey("OVAL"));
        assertEquals(40L, faceDist.get("OVAL").longValue());
        assertFalse(faceDist.containsKey("DIAMOND")); // 0 should be excluded
    }

    @Test
    void testGetStoreStatsEmptyStore() {
        when(mockRepo.countByStoreId(99L)).thenReturn(0L);
        when(mockRepo.countByStoreIdAndCreatedAtAfter(eq(99L), any())).thenReturn(0L);
        for (String s : new String[]{"OVAL","ROUND","SQUARE","HEART","DIAMOND"}) {
            when(mockRepo.countByStoreIdAndFaceData(99L, s)).thenReturn(0L);
        }

        Map<String, Object> stats = service.getStoreStats(99L);
        assertEquals(0L, stats.get("totalRecords"));
        assertEquals(0L, stats.get("todayCount"));
        assertTrue(((Map<String, Long>) stats.get("faceShapeCount")).isEmpty());
    }
}
