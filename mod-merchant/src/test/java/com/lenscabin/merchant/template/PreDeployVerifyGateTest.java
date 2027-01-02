package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 发版门禁 3e 单测棘轮 fail-closed 契约（2027-01-02，LC-GATE-JAVAHOME-FAILCLOSED-0102）。
 *
 * 曾出现 JAVA_HOME 失效导致 mvn 启动即退出 1、日志只有一句环境变量报错，
 * 但门禁只记 WARN 并拿旧 surefire 报告放行的 fail-open 假绿灯。
 * 本契约锁定「自动探测 JDK + 启动环境失败硬否决」两道闸门。
 */
class PreDeployVerifyGateTest {

    private static Path gateScript() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            Path p = cur.resolve("scripts/pre-deploy-verify.sh");
            if (Files.isRegularFile(p)) return p;
            cur = cur.getParent();
        }
        fail("找不到 scripts/pre-deploy-verify.sh");
        return null;
    }

    @Test
    void javaHomeProbeRunsBeforeMvnTest() throws Exception {
        String src = Files.readString(gateScript(), StandardCharsets.UTF_8);
        int probe = src.indexOf("_jh_valid()");
        int export = src.indexOf("export JAVA_HOME=", probe);
        int mvnRun = src.indexOf("\"$MVN_BIN\" -B -fae test");
        assertTrue(probe > 0 && export > probe, "须先定义并探测合法 JDK");
        assertTrue(mvnRun > export && mvnRun > probe,
                "JAVA_HOME 自动探测必须在 mvn -B -fae test 之前执行");
        assertTrue(src.contains("-fae test"), "须保留 -fae 让全模块跑完，避免跳过模块漏报");
    }

    @Test
    void mvnStartupEnvironmentFailureIsHardFail() throws Exception {
        String src = Files.readString(gateScript(), StandardCharsets.UTF_8);
        int branch = src.indexOf("if [ \"$TEST_EXIT\" -ne 0 ]; then");
        assertTrue(branch > 0, "须保留 mvn 退出码判定分支");
        String tail = src.substring(branch, Math.min(src.length(), branch + 1600));
        assertTrue(tail.contains("The JAVA_HOME environment variable is not defined correctly")
                        || tail.contains("Unable to find a valid Java"),
                "须识别 JAVA_HOME 等启动环境错误");
        assertTrue(tail.contains("ng \"3e mvn 启动环境失败"),
                "启动环境失败必须判 FAIL（ng），不得仅记 WARN 拿旧报告放行");
        assertTrue(tail.contains("禁止拿旧 surefire 报告放行"),
                "须明确禁止复用旧报告");
    }

    @Test
    void gateScriptPassesBashSyntaxCheck() throws Exception {
        Path script = gateScript();
        Process p = new ProcessBuilder("bash", "-n", script.toString())
                .redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, p.waitFor(), "门禁脚本语法须合法：" + out);
    }
}
