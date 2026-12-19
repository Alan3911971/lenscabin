package com.lenscabin.api.service;

import com.lenscabin.common.entity.User;
import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.entity.UserOpenidBind;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 微信小程序服务
 *
 * 登录（jscode2session）、订阅消息下发
 */
@Service
public class WechatMiniProgramService {

    private static final Logger log = LoggerFactory.getLogger(WechatMiniProgramService.class);

    private static final String JSCODE2SESSION_URL = "https://api.weixin.qq.com/sns/jscode2session";
    private static final String SUBSCRIBE_SEND_URL = "https://api.weixin.qq.com/cgi-bin/message/subscribe/send";

    private final StoreWechatConfigRepository wechatConfigRepo;
    private final UserRepository customerRepo;
    private final StoreMemberRepository storeMemberRepo;
    private final WechatApiClient apiClient;
    private final HttpClient httpClient;
    private final ObjectMapper json = new ObjectMapper();
    private final com.lenscabin.common.repository.AddressRepository addressRepo;
    // 2026-11-17：分享拉新奖励（对方授权成功给分享人发 ¥10 券）
    private final com.lenscabin.saas.service.ShareInviteRewardService shareRewardService;
    // 2026-11-17（LC-MULTI-WX-1117）：用户↔微信 openid 绑定（一个用户可绑多个微信）
    private final com.lenscabin.common.repository.UserOpenidBindRepository openidBindRepo;

    @Value("${app.storage.upload-dir:./uploads}")
    private String storageUploadDir;

    @Value("${app.storage.public-base-url:https://lenscabin.com/uploads}")
    private String publicBaseUrl;

