package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.service.MerchantWxMessageService;
import com.lenscabin.merchant.service.MerchantWxMpService;
import com.lenscabin.merchant.support.WxCallbackTaskRunner;
import com.lenscabin.saas.service.WxMpLoginService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * 微信公众号服务器回调
 * <p>
 * GET 验签（首次配置公众号服务器 URL 时），POST 接收消息/事件。
 * 回调地址: https://sj.lenscabin.com/merchant/api/wx/callback?storeId=1
 * </p>
 *
 * <p>2026-11-09 加固：</p>
 * <ol>
 *   <li><b>安全模式</b>（正文只有 {@code <Encrypt>}）显式识别、{@code log.error} 后回 {@code success}，
 *       不再静默解析出空 XML；<b>兼容模式</b>（query 有 {@code encrypt_type=aes} 但正文是明文）
 *       只 {@code log.warn} 一句并照常处理，避免把客服消息链路打穿；</li>
 *   <li>POST 回调在门店配了 {@code mp_token} 时补验签；</li>
 *   <li>原来的 {@code new Thread(...).start()} 换成 {@link WxCallbackTaskRunner} 有界线程池。</li>
 * </ol>
 */
@RestController
@RequestMapping("/merchant/api/wx")
public class MerchantWxCallbackController {
    private static final Logger log = LoggerFactory.getLogger(MerchantWxCallbackController.class);

    private final MerchantWxMpService wxMpService;
    private final MerchantWxMessageService wxMessageService;
    private final WxMpLoginService mpLoginService;
    private final WxCallbackTaskRunner wxCallbackTaskRunner;

