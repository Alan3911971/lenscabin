package com.lenscabin.api.controller;

import com.lenscabin.api.service.CustomerService;
import com.lenscabin.common.entity.CsMessage;
import com.lenscabin.common.entity.CsSession;
import com.lenscabin.common.repository.CsMessageRepository;
import com.lenscabin.common.repository.CsSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * LensCabin 客服系统接口（消费者端）
 *
 * 前端组件：/js/customer-service.js（商品页/会员页悬浮聊天窗，AI客服在线）
 * 接口契约：
 *   POST /api/v1/customer-service/sessions                创建会话 {user_id,user_name,phone} → {success,data:{id}}
 *   GET  /api/v1/customer-service/sessions/{id}/messages  历史消息 → {success,data:[{sender,content,type,created_at}]}
 *   POST /api/v1/customer-service/sessions/{id}/messages  发消息 {content,sender,type,media_url} → {success,data:{reply}}
 *   POST /api/v1/customer-service/sessions/{id}/transfer  转人工 → {success}
 *   GET  /api/v1/customer-service/sessions/{id}/messages?since=毫秒时间戳  增量轮询（人工回复）→ {success,data:[...]}
 */
@RestController
@RequestMapping("/api/v1/customer-service")
public class CustomerServiceController {

    private static final Logger log = LoggerFactory.getLogger(CustomerServiceController.class);

    /**
     * 多模态消息类型（与 /js/customer-service.js 的 type 取值一致）。
     *
     * <p>2026-11-23（验收缺陷 D8）新增：这类消息的正文（content）通常为空，
     * 真正的载荷在 media_url 上，不能当成「空提问」丢给关键词引擎。</p>
     */
    private static final Set<String> MEDIA_TYPES = Set.of("image", "audio", "video", "file");

    @Value("${app.storage.upload-dir:./uploads}")
    private String storageUploadDir;

    @Value("${app.storage.public-base-url:https://lenscabin.com/uploads}")
    private String publicBaseUrl;

    private final CsSessionRepository sessionRepo;
    private final CsMessageRepository messageRepo;
    private final CustomerService customerService;

    public CustomerServiceController(CsSessionRepository sessionRepo,
                                     CsMessageRepository messageRepo,
                                     CustomerService customerService) {
        this.sessionRepo = sessionRepo;
        this.messageRepo = messageRepo;
        this.customerService = customerService;
    }

    /** 创建会话 */
    @PostMapping("/sessions")
    public ResponseEntity<Map<String, Object>> createSession(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        try {
            CsSession s = new CsSession();
            s.setSiteId(body.get("storeId") != null
                    ? ((Number) body.get("storeId")).longValue() : 1L);
            if (body.get("user_id") != null) {
                try { s.setUserId(Long.valueOf(body.get("user_id").toString())); } catch (Exception ignored) {}
            }
            s.setUserName(body.get("user_name") != null ? body.get("user_name").toString() : "访客");
            s.setPhone(body.get("phone") != null ? body.get("phone").toString() : "");
            s.setStatus("WAITING");
            s = sessionRepo.save(s);

            // 写入 AI 欢迎语
            CsMessage welcome = new CsMessage();
            welcome.setSessionId(s.getId());
            welcome.setSender("ai");
            welcome.setType("text");
            welcome.setContent(customerService.welcome());
            messageRepo.save(welcome);

            Map<String, Object> data = new HashMap<>();
            data.put("id", s.getId());
            r.put("success", true);
            r.put("data", data);
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            log.error("创建客服会话异常", e);
            r.put("success", false);
            r.put("error", "服务器内部错误");
            return ResponseEntity.status(500).body(r);
        }
    }

    /** 历史消息 */
    @GetMapping("/sessions/{id}/messages")
    public ResponseEntity<Map<String, Object>> messages(@PathVariable Long id,
                                                        @RequestParam(required = false) String since) {
        Map<String, Object> r = new HashMap<>();
        try {
            if (sessionRepo.findById(id).isEmpty()) {
                r.put("success", false);
                r.put("error", "会话不存在");
                return ResponseEntity.status(404).body(r);
            }
            List<Map<String, Object>> list = new ArrayList<>();
            List<CsMessage> msgs;
            if (since != null && !since.isBlank()) {
                try {
                    long millis = Long.parseLong(since);
                    LocalDateTime after = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime();
                    msgs = messageRepo.findBySessionIdAndCreatedAtAfterOrderByCreatedAtAsc(id, after);
                } catch (Exception ex) {
                    msgs = messageRepo.findBySessionIdOrderByCreatedAtAsc(id);
                }
            } else {
                msgs = messageRepo.findBySessionIdOrderByCreatedAtAsc(id);
            }
            for (CsMessage m : msgs) {
                list.add(toMap(m));
            }
            r.put("success", true);
            r.put("data", list);
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            log.error("读取客服消息异常 sessionId={}", id, e);
            r.put("success", false);
            r.put("error", "服务器内部错误");
            return ResponseEntity.status(500).body(r);
        }
    }

