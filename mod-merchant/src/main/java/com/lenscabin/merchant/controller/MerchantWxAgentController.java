package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.WxAgentAccount;
import com.lenscabin.common.entity.WxContact;
import com.lenscabin.common.entity.WxSendLog;
import com.lenscabin.common.entity.WxSendTask;
import com.lenscabin.common.repository.WxAgentAccountRepository;
import com.lenscabin.common.repository.WxContactRepository;
import com.lenscabin.common.repository.WxSendLogRepository;
import com.lenscabin.common.repository.WxSendTaskRepository;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.io.File;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 微信营销 Agent 团队：店内 Windows 虚拟机微信账号管理 + 群发任务（二维码中转 / 心跳 / 去重落库）
 *
 * 链路：网页端新建账号 → 店内 Agent 客户端认领 → 截取微信官方登录二维码上传 →
 *       网页端展示二维码 → 顾客手机扫码 → 微信真实登录 → Agent 上报 ONLINE →
 *       网页端下发群发任务 → Agent UI 自动化发送（每轮100/去重/分组）→ 结果回传落库
 */
@Controller
@RequestMapping(value = {"/merchant"})
public class MerchantWxAgentController {

    private static final Logger log = LoggerFactory.getLogger(MerchantWxAgentController.class);

    private final WxAgentAccountRepository accountRepo;
    private final WxSendTaskRepository taskRepo;
    private final WxSendLogRepository logRepo;
    private final WxContactRepository contactRepo;
    private final JdbcTemplate jdbc;

    /** 二维码图片落盘目录（nginx /uploads/ 静态服务） */
    private static final String QR_DIR = "/www/wwwroot/lenscabin.com/uploads/qr";

    public MerchantWxAgentController(WxAgentAccountRepository accountRepo,
                                     WxSendTaskRepository taskRepo,
                                     WxSendLogRepository logRepo,
                                     WxContactRepository contactRepo,
                                     JdbcTemplate jdbc) {
        this.accountRepo = accountRepo;
        this.taskRepo = taskRepo;
        this.logRepo = logRepo;
        this.contactRepo = contactRepo;
        this.jdbc = jdbc;
    }

    private Long storeId(HttpSession session) {
        Long storeId = (Long) session.getAttribute("storeId");
        return storeId == null ? 1L : storeId;
    }

    // ==================== 账号管理 ====================

    @GetMapping(value = {"/api/wx/accounts"})
    @ResponseBody
    public Map<String, Object> accounts(@RequestParam(required = false) String platform, HttpSession session) {
        Long storeId = this.storeId(session);
        String plat = platform == null || platform.isEmpty() ? "wechat" : platform;
        List<Map<String, Object>> list = new ArrayList<>();
        for (WxAgentAccount a : this.accountRepo.findByStoreIdAndPlatformOrderByIdDesc(storeId, plat)) {
            Map<String, Object> m = new HashMap<>();
            m.put("id", a.getId());
            m.put("name", a.getName());
            m.put("vmKey", a.getVmKey());
            m.put("status", a.getStatus());
            m.put("qrUrl", a.getQrUrl());
            m.put("remark", a.getRemark());
            m.put("bindAt", a.getBindAt());
            m.put("unbindAt", a.getUnbindAt());
            m.put("lastActiveAt", a.getLastActiveAt());
            if (!"UNBOUND".equals(a.getStatus()) && a.getLastActiveAt() != null
                    && a.getLastActiveAt().isAfter(LocalDateTime.now().minusMinutes(3L))) {
                m.put("online", true);
            } else {
                m.put("online", false);
            }
            // 该账号累计已发送人数（去重记录数）
            m.put("sentCount", this.logRepo.countByStoreIdAndAccountIdAndStatus(storeId, a.getId(), "SENT"));
            // 是否接管用户微信（勾选后 Agent 主动监听新消息并自动回复）
            try {
                Boolean ar = this.jdbc.queryForObject("SELECT auto_reply FROM lc_wx_agent_account WHERE id = ?", Boolean.class, a.getId());
                m.put("autoReply", Boolean.TRUE.equals(ar));
            } catch (Exception ex) {
                m.put("autoReply", false);
            }
            // 该账号好友池实际数量（Agent 每日 0:00 验证权威值优先，明细条数兜底）
            int ct = a.getContactTotal() != null && a.getContactTotal() > 0
                    ? a.getContactTotal() : (int) this.contactRepo.countByStoreIdAndAccountId(storeId, a.getId());
            m.put("contactTotal", ct);
            // 群聊数（每日验证维护；微信无官方群总数展示时保持 0/人工维护值）
            m.put("groupTotal", a.getGroupTotal() == null ? 0 : a.getGroupTotal());
            // 群列表（Agent 同步群指令/每日验证维护，网页端指令窗口供用户选择"群"目标）
            List<Map<String, Object>> groupChats = new ArrayList<>();
            try {
                List<Map<String, Object>> rows = this.jdbc.queryForList(
                        "SELECT name, member_count AS mc FROM lc_wx_group WHERE store_id = ? AND account_id = ? AND status = 'ACTIVE' ORDER BY member_count DESC, id DESC",
                        storeId, a.getId());
                for (Map<String, Object> row : rows) {
                    Map<String, Object> g = new HashMap<>();
                    g.put("name", row.get("name"));
                    g.put("memberCount", row.get("mc") == null ? 0 : Integer.parseInt(String.valueOf(row.get("mc"))));
                    groupChats.add(g);
                }
            } catch (Exception ex) {
                log.warn("load group chats failed", ex);
            }
            m.put("groupChats", groupChats);
            if ((a.getGroupTotal() == null || a.getGroupTotal() <= 0) && !groupChats.isEmpty()) {
                m.put("groupTotal", groupChats.size());
            }
            // 进行中任务数
            m.put("runningTasks", this.taskRepo.countByStoreIdAndAccountIdAndStatus(storeId, a.getId(), "RUNNING"));
            list.add(m);
        }
        Map<String, Object> r = new HashMap<>();
        r.put("success", true);
        r.put("list", list);
        return r;
    }

