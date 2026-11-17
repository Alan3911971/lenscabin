package com.lenscabin.common.repository;

import com.lenscabin.common.entity.UserOpenidBind;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * 用户 ↔ 微信 openid 绑定（2026-11-17，LC-MULTI-WX-1117）。
 *
 * <p>用途：让「同一个手机号绑了多个微信号」在后台合并显示为同一条会员记录，
 * 但每个微信都能独立登录（见 {@link UserOpenidBind} 的类注释）。</p>
 */
public interface UserOpenidBindRepository extends JpaRepository<UserOpenidBind, Long> {

    /** 按平台 + openid 查绑定（登录时的第一跳） */
    Optional<UserOpenidBind> findByMpTypeAndOpenid(String mpType, String openid);

    /** 某用户绑定的所有微信（后台展示「该会员有 N 个微信」用） */
    List<UserOpenidBind> findByUserIdOrderByCreatedAtAsc(Long userId);

    /**
     * 查该 openid 绑到的 user_id（只取一列，避免把整行实体拉进会话）
     */
    @Query("SELECT b.userId FROM UserOpenidBind b WHERE b.mpType = :mpType AND b.openid = :openid")
    Long findUserIdByMpTypeAndOpenid(@Param("mpType") String mpType, @Param("openid") String openid);
}
