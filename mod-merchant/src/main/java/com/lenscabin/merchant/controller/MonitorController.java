package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * 前端监控数据上报控制器
 * 功能：接收前端上报的错误、性能、网络请求、用户行为等监控数据
 */
@RestController
@RequestMapping("/api/monitor")
public class MonitorController {

    private static final Logger logger = LoggerFactory.getLogger(MonitorController.class);
    private static final ObjectMapper objectMapper = new ObjectMapper();
    private static final DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // 监控日志文件路径
    private static final String MONITOR_LOG_DIR = "/opt/lenscabin/logs/monitor/";
    private static final String ERROR_LOG_FILE = "error.log";
    private static final String PERFORMANCE_LOG_FILE = "performance.log";
    private static final String NETWORK_LOG_FILE = "network.log";
    private static final String BEHAVIOR_LOG_FILE = "behavior.log";

    /**
     * 接收前端上报的监控数据
     */
    @PostMapping("/report")
    public ResponseEntity<Map<String, Object>> report(@RequestBody Map<String, Object> data,
                                                        HttpServletRequest request) {
        Map<String, Object> response = new HashMap<>();
        try {
            String type = (String) data.get("type");
            if (type == null) {
                type = "unknown";
            }

            // 获取客户端信息
            String clientIp = getClientIp(request);
            String userAgent = request.getHeader("User-Agent");

            // 添加服务器端信息
            data.put("serverReceiveTime", LocalDateTime.now().format(formatter));
            data.put("clientIp", clientIp);
            data.put("userAgent", userAgent);

            // 根据类型保存到不同的日志文件
            switch (type) {
                case "error":
                    saveToLogFile(ERROR_LOG_FILE, data);
                    logger.error("前端错误上报: {}", objectMapper.writeValueAsString(data));
                    break;
                case "performance":
                    saveToLogFile(PERFORMANCE_LOG_FILE, data);
                    logger.info("前端性能上报: {}", objectMapper.writeValueAsString(data));
                    break;
                case "network_request":
                    saveToLogFile(NETWORK_LOG_FILE, data);
                    logger.info("前端网络请求上报: {}", objectMapper.writeValueAsString(data));
                    break;
                case "user_behavior":
                    saveToLogFile(BEHAVIOR_LOG_FILE, data);
                    logger.debug("前端用户行为上报: {}", objectMapper.writeValueAsString(data));
                    break;
                default:
                    saveToLogFile("unknown.log", data);
                    logger.warn("未知类型监控数据上报: {}", objectMapper.writeValueAsString(data));
                    break;
            }

            response.put("success", true);
            response.put("message", "监控数据上报成功");
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("处理监控数据上报失败", e);
            response.put("success", false);
            response.put("message", "监控数据上报失败: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * 保存监控数据到日志文件
     */
    private void saveToLogFile(String fileName, Map<String, Object> data) {
        try {
            // 确保日志目录存在
            File logDir = new File(MONITOR_LOG_DIR);
            if (!logDir.exists()) {
                logDir.mkdirs();
            }

            // 按日期分割日志文件
            String dateStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String logFileName = dateStr + "_" + fileName;
            File logFile = new File(MONITOR_LOG_DIR + logFileName);

            // 写入日志文件
            try (PrintWriter writer = new PrintWriter(new FileWriter(logFile, true))) {
                writer.println(objectMapper.writeValueAsString(data));
            }

        } catch (Exception e) {
            logger.error("保存监控数据到日志文件失败", e);
        }
    }

    /**
     * 获取客户端IP地址
     */
    private String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("WL-Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("HTTP_CLIENT_IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("HTTP_X_FORWARDED_FOR");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        // 多个代理时，第一个IP为客户端真实IP
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return ip;
    }

    /**
     * 健康检查接口
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> response = new HashMap<>();
        response.put("status", "ok");
        response.put("timestamp", LocalDateTime.now().format(formatter));
        return ResponseEntity.ok(response);
    }
}
