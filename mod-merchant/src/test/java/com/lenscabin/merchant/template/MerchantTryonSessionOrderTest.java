package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 试戴会话列表「照片 + 会员姓名/手机号 + 开单」契约（LC-MCH-TRYON-ORDER-1230）。
 *
 * <p>锁定试戴会话到线下开单的链路不断：开单按钮必须带 tryonRecordId 进入
 * {@code /merchant/guide-orders}，复用既有预填与订单归因；会员显示名走 MemberNames
 * 四级降级，手机号单列展示。
 */
class MerchantTryonSessionOrderTest {

    private static String read(String rel) {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            Path p = cur.resolve(rel);
            if (Files.isRegularFile(p)) {
                try {
                    return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new RuntimeException("读取失败：" + rel, e);
                }
            }
            cur = cur.getParent();
        }
        throw new RuntimeException("找不到仓库文件：" + rel);
    }

    @Test
    void list_hasPhotoMemberNamePhoneAndOrderAction() {
        String html = read("mod-merchant/src/main/resources/templates/merchant/tryon-sessions.html");
        assertTrue(html.contains("<th>ID</th><th>照片</th><th>会话类型</th><th>会员</th>"),
                "数据列表缺少照片列");
        assertTrue(html.contains("class=\"ts-photo\""), "缺少照片图标容器");
        assertTrue(html.contains("class=\"ts-photo-img\""), "缺少试戴照片缩略图");
        assertTrue(html.contains("class=\"ts-member-name\" th:text=\"${memberNameMap[r.customerId]}\""),
                "会员姓名必须走 MemberNames 四级降级映射");
        assertTrue(html.contains("class=\"ts-member-phone") && html.contains("${memberPhoneMap[r.customerId]}"),
                "数据列表必须展示会员手机号");
        assertTrue(html.contains("colspan=\"9\""), "空态 colspan 必须随新增照片列同步为 9");
    }

    @Test
    void list_and_detail_orderLinksCarryTryonRecordId() {
        String html = read("mod-merchant/src/main/resources/templates/merchant/tryon-sessions.html");
        assertTrue(html.contains("th:href=\"@{/merchant/guide-orders(tryonRecordId=${r.id})}\""),
                "列表开单按钮必须带 tryonRecordId 进入线下开单页");
        assertTrue(html.contains("th:data-orderurl=\"@{/merchant/guide-orders(tryonRecordId=${r.id})}\""),
                "详情按钮必须携带开单链接");
        assertTrue(html.contains("id=\"tsOrderBtn\""), "详情面板缺少基于此会话开单按钮");
        assertTrue(html.contains("orderBtn.setAttribute('href',d.orderurl||'#')"),
                "openDetail 未回填详情开单链接");
        assertTrue(html.contains("function openDetailFromPhoto"), "照片点击未接入详情面板");
    }

    @Test
    void detail_showsMemberNameAndPhone() {
        String html = read("mod-merchant/src/main/resources/templates/merchant/tryon-sessions.html");
        assertTrue(html.contains("id=\"tsKvMember\"") && html.contains("id=\"tsKvPhone\""),
                "详情面板缺少会员姓名与手机号字段");
        assertTrue(html.contains("setText('tsKvMember',d.membername)")
                && html.contains("setText('tsKvPhone',d.memberphone)"),
                "openDetail 未填充会员姓名与手机号");
        assertTrue(html.contains("th:data-membername=\"${memberNameMap[r.customerId]}\"")
                && html.contains("th:data-memberphone=\"${memberPhoneMap[r.customerId]}\""),
                "详情按钮缺少会员 data 属性");
    }

    @Test
    void controller_suppliesMemberNameAndPhoneMaps() {
        String java = read("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantTryonSessionController.java");
        assertTrue(java.contains("import com.lenscabin.common.util.MemberNames;"), "未引入统一会员显示名工具");
        assertTrue(java.contains("memberNameMap.put(cid, MemberNames.of(m))"), "显示名未走 MemberNames 降级");
        assertTrue(java.contains("memberPhoneMap.put(cid"), "缺少手机号映射");
        assertTrue(java.contains("model.addAttribute(\"memberNameMap\", memberNameMap)")
                && java.contains("model.addAttribute(\"memberPhoneMap\", memberPhoneMap)"),
                "Controller 未把会员映射交给模板");
    }
}
