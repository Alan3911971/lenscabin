package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 店员端 App 拆分生成器 fail-closed 闸门契约（2027-01-02，LC-APP-SPLITSRC-DEBT-1118 / 规矩 297）。
 *
 * split/ 是 2026-11-09 的构建产物，真源已迁到 _app_v2/_live/；误跑生成器会
 * rmtree(OUT) 冲掉 29 个已上线补丁、把 ASSET_V 打回旧戳并注入未跟踪 WIP。
 * 本契约用真实执行验证「误跑即拒绝、且一字节都不改产物」，不只做源码字符串断言。
 */
class SplitAppPagesGuardTest {

    private static Path repoRoot() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            if (Files.isRegularFile(cur.resolve("_tools/split_app_pages.py"))) return cur;
            cur = cur.getParent();
        }
        fail("找不到仓库根目录");
        return null;
    }

    private static String read(Path p) throws Exception {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    @Test
    void guardRunsBeforeAnyDestructiveWrite() throws Exception {
        String src = read(repoRoot().resolve("_tools/split_app_pages.py"));
        int guardDef = src.indexOf("def guard_before_build()");
        int buildDef = src.indexOf("def build()");
        int guardCall = src.indexOf("guard_before_build()", buildDef);
        int rmtree = src.indexOf("shutil.rmtree(OUT)");
        assertTrue(guardDef > 0 && buildDef > guardDef, "闸门函数须定义在 build() 之前");
        assertTrue(guardCall > buildDef && guardCall < rmtree,
                "闸门必须在 rmtree(OUT) 等任何写操作之前执行");
        assertTrue(src.contains("FATAL[BUILD-GUARD]"), "拒绝时须输出可识别的硬闸门标记");
        assertTrue(src.contains("LC_ALLOW_SPLIT_REBUILD=1"), "须保留显式豁免开关");
    }

    @Test
    void guardChecksStampPatchAndUntrackedWip() throws Exception {
        String src = read(repoRoot().resolve("_tools/split_app_pages.py"));
        assertTrue(src.contains("ASSET_V < latest"), "须拦住版本戳倒退");
        assertTrue(src.contains("only_live"), "须拦住 _live 独有手工补丁被冲掉");
        assertTrue(src.contains("ls-files"), "须拦住 split-src 未跟踪 WIP 被 copyfile 注入");
    }

    @Test
    void accidentalRebuildIsBlockedWithoutTouchingSplitOutput() throws Exception {
        Path root = repoRoot();
        Path script = root.resolve("_tools/split_app_pages.py");
        Path output = root.resolve("_app_v2/split/goods.html");
        byte[] before = Files.readAllBytes(output);

        ProcessBuilder pb = new ProcessBuilder("python", script.toString());
        pb.directory(root.toFile());
        pb.redirectErrorStream(true);
        Process p = pb.start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) out.append(line).append('\n');
        }
        int rc = p.waitFor();
        String text = out.toString();

        assertNotEquals(0, rc, "默认执行必须拒绝，不能重建 split/");
        assertTrue(text.contains("FATAL[BUILD-GUARD]"), "拒绝输出须带硬闸门标记：" + text);
        assertTrue(text.contains("ASSET_V="), "拒绝原因须点明版本戳倒退：" + text);
        assertArrayEquals(before, Files.readAllBytes(output),
                "拒绝时不得改动 _app_v2/split 下任何产物（不能先 rmtree 再报错）");
    }
}
