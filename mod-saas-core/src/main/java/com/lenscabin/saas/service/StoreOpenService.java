package com.lenscabin.saas.service;

import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.StoreApply;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.StoreApplyRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 开店服务（2026-12-16 下沉到 mod-saas-core）。
 *
 * <p><b>为什么下沉</b>：开店原先只有一条路径 —— SaaS 后台人工点「一键开通」，
 * 逻辑写在 {@code StoreApplyAdminController} 里。但小程序端的规则是
 * 「知遇会员免审批、提交即建档」，顾客在 {@code /api/store/apply} 提交后
 * 应当<b>当场开通</b>，等管理员点按钮就是断点。
 * 而 mod-site-api 不能依赖 mod-admin（依赖方向反了），所以建店逻辑必须放到
 * 双方都能依赖的 mod-saas-core，保证「后台手动开通」与「API 自动开通」走同一份代码。</p>
 *
 * <p><b>红线</b>：
 * <ol>
 *   <li>编号分配必须防撞车（{@link #nextStoreCode}），否则两个申请拿到同一编号；</li>
 *   <li>店主账号密码随机生成、只写库，不进日志、不在顾客侧明文展示；</li>
 *   <li>小程序码生成失败不影响开店成功，只记录原因、可事后补生成；</li>
 *   <li>开通必须幂等：已 OPENED 的申请不重复建店。</li>
 * </ol>
 */
@Service
public class StoreOpenService {

    private static final Logger log = LoggerFactory.getLogger(StoreOpenService.class);

    /** 新店默认挂的商家（平台默认商家）。二级店统一归在商家—门店这一层。 */
    public static final long DEFAULT_FACTORY_ID = 1L;
    /** 门店编号起始值（空库从 866 起） */
    private static final int CODE_START = 866;
    /** 新店开通赠送的 AI 积分 */
    private static final int GIFT_CREDITS = 50;
    /** 新店从平台旗舰店继承的白名单配置（只搬功能开关，不搬密钥） */
    private static final List<String> INHERIT_CONFIG_KEYS =
            List.of("feature_ai_tryon", "feature_customer_multimedia", "tryon_options");

    private final StoreRepository storeRepo;
    private final StoreStaffRepository staffRepo;
    private final StoreApplyRepository applyRepo;
    private final StoreQrcodeService qrcodeService;
    private final AiCreditService aiCreditService;
    private final EntityManager em;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public StoreOpenService(StoreRepository storeRepo,
                             StoreStaffRepository staffRepo,
                             StoreApplyRepository applyRepo,
                             StoreQrcodeService qrcodeService,
                             AiCreditService aiCreditService,
                             EntityManager em) {
        this.storeRepo = storeRepo;
        this.staffRepo = staffRepo;
        this.applyRepo = applyRepo;
        this.qrcodeService = qrcodeService;
        this.aiCreditService = aiCreditService;
        this.em = em;
    }

    /** 开通结果 */
    public static class OpenResult {
        public final boolean opened;
        public final String storeCode;
        public final String username;
        public final String password;
        public final Long storeId;
        public final String qrcodeUrl;
        public final String message;

        OpenResult(boolean opened, String storeCode, String username, String password,
                   Long storeId, String qrcodeUrl, String message) {
            this.opened = opened;
            this.storeCode = storeCode;
            this.username = username;
            this.password = password;
            this.storeId = storeId;
            this.qrcodeUrl = qrcodeUrl;
            this.message = message;
        }
    }

    /**
     * 为一条申请开通门店。
     *
     * <p><b>事务注意</b>：本方法带 {@code @Transactional}，内部失败整体回滚。
     * 为避免「回滚后内存实体状态与库不一致」，这里按 id 重新读取申请记录，
     * 调用方传进来的对象只用于取 id。</p>
     *
     * @param apply 已落库的申请记录（只用它的 id）
     * @return 开通结果；已开通的申请返回 opened=false，不重复建店
     */
    @Transactional
    public OpenResult open(StoreApply apply) {
        if (apply == null || apply.getId() == null) {
            return new OpenResult(false, null, null, null, null, null, "申请记录不存在");
        }
        StoreApply fresh = applyRepo.findById(apply.getId()).orElse(null);
        if (fresh == null) {
            return new OpenResult(false, null, null, null, null, null, "申请记录不存在");
        }
        apply = fresh;
        if ("OPENED".equals(apply.getStatus())) {
            return new OpenResult(false, apply.getStoreCode(), apply.getStaffUsername(),
                    null, apply.getStoreId(), apply.getQrcodeUrl(),
                    "该申请已开通过（编号 " + apply.getStoreCode() + "），不重复建店");
        }

        String code = nextStoreCode();

        Store store = new Store();
        store.setStoreCode(code);
        store.setFactoryId(DEFAULT_FACTORY_ID);
        store.setStoreName(code + " 工厂店");
        store.setPhone(apply.getPhone());
        store.setStoreType("SUPPLY");
        store.setStoreLevel("C");
        store.setStatus("ACTIVE");
        store.setDescription("个人申请开通 · 工厂直营");
        store.setCreatedAt(LocalDateTime.now());
        store.setUpdatedAt(LocalDateTime.now());
        storeRepo.save(store);

        // 新店继承平台旗舰店的业务开关：新店没有 feature_ai_tryon 配置时，
        // 小程序进店会拿默认 false，AI 试戴入口整块消失，顾客根本用不了。
        // 只复制白名单里的展示/功能配置，支付密钥等敏感配置一律不复制。
        inheritPlatformConfig(store.getId());

        // 开通即送 50 AI 积分：新店没有积分账户时，ModelRouterService 会因余额不足
        // 直接拒绝 AI 调用，店主一进店就全是报错。
        aiCreditService.gift(store.getId(), GIFT_CREDITS, "新店开通赠送 " + GIFT_CREDITS + " AI积分");

        // 店主账号：账号就是门店编号（如 866）；密码随机生成只写库，
        // 由专属管家人工发给店主，不在顾客侧明文展示。
        String username = code;
        String password = randomPassword(10);
        StoreStaff staff = new StoreStaff();
        staff.setStoreId(store.getId());
        staff.setUsername(username);
        staff.setPassword(passwordEncoder.encode(password));
        staff.setRealName(apply.getRealName());
        staff.setPhone(apply.getPhone());
        staff.setRole("OWNER");
        staff.setStatus("ACTIVE");
        staff.setMustChangePassword(false);
        staffRepo.save(staff);

        apply.setStatus("OPENED");
        apply.setStoreCode(code);
        apply.setStoreId(store.getId());
        apply.setStaffUsername(username);
        apply.setStaffPassword(password);
        apply.setOpenedAt(LocalDateTime.now());

        // 小程序码生成失败不影响开店成功，只记原因，可事后补生成
        String qrUrl = null;
        try {
            qrUrl = qrcodeService.generateByStoreCode(code);
        } catch (Exception e) {
            apply.setRemark("工厂店码生成失败：" + shortMsg(e));
            log.warn("[开店] 小程序码生成失败 code={} msg={}", code, shortMsg(e));
        }
        apply.setQrcodeUrl(qrUrl);
        applyRepo.save(apply);

        return new OpenResult(true, code, username, password, store.getId(), qrUrl,
                "已开通：" + code + " 工厂店，账号 " + username);
    }

    /** 补生成小程序码（码生成失败时事后补） */
    @Transactional
    public String rebuildQrcode(StoreApply apply) throws Exception {
        if (apply == null || apply.getId() == null) {
            throw new IllegalStateException("申请记录不存在");
        }
        StoreApply fresh = applyRepo.findById(apply.getId()).orElse(null);
        if (fresh == null || !"OPENED".equals(fresh.getStatus())) {
            throw new IllegalStateException("需先开通才能生成工厂店码");
        }
        String qr = qrcodeService.generateByStoreCode(fresh.getStoreCode());
        fresh.setQrcodeUrl(qr);
        fresh.setRemark(null);
        applyRepo.save(fresh);
        return qr;
    }

    /**
     * 从平台旗舰店（store_id=1）继承白名单配置。
     * 只搬「功能开关 / 试戴选项」这类展示与能力配置；AppSecret、支付私钥等一律不搬，
     * 新店仍走平台店（1）的微信与支付通道。
     */
    private void inheritPlatformConfig(Long newStoreId) {
        for (String key : INHERIT_CONFIG_KEYS) {
            em.createNativeQuery(
                    "insert into lc_store_config (store_id, config_key, config_value, description) "
                            + "select :sid, config_key, config_value, description from lc_store_config "
                            + "where store_id = 1 and config_key = :k")
                    .setParameter("sid", newStoreId)
                    .setParameter("k", key)
                    .executeUpdate();
        }
    }

    /** 下一个门店编号：取现有最大编号 +1，空库从 866 起；撞车继续 +1 */
    private String nextStoreCode() {
        Object max = em.createNativeQuery(
                "select max(cast(store_code as unsigned)) from lc_store where store_code is not null and store_code regexp '^[0-9]+'")
                .getSingleResult();
        long next = CODE_START;
        if (max != null) {
            next = Math.max(CODE_START, ((Number) max).longValue() + 1);
        }
        while (true) {
            String code = String.valueOf(next);
            if (storeRepo.findByStoreCode(code).isEmpty()) {
                return code;
            }
            next++;
        }
    }

    /** 随机密码：门店编号即账号，密码随机生成，不落日志、不在前台明文展示 */
    private String randomPassword(int len) {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
        java.security.SecureRandom rnd = new java.security.SecureRandom();
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(chars.charAt(rnd.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private String shortMsg(Exception e) {
        String m = e.getMessage();
        if (m == null) {
            return e.getClass().getSimpleName();
        }
        return m.length() > 160 ? m.substring(0, 160) : m;
    }
}
