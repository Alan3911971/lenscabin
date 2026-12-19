package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.config.MerchantRoles;
import com.lenscabin.merchant.service.AgentTaskRunService;
import com.lenscabin.merchant.service.AgentTaskScheduler;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * AI 数字员工中心 — 成员管理接口（2026-10-21 从 MerchantAiCenterController 拆分）。
 *
 * <p>原 /merchant/api/ai/member* 系列端点：成员列表 + 微信绑定、新增/编辑、停用/启用、微信解绑。
 * 继承 AiCenterBaseController 复用 jdbc 与工具方法。
 */
@RestController
@RequestMapping("/merchant/api/ai")
public class MerchantAiMemberController extends AiCenterBaseController {

    /* 2026-11-13 QA 返工：白名单提为公共常量 MerchantRoles.STORE_ROLES，
       与 MerchantStaffController / MerchantStoreStaffController 共用一份，防止三处漂移。
       用途与原因见 MerchantRoles 的 javadoc（身份判定信任 merchantRole，特权角色不许自造）。 */
    public MerchantAiMemberController(JdbcTemplate jdbc, AgentTaskRunService runner,
                                      ObjectProvider<AgentTaskScheduler> schedulerProvider) {
        super(jdbc, runner, schedulerProvider);
    }

    /** 成员管理：成员列表（lc_store_staff）+ 微信绑定列表（lc_staff_wx_binding） */
    @GetMapping("/member")
    public Map<String, Object> member() {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            Long storeId = resolveStoreId();

            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT s.id, s.username, IFNULL(s.real_name,'') AS rn, IFNULL(s.phone,'') AS ph, "
                            + "IFNULL(s.role,'') AS role, IFNULL(s.status,'') AS st, s.created_at, "
                            + "b.openid AS openid, IFNULL(b.status,'') AS bst, b.bind_at "
                            + "FROM lc_store_staff s "
                            + "LEFT JOIN lc_staff_wx_binding b ON b.staff_id = s.id AND b.status = 'ACTIVE' "
                            + "WHERE s.store_id = ? ORDER BY s.id", storeId);

            List<Object> members = new ArrayList<>();
            int active = 0, bound = 0;
            for (Map<String, Object> m : rows) {
                String st = str(m.get("st"));
                if ("ACTIVE".equalsIgnoreCase(st)) active++;
                String openid = str(m.get("openid"));
                boolean wx = !openid.isEmpty() && "ACTIVE".equalsIgnoreCase(str(m.get("bst")));
                if (wx) bound++;
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("id", m.get("id"));
                x.put("name", str(m.get("rn")).isEmpty() ? str(m.get("username")) : str(m.get("rn")));
                x.put("username", str(m.get("username")));
                x.put("desc", zhRole(str(m.get("role"))));
                x.put("phone", maskPhone(str(m.get("ph"))));
                x.put("role", zhRole(str(m.get("role"))));
                x.put("roleCode", str(m.get("role")));
                x.put("status", "ACTIVE".equalsIgnoreCase(st) ? "正常" : ("DISABLED".equalsIgnoreCase(st) ? "已停用" : st));
                x.put("active", "ACTIVE".equalsIgnoreCase(st));
                x.put("wxBound", wx);
                x.put("openid", openid.isEmpty() ? "" : (openid.length() > 12 ? openid.substring(0, 12) + "…" : openid));
                x.put("joined", m.get("created_at") == null ? "—" : ft(m.get("created_at")));
                members.add(x);
            }