    public WechatMiniProgramService(StoreWechatConfigRepository wechatConfigRepo,
                                    UserRepository customerRepo,
                                    StoreMemberRepository storeMemberRepo,
                                    WechatApiClient apiClient,
                                    com.lenscabin.common.repository.AddressRepository addressRepo,
                                    com.lenscabin.saas.service.ShareInviteRewardService shareRewardService,
                                    com.lenscabin.common.repository.UserOpenidBindRepository openidBindRepo) {
        this.wechatConfigRepo = wechatConfigRepo;
        this.customerRepo = customerRepo;
        this.storeMemberRepo = storeMemberRepo;
        this.apiClient = apiClient;
        this.addressRepo = addressRepo;
        this.shareRewardService = shareRewardService;
        this.openidBindRepo = openidBindRepo;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    /**
     * 回写头像/昵称到用户档案（登录成功后由 Controller 调用，携带客户端上报的头像与昵称）。
     *
     * <p>空值不覆盖既有资料；写入后同步到会员表独立槽位（见 {@link #syncMemberProfileFields}）。</p>
     *
     * @param userId   用户ID
     * @param avatar   头像 URL（为空则不覆盖）
     * @param nickName 昵称（为空则不覆盖）
     */
    public void updateUserProfile(Long userId, String avatar, String nickName) {
        User user = customerRepo.findById(userId).orElse(null);
        if (user != null) {
            if (avatar != null && !avatar.isEmpty()) {
                user.setAvatar(avatar);
            }
            if (nickName != null && !nickName.isEmpty()) {
                user.setNickname(nickName);
            }
            customerRepo.save(user);
            syncMemberProfileFields(user);
        }
    }

    /**
     * MEMBER-NICK-001：把 lc_user 的昵称/头像同步到会员表 lc_store_member 的独立槽位。
     *
     * <p>背景：会员表的 wechat_nickname / wechat_avatar 两列从上线起<b>从未被写入过</b>，
     * 因为微信昵称一直被塞进 name（顾客姓名）字段，导致「商家录入的真名」和「用户自称的昵称」
     * 混在同一列，前台的三级昵称（name → nickname → 尾号）第二级形同虚设。</p>
     *
     * <p>本方法只写 wechat_nickname / wechat_avatar，<b>不碰 name</b> —— 纯增量，
     * 商家后台的展示逻辑不变。微信与抖音共用（openid 混装的历史包袱见 wechatOpenid 列注释）。</p>
     *
     * <p>一个用户可能在多个门店都有会员身份，故按 userId 反查全部同步。</p>
     */
    public void syncMemberProfileFields(User profile) {
        if (profile == null || profile.getId() == null) {
            return;
        }
        String nick = profile.getNickname();
        String avatar = profile.getAvatar();
        boolean hasNick = nick != null && !nick.isBlank();
        boolean hasAvatar = avatar != null && !avatar.isBlank();
        if (!hasNick && !hasAvatar) {
            return;
        }
        try {
            for (StoreMember m : storeMemberRepo.findByUserId(profile.getId())) {
                boolean dirty = false;
                if (hasNick && !nick.equals(m.getWechatNickname())) {
                    m.setWechatNickname(nick);
                    dirty = true;
                }
                if (hasAvatar && !avatar.equals(m.getWechatAvatar())) {
                    m.setWechatAvatar(avatar);
                    dirty = true;
                }
                if (dirty) {
                    m.setUpdatedAt(LocalDateTime.now());
                    storeMemberRepo.save(m);
                }
            }
        } catch (Exception e) {
            // 同步失败不影响主流程（与 /auth/me 的会员关联查询同一容错口径）
            log.warn("[WechatMini] 会员昵称/头像同步失败 userId={}: {}", profile.getId(), e.getMessage());
        }
    }

    /**
     * 上传微信头像 — 保存图片到静态目录并更新 lc_user.avatar
     *
     * @param openid 用户 openid
     * @param file   头像图片文件
     * @return 结果（avatar 为可访问 URL）
     */
    public Map<String, Object> uploadAvatar(String openid, MultipartFile file) {
        Map<String, Object> result = new HashMap<>();
        if (openid == null || openid.isBlank()) {
            result.put("success", false);
            result.put("error", "openid 不能为空");
            return result;
        }
        if (file == null || file.isEmpty()) {
            result.put("success", false);
            result.put("error", "头像文件不能为空");
            return result;
        }
        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            result.put("success", false);
            result.put("error", "仅支持图片文件");
            return result;
        }
        if (file.getSize() > 5L * 1024 * 1024) {
            result.put("success", false);
            result.put("error", "头像图片不能超过5MB");
            return result;
        }

        User profile = customerRepo.findByOpenid(openid).orElse(null);
        if (profile == null) {
            result.put("success", false);
            result.put("error", "用户不存在，请先登录");
            return result;
        }

        try {
            String month = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
            Path dir = Paths.get(storageUploadDir, "avatars", month);
            Files.createDirectories(dir);

            String ext = ".jpg";
            String original = file.getOriginalFilename();
            if (original != null && original.contains(".")) {
                String e = original.substring(original.lastIndexOf('.')).toLowerCase();
                if (List.of(".jpg", ".jpeg", ".png", ".webp").contains(e)) {
                    ext = e;
                }
            }
            String filename = "avatar_" + profile.getId() + "_" + System.currentTimeMillis() + ext;
            Path target = dir.resolve(filename);
            file.transferTo(target.toFile());

            String avatarUrl = publicBaseUrl + "/avatars/" + month + "/" + filename;
            profile.setAvatar(avatarUrl);
            customerRepo.save(profile);
            syncMemberProfileFields(profile);

            log.info("[WechatMini] 头像上传成功 userId={} url={}", profile.getId(), avatarUrl);

            result.put("success", true);
            result.put("avatar", avatarUrl);
            result.put("user", buildUserInfo(profile));
            return result;
        } catch (Exception e) {
            log.error("[WechatMini] 头像上传异常: {}", e.getMessage());
            result.put("success", false);
            result.put("error", "头像上传失败: " + e.getMessage());
            return result;
        }
    }

    /**
     * 更新昵称（已登录用户）
     */
    public Map<String, Object> updateNickname(String openid, String nickname) {
        Map<String, Object> result = new HashMap<>();
        User profile = customerRepo.findByOpenid(openid).orElse(null);
        if (profile == null) {
            result.put("success", false);
            result.put("error", "用户不存在");
            return result;
        }
        if (nickname != null && !nickname.isBlank()) {
            profile.setNickname(nickname.trim());
            customerRepo.save(profile);
            // 同步会员表：否则 PC 会员中心/商家端仍读旧值（改昵称「不生效」的真因）
            syncMemberProfileFields(profile);
        }
        result.put("success", true);
        result.put("user", buildUserInfo(profile));
        return result;
    }

