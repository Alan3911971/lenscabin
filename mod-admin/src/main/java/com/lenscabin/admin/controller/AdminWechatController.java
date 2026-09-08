package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.CustomerProfile;
import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.repository.CustomerProfileRepository;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/**
 * 微信管理 Controller（SaaS 后台）
 *
 * 模板消息发送、客服消息、粉丝查看
 */
@Controller
@RequestMapping("/admin/wechat")
public class AdminWechatController {

    private final StoreWechatConfigRepository wechatConfigRepo;
    private final CustomerProfileRepository customerRepo;
    private final HttpClient httpClient;

    private static final String WECHAT_API = "https://api.weixin.qq.com";

    public AdminWechatController(StoreWechatConfigRepository wechatConfigRepo,
                                 CustomerProfileRepository customerRepo) {
        this.wechatConfigRepo = wechatConfigRepo;
        this.customerRepo = customerRepo;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    /**
     * 微信管理首页：粉丝列表 + 消息发送
     */
    @GetMapping
    public String index(@RequestParam(defaultValue = "1") Long storeId,
                        @RequestParam(defaultValue = "") String keyword,
                        Model model) {
        StoreWechatConfig config = wechatConfigRepo.findByStoreId(storeId).orElse(null);
        model.addAttribute("config", config);

        List<CustomerProfile> followers;
        if (keyword.isBlank()) {
            followers = customerRepo.findByOpenidIsNotNull();
        } else {
            followers = customerRepo.findByOpenidIsNotNullAndNicknameContaining(keyword);
        }
        model.addAttribute("followers", followers);
        model.addAttribute("keyword", keyword);
        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "微信管理");
        return "admin/wechat/index";
    }

    /**
     * 发送模板消息
     */
    @PostMapping("/send-template")
    public String sendTemplate(@RequestParam Long storeId,
                               @RequestParam String openid,
                               @RequestParam String templateId,
                               @RequestParam(required = false) String keyword1,
                               @RequestParam(required = false) String keyword2,
                               @RequestParam(required = false) String keyword3,
                               @RequestParam(required = false) String keyword4,
                               @RequestParam(required = false) String remark,
                               RedirectAttributes ra) {
        try {
            String token = getAccessToken(storeId, "mp");
            if (token == null) {
                ra.addFlashAttribute("error", "获取 access_token 失败，请检查微信配置");
                return "redirect:/admin/wechat?storeId=" + storeId;
            }

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("touser", openid);
            body.put("template_id", templateId);

            Map<String, Object> data = new LinkedHashMap<>();
            addTemplateData(data, "first", "您好，您的订单有新动态");
            if (keyword1 != null) addTemplateData(data, "keyword1", keyword1);
            if (keyword2 != null) addTemplateData(data, "keyword2", keyword2);
            if (keyword3 != null) addTemplateData(data, "keyword3", keyword3);
            if (keyword4 != null) addTemplateData(data, "keyword4", keyword4);
            addTemplateData(data, "remark", remark != null ? remark : "感谢您的光临");
            body.put("data", data);

            String jsonBody = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
            String resp = httpPost(WECHAT_API + "/cgi-bin/message/template/send?access_token=" + token, jsonBody);

            var tree = new com.fasterxml.jackson.databind.ObjectMapper().readTree(resp);
            if (tree.has("errcode") && tree.get("errcode").asInt() == 0) {
                ra.addFlashAttribute("success", "模板消息发送成功");
            } else {
                ra.addFlashAttribute("error", "发送失败: " + tree.get("errmsg").asText());
            }
        } catch (Exception e) {
            ra.addFlashAttribute("error", "发送异常: " + e.getMessage());
        }
        return "redirect:/admin/wechat?storeId=" + storeId;
    }

    /**
     * 发送客服文本消息
     */
    @PostMapping("/send-text")
    public String sendText(@RequestParam Long storeId,
                           @RequestParam String openid,
                           @RequestParam String content,
                           RedirectAttributes ra) {
        try {
            String token = getAccessToken(storeId, "mp");
            if (token == null) {
                ra.addFlashAttribute("error", "获取 access_token 失败");
                return "redirect:/admin/wechat?storeId=" + storeId;
            }

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("touser", openid);
            body.put("msgtype", "text");
            body.put("text", Map.of("content", content));

            String jsonBody = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
            String resp = httpPost(WECHAT_API + "/cgi-bin/message/custom/send?access_token=" + token, jsonBody);

            var tree = new com.fasterxml.jackson.databind.ObjectMapper().readTree(resp);
            if (tree.has("errcode") && tree.get("errcode").asInt() == 0) {
                ra.addFlashAttribute("success", "客服消息发送成功");
            } else {
                ra.addFlashAttribute("error", "发送失败: " + tree.get("errmsg").asText());
            }
        } catch (Exception e) {
            ra.addFlashAttribute("error", "发送异常: " + e.getMessage());
        }
        return "redirect:/admin/wechat?storeId=" + storeId;
    }

    // ====== 私有方法 ======

    private void addTemplateData(Map<String, Object> data, String key, String value) {
        Map<String, String> kv = new LinkedHashMap<>();
        kv.put("value", value != null ? value : "");
        kv.put("color", "#173177");
        data.put(key, kv);
    }

    private String getAccessToken(Long storeId, String type) {
        StoreWechatConfig cfg = wechatConfigRepo.findByStoreId(storeId).orElse(null);
        if (cfg == null) return null;

        String appId, secret;
        if ("mp".equals(type)) {
            appId = cfg.getMpAppId();
            secret = cfg.getMpAppSecret();
        } else {
            appId = cfg.getMiniAppId();
            secret = cfg.getMiniAppSecret();
        }
        if (appId == null || secret == null) return null;

        try {
            String url = WECHAT_API + "/cgi-bin/token?grant_type=client_credential"
                    + "&appid=" + URLEncoder.encode(appId, StandardCharsets.UTF_8)
                    + "&secret=" + URLEncoder.encode(secret, StandardCharsets.UTF_8);
            String resp = httpGet(url);
            var tree = new com.fasterxml.jackson.databind.ObjectMapper().readTree(resp);
            return tree.has("access_token") ? tree.get("access_token").asText() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private String httpGet(String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(java.net.URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString()).body();
    }

    private String httpPost(String url, String json) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(java.net.URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json;charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString()).body();
    }
}
