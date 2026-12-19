package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * AI试镜舱设备
 */
@Data
@Entity
@Table(name = "lc_tryon_device")
public class TryonDevice {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;
    private Long guideId;              // 绑定导购ID

    @Column(unique = true, length = 50)
    private String deviceSn;          // 设备序列号

    @Column(length = 50)
    private String deviceKey;         // 设备密钥

    @Column(length = 100)
    private String deviceName;        // 设备名称

    @Column(length = 50)
    private String model;             // 型号

    @Column(length = 50)
    private String hardwareVersion;   // 硬件版本

    @Column(length = 50)
    private String softwareVersion;   // 软件版本

    @Column(length = 200)
    private String location;          // 门店内摆放位置

    @Column(length = 500)
    private String remark;            // 备注

    @Column(length = 20)
    private String status = "OFFLINE"; // ONLINE / OFFLINE / MAINTENANCE / ERROR

    @Column(length = 500)
    private String qrcode;            // 开机二维码URL

    @Column(length = 2000)
    private String configJson;        // 设备配置JSON（超时/语言/亮度等）

    private int totalTryonCount = 0;  // 累计试戴次数

    private LocalDateTime lastHeartbeat;
    private LocalDateTime registeredAt = LocalDateTime.now();
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}