    /**
     * 构建返回给前端的用户信息
     */
    private Map<String, Object> buildUserInfo(User profile) {
        Map<String, Object> userInfo = new HashMap<>();
        userInfo.put("id", profile.getId());
        userInfo.put("nickname", profile.getNickname() != null ? profile.getNickname() : "LensCabin会员");
        userInfo.put("name", profile.getNickname() != null ? profile.getNickname() : "");
        userInfo.put("avatar", profile.getAvatar() != null ? profile.getAvatar() : "");
        userInfo.put("phone", profile.getPhone() != null ? profile.getPhone() : "");
        userInfo.put("gender", profile.getGender() != null ? profile.getGender() : "");
        return userInfo;
    }

    /**
     * 构建返回给前端的用户信息（公开，供抖音等小程序服务复用）
     */
    public Map<String, Object> buildUserInfoPublic(User profile) {
        return buildUserInfo(profile);
    }

    public Map<String, Object> login(Long storeId, String code, String unionId) {
        return login(storeId, code, unionId, null);
    }

    /**
     * 小程序登录 — 用 code 换取 openid（可携带推荐人ID，首次登录时锁定邀请关系到 lc_user.invite_by）
     *
     * <p>session_key 属微信下发的会话密钥，仅允许服务端持有，<b>不得</b>写入返回值、
     * HTTP 响应或日志（微信平台明文传输合规要求）。</p>
     *
     * @param storeId    门店ID（用于查找对应的 miniAppId/miniAppSecret）
     * @param code       微信登录临时 code
     * @param unionId    外部传入的 unionId（可选，用于绑定）
     * @param promoterId 推荐人用户ID（可选，仅首次登录时锁定邀请关系）
     * @return 登录结果（openid, userId, user）
     */
    public Map<String, Object> login(Long storeId, String code, String unionId, Long promoterId) {
        Map<String, Object> result = new HashMap<>();

        StoreWechatConfig cfg = wechatConfigRepo.findByStoreId(storeId).orElse(null);
        if (cfg == null || cfg.getMiniAppId() == null || cfg.getMiniAppSecret() == null) {
            log.warn("[WechatMini] 门店 {} 小程序未配置", storeId);
            result.put("success", false);
            result.put("error", "小程序未配置");
            return result;
        }

        try {
            String url = JSCODE2SESSION_URL
                    + "?appid=" + urlEncode(cfg.getMiniAppId())
                    + "&secret=" + urlEncode(cfg.getMiniAppSecret())
                    + "&js_code=" + urlEncode(code)
                    + "&grant_type=authorization_code";

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            var tree = json.readTree(resp.body());

            if (tree.has("errcode") && tree.get("errcode").asInt() != 0) {
                int errcode = tree.get("errcode").asInt();
                String errmsg = tree.has("errmsg") ? tree.get("errmsg").asText() : "";
                log.error("[WechatMini] code2session 失败 code={} msg={}", errcode, errmsg);
                result.put("success", false);
                result.put("error", "微信登录失败: " + errmsg);
                return result;
            }

            String openid = tree.get("openid").asText();

            // 查找或创建用户
            // ★ 2026-11-17（LC-MULTI-WX-1117）：先查 openid 绑定表（一个用户可绑多个微信），
            // 再回退老的 lc_user.openid 单值列。老数据零迁移，新数据走绑定表。
            User profile = resolveUserByOpenid(storeId, openid, "WECHAT");
            if (profile == null) {
                profile = new User();
                profile.setOpenid(openid);
                profile.setUnionId(tree.has("unionid") ? tree.get("unionid").asText() : unionId);
                profile.setRole("CUSTOMER");
                profile.setStatus("ACTIVE");
                profile.setPassword("$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy");
                profile.setSiteId(storeId);
                if (promoterId != null) {
                    profile.setInviteBy(promoterId);
                }
                profile.setLastVisitAt(LocalDateTime.now());
                profile.setCreatedAt(LocalDateTime.now());
                profile = customerRepo.save(profile);
                // 新用户：把这个微信登记进绑定表
                bindOpenid(profile.getId(), openid, "WECHAT");
            } else {
                profile.setLastVisitAt(LocalDateTime.now());
                profile.setUnionId(tree.has("unionid") ? tree.get("unionid").asText() : unionId);
                if (profile.getSiteId() == null) {
                    profile.setSiteId(storeId);
                }
                // 首次携带推荐人时锁定邀请关系（不覆盖已有关系，不允许绑定自己）
                if (profile.getInviteBy() == null && promoterId != null && !promoterId.equals(profile.getId())) {
                    profile.setInviteBy(promoterId);
                }
                customerRepo.save(profile);
            }

            // 同步到会员表 lc_store_member
            StoreMember member = storeMemberRepo.findByStoreIdAndUserId(storeId, profile.getId()).orElse(null);
            if (member == null) {
                member = new StoreMember();
                member.setStoreId(storeId);
                member.setUserId(profile.getId());
                member.setWechatOpenid(openid);
                member.setChannel("ONLINE");
                member.setMemberLevel("NORMAL");
                member.setPoints(0);
                member.setStatus("ACTIVE");
                member.setCreatedAt(LocalDateTime.now());
            }
            // MEMBER-NAME-002（2026-10-27，B 档）：昵称不再写进 name。
            // name 的语义是「商家录入的顾客姓名」，昵称是「用户自称」，两者不是一回事；
            // 旧版在 name 为空时拿昵称兜底，导致同一列混装真名/昵称/LensCabin会员8297 三类内容。
            // 显示端统一走 MemberNames 四级降级（真名 → 昵称 → 手机尾号 → 未命名顾客）。
            if (profile.getNickname() != null && !profile.getNickname().isBlank()) {
                member.setWechatNickname(profile.getNickname());
            }
            if (profile.getAvatar() != null && !profile.getAvatar().isBlank()) {
                member.setWechatAvatar(profile.getAvatar());
            }
            if (profile.getPhone() != null && !profile.getPhone().isEmpty()) {
                member.setPhone(profile.getPhone());
            }
            member.setLastVisitAt(LocalDateTime.now());
            member.setUpdatedAt(LocalDateTime.now());
            storeMemberRepo.save(member);

            // 2026-11-17：分享拉新——本次登录若锁定了邀请关系且手机号已绑定（授权完成），
            // 尝试给分享人发 ¥10 奖励券（幂等；失败绝不影响登录）
            tryShareReward(storeId, profile.getId(), result);

            // 构建用户信息返回给前端
            Map<String, Object> userInfo = new HashMap<>();
            userInfo.put("id", profile.getId());
            userInfo.put("name", MemberNames.of(member));
            userInfo.put("nickname", displayNickname(profile));
            userInfo.put("avatar", profile.getAvatar() != null ? profile.getAvatar() : "");
            userInfo.put("phone", profile.getPhone() != null ? profile.getPhone() : "");
            userInfo.put("gender", profile.getGender() != null ? profile.getGender() : 0);

            result.put("success", true);
            result.put("openid", openid);
            // session_key 不下发：仅服务端持有（微信明文传输合规），响应只给 openid/userId/user
            result.put("userId", profile.getId());
            result.put("user", userInfo);
            return result;

        } catch (Exception e) {
            log.error("[WechatMini] 登录异常: {}", e.getMessage());
            result.put("success", false);
            result.put("error", "登录异常: " + e.getMessage());
            return result;
        }
    }

