package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 试镜舱店员端 App「会员配镜参数自动带出 + 修改后自动保存」契约（2027-01-02，规矩 304）。
 *
 * 开单页从会员选人后自动带出最近一次配镜参数（会员档案 lc_prescription 优先，
 * 回退历史订单验光列）；店员修改 8 个验光字段后防抖自动保存到会员档案，
 * 下次再开单带出修改后的值，不再只写进本单。
 */
class StoreAppCustomerPrescriptionTest {

    private static Path repoRoot() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            if (Files.isRegularFile(cur.resolve("_app_v2/_live/home.html"))) return cur;
            cur = cur.getParent();
        }
        fail("找不到仓库根目录");
        return null;
    }

    private static String read(String rel) throws Exception {
        return Files.readString(repoRoot().resolve(rel), StandardCharsets.UTF_8);
    }

    @Test
    void orderPageAutoLoadsAndDebounceSavesPrescription() throws Exception {
        String js = read("_app_v2/_live_js/page-order.js");
        assertTrue(js.contains("AppApi.saveCustomerPrescription(mid, body)"),
                "修改配镜参数后须调会员配镜参数自动保存接口");
        assertTrue(js.contains("setTimeout(saveRxNow, 700)"),
                "自动保存须防抖，避免每敲一个字符就写库");
        assertTrue(js.contains("S.rx[a] = t.value; scheduleRxSave();"),
                "8 个验光字段输入时须触发自动保存");
        assertTrue(js.contains("saveRxNow();                              // 提交前把待防抖的配镜参数改动立即落会员档案"),
                "提交订单前须把待防抖的改动立即落库");
        assertTrue(js.contains("RX_KEYS.forEach(function (k) { S.rx[k] = ''; });"),
                "换人须先清空上一次的验光值，避免串人");
        assertTrue(js.contains("S._rxSaved = rxSnapshot();"),
                "带出后须记录基线快照，避免无谓保存");
        assertTrue(js.contains("已带出最近一次 · 改了会自动保存")
                && js.contains("已自动保存 · 下次开单自动带出"),
                "须给店员明确的自动保存状态提示");
    }

    @Test
    void bothAppApiShellsExposeSaveCustomerPrescription() throws Exception {
        for (String f : new String[]{"_app_v2/_live_js/app-core.js", "_app_v2/_live_js/app.js"}) {
            String s = read(f);
            assertTrue(s.contains("saveCustomerPrescription: function (id, data)"), f + " 须暴露保存方法");
            assertTrue(s.contains("'/merchant/api/app/customers/' + id + '/prescription'"),
                    f + " 须指向会员配镜参数保存接口");
            assertTrue(s.contains("{ method: 'POST', body: data || {} }"), f + " 须用 POST");
        }
    }

    @Test
    void homeLoadsBumpedOrderScriptAndApi() throws Exception {
        String home = read("_app_v2/_live/home.html");
        assertTrue(home.contains("app-core.js?v=20270102rxautosave"), "API 脚本戳须推进，避免浏览器缓存旧接口");
        assertTrue(home.contains("page-order.js?v=20270102rxautosave"), "开单脚本戳须推进");
    }

    @Test
    void backendReadsProfileFirstAndExposesAutoSaveEndpoint() throws Exception {
        String readCtl = read("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppReadController.java");
        assertTrue(readCtl.contains("prescriptionRepo.findByMemberIdOrderByCreatedAtDesc(m.getId())"),
                "会员详情须优先读 lc_prescription 配镜参数档案");
        assertTrue(readCtl.contains("rx.put(\"source\", \"PROFILE\")"), "须标明处方来自会员档案");
        assertTrue(readCtl.contains("rx.put(\"rightSph\", p.getSphRight())")
                && readCtl.contains("rx.put(\"leftPd\", p.getPdLeft())"),
                "档案 8 列须映射为前端同一套验光键名");

        String writeCtl = read("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppWriteController.java");
        assertTrue(writeCtl.contains("@PostMapping(\"/customers/{id}/prescription\")"), "须有自动保存接口");
        assertTrue(writeCtl.contains("public Map<String, Object> saveCustomerPrescription("), "须有自动保存方法");
        assertTrue(writeCtl.contains("该会员不属于本店"), "须做门店隔离");
        assertTrue(writeCtl.contains("new com.lenscabin.common.entity.Prescription()"), "无档案时须新建档案记录");
        assertTrue(writeCtl.contains("r.put(\"saved\", false)"), "全空参数不得落空档案");
    }
}
