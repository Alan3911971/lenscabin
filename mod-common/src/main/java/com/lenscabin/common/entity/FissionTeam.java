package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;
/** 297成团团队 */
@Data @Entity @Table(name = "lc_fission_team")
public class FissionTeam {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId;
    @Column(nullable=false) private Long planId;
    @Column(nullable=false) private Long leaderId;
    @Column(columnDefinition = "TEXT") private String memberIds;
    private Integer memberCount = 1;
    @Column(length=20) private String status = "FORMING";
    private LocalDateTime completedAt;
    @Column(columnDefinition="tinyint(1) default 0") private Boolean bonusPaid = false;
    private LocalDateTime createdAt = LocalDateTime.now();
}