    /**
     * 小程序手机号授权绑定 — 用 getPhoneNumber 的 code 换取手机号并绑定用户
     *
     * @param storeId 门店ID
     * @param code    getPhoneNumber 返回的临时 code
     * @param openid  用户 openid（从本地登录态获取）
     * @return 绑定结果（phone）
     */
    public Map<String, Object> bindPhone(Long storeId, String code, String openid) {
        Map<String, Object> result = new HashMap<>();
        if (code == null || code.isBlank()) {
            result.put("success", false);
            result.put("error", "code 不能为空");
            return result;
        }
        if (openid == null || openid.isBlank()) {
            result.put("success", false);
            result.put("error", "openid 不能为空");
            return result;
        }
        try {
            String bodyJson = json.writeValueAsString(Map.of("code", code));
            String resp = apiClient.postWithMiniToken(storeId, "/wxa/business/getuserphonenumber", bodyJson);
            if (resp == null || resp.isBlank()) {
                result.put("success", false);
                result.put("error", "微信接口无响应");
                return result;
            }
            var tree = json.readTree(resp);
            if (tree.has("errcode") && tree.get("errcode").asInt() != 0) {
                int errcode = tree.get("errcode").asInt();
                String errmsg = tree.has("errmsg") ? tree.get("errmsg").asText() : "";
                log.error("[WechatMini] getuserphonenumber 失败 code={} msg={}", errcode, errmsg);
                result.put("success", false);
                result.put("error", "获取手机号失败: " + errmsg);
                return result;
            }
            String phone = tree.path("phone_info").path("purePhoneNumber").asText("");
            if (phone.isBlank()) {
                result.put("success", false);
                result.put("error", "未获取到手机号");
                return result;
            }
            
            // 先检查这个手机号是否已经存在用户
            // ★ 2026-11-17 修正：原来查的是 findBySiteIdAndUsername(storeId, phone)，
            // 但 lc_user.username 在小程序注册链路里基本是 NULL（手机号存在 phone 列），
            // 这个查询几乎永远查不到 → 同手机号第二个微信授权时走不到合并分支，
            // 直接撞 lc_user.uk_phone 唯一索引抛 500。必须按 phone 查。
            User existingUser = customerRepo.findBySiteIdAndPhone(storeId, phone).orElse(null);
            if (existingUser == null) {
                // 兜底：跨门店的历史数据可能 site_id 为空或不一致，用 phone 兜一次
                existingUser = customerRepo.findByPhone(phone).orElse(null);
            }
            
            // 更新用户手机号
            // ★ 2026-11-17（LC-MULTI-WX-1117）：走绑定表解析，一个用户可绑多个微信。
            User profile = resolveUserByOpenid(storeId, openid, "WECHAT");
            if (profile != null) {
                if (existingUser != null && !existingUser.getId().equals(profile.getId())) {
                    // ★ 手机号已经存在 → 合并到已有的那个 lc_user（后台显示为同一条会员记录）。
                    //
                    // 老逻辑的问题：existingUser.setOpenid(openid) 把新微信的 openid 覆盖上去，
                    // 于是「先登录的微信」被踢下线（它再打开就成了新用户，订单/积分全对不上）。
                    // 现在改成：openid 单值列保持不动（留着第一个微信），
                    // 新微信通过 lc_user_openid_bind 绑到同一个 user_id —— 两个微信都登得进去，
                    // 看到的是同一份订单/积分/券，后台也只有一条会员记录。
                    existingUser.setPhone(phone);
                    existingUser.setSiteId(storeId);
                    existingUser.setLastVisitAt(LocalDateTime.now());
                    // 邀请关系继承：第二个微信可能是从某个分享链接进来的，
                    // profile 上带着 invite_by，合并时不能丢（丢了分享人拿不到 ¥10 券）
                    if (existingUser.getInviteBy() == null && profile.getInviteBy() != null) {
                        existingUser.setInviteBy(profile.getInviteBy());
                    }
                    customerRepo.save(existingUser);

                    // 把当前这个微信绑定到合并后的用户
                    bindOpenid(existingUser.getId(), openid, "WECHAT");

                    // 更新会员表（合并到已有会员记录，不新建）
                    StoreMember member = storeMemberRepo.findByStoreIdAndUserId(storeId, existingUser.getId()).orElse(null);
                    if (member == null) {
                        member = new StoreMember();
                        member.setStoreId(storeId);
                        member.setUserId(existingUser.getId());
                        member.setPhone(phone);
                        member.setWechatOpenid(openid);
                        member.setChannel("ONLINE");
                        member.setMemberLevel("NORMAL");
                        member.setPoints(0);
                        member.setStatus("ACTIVE");
                        member.setCreatedAt(LocalDateTime.now());
                    }
                    member.setPhone(phone);
                    member.setLastVisitAt(LocalDateTime.now());
                    member.setUpdatedAt(LocalDateTime.now());
                    storeMemberRepo.save(member);

                    // ★ 清理孤儿会员记录：login 阶段已经为 profile 建过一条 lc_store_member，
                    // 现在 profile 要被删了，那条记录会变成指向已删除用户的孤儿行 ——
                    // 后台「客户列表」会多出一条空会员。删前先把积分并到合并后的会员上。
                    StoreMember profileMember = storeMemberRepo
                            .findByStoreIdAndUserId(storeId, profile.getId()).orElse(null);
                    if (profileMember != null) {
                        if (profileMember.getPoints() != null && profileMember.getPoints() != 0) {
                            member.setPoints((member.getPoints() == null ? 0 : member.getPoints())
                                    + profileMember.getPoints());
                            storeMemberRepo.save(member);
                        }
                        storeMemberRepo.delete(profileMember);
                    }

                    // 2026-11-17：分享拉新——手机号授权成功即触发（幂等；失败不影响绑定）
                    tryShareReward(storeId, existingUser.getId(), result);

                    // 删除当前重复的用户记录
                    // ★ 注意：先把该 openid 的绑定行迁到合并后的用户上再删用户，
                    // 否则绑定表会残留指向已删除用户的脏行。
                    // existingUser 前面被赋值过，不是 effectively final，lambda 里要用副本。
                    final Long mergedUserId = existingUser.getId();
                    openidBindRepo.findByMpTypeAndOpenid("WECHAT", openid).ifPresent(b -> {
                        if (profile.getId() != null) {
                            b.setUserId(mergedUserId);
                            b.setUpdatedAt(LocalDateTime.now());
                            openidBindRepo.save(b);
                        }
                    });
                    customerRepo.delete(profile);

                    // 返回合并后的用户ID
                    result.put("success", true);
                    result.put("phone", phone);
                    result.put("openid", openid);
                    result.put("userId", existingUser.getId());
                    result.put("merged", true);
                    return result;
                } else {
                    // 正常更新手机号
                    profile.setPhone(phone);
                    profile.setSiteId(storeId);
                    customerRepo.save(profile);

                    // 同步更新会员表手机号
                    StoreMember member = storeMemberRepo.findByStoreIdAndUserId(storeId, profile.getId()).orElse(null);
                    if (member == null) {
                        member = new StoreMember();
                        member.setStoreId(storeId);
                        member.setUserId(profile.getId());
                        member.setWechatOpenid(openid);
                        member.setChannel("ONLINE");
                        member.setMemberLevel("NORMAL");
                        member.setPoints(0);
                        member.setStatus("ACTIVE");
                        member.setCreatedAt(LocalDateTime.now());
                    }
                    member.setPhone(phone);
                    // MEMBER-NAME-002：绑手机不再用昵称覆盖 name（旧版这里是无条件覆盖，
                    // 会冲掉商家在后台录入的真名；昵称只进独立槽位）
                    if (profile.getNickname() != null && !profile.getNickname().isBlank()) {
                        member.setWechatNickname(profile.getNickname());
                    }
                    member.setLastVisitAt(LocalDateTime.now());
                    member.setUpdatedAt(LocalDateTime.now());
                    storeMemberRepo.save(member);

                    // 2026-11-17：分享拉新——手机号授权成功即触发（幂等；失败不影响绑定）
                    tryShareReward(storeId, profile.getId(), result);

                    result.put("success", true);
                    result.put("phone", phone);
                    result.put("openid", openid);
                    result.put("userId", profile.getId());
                    return result;
                }
            } else {
                result.put("success", false);
                result.put("error", "用户不存在");
                return result;
            }
        } catch (Exception e) {
            log.error("[WechatMini] 手机号绑定异常: {}", e.getMessage());
            result.put("success", false);
            result.put("error", "绑定异常: " + e.getMessage());
            return result;
        }
    }

