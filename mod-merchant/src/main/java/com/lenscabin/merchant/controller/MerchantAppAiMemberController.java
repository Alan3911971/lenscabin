package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.support.AppErrorText;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App — 成员与微信绑定（只读，2026-11-13 新建）。
 *
 * <p><b>为什么单独一屏而不是复用「门店与员工」</b>：App 已有
 * {@code GET /merchant/api/app/staff}（{@code MerchantAppReadController}）返回姓名/角色/状态，
 * 那一屏（{@code s-staff}，page-staff.js）已经覆盖「谁在本店」。本接口补的是它拿不到的那一维：
 * <b>员工有没有把个人微信绑到门店公众号</b> —— 员工要在微信里直接和 Agent 对话下单，
 * 前提就是这条绑定（{@code lc_staff_wx_binding}）；没绑的人业绩与消息都进不来，
 * 而店长在手机上看不到这件事。所以这屏只做「成员 + 绑定状态 + 绑定变更记录」，不做员工增删改。
 *
 * <p><b>取数口径（PC 同源）</b>：{@code MerchantAiMemberController#member} 的第 1、2 条 SQL。
 * 与 PC 的<b>唯一差异</b>：成员列表按 {@code s.id} 去重分组（{@code MAX(b.openid)}）。
 * PC 版直接 LEFT JOIN 后逐行计数，同一员工若存在多条 {@code status='ACTIVE'} 绑定就会重复出行，
 * 导致「成员总数 / 已绑数」偏大。这里按员工聚合，计数按人去重。
 *
 * <p><b>鉴权</b>：整类限 {@code MANAGER}（店长及以上）。成员手机号与微信 openid 属敏感信息，
 * 普通店员/导购不放开。手机号只回前 3 后 4 位，openid 只回尾部 6 位。
 *
 * <p><b>门店隔离</b>：storeId 只从 {@link MerchantAppContext} 取（App 是单店视角，不接受前端传参），
 * 两条 SQL 都是 {@code store_id = ?} 参数绑定；取不到 storeId 直接失败，
 * <b>绝不回落默认门店、绝不查全表</b>。
 *
 * <p><b>表结构风险</b>：{@code lc_staff_wx_binding} 在 {@code db/*.sql} 里没有建表脚本，
 * 只有 JPA 实体（{@code StoreStaffWxBinding}）。本类只引用 PC 端
 * {@code MerchantAiMemberController} 已经在生产上跑通的列
 * （{@code openid / status / bind_at / unbind_at / store_id / staff_id}），
 * 不额外选实体上才有、生产库未经证实的列。
 */
@RestController
@RequestMapping("/merchant/api/app/ai")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppAiMemberController {

    private final JdbcTemplate jdbc;

    public MerchantAppAiMemberController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 成员 + 微信绑定总览（只读）
     * GET /merchant/api/app/ai/members
     *
     * <p>返回 {@code {success, stats, members, binds, note, appStoreId}}，全部只统计本店。
     */
    @GetMapping("/members")
    public Map<String, Object> members() {
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                return fail("登录态缺失门店");
            }

            /* ① 成员列表：按员工去重（PC 版未去重，多绑定会重复出行，见类注释） */
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT s.id, s.username, IFNULL(s.real_name,'') AS rn, IFNULL(s.phone,'') AS ph, "
                            + "IFNULL(s.role,'') AS role, IFNULL(s.status,'') AS st, s.created_at, "
                            + "MAX(b.openid) AS openid, MAX(IFNULL(b.status,'')) AS bst "
                            + "FROM lc_store_staff s "
                            + "LEFT JOIN lc_staff_wx_binding b ON b.staff_id = s.id AND b.status = 'ACTIVE' "
                            + "WHERE s.store_id = ? "
                            + "GROUP BY s.id, s.username, s.real_name, s.phone, s.role, s.status, s.created_at "
                            + "ORDER BY s.id",
                    storeId);

            List<Object> members = new ArrayList<>();
            int active = 0;
            int bound = 0;
            for (Map<String, Object> m : rows) {
                String st = str(m.get("st"));
                String openid = str(m.get("openid"));
                boolean isActive = "ACTIVE".equalsIgnoreCase(st);
                /* 绑定的判据是「有 ACTIVE 绑定的 openid」，不是「这张表里有行」——已解绑的也算绑过 */
                boolean wx = !openid.isEmpty() && "ACTIVE".equalsIgnoreCase(str(m.get("bst")));
                if (isActive) active++;
                if (wx) bound++;

                String rn = str(m.get("rn"));
                String username = str(m.get("username"));
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("id", m.get("id"));
                x.put("name", rn.isEmpty() ? username : rn);
                x.put("username", username);
                x.put("roleCode", str(m.get("role")));
                x.put("roleZh", zhRole(str(m.get("role"))));
                x.put("phone", maskPhone(str(m.get("ph"))));
                x.put("active", isActive);
                x.put("statusZh", isActive ? "在职" : ("DISABLED".equalsIgnoreCase(st) ? "已停用" : (st.isEmpty() ? "状态未知" : st)));
                x.put("wxBound", wx);
                x.put("openidTail", tail(openid, 6));
                x.put("joined", ft(m.get("created_at")));
                members.add(x);
            }

            /* ② 绑定变更记录：最近 10 条（含已解绑，用来解释「昨天还绑着今天没了」） */
            List<Object> binds = new ArrayList<>();
            for (Map<String, Object> m : jdbc.queryForList(
                    "SELECT b.id, b.staff_id, b.openid, IFNULL(b.status,'') AS bst, b.bind_at, b.unbind_at, "
                            + "IFNULL(s.real_name,'') AS rn "
                            + "FROM lc_staff_wx_binding b "
                            + "LEFT JOIN lc_store_staff s ON s.id = b.staff_id "
                            + "WHERE b.store_id = ? ORDER BY b.id DESC LIMIT 10",
                    storeId)) {
                String bst = str(m.get("bst"));
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("staffId", m.get("staff_id"));
                String rn = str(m.get("rn"));
                x.put("name", rn.isEmpty() ? ("员工#" + str(m.get("staff_id"))) : rn);
                x.put("bound", "ACTIVE".equalsIgnoreCase(bst));
                x.put("statusZh", "ACTIVE".equalsIgnoreCase(bst) ? "已绑定" : "已解绑");
                String at = "ACTIVE".equalsIgnoreCase(bst) ? ft(m.get("bind_at")) : ft(m.get("unbind_at"));
                x.put("at", at);
                x.put("openidTail", tail(str(m.get("openid")), 6));
                binds.add(x);
            }

            Map<String, Object> stats = new LinkedHashMap<>();
            stats.put("total", rows.size());
            stats.put("active", active);
            stats.put("bound", bound);
            /* 未绑 = 在职但没绑。用在职做分母，避免「停用的人没绑」被算成待办 */
            stats.put("unbound", Math.max(0, active - bound));

            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("stats", stats);
            r.put("members", members);
            r.put("binds", binds);
            r.put("note", "成员信息与手机号脱敏取自 lc_store_staff；绑定状态取自 lc_staff_wx_binding"
                    + "（status=ACTIVE 才算已绑定）。员工要在微信里直接和 Agent 对话，必须先绑门店公众号。"
                    + "新增成员、改角色、重置密码、解绑都在电脑端「门店与员工」完成。");
            r.put("appStoreId", storeId);
            r.put("appRole", MerchantAppContext.currentRole());
            return r;
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "成员管理", "成员列表读取失败，请稍后重试"));
        }
    }

    /**
     * 角色码 → 中文。比 {@code AiCenterBaseController#zhRole} 多补 {@code STAFF} 与 {@code FACTORY_ADMIN}：
     * 前者后端 switch 漏了（会直接落到 default 吐英文码），后者是厂商管理员在员工表里也可能出现的值。
     */
    private static String zhRole(String c) {
        if (c == null || c.isEmpty()) return "未设置";
        switch (c.toUpperCase()) {
            case "MANAGER":
                return "店长";
            case "STORE_ADMIN":
                return "门店管理员";
            case "GUIDE":
                return "导购";
            case "STAFF":
                return "店员";
            case "OPTICIAN":
            case "OPTOMETRIST":
                return "验光师";
            case "FACTORY_ADMIN":
                return "厂商管理员";
            case "OWNER":
                return "创建人";
            case "ADMIN":
                return "管理员";
            default:
                return c;
        }
    }

    /** 手机号脱敏：前 3 后 4，中间固定 4 个星号（长度不足时按实际截断，不抛异常） */
    private static String maskPhone(String p) {
        if (p == null || p.isEmpty()) return "";
        if (p.length() <= 7) return p.charAt(0) + "****" + p.charAt(p.length() - 1);
        return p.substring(0, 3) + "****" + p.substring(p.length() - 4);
    }

    /** 取字符串尾部 n 位；空值返回空串（openid 只露尾，避免整串外泄） */
    private static String tail(String s, int n) {
        if (s == null || s.isEmpty()) return "";
        return s.length() <= n ? s : s.substring(s.length() - n);
    }

    /** 时间格式化 yyyy-MM-dd HH:mm —— 与 AiAutomationQueryService#ft 同一写法 */
    private static String ft(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o).replace('T', ' ');
        return s.length() >= 16 ? s.substring(0, 16) : s;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /** 统一失败体：App 端只认 success/message，不外抛异常（外抛会被拦截器包成 500） */
    private static Map<String, Object> fail(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        /* 异常可能没有 message（如 NPE）：null 会原样发到前端变成「没拉到」而看不到原因 */
        r.put("message", message == null || message.isEmpty() ? "读取失败（后端未返回具体原因）" : message);
        return r;
    }
}
