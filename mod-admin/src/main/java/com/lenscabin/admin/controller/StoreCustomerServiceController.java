package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.CsMessage;
import com.lenscabin.common.entity.CsSession;
import com.lenscabin.common.repository.CsMessageRepository;
import com.lenscabin.common.repository.CsSessionRepository;
import com.lenscabin.common.util.ListStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 客服工作台（门店后台 · 数字员工中心）
 *
 * 对接消费者客服系统 lc_cs_session / lc_cs_message：
 *   - 会话列表（按最近更新倒序，含状态 WAITING/HUMAN/CLOSED）
 *   - 会话详情（消息记录 + 人工回复）
 *   - 转人工后的消息由本工作台的人工客服回复（sender=human），
 *     消费者端（小程序/网页）通过 since 轮询实时收到。
 */
@Controller
@RequestMapping("/admin/store/customer-service")
public class StoreCustomerServiceController {

    private static final Logger log = LoggerFactory.getLogger(StoreCustomerServiceController.class);

    private final CsSessionRepository sessionRepo;
    private final CsMessageRepository messageRepo;

    public StoreCustomerServiceController(CsSessionRepository sessionRepo,
                                          CsMessageRepository messageRepo) {
        this.sessionRepo = sessionRepo;
        this.messageRepo = messageRepo;
    }

    /** 会话列表 */
    @GetMapping("")
    public String list(Model model) {
        List<CsSession> sessions = sessionRepo.findAllByOrderByUpdatedAtDesc();
        long waitingCount = sessions.stream().filter(s -> "WAITING".equals(s.getStatus())).count();
        long humanCount = sessions.stream().filter(s -> "HUMAN".equals(s.getStatus())).count();
        long closedCount = sessions.stream().filter(s -> "CLOSED".equals(s.getStatus())).count();
        model.addAttribute("sessions", sessions);
        model.addAttribute("waitingCount", waitingCount);
        model.addAttribute("humanCount", humanCount);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("总会话", sessions.size()),
                ListStats.stat("待接入", waitingCount, "warn"),
                ListStats.stat("人工中", humanCount, "accent"),
                ListStats.stat("已结束", closedCount, "ok")
        ));
        model.addAttribute("pageTitle", "客服工作台");
        return "admin/store/customer-service";
    }

    /** 会话详情 */
    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        CsSession session = sessionRepo.findById(id).orElse(null);
        if (session == null) {
            return "redirect:/admin/store/customer-service";
        }
        List<CsMessage> messages = messageRepo.findBySessionIdOrderByCreatedAtAsc(id);
        // 注意：模板里不能叫 session —— Spring EL 的 session 是内置 WebSession 保留名
        model.addAttribute("cs", session);
        model.addAttribute("messages", messages);
        model.addAttribute("pageTitle", "客服会话 #" + id);
        return "admin/store/customer-service-detail";
    }

    /** 人工回复 */
    @PostMapping("/{id}/reply")
    public String reply(@PathVariable Long id,
                        @RequestParam String content,
                        RedirectAttributes ra) {
        CsSession session = sessionRepo.findById(id).orElse(null);
        if (session == null) {
            ra.addFlashAttribute("error", "会话不存在");
            return "redirect:/admin/store/customer-service";
        }
        String text = content != null ? content.trim() : "";
        if (!text.isEmpty()) {
            CsMessage m = new CsMessage();
            m.setSessionId(id);
            m.setSender("human");
            m.setType("text");
            m.setContent(text);
            messageRepo.save(m);
            if (!"HUMAN".equals(session.getStatus())) {
                session.setStatus("HUMAN");
                sessionRepo.save(session);
            }
            log.info("[客服工作台] 人工回复 sessionId={} content={}", id, text);
            ra.addFlashAttribute("success", "回复已发送");
        }
        return "redirect:/admin/store/customer-service/" + id;
    }

    /** 结束会话（标记 CLOSED） */
    @PostMapping("/{id}/close")
    public String close(@PathVariable Long id, RedirectAttributes ra) {
        CsSession session = sessionRepo.findById(id).orElse(null);
        if (session != null) {
            session.setStatus("CLOSED");
            sessionRepo.save(session);
            ra.addFlashAttribute("success", "会话已结束");
        }
        return "redirect:/admin/store/customer-service/" + id;
    }

    /** 重新打开会话 */
    @PostMapping("/{id}/reopen")
    public String reopen(@PathVariable Long id, RedirectAttributes ra) {
        CsSession session = sessionRepo.findById(id).orElse(null);
        if (session != null) {
            session.setStatus("HUMAN");
            sessionRepo.save(session);
            ra.addFlashAttribute("success", "会话已重新打开");
        }
        return "redirect:/admin/store/customer-service/" + id;
    }
}
