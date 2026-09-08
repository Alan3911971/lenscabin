package com.lenscabin.common.repository;
import com.lenscabin.common.entity.FissionRelation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface FissionRelationRepository extends JpaRepository<FissionRelation, Long> {
    List<FissionRelation> findByPromoterId(Long promoterId);
    List<FissionRelation> findByInviteeId(Long inviteeId);
}