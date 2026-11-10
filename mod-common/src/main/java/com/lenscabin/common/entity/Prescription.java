package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_prescription")
public class Prescription {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    private Long memberId;               // 关联会员

    @Column(length = 50)
    private String memberName;           // 消费者姓名

    @Column(length = 20)
    private String memberPhone;          // 消费者电话

    @Column(precision = 5, scale = 2)
    private BigDecimal sphRight;         // 右眼球镜(SPH)

    @Column(precision = 5, scale = 2)
    private BigDecimal sphLeft;          // 左眼球镜(SPH)

    @Column(precision = 5, scale = 2)
    private BigDecimal cylRight;         // 右眼柱镜(CYL)

    @Column(precision = 5, scale = 2)
    private BigDecimal cylLeft;          // 左眼柱镜(CYL)

    private Integer axisRight;           // 右眼轴位(AXIS) 0-180
    private Integer axisLeft;            // 左眼轴位(AXIS) 0-180

    private Integer pdRight;             // 右眼瞳距(PD) mm
    private Integer pdLeft;              // 左眼瞳距(PD) mm
    private Integer pdTotal;             // 双眼瞳距

    private Integer phRight;             // 右眼瞳高(PH) mm
    private Integer phLeft;              // 左眼瞳高(PH) mm

    @Column(precision = 5, scale = 2)
    private BigDecimal addRight;         // 右眼下加光(ADD)

    @Column(precision = 5, scale = 2)
    private BigDecimal addLeft;          // 左眼下加光(ADD)

    @Column(precision = 5, scale = 2)
    private BigDecimal prismRight;       // 右眼棱镜
    private Integer prismBaseRight;      // 右眼棱镜基底方向 1=BU 2=BD 3=BI 4=BO

    @Column(precision = 5, scale = 2)
    private BigDecimal prismLeft;        // 左眼棱镜
    private Integer prismBaseLeft;       // 左眼棱镜基底方向

    @Column(precision = 5, scale = 2)
    private BigDecimal vaRight;          // 右眼矫正视力（小数，如1.0）

    @Column(precision = 5, scale = 2)
    private BigDecimal vaLeft;           // 左眼矫正视力

    @Column(length = 20)
    private String prescType = "SINGLE"; // 验光处置单类型: SINGLE单光 PROGRESSIVE渐进 ANTI_FATIGUE抗疲劳 DML离焦

    @Column(length = 200)
    private String notes;                // 备注

    private Long staffId;                // 验光师ID
    private String staffName;            // 验光师姓名

    @Column(length = 20)
    private String status = "ACTIVE";    // ACTIVE / EXPIRED

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}