package com.lenscabin.api.service;

import com.lenscabin.common.entity.CustomerProfile;
import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.repository.CustomerProfileRepository;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 微信公众号服务
 *
 * 模板消息发送: 订单通知、取镜提醒、活动通知等
 * 客服消息发送: 主动触达消费者
 * 粉丝管理: 关注列表、用户信息
 */
@Service
public class WechatMpService {

    private static final Logger log = LoggerFactory.getLogger(WechatMpService.class);

    private final WechatApiClient apiClient;
    private final StoreWechatConfigRepository wechatConfigRepo;
    private final CustomerProfileRepository customerRepo;
    private final ObjectMapper json = new ObjectMapper();

    public WechatMpService(WechatApiClient apiClient,
                           StoreWechatConfigRepository wechatConfigRepo,
                           CustomerProfileRepository customerRepo) {
        this.apiClient = apiClient;
        this.wechatConfigRepo = wechatConfigRepo;
        this.customerRepo = customerRepo;
    }

    // ====== 模板消息 ======

    /**
     * 发送模板消息
     *
     * @param storeId    门店ID
     * @param openid     接收者openid
     * @param templateId 模板ID（WeChat 后台审核通过）
     * @param data       模板数据 key->value
     * @param url        点击跳转链接（可选）
     * @param miniAppId  跳转小程序appId（可选，优先级高于url）
     * @param miniPath   跳转小程序页面路径
     * @return 是否成功
     */
    public boolean sendTemplateMessage(Long storeId, String openid,
                                       String templateId,
                                       Map<String, String> data,
                                       String url,
                                       String miniAppId,
                                       String miniPath) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("touser", openid);
            body.put("template_id", templateId);

            // 构建模板数据 { "first": { "value": "xxx" }, "keyword1": { "value": "xxx" }, ... }
            Map<String, Object> dataMap = new LinkedHashMap<>();
            if (data != null) {
                for (Map.Entry<String, String> e : data.entrySet()) {
                    Map<String, String> kv = new LinkedHashMap<>();
                    kv.put("value", e.getValue() != null ? e.getValue() : "");
                    dataMap.put(e.getKey(), kv);
                }
            }
            body.put("data", dataMap);

            if (url != null && !url.isBlank()) {
                body.put("url", url);
            }
            if (miniAppId != null && !miniAppId.isBlank()) {
                Map<String, String> mini = new LinkedHashMap<>();
                mini.put("appid", miniAppId);
                mini.put("pagepath", miniPath != null ? miniPath : "pages/index/index");
                body.put("miniprogram", mini);
            }

            String resp = apiClient.postWithToken(storeId,
                    "/cgi-bin/message/template/send",
                    json.writeValueAsString(body));

