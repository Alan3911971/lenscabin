package com.lenscabin.common.repository;

import com.lenscabin.common.entity.ProcFactoryJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 加工厂自建加工单（外协门店送来的活）。
 */
public interface ProcFactoryJobRepository extends JpaRepository<ProcFactoryJob, Long> {

    List<ProcFactoryJob> findByProcFactoryIdOrderByIdDesc(Long procFactoryId);

    List<ProcFactoryJob> findByProcFactoryIdAndStatusOrderByIdDesc(Long procFactoryId, String status);

    ProcFactoryJob findByIdAndProcFactoryId(Long id, Long procFactoryId);

    ProcFactoryJob findByProcFactoryIdAndJobNo(Long procFactoryId, String jobNo);

    long countByProcFactoryIdAndCreatedAtBetween(Long procFactoryId, LocalDateTime from, LocalDateTime to);

    long countByProcFactoryIdAndStatusIn(Long procFactoryId, List<String> statuses);

    /**
     * 某厂某月、各外协店完工的<b>副数</b>（不是单数：一单可能 2 副）。
     *
     * <p>只认 DONE / DELIVERED，且按 {@code endAt}（完工时间）落月 ——
     * 与平台单的口径完全一致，否则两类店在同一张账单上会算出两套月。
     * 返回 {@code Object[]{extStoreId, qtySum}}。</p>
     */
    @Query("select j.extStoreId, sum(j.qty) from ProcFactoryJob j "
            + "where j.procFactoryId = :fid and j.status in ('DONE','DELIVERED') "
            + "and j.endAt >= :from and j.endAt < :to "
            + "group by j.extStoreId")
    List<Object[]> sumDoneQtyByExtStore(@Param("fid") Long procFactoryId,
                                        @Param("from") LocalDateTime from,
                                        @Param("to") LocalDateTime to);

    /**
     * 对账明细用：某厂某月、某家外协店做完的单子（一行一单，按完工时间排）。
     *
     * <p>口径必须和 {@link #sumDoneQtyByExtStore} 完全一致（DONE/DELIVERED + endAt 落月），
     * 否则明细加起来的副数会跟账单上的数对不上，对账时反而说不清。</p>
     */
    @Query("select j from ProcFactoryJob j "
            + "where j.procFactoryId = :fid and j.extStoreId = :sid "
            + "and j.status in ('DONE','DELIVERED') "
            + "and j.endAt >= :from and j.endAt < :to "
            + "order by j.endAt asc, j.id asc")
    List<ProcFactoryJob> findDoneByExtStoreInMonth(@Param("fid") Long procFactoryId,
                                                   @Param("sid") Long extStoreId,
                                                   @Param("from") LocalDateTime from,
                                                   @Param("to") LocalDateTime to);
}
