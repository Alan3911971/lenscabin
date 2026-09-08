package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 外呼黑名单
 *
 * 当号码达到失败上限或手动加入黑名单后，不再对该号码发起外呼。
 */
@Data
@Entity
@Table(name = "lc_voice_call_blacklist", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"storeId", "phone"})
}, indexes = {
    @Index(name = "idx_blacklist_phone", columnList = "phone")
})
public class VoiceCallBlacklist {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false, length = 20)
    private String phone;

    /** 加入原因：MANUAL(手动), AUTO_FAIL(连续失败), COMPLAINT(投诉) */
    @Column(length = 50)
    private String reason = "MANUAL";

    /** 备注 */
    @Column(length = 500)
    private String remark;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