            return checkResponse("模板消息发送", resp, openid, templateId);
        } catch (Exception e) {
            log.error("[WechatMp] 模板消息发送异常 openid={}: {}", openid, e.getMessage());
            return false;
        }
    }

    /**
     * 发送订单通知模板消息（快捷方法）
     */
    public boolean sendOrderNotice(Long storeId, String openid,
                                   String orderNo, String productName,
                                   String amount, String status, String remark) {
        // 先查门店已配置的订单模板ID
        String templateId = getTemplateId(storeId, "order");
        if (templateId == null) {
            log.warn("[WechatMp] 门店 {} 未配置订单通知模板ID", storeId);
            return false;
        }
        Map<String, String> data = new LinkedHashMap<>();
        data.put("first", "您的订单状态已更新");
        data.put("keyword1", orderNo);
        data.put("keyword2", productName);
        data.put("keyword3", amount);
        data.put("keyword4", status);
        data.put("remark", remark != null ? remark : "感谢您的光临");
        return sendTemplateMessage(storeId, openid, templateId, data, null, null, null);
    }

    /**
     * 发送取镜提醒模板消息（快捷方法）
     */
    public boolean sendPickupReminder(Long storeId, String openid,
                                      String customerName, String productName,
                                      String storeName, String date) {
        String templateId = getTemplateId(storeId, "pickup");
        if (templateId == null) {
            log.warn("[WechatMp] 门店 {} 未配置取镜提醒模板ID", storeId);
            return false;
        }
        Map<String, String> data = new LinkedHashMap<>();
        data.put("first", "您的眼镜已配好，请到店取镜");
        data.put("keyword1", customerName);
        data.put("keyword2", productName);
        data.put("keyword3", storeName);
        data.put("keyword4", date);
        data.put("remark", "请携带取镜单到店领取，谢谢");
        return sendTemplateMessage(storeId, openid, templateId, data, null, null, null);
    }

    // ====== 客服消息 ======

    /**
     * 发送客服文本消息
     */
    public boolean sendTextMessage(Long storeId, String openid, String text) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("touser", openid);
            body.put("msgtype", "text");
            Map<String, String> textObj = new LinkedHashMap<>();
            textObj.put("content", text);
            body.put("text", textObj);

            String resp = apiClient.postWithToken(storeId,
                    "/cgi-bin/message/custom/send",
                    json.writeValueAsString(body));

            return checkResponse("客服消息发送", resp, openid, text);
        } catch (Exception e) {
            log.error("[WechatMp] 客服消息发送异常 openid={}: {}", openid, e.getMessage());
            return false;
        }
    }

    /**
     * 发送图片客服消息
     */
    public boolean sendImageMessage(Long storeId, String openid, String mediaId) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("touser", openid);
            body.put("msgtype", "image");
            Map<String, String> img = new LinkedHashMap<>();
            img.put("media_id", mediaId);
            body.put("image", img);

            String resp = apiClient.postWithToken(storeId,
                    "/cgi-bin/message/custom/send",
                    json.writeValueAsString(body));

            return checkResponse("客服图片消息", resp, openid, mediaId);
        } catch (Exception e) {
            log.error("[WechatMp] 客服图片消息异常 openid={}: {}", openid, e.getMessage());
            return false;
        }
    }

    // ====== 粉丝管理 ======

    /**
     * 获取粉丝 openid 列表（分批）
     */
    public List<String> getFollowerOpenIds(Long storeId, String nextOpenid) {
        try {
            String query = "next_openid=" + (nextOpenid != null ? nextOpenid : "");
            String resp = apiClient.getWithToken(storeId, "/cgi-bin/user/get", query);
            if (resp == null) return List.of();

            var tree = json.readTree(resp);
            if (tree.has("errcode") && tree.get("errcode").asInt() != 0) {
                log.error("[WechatMp] 获取粉丝列表失败: {}", resp);
                return List.of();
            }

            var data = tree.get("data");
            if (data == null || data.get("openid") == null) return List.of();

            List<String> ids = new ArrayList<>();
            data.get("openid").forEach(n -> ids.add(n.asText()));
            return ids;
        } catch (Exception e) {
            log.error("[WechatMp] 获取粉丝列表异常: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * 获取粉丝用户信息
     */
    public Map<String, Object> getFollowerInfo(Long storeId, String openid) {
        try {
            String query = "openid=" + openid + "&lang=zh_CN";
            String resp = apiClient.getWithToken(storeId, "/cgi-bin/user/info", query);
            if (resp == null) return Map.of();

            var tree = json.readTree(resp);
            if (tree.has("errcode") && tree.get("errcode").asInt() != 0) {
                log.error("[WechatMp] 获取粉丝信息失败: {}", resp);
                return Map.of();
            }

            Map<String, Object> info = new LinkedHashMap<>();
            info.put("subscribe", tree.get("subscribe").asInt());
            info.put("openid", tree.get("openid").asText());
            info.put("nickname", tree.has("nickname") ? tree.get("nickname").asText() : "");
            info.put("sex", tree.has("sex") ? tree.get("sex").asInt() : 0);
            info.put("city", tree.has("city") ? tree.get("city").asText() : "");
            info.put("province", tree.has("province") ? tree.get("province").asText() : "");
            info.put("country", tree.has("country") ? tree.get("country").asText() : "");
            info.put("headimgurl", tree.has("headimgurl") ? tree.get("headimgurl").asText() : "");
            info.put("subscribe_time", tree.has("subscribe_time") ? tree.get("subscribe_time").asLong() : 0);
            info.put("unionid", tree.has("unionid") ? tree.get("unionid").asText() : "");
            return info;
        } catch (Exception e) {
            log.error("[WechatMp] 获取粉丝信息异常 openid={}: {}", openid, e.getMessage());
            return Map.of();
        }
    }

    /**
     * 通过消费者 userId 查找 openid 并发送消息
     */
    public boolean sendToCustomer(Long storeId, Long customerId, String text) {
        Optional<CustomerProfile> opt = customerRepo.findById(customerId);
        if (opt.isEmpty() || opt.get().getOpenid() == null || opt.get().getOpenid().isBlank()) {
            log.warn("[WechatMp] 用户 {} 未关联微信 openid", customerId);
            return false;
        }
        return sendTextMessage(storeId, opt.get().getOpenid(), text);
    }

    // ====== 私有方法 ======

    /**
     * 从门店配置中读取场景对应的模板ID
     * templateMsgConfig JSON 格式: { "order": "模板ID1", "pickup": "模板ID2", "appointment": "..." }
     */
    private String getTemplateId(Long storeId, String scene) {
        Optional<StoreWechatConfig> opt = wechatConfigRepo.findByStoreId(storeId);
        if (opt.isEmpty()) return null;
        String cfg = opt.get().getTemplateMsgConfig();
        if (cfg == null || cfg.isBlank()) return null;
        try {
            var tree = json.readTree(cfg);
            if (tree.has(scene)) return tree.get(scene).asText();
        } catch (Exception e) {
            log.warn("[WechatMp] 解析 templateMsgConfig 失败 storeId={}: {}", storeId, e.getMessage());
        }
        return null;
    }

    /**
     * 检查 WeChat API 响应是否成功
     */
    private boolean checkResponse(String action, String resp, String openid, String detail) {
        if (resp == null) {
            log.error("[WechatMp] {} 失败(无响应) openid={}", action, openid);
            return false;
        }
        try {
            var tree = json.readTree(resp);
            if (tree.has("errcode") && tree.get("errcode").asInt() != 0) {
                int code = tree.get("errcode").asInt();
                String msg = tree.has("errmsg") ? tree.get("errmsg").asText() : "";
                // 40003=invalid openid, 42001=token expired(下一次自动刷新), 40001=invalid credential
                if (code == 42001 || code == 40001) {
                    log.warn("[WechatMp] {} token失效(code={}), 下次调用自动刷新", action, code);
                } else {
                    log.error("[WechatMp] {} 失败 code={} msg={} openid={}", action, code, msg, openid);
                }
                return false;
            }
            log.info("[WechatMp] {} 成功 openid={} detail={}", action, openid, detail);
            return true;
        } catch (Exception e) {
            log.error("[WechatMp] {} 解析响应失败: {}", action, e.getMessage());
            return false;
        }
    }
}
