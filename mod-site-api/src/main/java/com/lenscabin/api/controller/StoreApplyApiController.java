package com.lenscabin.api.controller;

import com.lenscabin.common.entity.FissionMember;
import com.lenscabin.common.entity.StoreApply;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.FissionMemberRepository;
import com.lenscabin.common.repository.StoreApplyRepository;
import com.lenscabin.common.repository.UserRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 顾客端「申请开工厂直营店」接口。
 *
 * 规则（2026-12-16 与老板确认）：
 * 1. 只填姓名 + 手机号；
 * 2. 必须已有知遇会员资格（lc_fission_member 中 status=ACTIVE）；
 * 3. **知遇会员免审批：提交即建档** —— 当场分配编号、建 lc_store、发店主账号、生成小程序码；
 *    申请记录直接置 OPENED，不再等平台管理员点「开通」（小程序端文案早已写明「免审批、提交即建档」，
 *    此前断在后端只写 PENDING）；
 * 4. 同一账号重复提交幂等返回已有结果，不会重复建店；
 * 5. 新店归在「商家—门店」这一层，统一挂默认商家（StoreOpenService.DEFAULT_FACTORY_ID）。
 *
 * 2026-12-03 安全收口：三个接口全部改为登录态鉴权（Bearer site token），
 * 身份一律取 token 里的 userId，不再信任请求里传的手机号。
 * 此前 /status 仅凭手机号就返回明文初始密码，等于任何人知道号码即可接管店主后台。
 * 建店密码由 StoreOpenService 随机生成只写库，顾客侧仍不下发。
 */
@RestController
@RequestMapping("/api/store/apply")
public class StoreApplyApiController {

    private static final Logger log = LoggerFactory.getLogger(StoreApplyApiController.class);

    private final StoreApplyRepository applyRepo;
    private final UserRepository userRepo;
    private final FissionMemberRepository fissionRepo;
    private final com.lenscabin.saas.service.StoreOpenService storeOpenService;

    public StoreApplyApiController(StoreApplyRepository applyRepo,
                                   UserRepository userRepo,
                                   FissionMemberRepository fissionRepo,
                                   com.lenscabin.saas.service.StoreOpenService storeOpenService) {
        this.applyRepo = applyRepo;
        this.userRepo = userRepo;
        this.fissionRepo = fissionRepo;
        this.storeOpenService = storeOpenService;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> submit(@RequestBody(required = false) Map<String, Object> body,
                                                      HttpServletRequest request) {
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) {
            return unauthorized();
        }
        Optional<User> userOpt = userRepo.findById(userId);
        if (userOpt.isEmpty()) {
            return unauthorized();
        }
        User user = userOpt.get();
        String phone = user.getPhone() == null ? null : user.getPhone().trim();
        String realName = trim(body == null ? null : body.get("realName"));

        if (phone == null || !phone.matches("1\\d{10}")) {
            return bad("你的账号还没有绑定手机号，请先在小程序登录后再申请");
        }
        if (realName == null || realName.length() < 2) {
            return bad("请填写真实姓名");
        }

        // 已提交过：幂等返回（按登录账号，其次按手机号兼容历史记录）
        Optional<StoreApply> existed = applyRepo.findTopByUserIdOrderByCreatedAtDesc(userId);
        if (existed.isEmpty()) {
            existed = applyRepo.findTopByPhoneOrderByCreatedAtDesc(phone);
        }
        if (existed.isPresent()) {
            StoreApply a = existed.get();
            Map<String, Object> d = new HashMap<>();
            d.put("applyId", a.getId());
            d.put("status", a.getStatus());
            d.put("realName", a.getRealName());
            d.put("phone", a.getPhone());
            if ("OPENED".equals(a.getStatus())) {
                d.put("storeCode", a.getStoreCode());
                d.put("username", a.getStaffUsername());
                // 2026-12-03：登录密码不下发，店主扫码加专属管家领取
                d.put("password", null);
                d.put("qrcodeUrl", a.getQrcodeUrl());
                return ResponseEntity.ok(ok("你的工厂店已开通", d));
            }
            // 2026-12-16：上一条申请建店失败留下的 PENDING 记录，顾客再提交时
            // 直接重试建店，否则顾客会永远卡在「等待开通」。
            if (isMember(fissionRepo, userId)) {
                try {
                    com.lenscabin.saas.service.StoreOpenService.OpenResult r = storeOpenService.open(a);
                    d.put("status", a.getStatus());
                    d.put("storeCode", r.storeCode);
                    d.put("username", r.username);
                    d.put("password", null);
                    d.put("qrcodeUrl", r.qrcodeUrl);
                    return ResponseEntity.ok(ok("你的工厂店已开通", d));
                } catch (Exception e) {
                    log.warn("[开店] 重试建店失败 applyId={} msg={}", a.getId(), e.getMessage());
                }
            }
            return ResponseEntity.ok(ok("申请已提交，等待开通", d));
        }

        // 会员资格校验：登录账号 -> lc_fission_member(ACTIVE)
        if (!isMember(fissionRepo, userId)) {
            return ResponseEntity.ok(fail("你还不是知遇会员，开通知遇会员后才能开店"));
        }

        StoreApply apply = new StoreApply();
        apply.setRealName(realName);
        apply.setPhone(phone);
        apply.setUserId(userId);
        apply.setStatus("PENDING");
        apply.setCreatedAt(LocalDateTime.now());
        applyRepo.save(apply);

        // 知遇会员免审批：当场建店（分配编号 → 建 lc_store → 建店主账号 → 生成小程序码）。
        // 失败则回滚为 PENDING，记录留在后台可人工重试，不丢申请。
        try {
            com.lenscabin.saas.service.StoreOpenService.OpenResult r = storeOpenService.open(apply);
            Map<String, Object> d = new HashMap<>();
            d.put("applyId", apply.getId());
            d.put("status", apply.getStatus());
            d.put("realName", realName);
            d.put("phone", phone);
            d.put("storeCode", r.storeCode);
            d.put("username", r.username);
            // 登录密码不下发（随机生成只写库），由专属管家人工发给店主
            d.put("password", null);
            d.put("qrcodeUrl", r.qrcodeUrl);
            return ResponseEntity.ok(ok("你的工厂店已开通", d));
        } catch (Exception e) {
            log.warn("[开店] 自动建店失败 applyId={} msg={}", apply.getId(), e.getMessage());
            Map<String, Object> d = new HashMap<>();
            d.put("applyId", apply.getId());
            d.put("status", "PENDING");
            return ResponseEntity.ok(ok("申请已提交，等待开通", d));
        }
    }

