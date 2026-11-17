package com.lenscabin.common.repository;

import com.lenscabin.common.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 统一用户Repository
 */
@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    /** 按用户名查询 */
    Optional<User> findByUsername(String username);

    /** 按手机号查询 */
    Optional<User> findByPhone(String phone);

    /** 按邮箱查询 */
    Optional<User> findByEmail(String email);

    /** 按unionId查询 */
    Optional<User> findByUnionId(String unionId);

    /** 按公众号openid查询 */
    Optional<User> findByOpenid(String openid);

    /** 按小程序openid查询 */
    Optional<User> findByMiniOpenid(String miniOpenid);

    /** 按门店ID查询用户列表，按创建时间倒序 */
    List<User> findBySiteIdOrderByCreatedAtDesc(Long siteId);

    /** 按门店ID查询用户列表 */
    List<User> findBySiteId(Long siteId);

    /** 按角色查询用户列表 */
    List<User> findByRole(String role);

    /** 按门店ID和角色查询用户列表 */
    List<User> findBySiteIdAndRole(Long siteId, String role);

    /** 按门店ID和用户名查询 */
    Optional<User> findBySiteIdAndUsername(Long siteId, String username);

    /** 按用户名和角色查询 */
    Optional<User> findByUsernameAndRole(String username, String role);

    /** 按用户名和角色查询第一个 */
    Optional<User> findFirstByUsernameAndRole(String username, String role);

    /** 按门店ID和角色查询第一个 */
    Optional<User> findFirstBySiteIdAndRole(Long siteId, String role);

    /**
     * 按门店ID和手机号查询。
     *
     * <p><b>★ 2026-11-17 提醒：合并同手机号用户必须用这个方法，
     * 不能用 {@link #findBySiteIdAndUsername}（siteId, phone）</b>——
     * 后者按 username 查，而 username 在小程序注册链路里基本是 NULL（手机号在 phone 列），
     * 用它查手机号永远查不到 → 同手机号第二个微信授权时走不到合并分支，
     * 直接撞 {@code lc_user.uk_phone} 唯一索引抛 500。</p>
     */
    Optional<User> findBySiteIdAndPhone(Long siteId, String phone);

    /** 检查用户名是否存在 */
    boolean existsByUsername(String username);

    /** 检查手机号是否存在 */
    boolean existsByPhone(String phone);

    /** 检查邮箱是否存在 */
    boolean existsByEmail(String email);

    /** 查询openid不为空的用户（微信粉丝） */
    List<User> findByOpenidIsNotNull();

    /** 按推荐人查询邀请来的用户（扫码试戴顾客） */
    List<User> findByInviteBy(Long inviteBy);

    /** 查询openid不为空且昵称包含关键词的用户 */
    List<User> findByOpenidIsNotNullAndNicknameContaining(String keyword);
}
