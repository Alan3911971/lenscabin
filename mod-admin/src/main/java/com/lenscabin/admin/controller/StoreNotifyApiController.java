package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.NotificationTemplate;
import com.lenscabin.common.entity.SessionUser;
import com.lenscabin.common.entity.StoreNotify;
import com.lenscabin.common.repository.NotificationTemplateRepository;
import com.lenscabin.common.repository.StoreNotifyRepository;
import com.lenscabin.saas.service.NotificationService;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 门店通知中心 REST API (PH1-21)
 * 路径: /admin/store/notify/api/* (页面 /admin/store/notify 由 StoreNotifyPageController 渲染)
 * 供前端顶栏铃铛轮询 + 通知列表页 + 模板管理调用。
 * 权限: 模块 key "notify" 全员默认开; 模板管理仅 MANAGER/平台管理。
 *
 * 前端契约(供 dell-kimicode 前端):
 *   GET  /admin/store/notify/api/list?type=&unreadOnly=&page=&size= → {success, data:[{id,type,title,content,refType,refId,readFlag,createdAt}], total, unread}
 *   GET  /admin/store/notify/api/unread-count                → {success, count}
 *   POST /admin/store/notify/api/read/{id}                   → {success}
 *   POST /admin/store/notify/api/read-all                    → {success, count}
 *   GET  /admin/store/notify/api/templates                   → {success, data:[{id,type,code,titleTpl,contentTpl,enabled}]}
 *   POST /admin/store/notify/api/templates/{id}              → {success}  body:{titleTpl?,contentTpl?,enabled?}
 */
@RestController
@RequestMapping("/admin/store/notify/api")
public class StoreNotifyApiController {

    private final NotificationService notifyService;
    private final StoreNotifyRepository notifyRepo;
    private final NotificationTemplateRepository tplRepo;

    public StoreNotifyApiController(NotificationService notifyService,
                                    StoreNotifyRepository notifyRepo,
                                    NotificationTemplateRepository tplRepo) {
        this.notifyService = notifyService;
        this.notifyRepo = notifyRepo;
        this.tplRepo = tplRepo;
    }

    private Long storeId() {
        Long sid = SessionUtils.currentStoreId();
        return sid != null ? sid : 1L;
    }

    private Long userId() {
        SessionUser u = SessionUtils.currentUser();
        return u != null ? u.getUserId() : null;
    }

    private boolean noNotifyPerm() {
        SessionUser u = SessionUtils.currentUser();
        return u == null || !u.hasPermission("notify");
    }

    /** 列表 (type筛选/未读Tab/分页) — 广播 + 定向本人 */
    @GetMapping("/list")
    public Map<String, Object> list(@RequestParam(required = false) String type,
                                    @RequestParam(defaultValue = "false") boolean unreadOnly,
                                    @RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        if (noNotifyPerm()) return Map.of("success", false, "message", "无通知模块权限");
        Long sid = storeId();
        Long uid = userId();
        List<StoreNotify> list = new ArrayList<>(notifyRepo.findByStoreIdAndUserIdIsNullOrderByCreatedAtDesc(sid));
        if (uid != null) {
            for (StoreNotify n : notifyRepo.findByStoreIdAndUserIdOrderByCreatedAtDesc(sid, uid)) {
                if (list.stream().noneMatch(x -> x.getId().equals(n.getId()))) list.add(n);
            }
        }
        if (type != null && !type.isBlank()) list.removeIf(n -> !type.equals(n.getType()));
        if (unreadOnly) list.removeIf(n -> !Integer.valueOf(0).equals(n.getReadFlag()));
        list.sort((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()));

        int total = list.size();
        int from = Math.max(0, (page - 1) * size);
        int to = Math.min(total, from + size);
        List<Map<String, Object>> items = new ArrayList<>();
        for (StoreNotify n : list.subList(from, to)) {
            items.add(toMap(n));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("data", items);
        result.put("total", total);
        result.put("unread", notifyService.unreadCount(sid, uid));
        return result;
    }

    private Map<String, Object> toMap(StoreNotify n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.getId());
        m.put("type", n.getType());
        m.put("title", n.getTitle());
        m.put("content", n.getContent());
        m.put("refType", n.getRefType());
        m.put("refId", n.getRefId());
        m.put("readFlag", n.getReadFlag());
        m.put("createdAt", n.getCreatedAt() != null ? n.getCreatedAt().toString() : null);
        return m;
    }

    /** 未读数 (顶栏轮询) */
    @GetMapping("/unread-count")
    public Map<String, Object> unreadCount() {
        if (noNotifyPerm()) return Map.of("success", false, "message", "无通知模块权限");
        return Map.of("success", true, "count", notifyService.unreadCount(storeId(), userId()));
    }

    /** 单条已读 */
    @PostMapping("/read/{id}")
    public Map<String, Object> read(@PathVariable Long id) {
        if (noNotifyPerm()) return Map.of("success", false, "message", "无通知模块权限");
        boolean ok = notifyService.markRead(storeId(), id, userId());
        return Map.of("success", ok, "message", ok ? "已读" : "无权或不存在");
    }

    /** 全部已读 */
    @PostMapping("/read-all")
    public Map<String, Object> readAll() {
        if (noNotifyPerm()) return Map.of("success", false, "message", "无通知模块权限");
        int cnt = notifyService.markAllRead(storeId(), userId());
        return Map.of("success", true, "count", cnt);
    }

    /** 模板管理 (MANAGER/平台管理) */
    @GetMapping("/templates")
    public Map<String, Object> templates() {
        SessionUser u = SessionUtils.currentUser();
        if (!canManageTpl(u)) return Map.of("success", false, "message", "仅店长可管理模板");
        return Map.of("success", true, "data", tplRepo.findAllByOrderByTypeAscIdAsc());
    }

    /** 改模板文案/启停 (MANAGER) */
    @PostMapping("/templates/{id}")
    public Map<String, Object> updateTemplate(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        SessionUser u = SessionUtils.currentUser();
        if (!canManageTpl(u)) return Map.of("success", false, "message", "仅店长可管理模板");
        NotificationTemplate t = tplRepo.findById(id).orElse(null);
        if (t == null) return Map.of("success", false, "message", "模板不存在");
        Object titleTpl = body.get("titleTpl");
        Object contentTpl = body.get("contentTpl");
        Object enabled = body.get("enabled");
        if (titleTpl instanceof String s && !s.isBlank()) t.setTitleTpl(s);
        if (contentTpl instanceof String s && !s.isBlank()) t.setContentTpl(s);
        if (enabled instanceof Number num) t.setEnabled(num.intValue());
        tplRepo.save(t);
        return Map.of("success", true, "message", "模板已更新");
    }

    private boolean canManageTpl(SessionUser u) {
        if (u == null) return false;
        if (u.isSaasAdmin() || u.isFactoryAdmin()) return true;
        // 兼容角色命名不一致: 既有 MANAGER 也有 STORE_MANAGER
        return "MANAGER".equals(u.getRole()) || u.isStoreManager();
    }
}
