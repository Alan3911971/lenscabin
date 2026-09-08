package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantCustomer;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface MerchantCustomerRepository extends JpaRepository<MerchantCustomer, Long> {
    List<MerchantCustomer> findByFactoryIdOrderByCustomerNameAsc(Long factoryId);
}