    /** 发送消息（AI 自动回复） */
    @PostMapping("/sessions/{id}/messages")
    public ResponseEntity<Map<String, Object>> send(@PathVariable Long id,
                                                    @RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        try {
            Optional<CsSession> opt = sessionRepo.findById(id);
            if (opt.isEmpty()) {
                r.put("success", false);
                r.put("error", "会话不存在");
                return ResponseEntity.status(404).body(r);
            }
            CsSession session = opt.get();

            String content = body.get("content") != null ? body.get("content").toString() : "";
            String type = body.get("type") != null ? body.get("type").toString().trim().toLowerCase(Locale.ROOT) : "text";
            String mediaUrl = body.get("media_url") != null ? body.get("media_url").toString().trim() : null;
            // 前端会把空串当 media_url 传上来（历史行为），落库成 "" 会让历史消息渲染出空图片，
            // 这里统一归一化为 null，不让「空字符串」混进数据库。
            if (mediaUrl != null && (mediaUrl.isEmpty() || "null".equalsIgnoreCase(mediaUrl))) {
                mediaUrl = null;
            }

            // 存用户消息（content 列 NOT NULL，空正文保持空串而不是 null）
            CsMessage userMsg = new CsMessage();
            userMsg.setSessionId(id);
            userMsg.setSender("user");
            userMsg.setType(type);
            userMsg.setContent(content);
            userMsg.setMediaUrl(mediaUrl);
            messageRepo.save(userMsg);

            // 已转人工：不自动回复（等待人工）
            if ("HUMAN".equals(session.getStatus())) {
                r.put("success", true);
                r.put("data", Collections.singletonMap("reply", null));
                return ResponseEntity.ok(r);
            }

            // ---- 纯媒体消息（图片/语音/视频/文件），content 为空 ----
            // 2026-11-23（验收缺陷 D8）：此前 content="" 也会走关键词引擎，
            // 未命中任何规则 → 命中兜底「转人工」，顾客一发图片/语音就被踢出 AI 客服。
            // 现在不再调用 customerService.reply()，只落一条 AI 回执，
            // 会话状态保持原状（不因空正文转 HUMAN）。
            if (MEDIA_TYPES.contains(type) && (content == null || content.trim().isEmpty())) {
                String receipt = mediaReceipt(type);
                CsMessage receiptMsg = new CsMessage();
                receiptMsg.setSessionId(id);
                receiptMsg.setSender("ai");
                receiptMsg.setType("text");
                receiptMsg.setContent(receipt);
                messageRepo.save(receiptMsg);
                log.info("[CustomerService] 收到纯媒体消息 sessionId={} type={} mediaUrl={}", id, type, mediaUrl);
                r.put("success", true);
                r.put("data", Collections.singletonMap("reply", receipt));
                return ResponseEntity.ok(r);
            }

            // AI 回复（黑名单/未命中 → 强制转人工）
            CustomerService.ReplyResult rr = customerService.reply(content);
            CsMessage aiMsg = new CsMessage();
            aiMsg.setSessionId(id);
            aiMsg.setSender("ai");
            aiMsg.setType("text");
            aiMsg.setContent(rr.text);
            messageRepo.save(aiMsg);

            // 涉及退费/承诺/投诉等 → 会话置 HUMAN，AI 停止自动回复，等待人工审核
            if (rr.transferRequired && !"HUMAN".equals(session.getStatus())) {
                session.setStatus("HUMAN");
                sessionRepo.save(session);
            }

            r.put("success", true);
            r.put("data", Collections.singletonMap("reply", rr.text));
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            log.error("客服消息发送异常 sessionId={}", id, e);
            r.put("success", false);
            r.put("error", "服务器内部错误");
            return ResponseEntity.status(500).body(r);
        }
    }

