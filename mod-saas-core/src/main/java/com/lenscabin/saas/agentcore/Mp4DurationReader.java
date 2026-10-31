package com.lenscabin.saas.agentcore;

import java.io.File;
import java.io.RandomAccessFile;

/**
 * 读 mp4 时长 —— 纯 Java 解析 `moov/mvhd`，零外部依赖。
 *
 * ── 为什么不用 ffmpeg ────────────────────────────────────────────────
 * 生产内唯一的 ffmpeg 是 Playwright 的定制构建：
 *   `--disable-everything --enable-demuxer=matroska --enable-muxer=webm ...`
 * 它只编入了 webm/matroska 与 mjpeg，**没有 mp4 demuxer**，
 * 对任何 .mp4 都返回 `Invalid data found when processing input`。
 * 为此去装一个完整 ffmpeg 是不必要的：mp4 的时长就写在 `moov/mvhd` 里，
 * 读 8 个字节就能算出来，不需要解码、不需要子进程、不需要新依赖。
 *
 * ── 行为约定（放行闸的对齐口径）─────────────────────────────────────
 * **读不到就返回 -1，绝不抛异常。** 上层据此显式写「时长不可解析」，
 * 而不是拿到一个 0 当成「视频坏了」（规矩 250：缺输入源不许用默认值充数）。
 *
 * 只支持 ISO BMFF / mp4 家族（ftyp + moov + mdat），这也正是
 * `/opt/lenscabin/uploads/ai/videos/` 里实际的格式；webm/ogg 一律返回 -1。
 */
public final class Mp4DurationReader {

    private Mp4DurationReader() {
    }

    /** 一个 box 的数据区（payload 起点到终点），不含头部。 */
    private static final class Box {
        final long dataStart;
        final long end;

        Box(long dataStart, long end) {
            this.dataStart = dataStart;
            this.end = end;
        }
    }

    /**
     * @return 秒；解析不出来返回 -1（文件不存在 / 非 mp4 / 结构损坏 / timescale 为 0）
     */
    public static double readSeconds(File f) {
        if (f == null || !f.isFile() || f.length() < 32) {
            return -1;
        }
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            long total = raf.length();
            Box moov = findBox(raf, 0, total, "moov");
            if (moov == null) {
                return -1;
            }
            Box mvhd = findBox(raf, moov.dataStart, moov.end, "mvhd");
            if (mvhd == null) {
                return -1;
            }
            return decodeMvhd(raf, mvhd);
        } catch (Exception e) {
            return -1;
        }
    }

    /** 便捷重载：路径为空或不合法一律 -1。 */
    public static double readSeconds(String path) {
        if (path == null || path.trim().isEmpty()) {
            return -1;
        }
        return readSeconds(new File(path));
    }

    /**
     * 在 [from, to) 区间内顺序扫描兄弟 box，找第一个 type 匹配的。
     * moov 可能位于 mdat 之前或之后（非 faststart 文件在尾部），所以必须真的按 size 跳。
     */
    private static Box findBox(RandomAccessFile raf, long from, long to, String type) throws Exception {
        long pos = from;
        while (pos + 8 <= to) {
            raf.seek(pos);
            long size = raf.readInt() & 0xFFFFFFFFL;
            byte[] t = new byte[4];
            raf.readFully(t);
            String boxType = new String(t, "ISO-8859-1");

            long header = 8;
            if (size == 1) {
                // 64 位长度：紧跟 type 后 8 字节 largesize
                size = raf.readLong();
                header = 16;
            } else if (size == 0) {
                // 0 表示「一直到文件末尾」
                size = to - pos;
            }
            if (size < header || pos + size > to) {
                // 长度非法或越界：结构损坏，放弃（不要在这里尝试猜测修复）
                return null;
            }
            if (boxType.equals(type)) {
                return new Box(pos + header, pos + size);
            }
            pos += size;
        }
        return null;
    }

    private static double decodeMvhd(RandomAccessFile raf, Box mvhd) throws Exception {
        raf.seek(mvhd.dataStart);
        int version = raf.readUnsignedByte();
        raf.skipBytes(3); // flags，恒 0

        long timescale;
        long duration;
        if (version == 1) {
            raf.skipBytes(16);                 // creation(8) + modification(8)
            timescale = raf.readInt() & 0xFFFFFFFFL;
            duration = raf.readLong();         // 真 64 位
        } else {
            raf.skipBytes(8);                  // creation(4) + modification(4)
            timescale = raf.readInt() & 0xFFFFFFFFL;
            duration = raf.readInt() & 0xFFFFFFFFL;
        }
        if (timescale <= 0 || duration <= 0) {
            return -1;
        }
        // 少数写入器会填 0xFFFFFFFF 表示「时长未知」
        if (version == 0 && duration == 0xFFFFFFFFL) {
            return -1;
        }
        return (double) duration / (double) timescale;
    }
}
