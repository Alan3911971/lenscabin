package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 试戴记录（舱+线上统一）
 */
@Data
@Entity
@Table(name = "lc_tryon_record")
public class TryonRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = true)
    private Long customerId;          // 关联 CustomerProfile（Kiosk 未绑定客户时可为 null）

    @Column(length = 20)
    private Long storeId;

    @Column(length = 20)
    private String source;            // DEVICE / ONLINE

    @Column(length = 50)
    private String deviceSn;          // 设备SN(source=DEVICE时)

    private Long guideId;              // 归属导购ID
    private Long frameId;             // 试戴的镜架ID
    @Column(length = 200)
    private String frameName;

    @Column(length = 500)
    private String snapshotUrl;       // 试戴截图URL

    @Column(columnDefinition = "TEXT")
    private String resultImage;       // AI试戴结果图片(base64或URL)

    @Column(columnDefinition = "TEXT")
    private String faceData;          // 本次试戴人脸数据JSON

    @Column(length = 20)
    private String action;            // TRYON / FAVORITE / SHARE / COMPARE

    private int durationSec = 0;      // 试戴时长(秒)

    private LocalDateTime createdAt = LocalDateTime.now();
}