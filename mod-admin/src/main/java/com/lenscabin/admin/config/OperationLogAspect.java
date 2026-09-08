package com.lenscabin.admin.config;

import com.lenscabin.common.entity.SessionUser;
import com.lenscabin.common.entity.SysLog;
import com.lenscabin.common.repository.SysLogRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;

@Aspect
@Component
public class OperationLogAspect {

    private static final Logger log = LoggerFactory.getLogger(OperationLogAspect.class);
    private final SysLogRepository sysLogRepo;

    public OperationLogAspect(SysLogRepository sysLogRepo) {
        this.sysLogRepo = sysLogRepo;
    }

    @Around("execution(* com.lenscabin.admin.controller..*.*(..)) && @annotation(org.springframework.web.bind.annotation.PostMapping)")
    public Object logOperation(ProceedingJoinPoint jp) throws Throwable {
        long start = System.currentTimeMillis();
        String result = "SUCCESS";
        try {
            Object ret = jp.proceed();
            return ret;
        } catch (Exception e) {
            result = "FAILURE";
            throw e;
        } finally {
            try {
                long duration = System.currentTimeMillis() - start;
                ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
                if (attrs != null) {
                    HttpServletRequest req = attrs.getRequest();
                    String uri = req.getRequestURI();
                    SessionUser user = SessionUtils.currentUser(req);
                    String username = user != null ? user.getUsername() : "anonymous";
                    String module = detectModule(uri);
                    String operation = detectOperation(uri, req.getMethod());

                    SysLog sysLog = new SysLog();
                    sysLog.setUsername(username);
                    sysLog.setModule(module);
                    sysLog.setOperation(operation);
                    sysLog.setDetail(uri + " (" + duration + "ms)");
                    sysLog.setIpAddress(req.getRemoteAddr());
                    sysLog.setResult(result);
                    sysLog.setCreatedAt(LocalDateTime.now());
                    sysLogRepo.save(sysLog);
                }
            } catch (Exception e) {
                log.warn("Failed to write operation log: {}", e.getMessage());
            }
        }
    }

    private String detectModule(String uri) {
        if (uri.contains("/saas/factories") || uri.contains("/factory")) return "FACTORY";
        if (uri.contains("/quota")) return "QUOTA";
        if (uri.contains("/site")) return "SITE";
        if (uri.contains("/product")) return "PRODUCT";
        if (uri.contains("/category")) return "CATEGORY";
        if (uri.contains("/order")) return "ORDER";
        if (uri.contains("/user")) return "USER";
        if (uri.contains("/review")) return "REVIEW";
        if (uri.contains("/store/pos")) return "POS";
        if (uri.contains("/store/prescription")) return "PRESCRIPTION";
        if (uri.contains("/store/inventory")) return "INVENTORY";
        if (uri.contains("/store")) return "STORE";
        if (uri.contains("/saas")) return "SAAS";
        return "ADMIN";
    }

    private String detectOperation(String uri, String method) {
        if (uri.contains("/save") || uri.contains("/create")) return "CREATE";
        if (uri.contains("/update") || uri.contains("/edit")) return "UPDATE";
        if (uri.contains("/delete")) return "DELETE";
        if (uri.contains("/status") || uri.contains("/toggle")) return "STATUS_CHANGE";
        if (uri.contains("/recharge")) return "RECHARGE";
        if (uri.contains("/login")) return "LOGIN";
        if (uri.contains("/logout")) return "LOGOUT";
        return "OTHER";
    }
}
