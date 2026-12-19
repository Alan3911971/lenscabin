package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 加工厂自建加工单（外协门店送来的活，2026-12-01）。
 *
 * <p><b>与 {@link SpectacleOrder} 的区别</b>：平台单是门店在 App 里开出来的，
 * 加工厂只是接单方，参数（验光、镜架镜片）由门店录。外协店的活没有平台单，
 * 加工厂自己录一张 job：谁家的、给谁配的、镜架镜片什么、度数多少、几副。
 * 两边最终都汇到「月度对账」里按副结算。</p>
 *
 * <p><b>OCR</b>：{@code ocrImageUrl} 存拍照识别用的原图，{@code ocrText} 存模型原始返回。
 * 参数是被识别出来回填的，但一律要人看过才保存 —— 度数是配镜的命门，
 * 机器读错不能直接落库，出了事也查得到当时读的是什么。</p>
 */
@Data
@Entity
@Table(name = "lc_proc_factory_job",
        uniqueConstraints = @UniqueConstraint(name = "uk_job_no",
                columnNames = {"proc_factory_id", "job_no"}))
public class ProcFactoryJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "proc_factory_id", nullable = false)
    private Long procFactoryId;

    @Column(name = "ext_store_id", nullable = false)
    private Long extStoreId;

    /** 店名快照：外协店后来改名，历史单仍显示当时的名字 */
    @Column(name = "store_name", length = 100)
    private String storeName;

    @Column(name = "job_no", nullable = false, length = 32)
    private String jobNo;

    @Column(name = "customer_name", length = 50)
    private String customerName;

    @Column(name = "customer_phone", length = 30)
    private String customerPhone;

    /** 镜架描述（型号 + 颜色，如 1807 C7-1） */
    @Column(name = "frame_desc", length = 120)
    private String frameDesc;

    /** 镜片描述（如 1.60 非球面 加硬） */
    @Column(name = "lens_desc", length = 120)
    private String lensDesc;

    /** 副数：一单可能配两副 */
    @Column(nullable = false)
    private Integer qty = 1;

    /* 右眼 */
    @Column(name = "r_sph", precision = 6, scale = 2) private BigDecimal rSph;
    @Column(name = "r_cyl", precision = 6, scale = 2) private BigDecimal rCyl;
    @Column(name = "r_axis")                          private Integer rAxis;
    @Column(name = "r_add", precision = 6, scale = 2) private BigDecimal rAdd;
    @Column(name = "r_pd",  precision = 6, scale = 2) private BigDecimal rPd;
    /* 左眼 */
    @Column(name = "l_sph", precision = 6, scale = 2) private BigDecimal lSph;
    @Column(name = "l_cyl", precision = 6, scale = 2) private BigDecimal lCyl;
    @Column(name = "l_axis")                          private Integer lAxis;
    @Column(name = "l_add", precision = 6, scale = 2) private BigDecimal lAdd;
    @Column(name = "l_pd",  precision = 6, scale = 2) private BigDecimal lPd;

    @Column(name = "ocr_image_url", length = 255)
    private String ocrImageUrl;

    @Column(name = "ocr_text", columnDefinition = "TEXT")
    private String ocrText;

    /** PENDING 待加工 / DOING 加工中 / DONE 已完工 / DELIVERED 已交件 / CANCELLED 作废 */
    @Column(nullable = false, length = 20)
    private String status = "PENDING";

    @Column(name = "pickup_code", length = 16)
    private String pickupCode;

    @Column(length = 255)
    private String remark;

    @Column(name = "start_at")
    private LocalDateTime startAt;

    /** 完工时间：月结按这个字段落月 */
    @Column(name = "end_at")
    private LocalDateTime endAt;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();
}