    @PostMapping(value = {"/api/wx/accounts"})
    @ResponseBody
    public Map<String, Object> createAccount(@RequestBody Map<String, Object> body, HttpSession session) {
        Long storeId = this.storeId(session);
        try {
            String name = body.get("name") == null ? "" : body.get("name").toString().trim();
            if (name.isEmpty()) {
                name = "营销号-" + (this.accountRepo.findByStoreIdOrderByIdDesc(storeId).size() + 1);
            }
            String platform = body.get("platform") == null ? "wechat" : body.get("platform").toString().trim();
            if (!"qq".equals(platform)) {
                platform = "wechat";
            }
            String vmKey = body.get("vmKey") == null ? null : body.get("vmKey").toString().trim();
            if (vmKey == null || vmKey.isEmpty()) {
                vmKey = "VM-" + platform.toUpperCase() + "-" + System.currentTimeMillis();
            }
            WxAgentAccount a = new WxAgentAccount();
            a.setStoreId(storeId);
            a.setPlatform(platform);
            a.setName(name);
            a.setVmKey(vmKey);
            a.setStatus("WAIT_SCAN");
            a.setRemark("等待微信客户端上线出码");
            a.setCreatedAt(LocalDateTime.now());
            a.setUpdatedAt(LocalDateTime.now());
            this.accountRepo.save(a);
            return Map.of("success", true, "id", a.getId(), "vmKey", vmKey, "message", "已新建，等待微信客户端出码");
        } catch (Exception e) {
            log.error("create wx account failed", e);
            return Map.of("success", false, "message", "创建失败: " + e.getMessage());
        }
    }

    /** Agent 客户端上传微信官方登录二维码（base64） */
    @PostMapping(value = {"/api/wx/accounts/{id}/qr"})
    @ResponseBody
    public Map<String, Object> uploadQr(@PathVariable Long id,
                                        @RequestBody Map<String, Object> body,
                                        HttpSession session) {
        Long storeId = this.storeId(session);
        try {
            WxAgentAccount a = this.accountRepo.findById(id).orElse(null);
            if (a == null || !storeId.equals(a.getStoreId())) {
                return Map.of("success", false, "message", "账号不存在");
            }
            String base64 = body.get("qr") == null ? null : body.get("qr").toString();
            if (base64 == null || base64.isEmpty()) {
                return Map.of("success", false, "message", "缺少二维码数据");
            }
            // 处理 data:image/png;base64, 前缀
            if (base64.contains(",")) {
                base64 = base64.substring(base64.indexOf(",") + 1);
            }
            File dir = new File(QR_DIR);
            if (!dir.exists()) {
                dir.mkdirs();
            }
            String fileName = "wx_" + id + "_" + System.currentTimeMillis() + ".png";
            byte[] data = Base64.getDecoder().decode(base64);
            Files.write(new File(dir, fileName).toPath(), data);
            String qrUrl = "/uploads/qr/" + fileName;
            a.setQrUrl(qrUrl);
            if ("CREATED".equals(a.getStatus()) || "OFFLINE".equals(a.getStatus())) {
                a.setStatus("WAIT_SCAN");
            }
            a.setLastActiveAt(LocalDateTime.now());
            this.accountRepo.save(a);
            return Map.of("success", true, "qrUrl", qrUrl);
        } catch (Exception e) {
            log.error("upload wx qr failed", e);
            return Map.of("success", false, "message", "二维码上传失败: " + e.getMessage());
        }
    }