    /**
     * ★ 2026-11-17（LC-MULTI-WX-1117）：按 openid 解析用户（一个用户可绑多个微信）。
     *
     * <p>查找顺序：① openid 绑定表（{@code lc_user_openid_bind}）——新逻辑，
     * 支持同一手机号绑多个微信都指向同一个 lc_user；
     * ② 回退 {@code lc_user.openid} 单值列——老数据（绑定表建立前注册的用户）零迁移。</p>
     *
     * <p>命中老字段时顺手把绑定补录进绑定表，下次就走新路径。</p>
     */
    private User resolveUserByOpenid(Long storeId, String openid, String mpType) {
        if (openid == null || openid.isBlank()) return null;
        // ① 绑定表
        try {
            Long uid = openidBindRepo.findUserIdByMpTypeAndOpenid(mpType, openid);
            if (uid != null) {
                User u = customerRepo.findById(uid).orElse(null);
                if (u != null) return u;
                // 绑定指向的用户已被删除：清掉这条脏绑定，继续回退
                openidBindRepo.findByMpTypeAndOpenid(mpType, openid).ifPresent(openidBindRepo::delete);
            }
        } catch (Exception e) {
            log.warn("[WechatMini] openid 绑定表查询失败，回退老字段: {}", e.getMessage());
        }
        // ② 老字段回退
        User legacy = customerRepo.findByOpenid(openid).orElse(null);
        if (legacy != null) {
            bindOpenid(legacy.getId(), openid, mpType);
        }
        return legacy;
    }

