package com.lenscabin.common.repository;
import com.lenscabin.common.entity.FissionWithdraw;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface FissionWithdrawRepository extends JpaRepository<FissionWithdraw, Long> {
    List<FissionWithdraw> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<FissionWithdraw> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<FissionWithdraw> findByStatusOrderByCreatedAtDesc(String status);
    FissionWithdraw findByOutBillNo(String outBillNo);
}