    /** 网页端取二维码 */
    @GetMapping(value = {"/api/wx/accounts/{id}/qr"})
    @ResponseBody
    public Map<String, Object> getQr(@PathVariable Long id, HttpSession session) {
        Long storeId = this.storeId(session);
        WxAgentAccount a = this.accountRepo.findById(id).orElse(null);
        if (a == null || !storeId.equals(a.getStoreId())) {
            return Map.of("success", false, "message", "账号不存在");
        }
        return Map.of("success", true, "qrUrl", a.getQrUrl() == null ? "" : a.getQrUrl(),
                "status", a.getStatus() == null ? "" : a.getStatus(),
                "lastActiveAt", a.getLastActiveAt() == null ? "" : a.getLastActiveAt().toString());
    }

    /** Agent 客户端上报状态 / 心跳 */
    @PostMapping(value = {"/api/wx/accounts/{id}/state"})
    @ResponseBody
    public Map<String, Object> state(@PathVariable Long id,
                                     @RequestBody Map<String, Object> body,
                                     HttpSession session) {
        Long storeId = this.storeId(session);
        WxAgentAccount a = this.accountRepo.findById(id).orElse(null);
        if (a == null || !storeId.equals(a.getStoreId())) {
            return Map.of("success", false, "message", "账号不存在");
        }
        String st = body.get("state") == null ? "" : body.get("state").toString().trim();
        // SCANNED(已扫码待确认) / ONLINE(登录成功) / OFFLINE(已离线/退出)
        if ("SCANNED".equals(st) || "ONLINE".equals(st) || "OFFLINE".equals(st)) {
            a.setStatus(st);
        }
        Object nickObj = body.get("nickname");
        if (nickObj != null && !nickObj.toString().trim().isEmpty()) {
            a.setName(nickObj.toString().trim());   // 登录后显示微信真实昵称
        }
        a.setLastActiveAt(LocalDateTime.now());
        if ("ONLINE".equals(st) && a.getBindAt() == null) {
            a.setBindAt(LocalDateTime.now());
        }
        this.accountRepo.save(a);
        return Map.of("success", true);
    }

    /** Agent 每日 0:00 验证：上报好友总数/群聊数（权威统计值） */
    @PostMapping(value = {"/api/wx/accounts/{id}/stats"})
    @ResponseBody
    public Map<String, Object> updateStats(@PathVariable Long id,
                                           @RequestBody Map<String, Object> body,
                                           HttpSession session) {
        Long storeId = this.storeId(session);
        WxAgentAccount a = this.accountRepo.findById(id).orElse(null);
        if (a == null || !storeId.equals(a.getStoreId())) {
            return Map.of("success", false, "message", "账号不存在");
        }
        if (body.get("contactTotal") != null) {
            a.setContactTotal(Integer.valueOf(String.valueOf(body.get("contactTotal"))));
        }
        if (body.get("groupTotal") != null) {
            a.setGroupTotal(Integer.valueOf(String.valueOf(body.get("groupTotal"))));
        }
        this.accountRepo.save(a);
        return Map.of("success", true);
    }

    @PostMapping(value = {"/api/wx/accounts/{id}/unbind"})
    @ResponseBody
    public Map<String, Object> unbind(@PathVariable Long id, HttpSession session) {
        Long storeId = this.storeId(session);
        WxAgentAccount a = this.accountRepo.findById(id).orElse(null);
        if (a == null || !storeId.equals(a.getStoreId())) {
            return Map.of("success", false, "message", "账号不存在");
        }
        a.setStatus("UNBOUND");
        a.setUnbindAt(LocalDateTime.now());
        this.accountRepo.save(a);
        return Map.of("success", true, "message", "已解绑");
    }

    // ==================== 群发任务 ====================

    @PostMapping(value = {"/api/wx/send-tasks"})
    @ResponseBody
    public Map<String, Object> createTask(@RequestBody Map<String, Object> body, HttpSession session) {
        Long storeId = this.storeId(session);
        try {
            Long accountId = Long.valueOf(body.get("accountId").toString());
            String content = body.get("content") == null ? "" : body.get("content").toString().trim();
            if (content.isEmpty()) {
                return Map.of("success", false, "message", "请输入群发内容");
            }
            WxAgentAccount a = this.accountRepo.findById(accountId).orElse(null);
            if (a == null || !storeId.equals(a.getStoreId())) {
                return Map.of("success", false, "message", "账号不存在");
            }
            int roundLimit = 100;
            if (body.get("roundLimit") != null) {
                roundLimit = Integer.parseInt(body.get("roundLimit").toString());
            }
            if (roundLimit < 1) {
                roundLimit = 100;
            }
            WxSendTask t = new WxSendTask();
            t.setStoreId(storeId);
            t.setAccountId(accountId);
            t.setContent(content);
            t.setRoundLimit(roundLimit);
            t.setGroupFilter(body.get("groupFilter") == null ? "" : body.get("groupFilter").toString());
            t.setStatus("PENDING");
            t.setProgress(0);
            t.setCreatedAt(LocalDateTime.now());
            t.setUpdatedAt(LocalDateTime.now());
            this.taskRepo.save(t);
            return Map.of("success", true, "id", t.getId(), "message", "任务已下发，等待 Agent 执行");
        } catch (Exception e) {
            log.error("create wx send task failed", e);
            return Map.of("success", false, "message", "任务下发失败: " + e.getMessage());
        }
    }

