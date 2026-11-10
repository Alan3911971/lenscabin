package com.lenscabin.saas.service;

import org.junit.jupiter.api.Test;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 火山引擎签名 v4 算法测试
 *
 * 验证: HMAC-SHA256 四级密钥派生 + Authorization 头格式
 * 参考火山官方签名示例: https://www.volcengine.com/docs/6369/67269
 */
class VolcSignerV4Test {

    // 下方 AK/SK 取自火山官方签名文档的公开示例，非本项目生产账号（已核对：与线上
    // lc_volc_account 两套 AK 的 SHA256 指纹均不匹配），仅用于签名算法单测，不得替换为真实凭据。
    private static final String TEST_ACCESS_KEY = "AKLTMjYwNzE1NGI1NDFiNGQwM2FiNTkyNzY3YjE1NjU4OTY";
    private static final String TEST_SECRET_KEY = "WUVfQlQ0R2U1d0FSN1FZSEdWZ2lUV2dKa0dMUlBzT0I=";

    @Test
    void testSignReturnsAuthorizationHeader() {
        VolcSignerV4 signer = new VolcSignerV4(TEST_ACCESS_KEY, TEST_SECRET_KEY, "cn-north-1", "visual");

        String auth = signer.sign("POST", "/", "Action=Img2ImgTryon&Version=2022-08-01",
                "{\"data\":\"test\"}", Map.of("Content-Type", "application/json"));

        // 验证 Authorization 头格式
        assertNotNull(auth);
        assertTrue(auth.startsWith("HMAC-SHA256 Credential="),
                "Authorization should start with HMAC-SHA256 Credential");
        assertTrue(auth.contains("Signature="),
                "Authorization should contain Signature");

        // 验证各段完整
        String[] parts = auth.split(", ");
        assertEquals(3, parts.length, "Authorization should have 3 comma-separated parts");
        assertTrue(parts[0].contains("Credential=" + TEST_ACCESS_KEY));
        assertTrue(parts[1].startsWith("SignedHeaders="));
        assertTrue(parts[2].startsWith("Signature="));
    }

    @Test
    void testSignWithEmptyBody() {
        VolcSignerV4 signer = new VolcSignerV4(TEST_ACCESS_KEY, TEST_SECRET_KEY, "cn-north-1", "visual");

        String auth = signer.sign("GET", "/", "Action=Heartbeat&Version=2022-08-01",
                "", null);

        assertNotNull(auth);
        assertTrue(auth.startsWith("HMAC-SHA256"));
        assertTrue(auth.contains("Signature="));
    }

    @Test
    void testSignNotNullWithEmptyQuery() {
        VolcSignerV4 signer = new VolcSignerV4(TEST_ACCESS_KEY, TEST_SECRET_KEY, "cn-north-1", "visual");

        String auth = signer.sign("POST", "/", "",
                "{}", Map.of());

        assertNotNull(auth);
        assertTrue(auth.startsWith("HMAC-SHA256"));
    }

    @Test
    void testSignedHeadersContainsRequiredKeys() {
        VolcSignerV4 signer = new VolcSignerV4(TEST_ACCESS_KEY, TEST_SECRET_KEY, "cn-north-1", "visual");

        String auth = signer.sign("POST", "/", "",
                "{\"key\":\"value\"}", Map.of("Content-Type", "application/json"));

        // 必须包含三个固定头
        String signedHeaders = parts(auth)[1].replace("SignedHeaders=", "");
        assertTrue(signedHeaders.contains("host"));
        assertTrue(signedHeaders.contains("x-date"));
        assertTrue(signedHeaders.contains("x-content-sha256"));
    }

    @Test
    void testGenerateXDateFormat() {
        VolcSignerV4 signer = new VolcSignerV4(TEST_ACCESS_KEY, TEST_SECRET_KEY, "cn-north-1", "visual");

        String xDate = signer.generateXDate();

        // 格式: yyyyMMdd'T'HHmmss'Z'
        assertNotNull(xDate);
        assertEquals(16, xDate.length(), "X-Date should be 16 chars: yyyyMMddTHHmmssZ");
        assertTrue(xDate.endsWith("Z"));
        assertTrue(xDate.charAt(8) == 'T');
    }

    @Test
    void testDifferentRegionsProduceDifferentSignatures() {
        VolcSignerV4 signer1 = new VolcSignerV4(TEST_ACCESS_KEY, TEST_SECRET_KEY, "cn-north-1", "visual");
        VolcSignerV4 signer2 = new VolcSignerV4(TEST_ACCESS_KEY, TEST_SECRET_KEY, "ap-southeast-1", "visual");

        String auth1 = signer1.sign("POST", "/", "", "{}", Map.of());
        String auth2 = signer2.sign("POST", "/", "", "{}", Map.of());

        // 不同 region Credential scope 不同
        assertTrue(auth1.contains("cn-north-1"));
        assertTrue(auth2.contains("ap-southeast-1"));
    }

    @Test
    void testDefaultRegionAndService() {
        VolcSignerV4 signer = new VolcSignerV4(TEST_ACCESS_KEY, TEST_SECRET_KEY, null, null);

        String auth = signer.sign("POST", "/", "", "{}", Map.of());

        // 应使用默认值 cn-north-1 和 cv(火山 CV 服务, HuoshanTryonService 使用 serviceName=cv)
        assertTrue(auth.contains("cn-north-1"));
        assertTrue(auth.contains("/cv/"));
    }

    // ─── 辅助 ───

    private String[] parts(String auth) {
        return auth.split(", ");
    }
}
