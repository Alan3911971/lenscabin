package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MemberWallet;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface MemberWalletRepository extends JpaRepository<MemberWallet, Long> {
    Optional<MemberWallet> findByMemberId(Long memberId);
    Optional<MemberWallet> findByMemberIdAndStoreId(Long memberId, Long storeId);
    // WALLET-BE-002: 会员多商家钱包列表(按商家隔离)
    List<MemberWallet> findAllByMemberIdOrderByStoreIdAsc(Long memberId);
}