    @PostMapping(value = {"/api/wx/accounts/{id}/sync-groups"})
    @ResponseBody
    public Map<String, Object> syncGroups(@PathVariable Long id, HttpSession session) {
        Long storeId = this.storeId(session);
        try {
            WxAgentAccount a = this.accountRepo.findById(id).orElse(null);
            if (a == null || !storeId.equals(a.getStoreId())) {
                return Map.of("success", false, "message", "账号不存在");
            }
            WxSendTask t = new WxSendTask();
            t.setStoreId(storeId);
            t.setAccountId(id);
            t.setContent("同步群列表");
            t.setRoundLimit(1);
            t.setGroupFilter("__SYNC_GROUPS__");
            t.setStatus("PENDING");
            t.setProgress(0);
            t.setCreatedAt(LocalDateTime.now());
            t.setUpdatedAt(LocalDateTime.now());
            this.taskRepo.save(t);
            return Map.of("success", true, "id", t.getId(), "message", "已下发同步群列表指令，Agent 正在采集所有群");
        } catch (Exception e) {
            log.error("sync groups failed", e);
            return Map.of("success", false, "message", "下发失败: " + e.getMessage());
        }
    }

    /** 应急操作：重启微信 / 退出重新登录（解决虚拟机微信卡死、登出确认弹窗卡住） */
    @PostMapping(value = {"/api/wx/accounts/{id}/emergency"})
    @ResponseBody
    public Map<String, Object> emergency(@PathVariable Long id, @RequestBody Map<String, Object> body, HttpSession session) {
        Long storeId = this.storeId(session);
        String action = body.get("action") == null ? "" : String.valueOf(body.get("action"));
        try {
            WxAgentAccount a = this.accountRepo.findById(id).orElse(null);
            if (a == null || !storeId.equals(a.getStoreId())) {
                return Map.of("success", false, "message", "账号不存在");
            }
            String cmd;
            if ("relogin".equals(action)) {
                cmd = "pkill -x wechat; sleep 2; rm -rf /root/.xwechat; sleep 1; setsid nohup env DISPLAY=:99 /opt/wechat/wechat > /tmp/wechat_run.log 2>&1 &";
            } else {
                cmd = "pkill -x wechat; sleep 2; setsid nohup env DISPLAY=:99 /opt/wechat/wechat > /tmp/wechat_run.log 2>&1 &";
            }
            Process p = new ProcessBuilder("bash", "-lc", cmd).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            int rc = p.waitFor();
            log.info("emergency {} account={} rc={} out={}", action, id, rc, out);
            if ("relogin".equals(action)) {
                return Map.of("success", true, "message", "微信已退出并重启，约 8 秒后在画面出现登录二维码，请用手机微信扫码重新登录");
            }
            return Map.of("success", true, "message", "微信已重启，约 5-8 秒恢复界面（保持登录）");
        } catch (Exception e) {
            log.error("emergency failed", e);
            return Map.of("success", false, "message", "应急操作失败: " + e.getMessage());
        }
    }

    /** Agent 采集群列表后回传，全量重建 lc_wx_group */
    @PostMapping(value = {"/api/wx/accounts/{id}/groups"})
    @ResponseBody
    public Map<String, Object> saveGroups(@PathVariable Long id, @RequestBody Map<String, Object> body, HttpSession session) {
        Long storeId = this.storeId(session);
        try {
            WxAgentAccount a = this.accountRepo.findById(id).orElse(null);
            if (a == null || !storeId.equals(a.getStoreId())) {
                return Map.of("success", false, "message", "账号不存在");
            }
            List<String> names = new ArrayList<>();
            Object raw = body.get("groups");
            if (raw instanceof List) {
                for (Object o : (List<?>) raw) {
                    String n = String.valueOf(o).trim();
                    if (!n.isEmpty()) {
                        names.add(n);
                    }
                }
            }
            this.jdbc.update("DELETE FROM lc_wx_group WHERE account_id = ?", id);
            for (String n : names) {
                try {
                    this.jdbc.update("INSERT INTO lc_wx_group (store_id, account_id, name, member_count) VALUES (?, ?, ?, 0)",
                            storeId, id, n);
                } catch (Exception ex) {
                    log.warn("insert group dup %s", n);
                }
            }
            return Map.of("success", true, "count", names.size());
        } catch (Exception e) {
            log.error("save groups failed", e);
            return Map.of("success", false, "message", "保存失败: " + e.getMessage());
        }
    }