            List<Object> binds = new ArrayList<>();
            for (Map<String, Object> m : jdbc.queryForList(
                    "SELECT b.id, b.staff_id, b.openid, IFNULL(b.status,'') AS bst, b.bind_at, b.unbind_at, "
                            + "IFNULL(s.real_name,'') AS rn, IFNULL(s.phone,'') AS ph "
                            + "FROM lc_staff_wx_binding b LEFT JOIN lc_store_staff s ON s.id = b.staff_id "
                            + "WHERE b.store_id = ? ORDER BY b.id DESC LIMIT 100", storeId)) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("id", m.get("id"));
                x.put("staffId", m.get("staff_id"));
                x.put("name", str(m.get("rn")).isEmpty() ? ("员工#" + str(m.get("staff_id"))) : str(m.get("rn")));
                x.put("phone", maskPhone(str(m.get("ph"))));
                String oid = str(m.get("openid"));
                x.put("openid", oid.length() > 12 ? oid.substring(0, 12) + "…" : oid);
                x.put("status", "ACTIVE".equalsIgnoreCase(str(m.get("bst"))) ? "已绑定" : "已解绑");
                x.put("on", "ACTIVE".equalsIgnoreCase(str(m.get("bst"))));
                x.put("bindAt", m.get("bind_at") == null ? "—" : ft(m.get("bind_at")));
                binds.add(x);
            }

            Map<String, Object> stats = new LinkedHashMap<>();
            stats.put("total", rows.size());
            stats.put("active", active);
            stats.put("bound", bound);

            /* 门店名：页面原来写死「LensCabin 眼镜视光中心」，与实际门店不符，改由后端给真名 */
            String storeName = "";
            try {
                storeName = jdbc.queryForObject(
                        "SELECT IFNULL(store_name,'') FROM lc_store WHERE id=?", String.class, storeId);
            } catch (Exception ignore) {
                // 门店不存在时保持空串，由前端显示「—」
            }

            /* 公众号配置：页面原来写死 AppID wx9f2c1b3a4d5e6f708（库里不存在），
               改为读 lc_store_wechat_config 的真实 mp_app_id / mp_name / status；
               验签 token 兜底即 mp_app_id（见 MerchantWxMpService.checkSignature）。 */
            String mpAppId = "", mpName = "", mpStatus = "";
            List<Map<String, Object>> wc = jdbc.queryForList(
                    "SELECT IFNULL(mp_app_id,'') AS aid, IFNULL(mp_name,'') AS nm, IFNULL(status,'') AS st "
                            + "FROM lc_store_wechat_config WHERE store_id=? LIMIT 1", storeId);
            if (!wc.isEmpty()) {
                mpAppId = str(wc.get(0).get("aid"));
                mpName = str(wc.get(0).get("nm"));
                mpStatus = str(wc.get(0).get("st"));
            }
            Map<String, Object> wx = new LinkedHashMap<>();
            wx.put("configured", !mpAppId.isEmpty());
            wx.put("appId", mpAppId);
            wx.put("name", mpName);
            wx.put("status", mpStatus);
            wx.put("token", mpAppId);
            wx.put("callbackUrl", "https://sj.lenscabin.com/merchant/api/wx/callback?storeId=" + storeId);

            r.put("storeId", storeId);
            r.put("storeName", storeName);
            r.put("wx", wx);
            r.put("members", members);
            r.put("bindings", binds);
            r.put("stats", stats);
            r.put("roles", realRoles());
            r.put("success", true);
            r.put("generatedAt", FT.format(new Date()));
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "成员数据读取失败：" + e.getMessage());
        }
        return r;
    }

    /** 新增成员（无 id）或编辑成员（有 id：改姓名/手机号/角色） */
    @PostMapping("/member/save")
    public Map<String, Object> memberSave(@RequestParam Map<String, String> f) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            Long storeId = resolveStoreId();
            String id = str(f.get("id"));
            String realName = cut(str(f.get("realName")), 50);
            String phone = cut(str(f.get("phone")), 20);
            String role = cut(str(f.get("role")), 20);
            if (role.isEmpty()) role = "GUIDE";
            /* 2026-11-13 QA 安全项（角色白名单）：不让请求参数自造特权角色，
               白名单统一收口在 MerchantRoles.STORE_ROLES（三个入口共用一份）。
               编辑存量成员时同理——老数据里的特权角色也不许经本入口续写。 */
            if (!MerchantRoles.STORE_ROLES.contains(role)) {
                r.put("success", false);
                r.put("error", "该角色不允许由此入口创建");
                return r;
            }

            if (id.isEmpty()) {
                String username = cut(str(f.get("username")), 50);
                if (username.isEmpty()) username = phone;
                if (username.isEmpty()) {
                    r.put("success", false);
                    r.put("error", "请填写手机号或登录账号");
                    return r;
                }
                List<Long> dup = jdbc.queryForList(
                        "SELECT id FROM lc_store_staff WHERE store_id=? AND username=? LIMIT 1", Long.class, storeId, username);
                if (!dup.isEmpty()) {
                    r.put("success", false);
                    r.put("error", "登录账号「" + username + "」已存在");
                    return r;
                }
                String pwd = str(f.get("password"));
                if (pwd.isEmpty()) pwd = "123456";
                jdbc.update("INSERT INTO lc_store_staff (username, password, real_name, phone, role, status, store_id, "
                                + "must_change_password, created_at, updated_at) VALUES (?,?,?,?,?,'ACTIVE',?,1,NOW(),NOW())",
                        username, PWD.encode(pwd), realName, phone, role, storeId);
                r.put("message", "成员已添加，初始密码：" + pwd + "（已设为首次登录必须修改）");
                r.put("initPassword", pwd);
            } else {
                int n = jdbc.update("UPDATE lc_store_staff SET real_name=?, phone=?, role=?, updated_at=NOW() "
                        + "WHERE id=? AND store_id=?", realName, phone, role, Long.valueOf(id), storeId);
                if (n == 0) {
                    r.put("success", false);
                    r.put("error", "未找到该成员或不属于当前门店");
                    return r;
                }
                r.put("message", "成员资料已保存");
            }
            r.put("success", true);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "保存失败：" + e.getMessage());
        }
        return r;
    }

    /** 停用 / 启用成员（软操作：不删行，可随时恢复） */
    @PostMapping("/member/status")
    public Map<String, Object> memberStatus(@RequestParam("id") Long id,
                                            @RequestParam("enable") boolean enable) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            Long storeId = resolveStoreId();
            int n = jdbc.update("UPDATE lc_store_staff SET status=?, updated_at=NOW() WHERE id=? AND store_id=?",
                    enable ? "ACTIVE" : "DISABLED", id, storeId);
            if (n == 0) {
                r.put("success", false);
                r.put("error", "未找到该成员或不属于当前门店");
                return r;
            }
            r.put("success", true);
            r.put("message", enable ? "成员已启用" : "成员已停用（记录保留，可随时重新启用）");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "操作失败：" + e.getMessage());
        }
        return r;
    }

    /** 解除微信绑定（软解绑：保留绑定历史，不删行） */
    @PostMapping("/member/wx/unbind")
    public Map<String, Object> wxUnbind(@RequestParam("id") Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = requireLogin(r);
            if (factoryId == null) return r;
            Long storeId = resolveStoreId();
            int n = jdbc.update("UPDATE lc_staff_wx_binding SET status='UNBOUND', unbind_at=NOW() "
                    + "WHERE id=? AND store_id=? AND status='ACTIVE'", id, storeId);
            if (n == 0) {
                r.put("success", false);
                r.put("error", "未找到该绑定记录（可能已解绑）");
                return r;
            }
            r.put("success", true);
            r.put("message", "已解除微信绑定");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "解绑失败：" + e.getMessage());
        }
        return r;
    }
}