    /** 资格查询（小程序进入页面时判断当前登录账号是否具备开店资格） */
    @GetMapping("/qualify")
    public ResponseEntity<Map<String, Object>> qualify(HttpServletRequest request) {
        Long userId = ApiAuthController.resolveUserId(request);
        boolean registered = false;
        boolean member = false;
        if (userId != null) {
            Optional<User> u = userRepo.findById(userId);
            registered = u.isPresent();
            Optional<FissionMember> m = fissionRepo.findByUserId(userId);
            member = m.isPresent() && "ACTIVE".equalsIgnoreCase(m.get().getStatus());
        }
        Map<String, Object> d = new HashMap<>();
        d.put("registered", registered);
        d.put("isMember", member);
        return ResponseEntity.ok(ok("OK", d));
    }

    /** 查询进度（只返回当前登录账号自己的申请） */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status(HttpServletRequest request) {
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) {
            return unauthorized();
        }
        Optional<StoreApply> a = applyRepo.findTopByUserIdOrderByCreatedAtDesc(userId);
        if (a.isEmpty()) {
            return ResponseEntity.ok(fail("没有找到申请记录"));
        }
        StoreApply ap = a.get();
        Map<String, Object> d = new HashMap<>();
        d.put("applyId", ap.getId());
        d.put("realName", ap.getRealName());
        d.put("status", ap.getStatus());
        d.put("storeCode", ap.getStoreCode());
        d.put("username", ap.getStaffUsername());
        // 2026-12-03：登录密码不下发，店主扫码加专属管家领取
        d.put("password", null);
        d.put("qrcodeUrl", ap.getQrcodeUrl());
        d.put("createdAt", ap.getCreatedAt());
        d.put("openedAt", ap.getOpenedAt());
        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("message", "OK");
        resp.put("data", d);
        return ResponseEntity.ok(resp);
    }

    /** 知遇会员资格：登录账号 -> lc_fission_member(ACTIVE) */
    private static boolean isMember(FissionMemberRepository fissionRepo, Long userId) {
        if (userId == null) return false;
        Optional<FissionMember> m = fissionRepo.findByUserId(userId);
        return m.isPresent() && "ACTIVE".equalsIgnoreCase(m.get().getStatus());
    }

    private ResponseEntity<Map<String, Object>> unauthorized() {
        Map<String, Object> resp = new HashMap<>();
        resp.put("success", false);
        resp.put("error", "未登录或登录已过期");
        return ResponseEntity.status(401).body(resp);
    }

    private ResponseEntity<Map<String, Object>> bad(String msg) {
        Map<String, Object> resp = new HashMap<>();
        resp.put("success", false);
        resp.put("error", msg);
        resp.put("message", msg);
        return ResponseEntity.badRequest().body(resp);
    }

    private Map<String, Object> ok(String msg, Map<String, Object> data) {
        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("message", msg);
        resp.put("data", data);
        return resp;
    }

    private Map<String, Object> fail(String msg) {
        Map<String, Object> resp = new HashMap<>();
        resp.put("success", false);
        resp.put("message", msg);
        resp.put("error", msg);
        return resp;
    }

    private String trim(Object o) {
        if (o == null) {
            return null;
        }
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }
}