    @GetMapping(value = {"/api/wx/send-tasks"})
    @ResponseBody
    public Map<String, Object> tasks(@RequestParam(required = false) Long accountId, HttpSession session) {
        Long storeId = this.storeId(session);
        List<WxSendTask> list;
        if (accountId != null) {
            list = this.taskRepo.findByStoreIdAndAccountIdOrderByIdDesc(storeId, accountId);
        } else {
            list = this.taskRepo.findByStoreIdOrderByIdDesc(storeId);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (WxSendTask t : list) {
            Map<String, Object> m = new HashMap<>();
            m.put("id", t.getId());
            m.put("accountId", t.getAccountId());
            m.put("content", t.getContent());
            m.put("roundLimit", t.getRoundLimit());
            m.put("groupFilter", t.getGroupFilter());
            m.put("status", t.getStatus());
            m.put("progress", t.getProgress());
            m.put("createdAt", t.getCreatedAt());
            m.put("finishedAt", t.getFinishedAt());
            out.add(m);
        }
        return Map.of("success", true, "list", out);
    }

    /** 任务详情：已发送名单（Agent 拉取做本地去重） */
    @GetMapping(value = {"/api/wx/send-tasks/{id}"})
    @ResponseBody
    public Map<String, Object> taskDetail(@PathVariable Long id, HttpSession session) {
        Long storeId = this.storeId(session);
        WxSendTask t = this.taskRepo.findById(id).orElse(null);
        if (t == null || !storeId.equals(t.getStoreId())) {
            return Map.of("success", false, "message", "任务不存在");
        }
        List<WxSendLog> logs = this.logRepo.findByStoreIdAndAccountIdAndTaskIdOrderByIdDesc(storeId, t.getAccountId(), id);
        List<Map<String, Object>> sent = new ArrayList<>();
        for (WxSendLog lg : logs) {
            Map<String, Object> m = new HashMap<>();
            m.put("contactName", lg.getContactName());
            m.put("groupName", lg.getGroupName());
            m.put("status", lg.getStatus());
            m.put("sentAt", lg.getSentAt());
            sent.add(m);
        }
        return Map.of("success", true, "task",
                Map.of("id", t.getId(), "content", t.getContent(), "roundLimit", t.getRoundLimit(),
                        "status", t.getStatus(), "progress", t.getProgress(), "groupFilter", t.getGroupFilter()),
                "sent", sent);
    }

    /** Agent 回传一轮发送结果（每轮 ≤ roundLimit，按联系人去重落库） */
    @PostMapping(value = {"/api/wx/send-tasks/{id}/result"})
    @ResponseBody
    public Map<String, Object> taskResult(@PathVariable Long id,
                                          @RequestBody Map<String, Object> body,
                                          HttpSession session) {
        Long storeId = this.storeId(session);
        try {
            WxSendTask t = this.taskRepo.findById(id).orElse(null);
            if (t == null || !storeId.equals(t.getStoreId())) {
                return Map.of("success", false, "message", "任务不存在");
            }
            if (!"RUNNING".equals(t.getStatus()) && !"PENDING".equals(t.getStatus())) {
                return Map.of("success", false, "message", "任务不在执行中");
            }
            t.setStatus("RUNNING");
            List<Map<String, Object>> contacts = (List<Map<String, Object>>) body.getOrDefault("contacts", List.of());
            int added = 0;
            for (Map<String, Object> c : contacts) {
                String name = c.get("name") == null ? "" : c.get("name").toString();
                String st = c.get("status") == null ? "SENT" : c.get("status").toString();
                if (name.isEmpty()) {
                    continue;
                }
                // 去重：已 SENT 过的不再重复记录
                if ("SENT".equals(st) && this.logRepo.existsByAccountIdAndContactNameAndStatus(t.getAccountId(), name, "SENT")) {
                    continue;
                }
                WxSendLog lg = new WxSendLog();
                lg.setStoreId(storeId);
                lg.setAccountId(t.getAccountId());
                lg.setTaskId(id);
                lg.setContactName(name);
                lg.setGroupName(c.get("group") == null ? "" : c.get("group").toString());
                lg.setStatus(st);
                lg.setSentAt(LocalDateTime.now());
                lg.setCreatedAt(LocalDateTime.now());
                this.logRepo.save(lg);
                added++;
            }
            int progress = (t.getProgress() == null ? 0 : t.getProgress()) + added;
            t.setProgress(progress);
            this.taskRepo.save(t);
            return Map.of("success", true, "added", added, "progress", progress);
        } catch (Exception e) {
            log.error("wx send task result failed", e);
            return Map.of("success", false, "message", "结果回传失败: " + e.getMessage());
        }
    }

    @PostMapping(value = {"/api/wx/send-tasks/{id}/cancel"})
    @ResponseBody
    public Map<String, Object> cancelTask(@PathVariable Long id, HttpSession session) {
        Long storeId = this.storeId(session);
        WxSendTask t = this.taskRepo.findById(id).orElse(null);
        if (t == null || !storeId.equals(t.getStoreId())) {
            return Map.of("success", false, "message", "任务不存在");
        }
        t.setStatus("CANCELED");
        t.setFinishedAt(LocalDateTime.now());
        this.taskRepo.save(t);
        return Map.of("success", true, "message", "任务已取消");
    }

    /** Agent 标记任务完成 */
    @PostMapping(value = {"/api/wx/send-tasks/{id}/complete"})
    @ResponseBody
    public Map<String, Object> completeTask(@PathVariable Long id, HttpSession session) {
        Long storeId = this.storeId(session);
        WxSendTask t = this.taskRepo.findById(id).orElse(null);
        if (t == null || !storeId.equals(t.getStoreId())) {
            return Map.of("success", false, "message", "任务不存在");
        }
        t.setStatus("DONE");
        t.setFinishedAt(LocalDateTime.now());
        this.taskRepo.save(t);
        return Map.of("success", true, "message", "任务已完成");
    }

    /** 已发送记录（Agent 客户端启动时拉取全量去重名单） */
    @GetMapping(value = {"/api/wx/send-logs"})
    @ResponseBody
    public Map<String, Object> sendLogs(@RequestParam Long accountId, HttpSession session) {
        Long storeId = this.storeId(session);
        List<WxSendLog> logs = this.logRepo.findByStoreIdAndAccountIdOrderByIdDesc(storeId, accountId);
        List<Map<String, Object>> list = new ArrayList<>();
        for (WxSendLog lg : logs) {
            Map<String, Object> m = new HashMap<>();
            m.put("contactName", lg.getContactName());
            m.put("groupName", lg.getGroupName());
            m.put("status", lg.getStatus());
            m.put("sentAt", lg.getSentAt());
            list.add(m);
        }
        return Map.of("success", true, "list", list);
    }

    // ==================== 好友池（Agent 客户端上报，网页端群发面板展示） ====================

    /** Agent 客户端全量上报微信/QQ 好友池（清空重建，按 contactName 去重） */
    @PostMapping(value = {"/api/wx/accounts/{id}/contacts"})
    @ResponseBody
    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> uploadContacts(@PathVariable Long id,
                                              @RequestBody Map<String, Object> body,
                                              HttpSession session) {
        Long storeId = this.storeId(session);
        try {
            WxAgentAccount a = this.accountRepo.findById(id).orElse(null);
            if (a == null || !storeId.equals(a.getStoreId())) {
                return Map.of("success", false, "message", "账号不存在");
            }
            List<Map<String, Object>> contacts = (List<Map<String, Object>>) body.getOrDefault("contacts", List.of());
            if (contacts.isEmpty()) {
                return Map.of("success", false, "message", "好友列表为空");
            }
            this.contactRepo.deleteByStoreIdAndAccountId(storeId, id);
            int added = 0;
            for (Map<String, Object> c : contacts) {
                String name = c.get("name") == null ? "" : c.get("name").toString().trim();
                if (name.isEmpty()) {
                    continue;
                }
                WxContact wc = new WxContact();
                wc.setStoreId(storeId);
                wc.setAccountId(id);
                wc.setContactName(name);
                wc.setGroupName(c.get("group") == null ? "默认分组" : c.get("group").toString());
                wc.setPhone(c.get("phone") == null ? "" : c.get("phone").toString());
                wc.setCreatedAt(LocalDateTime.now());
                wc.setUpdatedAt(LocalDateTime.now());
                this.contactRepo.save(wc);
                added++;
            }
            return Map.of("success", true, "added", added, "total", this.contactRepo.countByStoreIdAndAccountId(storeId, id));
        } catch (Exception e) {
            log.error("upload wx contacts failed", e);
            return Map.of("success", false, "message", "好友上报失败: " + e.getMessage());
        }
    }

    /** 网页端拉取好友池（群发面板：全选 / 分组 / 搜索 / 已发去重） */
    @GetMapping(value = {"/api/wx/accounts/{id}/contacts"})
    @ResponseBody
    public Map<String, Object> contacts(@PathVariable Long id,
                                        @RequestParam(required = false) Integer offset,
                                        @RequestParam(required = false) Integer limit,
                                        HttpSession session) {
        Long storeId = this.storeId(session);
        WxAgentAccount a = this.accountRepo.findById(id).orElse(null);
        if (a == null || !storeId.equals(a.getStoreId())) {
            return Map.of("success", false, "message", "账号不存在");
        }
        List<WxContact> all = this.contactRepo.findByStoreIdAndAccountIdOrderByIdAsc(storeId, id);
        Map<String, Integer> groupCount = new HashMap<>();
        for (WxContact c : all) {
            String g = c.getGroupName() == null || c.getGroupName().isEmpty() ? "默认分组" : c.getGroupName();
            groupCount.put(g, groupCount.getOrDefault(g, 0) + 1);
        }
        List<Map<String, Object>> groups = new ArrayList<>();
        for (Map.Entry<String, Integer> e : groupCount.entrySet()) {
            groups.add(Map.of("name", e.getKey(), "count", e.getValue()));
        }
        // 分页
        int off = offset == null ? 0 : offset;
        int lim = limit == null ? 200 : limit;
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = off; i < all.size() && list.size() < lim; i++) {
            WxContact c = all.get(i);
            Map<String, Object> m = new HashMap<>();
            m.put("id", c.getId());
            m.put("name", c.getContactName());
            m.put("group", c.getGroupName());
            m.put("phone", c.getPhone());
            m.put("sent", this.logRepo.existsByAccountIdAndContactNameAndStatus(id, c.getContactName(), "SENT"));
            list.add(m);
        }
        return Map.of("success", true, "total", all.size(), "groups", groups, "list", list);
    }

