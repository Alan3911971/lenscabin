package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 加工台备料拍照最小闭环契约（2027-01-02，LC-APP-PROC-FACTORY-1201 收尾）。
 *
 * 门店送厂前拍一张备料照 → 复用 /ai/upload 拿到 /merchant/ai-files/... 相对地址
 * → 随 SENT 写入 lc_spectacle_order.prep_photo_url → 工厂作业台卡片展示缩略图。
 */
class PrepPhotoFlowTest {

    private static Path repoRoot() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            if (Files.isRegularFile(cur.resolve("_ops/sql/change-20270102-04-prep-photo-url.sql"))) return cur;
            cur = cur.getParent();
        }
        fail("找不到仓库根目录");
        return null;
    }

    private static String read(String rel) throws Exception {
        return Files.readString(repoRoot().resolve(rel), StandardCharsets.UTF_8);
    }

    @Test
    void entityAndDdlCarryPrepPhotoUrl() throws Exception {
        String entity = read("mod-common/src/main/java/com/lenscabin/common/entity/SpectacleOrder.java");
        assertTrue(entity.contains("private String prepPhotoUrl;"), "订单实体须有备料照字段");
        String ddl = read("_ops/sql/change-20270102-04-prep-photo-url.sql");
        assertTrue(ddl.contains("ADD COLUMN prep_photo_url VARCHAR(255) NULL"), "DDL 须仅新增一列");
    }

    @Test
    void appSendValidatesAndPersistsPhotoUrl() throws Exception {
        String ctrl = read("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppWriteController.java");
        assertTrue(ctrl.contains("String prepPhotoUrl = str(body.get(\"prepPhotoUrl\"));"), "须读取前端传来的备料照地址");
        assertTrue(ctrl.contains("prepPhotoUrl.startsWith(\"/merchant/ai-files/\")"), "须限制为已放行的上传相对路径");
        assertTrue(ctrl.contains("prepPhotoUrl.contains(\"..\")"), "须拦截路径穿越");
        assertTrue(ctrl.contains("o.setPrepPhotoUrl(prepPhotoUrl);"), "送厂时须写入订单");
        assertTrue(ctrl.contains("changed.add(\"备料实拍照\")"), "须记录字段变更");
    }

    @Test
    void factoryBenchExposesThumbnail() throws Exception {
        String ctrl = read("mod-merchant/src/main/java/com/lenscabin/merchant/controller/FactoryPortalController.java");
        assertTrue(ctrl.contains("m.put(\"prepPhotoUrl\", o.getPrepPhotoUrl());"), "工厂作业台行须下发照片地址");
        String tpl = read("mod-merchant/src/main/resources/templates/merchant/factory/bench.html");
        assertTrue(tpl.contains("th:src=\"${r['prepPhotoUrl']}\""), "卡片须渲染缩略图");
        assertTrue(tpl.contains("门店备料实拍"), "须有店员/工厂可读的图注");
    }

    @Test
    void storeAppProcessPageCapturesPhotoAndSendsWithSent() throws Exception {
        String html = read("_app_v2/_live/processing.html");
        assertTrue(html.contains("var PREP = {};"), "须有本页照片暂存");
        assertTrue(html.contains("onclick=\"prepPhoto("), "待送厂卡片须有拍备料照按钮");
        assertTrue(html.contains("AppApi.aiUploadImage(f)"), "须复用已有 App 图片上传");
        assertTrue(html.contains("body.prepPhotoUrl = prepUrl"), "送厂时须随请求带上照片地址");
        assertTrue(html.contains("advance(id, 'SENT', sel ? sel.value : null, PREP[id] || null)"),
                "ship() 须把暂存照片传给送厂流程");
    }
}