    /**
     * 上传客服附件（图片/视频/音频）
     * POST /api/v1/customer-service/upload  (multipart: file + type)
     * → {success, data:{url:"https://lenscabin.com/uploads/cs/yyyyMM/xxx.ext"}}
     */
    @PostMapping("/upload")
    public ResponseEntity<Map<String, Object>> upload(@RequestParam("file") MultipartFile file,
                                                     @RequestParam(value = "type", required = false) String type) {
        Map<String, Object> r = new HashMap<>();
        try {
            if (file == null || file.isEmpty()) {
                r.put("success", false);
                r.put("error", "文件不能为空");
                return ResponseEntity.badRequest().body(r);
            }
            String t = type != null ? type.toLowerCase() : "";
            String contentType = file.getContentType() != null ? file.getContentType() : "";
            boolean isImage = t.equals("image") || contentType.startsWith("image/");
            boolean isVideo = t.equals("video") || contentType.startsWith("video/");
            boolean isAudio = t.equals("audio") || contentType.startsWith("audio/");
            boolean isFile = !isImage && !isVideo && !isAudio;
            if (!isImage && !isVideo && !isAudio && !isFile) {
                r.put("success", false);
                r.put("error", "不支持的文件类型");
                return ResponseEntity.badRequest().body(r);
            }
            long maxSize = (isVideo || isFile) ? 20L * 1024 * 1024 : (isAudio ? 10L * 1024 * 1024 : 5L * 1024 * 1024);
            if (file.getSize() > maxSize) {
                r.put("success", false);
                r.put("error", "文件大小超限（图片5MB/视频20MB/音频10MB）");
                return ResponseEntity.badRequest().body(r);
            }

            String month = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
            Path dir = Paths.get(storageUploadDir, "cs", month);
            Files.createDirectories(dir);

            String ext = isImage ? ".jpg" : (isVideo ? ".mp4" : (isAudio ? ".m4a" : ".pdf"));
            String original = file.getOriginalFilename();
            if (original != null && original.contains(".")) {
                String e = original.substring(original.lastIndexOf('.')).toLowerCase();
                if (List.of(".jpg", ".jpeg", ".png", ".webp", ".gif", ".mp4", ".mov", ".m4a", ".amr", ".mp3", ".wav", ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".zip", ".txt").contains(e)) {
                    ext = e;
                }
            }
            String filename = "cs_" + System.currentTimeMillis() + "_" + (System.nanoTime() % 1000) + ext;
            Path target = dir.resolve(filename);
            file.transferTo(target.toFile());

            String url = publicBaseUrl + "/cs/" + month + "/" + filename;
            r.put("success", true);
            Map<String, Object> data = new HashMap<>();
            data.put("url", url);
            r.put("data", data);
            log.info("[CustomerService] 附件上传成功 type={} url={} size={}", t, url, file.getSize());
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            log.error("客服附件上传异常", e);
            r.put("success", false);
            r.put("error", "服务器内部错误");
            return ResponseEntity.status(500).body(r);
        }
    }

    /** 转人工 */
    @PostMapping("/sessions/{id}/transfer")
    public ResponseEntity<Map<String, Object>> transfer(@PathVariable Long id) {        Map<String, Object> r = new HashMap<>();
        try {
            Optional<CsSession> opt = sessionRepo.findById(id);
            if (opt.isEmpty()) {
                r.put("success", false);
                r.put("error", "会话不存在");
                return ResponseEntity.status(404).body(r);
            }
            CsSession session = opt.get();
            session.setStatus("HUMAN");
            sessionRepo.save(session);

            CsMessage aiMsg = new CsMessage();
            aiMsg.setSessionId(id);
            aiMsg.setSender("ai");
            aiMsg.setType("text");
            aiMsg.setContent("已为您转接人工客服，客服人员将尽快回复您，请稍候...");
            messageRepo.save(aiMsg);

            r.put("success", true);
            r.put("data", Collections.emptyMap());
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            log.error("客服转人工异常 sessionId={}", id, e);
            r.put("success", false);
            r.put("error", "服务器内部错误");
            return ResponseEntity.status(500).body(r);
        }
    }

    /**
     * 纯媒体消息（图片/语音/视频/文件）的 AI 回执文案。
     *
     * <p>不在 customerService 关键词引擎里加规则 —— 那个引擎只负责文字问答，
     * 多模态回执是接口层的确定性行为，写死更可控。</p>
     */
    private String mediaReceipt(String type) {
        switch (type == null ? "" : type) {
            case "image":
                return "已收到您的图片，客服会尽快查看并回复。";
            case "audio":
                return "已收到您的语音，客服会尽快查看并回复。";
            case "video":
                return "已收到您的视频，客服会尽快查看并回复。";
            case "file":
                return "已收到您的文件，客服会尽快查看并回复。";
            default:
                return "已收到您的消息，客服会尽快查看并回复。";
        }
    }

    /** 消息 → 前端字段（对齐 customer-service.js 的 m.sender / m.content / m.type / m.created_at） */
    private Map<String, Object> toMap(CsMessage m) {
        Map<String, Object> map = new HashMap<>();
        map.put("sender", m.getSender());
        map.put("content", m.getContent());
        map.put("type", m.getType());
        map.put("media_url", m.getMediaUrl());
        map.put("created_at", m.getCreatedAt() != null
                ? m.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() : 0L);
        return map;
    }
}
