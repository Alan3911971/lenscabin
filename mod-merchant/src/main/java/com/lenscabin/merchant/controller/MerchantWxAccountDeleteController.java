package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AiAutomationQueryService;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 微信营销 Agent 账号删除：级联清理 DB 记录（操作日志/群组/发送日志/发送任务/联系人/账号），
 * 虚拟机 Agent 进程与数据目录由总控 wx_agent_manager cleanup_orphans 自动回收。
 */
@Controller
@RequestMapping(value = {"/merchant"})
public class MerchantWxAccountDeleteController {

    private static final Logger log = LoggerFactory.getLogger(MerchantWxAccountDeleteController.class);

    private final JdbcTemplate jdbc;
    private final AiAutomationQueryService queryService;

    public MerchantWxAccountDeleteController(JdbcTemplate jdbc, AiAutomationQueryService queryService) {
        this.jdbc = jdbc;
        this.queryService = queryService;
    }

    private Long storeId(HttpSession session) {
        /* 2026-11-13-05：本控制器做级联硬删，原实现 storeId == null ? 1L : storeId 会把缺归属的
           删除操作静默打到 1 号店（跨店删数据），统一改走权威规则 AiAutomationQueryService#resolvePcStore */
        return queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
    }

    @PostMapping(value = {"/api/wx/accounts/{id}/delete"})
    @ResponseBody
    public Map<String, Object> del(@PathVariable Long id, HttpSession session) {
        Long storeId = this.storeId(session);
        try {
            Integer cnt = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_wx_agent_account WHERE id=? AND store_id=?",
                    Integer.class, id, storeId);
            if (cnt == null || cnt.intValue() == 0) {
                return Map.of("success", false, "message", "账号不存在");
            }
            jdbc.update("DELETE FROM lc_wx_agent_log WHERE store_id=? AND account_id=?", storeId, id);
            jdbc.update("DELETE FROM lc_wx_group WHERE store_id=? AND account_id=?", storeId, id);
            jdbc.update("DELETE FROM lc_wx_send_log WHERE store_id=? AND account_id=?", storeId, id);
            jdbc.update("DELETE FROM lc_wx_send_task WHERE store_id=? AND account_id=?", storeId, id);
            jdbc.update("DELETE FROM lc_wx_contact WHERE store_id=? AND account_id=?", storeId, id);
            jdbc.update("DELETE FROM lc_wx_agent_account WHERE id=? AND store_id=?", id, storeId);
            return Map.of("success", true, "message", "账号已删除");
        } catch (Exception e) {
            log.error("delete wx account failed", e);
            return Map.of("success", false, "message", "删除失败: " + e.getMessage());
        }
    }
}