    /**
     * 登记 openid → user_id 绑定（幂等：唯一键冲突时忽略）。
     *
     * <p>幂等靠唯一键 {@code uk_mp_type_openid}，不靠「先查再插」——
     * 并发登录时两个请求都会查到「不存在」，然后一个插成功一个撞键，后者忽略即可。</p>
     */
    private void bindOpenid(Long userId, String openid, String mpType) {
        if (userId == null || openid == null || openid.isBlank()) return;
        try {
            if (openidBindRepo.findByMpTypeAndOpenid(mpType, openid).isPresent()) return;
            UserOpenidBind b = new UserOpenidBind();
            b.setUserId(userId);
            b.setOpenid(openid);
            b.setMpType(mpType);
            b.setBindSource("AUTHORIZE");
            b.setCreatedAt(LocalDateTime.now());
            b.setUpdatedAt(LocalDateTime.now());
            openidBindRepo.save(b);
        } catch (Exception e) {
            // 唯一键冲突 = 别人已绑，忽略；其它异常只记 warn，绝不影响登录
            log.warn("[WechatMini] openid 绑定登记失败 userId={} openid={}: {}", userId, openid, e.getMessage());
        }
    }

    /**
     * 2026-11-17 分享拉新奖励触发点（login / bindPhone 成功路径统一收口）。
     *
     * <p>条件三缺一不发：① 被邀请人手机号已绑定（=「授权成功」）；
     * ② 被邀请人存在邀请关系（lc_user.invite_by，首次登录锁定）；③ 尚未为此人发过奖励（幂等）。
     * REQUIRES_NEW + 全量 try/catch，任何异常只记 warn，绝不让发券问题破坏登录主链路。</p>
     */
    private void tryShareReward(Long storeId, Long inviteeUserId, Map<String, Object> result) {
        try {
            User u = customerRepo.findById(inviteeUserId).orElse(null);
            if (u == null || u.getPhone() == null || u.getPhone().isBlank() || u.getInviteBy() == null) {
                return;
            }
            Map<String, Object> rw = shareRewardService.reward(storeId, u.getInviteBy(), u.getId());
            if (Boolean.TRUE.equals(rw.get("issued"))) {
                result.put("shareReward", rw);
            }
        } catch (Exception e) {
            log.warn("[ShareReward] 分享奖励发放失败（不影响登录主链路）: {}", e.getMessage());
        }
    }