    // ==================== 接管用户微信（自动回复） ====================

    /** 切换"接管用户微信"开关：开启后 Agent 主动监听新消息并按主人语气自动回复 */
    @PutMapping(value = {"/api/wx/accounts/{id}/auto-reply"})
    @ResponseBody
    public Map<String, Object> setAutoReply(@PathVariable Long id,
                                            @RequestBody Map<String, Object> body,
                                            HttpSession session) {
        Long storeId = this.storeId(session);
        try {
            WxAgentAccount a = this.accountRepo.findById(id).orElse(null);
            if (a == null || !storeId.equals(a.getStoreId())) {
                return Map.of("success", false, "message", "账号不存在");
            }
            boolean on = body.get("autoReply") != null && Boolean.parseBoolean(body.get("autoReply").toString());
            this.jdbc.update("UPDATE lc_wx_agent_account SET auto_reply = ? WHERE id = ?", on ? 1 : 0, id);
            return Map.of("success", true, "autoReply", on);
        } catch (Exception e) {
            log.error("set auto reply failed", e);
            return Map.of("success", false, "message", "设置失败: " + e.getMessage());
        }
    }

    // ==================== Agent 操作日志（复盘） ====================

    /** 网页端拉取某账号的 Agent 操作日志（分页，倒序） */
    @GetMapping(value = {"/api/wx/accounts/{id}/logs"})
    @ResponseBody
    public Map<String, Object> agentLogs(@PathVariable Long id,
                                         @RequestParam(defaultValue = "0") int offset,
                                         @RequestParam(defaultValue = "50") int limit,
                                         HttpSession session) {
        Long storeId = this.storeId(session);
        limit = Math.min(Math.max(limit, 1), 200);
        List<Map<String, Object>> rows = this.jdbc.queryForList(
                "SELECT id, task_id AS taskId, action, detail, created_at AS createdAt FROM lc_wx_agent_log " +
                        "WHERE store_id = ? AND account_id = ? ORDER BY id DESC LIMIT ? OFFSET ?",
                storeId, id, limit, offset);
        Integer total = this.jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_wx_agent_log WHERE store_id = ? AND account_id = ?", Integer.class, storeId, id);
        return Map.of("success", true, "list", rows, "total", total == null ? 0 : total);
    }

