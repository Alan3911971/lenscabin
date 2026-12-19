package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 门店会员 REST API (PH1-8) — 供 POS/移动端/前端页面异步调用:
 *   GET    /admin/store/members/api                会员列表(可选 keyword/level 过滤, 含累计消费)
 *   GET    /admin/store/members/api/{id}           会员详情 + 消费记录
 *   POST   /admin/store/members/api                新建会员 {name, phone, gender?, memberLevel?, tags?}
 *   PUT    /admin/store/members/api/{id}           编辑会员
 *   DELETE /admin/store/members/api/{id}           删除会员
 * member_level: NORMAL / SILVER / GOLD / PLATINUM (历史 DIAMOND 数据读取时归一为 PLATINUM)
 */
@RestController
@RequestMapping("/admin/store/members/api")
public class StoreMemberApiController {

    private final StoreMemberRepository memberRepo;
    private final SpectacleOrderRepository spectacleOrderRepo;

    public StoreMemberApiController(StoreMemberRepository memberRepo,
                                    SpectacleOrderRepository spectacleOrderRepo) {
        this.memberRepo = memberRepo;
        this.spectacleOrderRepo = spectacleOrderRepo;
    }

    private Long currentStoreId() {
        Long storeId = SessionUtils.currentStoreId();
        return storeId != null ? storeId : 1L;
    }

    // ==================== 列表 ====================

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) String keyword,
                                          @RequestParam(required = false) String level) {
        Long storeId = currentStoreId();
        Specification<StoreMember> spec = (root, q, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            ps.add(cb.equal(root.get("storeId"), storeId));
            if (keyword != null && !keyword.trim().isEmpty()) {
                String like = "%" + keyword.trim() + "%";
                ps.add(cb.or(cb.like(root.get("name"), like), cb.like(root.get("phone"), like)));
            }
            if (level != null && !level.isEmpty()) {
                ps.add(cb.equal(root.get("memberLevel"), normalizeLevel(level)));
            }
            return cb.and(ps.toArray(new Predicate[0]));
        };
        List<Map<String, Object>> out = new ArrayList<>();
        for (StoreMember m : memberRepo.findAll(spec)) {
            Map<String, Object> row = toMap(m);
            List<SpectacleOrder> orders = spectacleOrderRepo.findByMemberIdOrderByCreatedAtDesc(m.getId());
            row.put("totalSpend", totalSpend(orders));
            row.put("orderCount", orders.size());
            row.put("lastGlassesAt", orders.isEmpty() ? null : orders.get(0).getCreatedAt());
            out.add(row);
        }
        return out;
    }

    // ==================== 详情 ====================

    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable Long id) {
        StoreMember m = findOwn(id);
        if (m == null) return bad(404, "会员不存在或无权访问");
        List<SpectacleOrder> orders = spectacleOrderRepo.findByMemberIdOrderByCreatedAtDesc(id);
        Map<String, Object> body = toMap(m);
        body.put("totalSpend", totalSpend(orders));
        body.put("orderCount", orders.size());
        List<Map<String, Object>> orderList = new ArrayList<>();
        for (SpectacleOrder o : orders) {
            Map<String, Object> om = new LinkedHashMap<>();
            om.put("id", o.getId());
            om.put("orderNo", o.getOrderNo());
            om.put("frameName", o.getFrameName());
            om.put("lensName", o.getLensName());
            om.put("totalAmount", o.getTotalAmount());
            om.put("status", o.getStatus());
            om.put("createdAt", o.getCreatedAt());
            om.put("pickedUpAt", o.getPickedUpAt());
            orderList.add(om);
        }
        body.put("orders", orderList);
        return ResponseEntity.ok(body);
    }

    // ==================== 新建 ====================

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        Long storeId = currentStoreId();
        String name = str(body.get("name"));
        String phone = str(body.get("phone"));
        if (name == null || name.isBlank()) return bad(400, "姓名不能为空");
        if (phone == null || phone.isBlank()) return bad(400, "手机号不能为空");
        phone = phone.trim();
        if (memberRepo.findByStoreIdAndPhone(storeId, phone).isPresent()) {
            return bad(400, "该手机号已注册会员");
        }
        StoreMember m = new StoreMember();
        m.setStoreId(storeId);
        applyFields(m, body, name.trim(), phone);
        memberRepo.save(m);
        return ResponseEntity.ok(toMap(m));
    }

    // ==================== 编辑 ====================

    @PutMapping("/{id}")
    public ResponseEntity<Map<String, Object>> update(@PathVariable Long id,
                                                      @RequestBody Map<String, Object> body) {
        StoreMember m = findOwn(id);
        if (m == null) return bad(404, "会员不存在或无权操作");
        String name = str(body.get("name"));
        String phone = str(body.get("phone"));
        if (name == null || name.isBlank()) return bad(400, "姓名不能为空");
        if (phone == null || phone.isBlank()) return bad(400, "手机号不能为空");
        phone = phone.trim();
        // 手机号变更时校验唯一性
        if (!phone.equals(m.getPhone())) {
            var dup = memberRepo.findByStoreIdAndPhone(currentStoreId(), phone);
            if (dup.isPresent() && !dup.get().getId().equals(id)) {
                return bad(400, "该手机号已被其他会员使用");
            }
        }
        applyFields(m, body, name.trim(), phone);
        memberRepo.save(m);
        return ResponseEntity.ok(toMap(m));
    }

    // ==================== 删除 ====================

    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> delete(@PathVariable Long id) {
        StoreMember m = findOwn(id);
        if (m == null) return bad(404, "会员不存在或无权操作");
        memberRepo.deleteById(id);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        return ResponseEntity.ok(body);
    }

    // ==================== helpers ====================

    private StoreMember findOwn(Long id) {
        StoreMember m = memberRepo.findById(id).orElse(null);
        if (m == null || !Objects.equals(m.getStoreId(), currentStoreId())) return null;
        return m;
    }

    private void applyFields(StoreMember m, Map<String, Object> body, String name, String phone) {
        m.setName(name);
        m.setPhone(phone);
        m.setGender(str(body.get("gender")));
        m.setMemberLevel(normalizeLevel(str(body.get("memberLevel"))));
        m.setTags(str(body.get("tags")));
        String status = str(body.get("status"));
        m.setStatus(status != null && !status.isBlank() ? status : "ACTIVE");
    }

    /** 历史 DIAMOND 归一为 PLATINUM */
    private static String normalizeLevel(String level) {
        if (level == null || level.isBlank()) return "NORMAL";
        if ("DIAMOND".equalsIgnoreCase(level)) return "PLATINUM";
        return level.trim().toUpperCase();
    }

    private static BigDecimal totalSpend(List<SpectacleOrder> orders) {
        return orders.stream()
                .filter(o -> !"REFUNDED".equals(o.getStatus()))
                .map(o -> o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Map<String, Object> toMap(StoreMember m) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", m.getId());
        row.put("name", MemberNames.of(m));            // MEMBER-NAME-003：四级降级
        row.put("nameSource", MemberNames.source(m));  // REAL / WECHAT / PHONE / NONE
        row.put("phone", m.getPhone());
        row.put("gender", m.getGender());
        row.put("memberLevel", normalizeLevel(m.getMemberLevel()));
        row.put("points", m.getPoints());
        row.put("tags", m.getTags());
        row.put("status", m.getStatus());
        row.put("lastVisitAt", m.getLastVisitAt());
        row.put("createdAt", m.getCreatedAt());
        return row;
    }

    private ResponseEntity<Map<String, Object>> bad(int code, String msg) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("error", msg);
        return ResponseEntity.status(code).body(body);
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }
}