    public MerchantWxCallbackController(MerchantWxMpService wxMpService,
                                        MerchantWxMessageService wxMessageService,
                                        WxMpLoginService mpLoginService,
                                        WxCallbackTaskRunner wxCallbackTaskRunner) {
        this.wxMpService = wxMpService;
        this.wxMessageService = wxMessageService;
        this.mpLoginService = mpLoginService;
        this.wxCallbackTaskRunner = wxCallbackTaskRunner;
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
                          @RequestParam(value = "storeId", defaultValue = "1") Long storeId,
                          @RequestParam(value = "encrypt_type", required = false) String encryptType,
                          @RequestParam(value = "msg_signature", required = false) String msgSignature,
                          @RequestParam(value = "signature", required = false) String signature,
                          @RequestParam(value = "timestamp", required = false) String timestamp,
                          @RequestParam(value = "nonce", required = false) String nonce) {
        // query 层面的加密信号：安全模式与兼容模式**都会**带 encrypt_type=aes 与 msg_signature。
        // 但兼容模式的正文仍是明文，所以这个信号只用于「提示」，绝不能单独用来丢弃消息（见下方判定）。
        boolean encryptInQuery = "aes".equalsIgnoreCase(encryptType) || !isBlank(msgSignature);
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

            /*
             * 1) 加密模式识别（2026-11-09 M3 决策；第二轮收窄判据 E1）。
             *
             * 可靠判据只有一条：**正文里有没有 <Encrypt> 节点**。
             *   - 安全模式：正文只有一个 <Encrypt>，MsgType / FromUserName 全解析不到，
             *     静默放行会变成「扫了没反应」，必须显式拒绝并留痕；
             *   - 兼容模式：query 同样带 encrypt_type=aes + msg_signature，但**正文是明文**，
             *     必须照常往下走验签与事件处理。第一版判据只看 query，会把兼容模式的每条明文消息
             *     当加密丢弃，正好打穿客服消息 / 员工绑定这条老链路。
             *
             * 拒绝形态仍按 M3：log.error + return "success"，不回 4xx、不回空串，
             * 否则微信会重试三次并掩盖真因。
             */
            NodeList encryptNodes = root.getElementsByTagName("Encrypt");
            boolean hasEncryptNode = encryptNodes != null && encryptNodes.getLength() > 0;
            if (hasEncryptNode) {
                log.error("微信回调是安全模式（加密正文），无法解析：storeId={}, encrypt_type={}。"
                                + "公众号后台须把消息加解密方式改成「明文模式」"
                                + "（安全模式要先用 mp_aes_key 做 AES 解密，尚未接入）",
                        storeId, encryptType);
                return "success";
            }
            if (encryptInQuery) {
                // 兼容模式：query 有加密信号、正文是明文 → 正常解析，只提示一句，别写成错误
                log.warn("微信回调 query 带加密信号但正文是明文，按兼容模式正常解析：storeId={}, encrypt_type={}, msg_signature={}",
                        storeId, encryptType, isBlank(msgSignature) ? "无" : "有");
            }

            /*
             * 2) POST 回调补验签（2026-11-09，M2 决策）。
             * 仅当该门店真的配了 mp_token 时才强制校验，没配就放行，避免把现有客服消息链路打死。
             */
            if (!wxMpService.verifyPostSignature(signature, timestamp, nonce, storeId)) {
                log.warn("微信回调 POST 验签失败，业务不执行。storeId={}", storeId);
                return "verify failed";
            }

            if (fromUser == null || fromUser.isEmpty()) return "";

            switch (msgType == null ? "" : msgType) {
                case "text" -> {
                    String content = text(root, "Content");
                    wxCallbackTaskRunner.submit("text storeId=" + storeId + " fromUser=" + fromUser, () -> {
                        try {
                            wxMessageService.handleText(storeId, fromUser, content);
                        } catch (Exception e) {
                            log.error("微信文本处理异常", e);
                        }
                    });
                }
                case "event" -> {
                    // 2026-11-09：subscribe/SCAN 里 scene 以 lg 开头的是「公众号验证码登录」的扫码，
                    // 要么新关注自动绑定发码，要么已关注直接发码；其余事件维持只记录的老行为。
                    // 同一个公众号只能配一个回调 URL，所以登录扫码走这里，而不是另开一个回调地址。
                    String eventKey = text(root, "EventKey");
                    log.info("微信事件: event={}, eventKey={}", event, eventKey);
                    if ("subscribe".equalsIgnoreCase(event) || "SCAN".equalsIgnoreCase(event)) {
                        String scene = loginScene(eventKey);
                        if (scene != null) {
                            boolean scanOnly = "SCAN".equalsIgnoreCase(event);
                            wxCallbackTaskRunner.submit(
                                    "scan storeId=" + storeId + " scene=" + scene + " fromUser=" + fromUser,
                                    () -> {
                                        try {
                                            mpLoginService.onScan(storeId, scene, fromUser, null, scanOnly);
                                        } catch (Exception e) {
                                            log.error("公众号登录扫码处理异常", e);
                                        }
                                    });
                        }
                    } else if ("unsubscribe".equalsIgnoreCase(event)) {
                        wxCallbackTaskRunner.submit("unsubscribe storeId=" + storeId + " fromUser=" + fromUser, () -> {
                            try { mpLoginService.onUnsubscribe(storeId, fromUser); }
                            catch (Exception e) { log.error("取关处理异常", e); }
                        });
                    }
                }
                case "image" -> {
                    String picUrl = text(root, "PicUrl");
                    String mediaId = text(root, "MediaId");
                    wxCallbackTaskRunner.submit("image storeId=" + storeId + " fromUser=" + fromUser, () -> {
                        try {
                            wxMessageService.handleText(storeId, fromUser,
                                    "[图片消息] 已收到图片（" + picUrl + "），请发送文字补充订单信息，例如：镜架XX，镜片XX，实收XX元");
                        } catch (Exception e) {
                            log.error("微信图片处理异常", e);
                        }
                    });
                }
                case "voice" -> {
                    String recognition = text(root, "Recognition");
                    wxCallbackTaskRunner.submit("voice storeId=" + storeId + " fromUser=" + fromUser, () -> {
                        try {
                            if (recognition != null && !recognition.trim().isEmpty()) {
                                wxMessageService.handleText(storeId, fromUser, recognition);
                            } else {
                                wxMessageService.handleText(storeId, fromUser, "未能识别语音，请用文字发送订单信息。");
                            }
                        } catch (Exception e) {
                            log.error("微信语音处理异常", e);
                        }
                    });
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

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    /**
     * 登录场景码形如 {@code lg<storeId><12位随机>}（WxMpLoginService 生成），
     * 已关注扫码事件不带 qrscene_ 前缀，新关注带。不是这个格式的 scene 返回 null，
     * 交给别的逻辑处理，避免把员工绑定之类的 scene 误当登录。
     */
    private static String loginScene(String eventKey) {
        if (eventKey == null || eventKey.isBlank()) return null;
        String k = eventKey.trim();
        if (k.startsWith("qrscene_")) k = k.substring("qrscene_".length());
        return k.matches("^lg\\d{1,6}[a-z0-9]{12}$") ? k : null;
    }
}
