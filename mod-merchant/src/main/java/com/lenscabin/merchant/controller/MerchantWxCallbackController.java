package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.service.MerchantWxMessageService;
import com.lenscabin.merchant.service.MerchantWxMpService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * 微信公众号服务器回调
 * <p>
 * GET 验签（首次配置公众号服务器 URL 时），POST 接收消息/事件。
 * 回调地址: https://sj.lenscabin.com/merchant/api/wx/callback?storeId=1
 * </p>
 */
@RestController
@RequestMapping("/merchant/api/wx")
public class MerchantWxCallbackController {
    private static final Logger log = LoggerFactory.getLogger(MerchantWxCallbackController.class);

    private final MerchantWxMpService wxMpService;
    private final MerchantWxMessageService wxMessageService;

    public MerchantWxCallbackController(MerchantWxMpService wxMpService,
                                        MerchantWxMessageService wxMessageService) {
        this.wxMpService = wxMpService;
        this.wxMessageService = wxMessageService;
    }

    /** GET 验签：公众号后台配置服务器地址时微信会带 signature 来验证 */
    @GetMapping("/callback")
    public String verify(@RequestParam("signature") String signature,
                         @RequestParam("timestamp") String timestamp,
                         @RequestParam("nonce") String nonce,
                         @RequestParam("echostr") String echostr,
                         @RequestParam(value = "storeId", defaultValue = "1") Long storeId) {
        if (wxMpService.checkSignature(signature, timestamp, nonce, storeId)) {
            return echostr;
        }
        return "verify failed";
    }

    /** POST 接收消息/事件 */
    @PostMapping("/callback")
    public String receive(@RequestBody String xml,
                          @RequestParam(value = "storeId", defaultValue = "1") Long storeId) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            Document doc = factory.newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            Element root = doc.getDocumentElement();
            String msgType = text(root, "MsgType");
            String fromUser = text(root, "FromUserName");
            String event = text(root, "Event");

            log.info("微信回调: storeId={}, fromUser={}, msgType={}, event={}", storeId, fromUser, msgType, event);

            if (fromUser == null || fromUser.isEmpty()) return "";

            switch (msgType == null ? "" : msgType) {
                case "text" -> {
                    String content = text(root, "Content");
                    new Thread(() -> {
                        try {
                            wxMessageService.handleText(storeId, fromUser, content);
                        } catch (Exception e) {
                            log.error("微信文本处理异常", e);
                        }
                    }).start();
                }
                case "event" -> {
                    // subscribe(关注)/SCAN(扫码带参) 事件：通过「绑定 手机号」绑定，事件仅记录
                    log.info("微信事件: event={}, eventKey={}", event, text(root, "EventKey"));
                }
                case "image" -> {
                    String picUrl = text(root, "PicUrl");
                    String mediaId = text(root, "MediaId");
                    new Thread(() -> {
                        try {
                            wxMessageService.handleText(storeId, fromUser,
                                    "[图片消息] 已收到图片（" + picUrl + "），请发送文字补充订单信息，例如：镜架XX，镜片XX，实收XX元");
                        } catch (Exception e) {
                            log.error("微信图片处理异常", e);
                        }
                    }).start();
                }
                case "voice" -> {
                    String recognition = text(root, "Recognition");
                    new Thread(() -> {
                        try {
                            if (recognition != null && !recognition.trim().isEmpty()) {
                                wxMessageService.handleText(storeId, fromUser, recognition);
                            } else {
                                wxMessageService.handleText(storeId, fromUser, "未能识别语音，请用文字发送订单信息。");
                            }
                        } catch (Exception e) {
                            log.error("微信语音处理异常", e);
                        }
                    }).start();
                }
                default -> log.info("忽略消息类型: {}", msgType);
            }
        } catch (Exception e) {
            log.error("微信回调解析异常", e);
        }
        return "";
    }

    private String text(Element root, String tag) {
        Element el = (Element) root.getElementsByTagName(tag).item(0);
        return el == null ? null : el.getTextContent();
    }
}
