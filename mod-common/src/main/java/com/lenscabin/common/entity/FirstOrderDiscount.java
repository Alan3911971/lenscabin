package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
/**
 * 新用户首单优惠活动（门店后台「营销中心 → 首单优惠」配置）
 * 生效条件：enabled=1 且 (endTime 为空 或 当前时间 ≤ endTime)
 * 效果：① 小程序首页公告栏展示 noticeText；② 首单客户下单整单打折（默认 8 折）
 * 表：lc_first_order_discount（ddl-auto=update 自动建）
 */
@Data @Entity @Table(name = "lc_first_order_discount")
public class FirstOrderDiscount {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId = 1L;
    /** 是否启用：1 启用 / 0 停用（默认停用，需门店自行开启，避免上线即自动打折） */
    @Column(nullable=false) private Integer enabled = 0;
    /** 折扣率：0.80 表示 8 折（应付 = 原价 × discountRate，四舍五入两位） */
    @Column(nullable=false, precision=4, scale=2) private BigDecimal discountRate = new BigDecimal("0.80");
    /** 活动到期时间：为空表示长期有效；到期后公告隐藏且不再打折 */
    private LocalDateTime endTime;
    /** 首页公告是否展示：1 展示 / 0 隐藏（同时作用于小程序首页与 PC 网站首页） */
    @Column(nullable=false) private Integer noticeEnabled = 1;
    /** 首页公告文案（后台可改，停用或过期时不展示；小程序首页与 PC 网站首页共用同一份） */
    @Column(length=200) private String noticeText;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt;

    /**
     * 公告最终文案 = 文案 + 自动追加的活动截止时间（取自 endTime）。
     * 放在后端拼接、由公开接口直接返回，使小程序 / PC 官网 / 门店后台预览三端拿到的都是同一份带时限的最终文案，
     * 避免「前台写着 30 天、后台却没有对应时间控制」的文案与配置脱节问题。
     * endTime 为空（长期有效）时原样返回，不追加。
     */
    @Transient
    public String noticeTextWithDeadline() {
        String t = getNoticeText();
        if (t == null || t.trim().isEmpty()) return null;
        t = t.trim();
        LocalDateTime et = getEndTime();
        if (et == null) return t;
        String dl = et.format(java.time.format.DateTimeFormatter.ofPattern("M月d日 HH:mm"));
        return t + " ｜ 限时至 " + dl + " 截止";
    }
}
