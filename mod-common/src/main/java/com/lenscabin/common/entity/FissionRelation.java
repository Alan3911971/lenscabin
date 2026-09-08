package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_fission_relation")
public class FissionRelation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long promoterId;
    @Column(nullable=false) private Long inviteeId;
    @Column(nullable=false) private Long storeId;
    private int level=1;
    private LocalDateTime createdAt=LocalDateTime.now();
}