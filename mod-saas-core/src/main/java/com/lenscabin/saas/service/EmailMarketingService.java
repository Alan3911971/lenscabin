package com.lenscabin.saas.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import jakarta.mail.*;
import jakarta.mail.internet.*;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * 营销推广Agent — 邮件群发服务
 * 
 * 发送渠道: SMTP (QQ邮箱/Gmail/企业邮箱)
 * 触发入口: AiAgentService(MARKETING) → 生成文案 → EmailService.send()
 *
 * 配置方式: 在SaasConfig表中配置:
 *   mail.smtp.host     SMTP服务器地址
 *   mail.smtp.port     SMTP端口
 *   mail.username      发件人邮箱
 *   mail.password      邮箱授权码
 *   mail.from.name     发件人显示名称
 */
@Service
public class EmailMarketingService {

    private static final Logger log = LoggerFactory.getLogger(EmailMarketingService.class);

    // 默认配置（可在application.yml中覆盖）
    private String smtpHost = "smtp.qq.com";
    private int smtpPort = 587;
    private String username = "";
    private String password = "";
    private String fromName = "LensCabin眼镜";

    public void configure(String host, int port, String user, String pass, String from) {
        this.smtpHost = host != null ? host : "smtp.qq.com";
        this.smtpPort = port > 0 ? port : 587;
        this.username = user;
        this.password = pass;
        this.fromName = from != null ? from : "LensCabin";
    }

    public boolean isConfigured() {
        return username != null && !username.isBlank() && password != null && !password.isBlank();
    }

    /**
     * 批量发送营销邮件
     *
     * @param emails     收件人邮箱列表
     * @param subject    邮件主题
     * @param htmlBody   HTML邮件正文
     * @return 发送结果统计 {total, success, failed, errors[]}
     */
    public EmailResult sendBatch(List<String> emails, String subject, String htmlBody) {
        int total = emails.size();
        int success = 0;
        List<String> errors = new ArrayList<>();

        if (!isConfigured()) {
            // 无SMTP配置时模拟发送
            log.info("Email service not configured, simulating send to {} recipients", total);
            for (String email : emails) {
                log.info("  [SIMULATED] To: {}, Subject: {}", email, subject);
                success++;
            }
            return new EmailResult(total, success, errors);
        }

        Properties props = new Properties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.host", smtpHost);
        props.put("mail.smtp.port", String.valueOf(smtpPort));

        Session session = Session.getInstance(props, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(username, password);
            }
        });

        for (String email : emails) {
            try {
                Message message = new MimeMessage(session);
                message.setFrom(new InternetAddress(username, fromName));
                message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(email));
                message.setSubject(subject);
                message.setContent(htmlBody, "text/html; charset=UTF-8");
                Transport.send(message);
                success++;
                log.info("Email sent to: {}", email);
            } catch (Exception e) {
                errors.add(email + ": " + e.getMessage());
                log.error("Failed to send email to {}: {}", email, e.getMessage());
            }
        }

        return new EmailResult(total, success, errors);
    }

    /**
     * 异步批量发送（避免阻塞Agent响应）
     */
    public CompletableFuture<EmailResult> sendBatchAsync(List<String> emails, String subject, String htmlBody) {
        return CompletableFuture.supplyAsync(() -> sendBatch(emails, subject, htmlBody));
    }

    public static class EmailResult {
        private final int total;
        private final int success;
        private final List<String> errors;

        public EmailResult(int total, int success, List<String> errors) {
            this.total = total;
            this.success = success;
            this.errors = errors;
        }

        public int getTotal() { return total; }
        public int getSuccess() { return success; }
        public List<String> getErrors() { return errors; }
        public boolean allSent() { return success == total; }
    }
}