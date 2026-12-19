package com.lenscabin.saas.agentcore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * mp4 时长解析器测试。
 *
 * 为什么值得为「读 8 个字节」写 9 个用例：这个解析器决定放行台视频线的 grade。
 * 它一旦悄悄返回 0，61 条视频会全部被判「未成功生成」——假警报会把真问题淹掉（坑 #144）。
 * 所以**降级路径必须和正常路径一样被测到**：读不到必须是 -1，不能是 0、不能抛异常。
 *
 * 跑法：mvn -o -pl mod-saas-core -am test -Dtest=Mp4DurationReaderTest
 */
class Mp4DurationReaderTest {

    @TempDir
    Path tmp;

    // ── 构造最小合法 mp4 结构 ──────────────────────────────────────────
    private static byte[] u32(long v) {
        return new byte[]{(byte) (v >>> 24), (byte) (v >>> 16), (byte) (v >>> 8), (byte) v};
    }

    private static byte[] u64(long v) {
        byte[] b = new byte[8];
        for (int i = 7; i >= 0; i--) {
            b[i] = (byte) v;
            v >>>= 8;
        }
        return b;
    }

    private static byte[] box(String type, byte[]... parts) {
        int len = 8;
        for (byte[] p : parts) {
            len += p.length;
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try {
            o.write(u32(len));
            o.write(type.getBytes("ISO-8859-1"));
            for (byte[] p : parts) {
                o.write(p);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return o.toByteArray();
    }

    /** version 0 的 mvhd：1+3 flags + creation(4) + modification(4) + timescale(4) + duration(4) */
    private static byte[] mvhdV0(long timescale, long duration) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try {
            o.write(new byte[]{0, 0, 0, 0});          // version=0 + 3 字节 flags
            o.write(u32(0));                          // creation
            o.write(u32(0));                          // modification
            o.write(u32(timescale));
            o.write(u32(duration));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return box("mvhd", o.toByteArray());
    }

    /** version 1 的 mvhd：creation/modification 各 8 字节，duration 也是 8 字节 */
    private static byte[] mvhdV1(long timescale, long duration) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try {
            o.write(new byte[]{1, 0, 0, 0});
            o.write(u64(0));
            o.write(u64(0));
            o.write(u32(timescale));
            o.write(u64(duration));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return box("mvhd", o.toByteArray());
    }

    private static byte[] ftyp() {
        return box("ftyp", "isom".getBytes(), u32(512), "isom".getBytes(), "mp41".getBytes());
    }

    private static byte[] mdat(int n) {
        return box("mdat", new byte[n]);
    }

    private File write(String name, byte[] content) throws IOException {
        Path p = tmp.resolve(name);
        Files.write(p, content);
        return p.toFile();
    }

    // ── 正常路径 ─────────────────────────────────────────────────────
    @Test
    @DisplayName("v0：timescale=600 duration=3000 应为 5.0 秒")
    void readsV0() throws IOException {
        byte[] f = concat(ftyp(), box("moov", mvhdV0(600, 3000)), mdat(64));
        assertEquals(5.0, Mp4DurationReader.readSeconds(write("a.mp4", f)), 1e-6);
    }

    @Test
    @DisplayName("v1：timescale=1000 duration=12500 应为 12.5 秒")
    void readsV1() throws IOException {
        byte[] f = concat(ftyp(), box("moov", mvhdV1(1000, 12500)), mdat(64));
        assertEquals(12.5, Mp4DurationReader.readSeconds(write("b.mp4", f)), 1e-6);
    }

    @Test
    @DisplayName("非 faststart：moov 在 mdat 之后仍能读到（必须按 size 真跳，不能假设顺序）")
    void readsMoovAfterMdat() throws IOException {
        byte[] f = concat(ftyp(), mdat(2048), box("moov", mvhdV0(1000, 21000)));
        assertEquals(21.0, Mp4DurationReader.readSeconds(write("c.mp4", f)), 1e-6);
    }

    @Test
    @DisplayName("moov 里 mvhd 前有别的 box（如 trak 之外的 free）也能跳过找到")
    void skipsSiblingBoxes() throws IOException {
        byte[] f = concat(ftyp(), box("moov", box("free", new byte[16]), mvhdV0(900, 4500)), mdat(32));
        assertEquals(5.0, Mp4DurationReader.readSeconds(write("d.mp4", f)), 1e-6);
    }

    // ── 降级路径：一律 -1，不许 0、不许抛 ──────────────────────────────
    @Test
    @DisplayName("没有 moov → -1（截断的下载文件就是这种形态，不能当成 0 秒）")
    void noMoov() throws IOException {
        byte[] f = concat(ftyp(), mdat(512));
        assertEquals(-1, Mp4DurationReader.readSeconds(write("e.mp4", f)), 1e-6);
    }

    @Test
    @DisplayName("timescale=0 → -1（除零保护）")
    void zeroTimescale() throws IOException {
        byte[] f = concat(ftyp(), box("moov", mvhdV0(0, 3000)), mdat(32));
        assertEquals(-1, Mp4DurationReader.readSeconds(write("f.mp4", f)), 1e-6);
    }

    @Test
    @DisplayName("duration 填 0xFFFFFFFF（写入器表示「未知」）→ -1，不能算成 4294967 秒")
    void unknownDurationSentinel() throws IOException {
        byte[] f = concat(ftyp(), box("moov", mvhdV0(1000, 0xFFFFFFFFL)), mdat(32));
        assertEquals(-1, Mp4DurationReader.readSeconds(write("g.mp4", f)), 1e-6);
    }

    @Test
    @DisplayName("box 长度声明越界（损坏文件）→ -1，不许死循环")
    void corruptedSize() throws IOException {
        byte[] bad = concat(u32(9_999_999), "moov".getBytes(), new byte[8]);
        assertEquals(-1, Mp4DurationReader.readSeconds(write("h.mp4", bad)), 1e-6);
    }

    @Test
    @DisplayName("非 mp4 内容（webm 魔数 / 纯文本）→ -1")
    void notMp4() throws IOException {
        byte[] webm = concat(new byte[]{0x1A, 0x45, (byte) 0xDF, (byte) 0xA3}, new byte[64]);
        assertEquals(-1, Mp4DurationReader.readSeconds(write("i.webm", webm)), 1e-6);
        assertEquals(-1, Mp4DurationReader.readSeconds(write("j.txt",
                "这不是视频，只是一段很长的文本，长度超过三十二字节以便绕过长度快速返回。".getBytes("UTF-8"))), 1e-6);
    }

    @Test
    @DisplayName("文件不存在 / null / 空串 → -1（上层要能直接拿来判「不可解析」）")
    void missingFile() {
        assertEquals(-1, Mp4DurationReader.readSeconds(new File(tmp.toFile(), "nope.mp4")), 1e-6);
        assertEquals(-1, Mp4DurationReader.readSeconds((File) null), 1e-6);
        assertEquals(-1, Mp4DurationReader.readSeconds((String) null), 1e-6);
        assertEquals(-1, Mp4DurationReader.readSeconds("   "), 1e-6);
    }

    @Test
    @DisplayName("返回值域：解析成功必须 > 0，否则上层「>0 才算有值」的判断会误判")
    void positiveOnSuccess() throws IOException {
        byte[] f = concat(ftyp(), box("moov", mvhdV0(30, 30)), mdat(16));
        double sec = Mp4DurationReader.readSeconds(write("k.mp4", f));
        assertTrue(sec > 0, "1 秒的视频必须返回正数，实际 " + sec);
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try {
            for (byte[] p : parts) {
                o.write(p);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return o.toByteArray();
    }
}