    /** Agent 客户端上报一条操作日志（发送/回复/跳过/错误等，网页端复盘用） */
    @PostMapping(value = {"/api/wx/agent-logs"})
    @ResponseBody
    public Map<String, Object> addAgentLog(@RequestBody Map<String, Object> body, HttpSession session) {
        Long storeId = this.storeId(session);
        try {
            Long accountId = body.get("accountId") == null ? 0L : Long.parseLong(body.get("accountId").toString());
            String action = body.get("action") == null ? "" : body.get("action").toString();
            if (action.isEmpty()) {
                return Map.of("success", false, "message", "缺少动作");
            }
            String detail = body.get("detail") == null ? "" : body.get("detail").toString();
            Long taskId = null;
            if (body.get("taskId") != null) {
                taskId = Long.parseLong(body.get("taskId").toString());
            }
            String d = detail.substring(0, Math.min(detail.length(), 490));
            this.jdbc.update("INSERT INTO lc_wx_agent_log (store_id, account_id, task_id, action, detail) VALUES (?, ?, ?, ?, ?)",
                    storeId, accountId, taskId, action, d);
            return Map.of("success", true);
        } catch (Exception e) {
            log.error("add agent log failed", e);
            return Map.of("success", false, "message", "记录失败: " + e.getMessage());
        }
    }

    // ==================== AI 群发话术（商品 + 小程序链接 → Agent 生成 → 审核后群发） ====================

