package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.entity.StoreStaffWxBinding;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.repository.StoreStaffWxBindingRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AiAutomationQueryService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Agent 团队 - 员工绑定（数字员工中心）
 * <p>绑定关系复用 lc_staff_wx_binding：wx_appid 存团队 key（TEAM:wechat / TEAM:qq ...），
 * 扫码授权前 openid 记占位串 PENDING:teamKey:staffId，员工扫码后替换为真实 openid。</p>
 */
@Controller
@RequestMapping("/merchant/api/agent-team")
public class MerchantAgentTeamController {

    private static final Map<String, String> TEAM_NAMES = new LinkedHashMap<>();
    static {
        TEAM_NAMES.put("wechat", "微信营销 Agent 团队");
        TEAM_NAMES.put("qq", "QQ 营销 Agent 团队");
        TEAM_NAMES.put("order", "开单辅助 Agent 团队");
        TEAM_NAMES.put("goods", "商品录入 Agent 团队");
        TEAM_NAMES.put("stock", "仓管 Agent 团队");
        TEAM_NAMES.put("service", "业务客服 Agent 团队");
        TEAM_NAMES.put("data", "数据运营 Agent 团队");
        TEAM_NAMES.put("finance", "财务辅助 Agent 团队");
        TEAM_NAMES.put("tech", "技术 Agent 团队");
    }

    private final StoreStaffWxBindingRepository bindingRepo;
    private final StoreStaffRepository staffRepo;
    private final AiAutomationQueryService queryService;

    public MerchantAgentTeamController(StoreStaffWxBindingRepository bindingRepo,
                                       StoreStaffRepository staffRepo,
                                       AiAutomationQueryService queryService) {
        this.bindingRepo = bindingRepo;
        this.staffRepo = staffRepo;
        this.queryService = queryService;
    }

    private Long storeId(HttpSession session) {
        /* 2026-11-13-05：原实现 storeId == null ? 1L : storeId 会在缺归属时静默落到 1 号店（错店绑定），
           统一改走权威规则 AiAutomationQueryService#resolvePcStore */
        return queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
    }

    private String teamKey(String key) {
        if (key == null || key.isEmpty()) return "wechat";
        return "TEAM:" + key;
    }

    private String displayRole(String role) {
        if (role == null) return "员工";
        switch (role) {
            case "MANAGER": return "店长";
            case "STORE_ADMIN": return "门店管理员";
            case "GUIDE": return "导购";
            case "STAFF": return "店员";
            case "OPTICIAN": return "验光师";
            case "OWNER": return "店主";
            default: return role;
        }
    }

    /** 团队已绑定成员 */
    @GetMapping("/members")
    @ResponseBody
    public Map<String, Object> members(@RequestParam String teamKey, HttpSession session) {
        Long storeId = storeId(session);
        String appid = teamKey(teamKey);
        List<Map<String, Object>> list = new ArrayList<>();
        for (StoreStaffWxBinding b : bindingRepo.findByStoreIdAndWxAppidAndStatusOrderByIdDesc(storeId, appid, "ACTIVE")) {
            Map<String, Object> m = new HashMap<>();
            m.put("id", b.getId());
            m.put("staffId", b.getStaffId());
            m.put("bindAt", b.getBindAt());
            m.put("wxReady", b.getOpenid() != null && !b.getOpenid().startsWith("PENDING:"));
            Optional<StoreStaff> s = staffRepo.findById(b.getStaffId());
            m.put("staffName", s.map(x -> x.getRealName() != null ? x.getRealName() : x.getUsername()).orElse("?"));
            m.put("staffPhone", s.map(StoreStaff::getPhone).orElse(""));
            m.put("staffRole", displayRole(s.map(StoreStaff::getRole).orElse(null)));
            list.add(m);
        }
        Map<String, Object> r = new HashMap<>();
        r.put("success", true);
        r.put("teamName", TEAM_NAMES.getOrDefault(teamKey, teamKey));
        r.put("list", list);
        return r;
    }

    /** 本店可选员工（排除已绑定该团队的） */
    @GetMapping("/staffs")
    @ResponseBody
    public Map<String, Object> staffs(@RequestParam String teamKey, HttpSession session) {
        Long storeId = storeId(session);
        String appid = teamKey(teamKey);
        Set<Long> bound = new HashSet<>();
        for (StoreStaffWxBinding b : bindingRepo.findByStoreIdAndWxAppidAndStatusOrderByIdDesc(storeId, appid, "ACTIVE")) {
            bound.add(b.getStaffId());
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (StoreStaff s : staffRepo.findByStoreIdOrderByIdAsc(storeId)) {
            if (!"ACTIVE".equals(s.getStatus())) continue;
            if (bound.contains(s.getId())) continue;
            Map<String, Object> m = new HashMap<>();
            m.put("staffId", s.getId());
            m.put("staffName", s.getRealName() != null ? s.getRealName() : s.getUsername());
            m.put("staffPhone", s.getPhone());
            m.put("staffRole", displayRole(s.getRole()));
            list.add(m);
        }
        return Map.of("success", true, "list", list);
    }

    /** 绑定员工到团队 */
    @PostMapping("/bind")
    @ResponseBody
    public Map<String, Object> bind(@RequestBody Map<String, Object> body, HttpSession session) {
        Long storeId = storeId(session);
        try {
            String key = body.get("teamKey") == null ? "wechat" : body.get("teamKey").toString();
            Long staffId = Long.valueOf(body.get("staffId").toString());
            String appid = teamKey(key);
            Optional<StoreStaff> staff = staffRepo.findById(staffId);
            if (staff.isEmpty()) {
                return Map.of("success", false, "message", "员工不存在");
            }
            boolean dup = bindingRepo.findByStoreIdAndWxAppidAndStatusOrderByIdDesc(storeId, appid, "ACTIVE")
                    .stream().anyMatch(b -> staffId.equals(b.getStaffId()));
            if (dup) {
                return Map.of("success", false, "message", "该员工已在本团队中");
            }
            StoreStaffWxBinding b = new StoreStaffWxBinding();
            b.setStoreId(storeId);
            b.setStaffId(staffId);
            b.setWxAppid(appid);
            b.setOpenid("PENDING:" + key + ":" + staffId);
            b.setStatus("ACTIVE");
            b.setBindAt(LocalDateTime.now());
            bindingRepo.save(b);
            String name = staff.get().getRealName() != null ? staff.get().getRealName() : staff.get().getUsername();
            return Map.of("success", true, "message", "已绑定 " + name + "，等待扫码授权");
        } catch (Exception e) {
            return Map.of("success", false, "message", "绑定失败: " + e.getMessage());
        }
    }

    /** 解除绑定 */
    @PostMapping("/unbind")
    @ResponseBody
    public Map<String, Object> unbind(@RequestBody Map<String, Object> body, HttpSession session) {
        Long storeId = storeId(session);
        try {
            Long id = Long.valueOf(body.get("id").toString());
            StoreStaffWxBinding b = bindingRepo.findById(id).orElse(null);
            if (b == null || !storeId.equals(b.getStoreId())) {
                return Map.of("success", false, "message", "绑定记录不存在");
            }
            b.setStatus("UNBOUND");
            b.setUnbindAt(LocalDateTime.now());
            bindingRepo.save(b);
            return Map.of("success", true, "message", "已解除绑定");
        } catch (Exception e) {
            return Map.of("success", false, "message", "解绑失败: " + e.getMessage());
        }
    }
}