    /**
     * 发送小程序订阅消息
     *
     * @param storeId      门店ID
     * @param openid       接收者openid
     * @param templateId   订阅模板ID
     * @param data         模板数据
     * @param page         点击跳转页面路径（可选）
     */
    public boolean sendSubscribeMessage(Long storeId, String openid,
                                        String templateId,
                                        Map<String, String> data,
                                        String page) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("touser", openid);
            body.put("template_id", templateId);
            if (page != null && !page.isBlank()) {
                body.put("page", page);
            }

            // 订阅消息的数据格式: { "thing1": { "value": "xxx" }, "number2": { "value": "123" } }
            Map<String, Object> dataMap = new LinkedHashMap<>();
            if (data != null) {
                for (Map.Entry<String, String> e : data.entrySet()) {
                    Map<String, String> kv = new LinkedHashMap<>();
                    kv.put("value", e.getValue() != null ? e.getValue() : "");
                    dataMap.put(e.getKey(), kv);
                }
            }
            body.put("data", dataMap);

            String resp = apiClient.postWithMiniToken(storeId,
                    "/cgi-bin/message/subscribe/send",
                    json.writeValueAsString(body));

            return checkSubscribeResponse(resp, openid, templateId);
        } catch (Exception e) {
            log.error("[WechatMini] 订阅消息发送异常 openid={}: {}", openid, e.getMessage());
            return false;
        }
    }

    /**
     * 快捷发送订单状态订阅消息
     */
    public boolean sendOrderStatusSubscribe(Long storeId, String openid,
                                            String orderNo, String status,
                                            String productName, String remark) {
        String templateId = getSubscribeTemplateId(storeId, "order_status");
        if (templateId == null) {
            log.warn("[WechatMini] 门店 {} 未配置订单状态订阅模板ID", storeId);
            return false;
        }
        Map<String, String> data = new LinkedHashMap<>();
        data.put("thing1", productName);
        data.put("character_string2", orderNo);
        data.put("phrase3", status);
        data.put("thing4", remark != null ? remark : "感谢您的惠顾");
        return sendSubscribeMessage(storeId, openid, templateId, data, "pages/order/order");
    }

    // ====== 私有方法 ======

    /**
     * 从配置中读取小程序订阅模板ID
     * templateMsgConfig JSON 格式扩展: { "order_status": "模板ID", ... }
     */
    private String getSubscribeTemplateId(Long storeId, String scene) {
        Optional<StoreWechatConfig> opt = wechatConfigRepo.findByStoreId(storeId);
        if (opt.isEmpty()) return null;
        String cfg = opt.get().getTemplateMsgConfig();
        if (cfg == null || cfg.isBlank()) return null;
        try {
            var tree = json.readTree(cfg);
            if (tree.has(scene)) return tree.get(scene).asText();
        } catch (Exception e) {
            log.warn("[WechatMini] 解析 templateMsgConfig 失败 storeId={}: {}", storeId, e.getMessage());
        }
        return null;
    }

    /**
     * 小程序「我的」页显示的昵称（MEMBER-NAME-003）
     *
     * 旧写法在昵称为空时兜底成「LensCabin会员」，于是小程序上会看到「LensCabin会员」这种人不像人、
     * 串不像串的东西。这里改成：真昵称 → 尾号XXXX → 「会员」，并且把历史上的
     * 「LensCabin会员」占位串一律当空值（同 MemberNames.isPlaceholder 口径）。
     */
    private String displayNickname(User profile) {
        String nick = profile.getNickname();
        if (!MemberNames.isPlaceholder(nick)) {
            return nick.trim();
        }
        String tail = MemberNames.phoneTail(profile.getPhone());
        return tail != null ? "尾号" + tail : "会员";
    }

    private boolean checkSubscribeResponse(String resp, String openid, String templateId) {
        if (resp == null) {
            log.error("[WechatMini] 订阅消息发送失败(无响应) openid={}", openid);
            return false;
        }
        try {
            var tree = json.readTree(resp);
            if (tree.has("errcode") && tree.get("errcode").asInt() != 0) {
                int code = tree.get("errcode").asInt();
                String msg = tree.has("errmsg") ? tree.get("errmsg").asText() : "";
                // 43101=用户拒收, 40003=invalid openid
                log.error("[WechatMini] 订阅消息失败 code={} msg={} openid={}", code, msg, openid);
                return false;
            }
            log.info("[WechatMini] 订阅消息发送成功 openid={} templateId={}", openid, templateId);
            return true;
        } catch (Exception e) {
            log.error("[WechatMini] 解析响应失败: {}", e.getMessage());
            return false;
        }
    }

    private static String urlEncode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
