package com.lenscabin.common.repository;
import com.lenscabin.common.entity.FissionVerifyCode;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface FissionVerifyCodeRepository extends JpaRepository<FissionVerifyCode, Long> {
    List<FissionVerifyCode> findByOrderNoOrderByProductId(String orderNo);
    List<FissionVerifyCode> findByUserIdOrderByCreatedAtDesc(Long userId);
    Optional<FissionVerifyCode> findByCode(String code);
    List<FissionVerifyCode> findByOrderNo(String orderNo);
    List<FissionVerifyCode> findByOrderNoAndStatus(String orderNo, String status);
}