    /** 商城在售商品列表（供话术生成选择） */
    @GetMapping(value = {"/api/wx/products"})
    @ResponseBody
    public Map<String, Object> products(HttpSession session) {
        try {
            List<Map<String, Object>> rows = this.jdbc.queryForList(
                    "SELECT id, name, price FROM lc_product WHERE status='ACTIVE' ORDER BY id");
            List<Map<String, Object>> out = new ArrayList<>();
            for (Map<String, Object> r : rows) {
                Map<String, Object> m = new HashMap<>();
                m.put("id", r.get("id"));
                m.put("name", String.valueOf(r.get("name")));
                m.put("price", String.valueOf(r.get("price")));
                out.add(m);
            }
            return Map.of("success", true, "list", out);
        } catch (Exception e) {
            log.error("list wx products failed", e);
            return Map.of("success", false, "message", "商品列表获取失败: " + e.getMessage());
        }
    }

    /** Agent 生成群发话术（按商品 + 小程序链接，调 MiniMax） */
    @PostMapping(value = {"/api/wx/gen-copy"})
    @ResponseBody
    public Map<String, Object> genCopy(@RequestBody Map<String, Object> body, HttpSession session) {
        try {
            if (body.get("productId") == null) {
                return Map.of("success", false, "message", "请选择商品");
            }
            Long productId = Long.valueOf(body.get("productId").toString());
            String link = body.get("link") == null ? "" : body.get("link").toString().trim();
            String extra = body.get("extra") == null ? "" : body.get("extra").toString().trim();
            List<Map<String, Object>> rows = this.jdbc.queryForList(
                    "SELECT id, name, price FROM lc_product WHERE id=? AND status='ACTIVE'", productId);
            if (rows.isEmpty()) {
                return Map.of("success", false, "message", "商品不存在或已下架");
            }
            String name = String.valueOf(rows.get(0).get("name"));
            String price = String.valueOf(rows.get(0).get("price"));

            // 读 Agent MiniMax 配置（/opt/wx-agent/config.json）
            String key = "", url = "https://api.minimax.cn/v1/chat/completions?GroupId=2032327411575562332", model = "MiniMax-M2.7";
            try {
                com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                Map<?, ?> cfg = om.readValue(new File("/opt/wx-agent/config.json"), Map.class);
                if (cfg.get("llm_key") != null) key = String.valueOf(cfg.get("llm_key"));
                if (cfg.get("llm_url") != null) url = String.valueOf(cfg.get("llm_url"));
                if (cfg.get("llm_model") != null) model = String.valueOf(cfg.get("llm_model"));
            } catch (Exception ex) {
                log.warn("read wx-agent config failed, use default: {}", ex.getMessage());
            }
            if (key.isEmpty()) {
                return Map.of("success", false, "message", "Agent 大模型未配置");
            }

            String sys = "你是 LensCabin 眼镜店资深营销文案助手，为店主生成微信群发营销话术。"
                    + "要求：1) 一条完整的群发文案，以店主本人自然口语，亲切、像真人发消息，不暴露是AI/群发；"
                    + "2) 内容包含商品名称、商城标准售价、试镜舱小程序入口；"
                    + "3) 简短有吸引力，约60~120字，不虚假承诺、不夸大功效，不提打折返现等未确认活动；"
                    + "4) 只输出话术正文，不要任何解释、标题或前后缀。";
            String user = "商品：【" + name + "】商城标准售价 " + price + " 元。\n小程序入口：" + (link.isEmpty() ? "微信搜索「LensCabin」小程序，或扫店内试镜舱二维码进入" : link)
                    + (extra.isEmpty() ? "" : "\n店主特殊要求：" + extra)
                    + "\n请生成这条群发话术。";
            List<Map<String, Object>> msgs = new ArrayList<>();
            msgs.add(Map.of("role", "system", "content", sys));
            msgs.add(Map.of("role", "user", "content", user));
            Map<String, Object> reqBody = new HashMap<>();
            reqBody.put("model", model);
            reqBody.put("messages", msgs);
            reqBody.put("max_tokens", 300);
            reqBody.put("temperature", 0.8);

            java.net.http.HttpClient hc = java.net.http.HttpClient.newBuilder()
                    .connectTimeout(java.time.Duration.ofSeconds(10)).build();
            java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + key)
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(
                            new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(reqBody),
                            java.nio.charset.StandardCharsets.UTF_8))
                    .timeout(java.time.Duration.ofSeconds(60))
                    .build();
            java.net.http.HttpResponse<String> resp = hc.send(req, java.net.http.HttpResponse.BodyHandlers.ofString());
            String rspText = resp.body();
            if (resp.statusCode() != 200) {
                return Map.of("success", false, "message", "话术生成失败(" + resp.statusCode() + "): " + rspText.substring(0, Math.min(rspText.length(), 150)));
            }
            com.fasterxml.jackson.databind.JsonNode node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(rspText);
            String copy = node.path("choices").get(0).path("message").path("content").asText("").trim();
            if (copy.isEmpty()) {
                return Map.of("success", false, "message", "话术生成失败：模型返回为空");
            }
            return Map.of("success", true, "copy", copy);
        } catch (Exception e) {
            log.error("gen wx copy failed", e);
            return Map.of("success", false, "message", "话术生成失败: " + e.getMessage());
        }
    }
}

