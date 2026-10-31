#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
视频检测探针：真实打开 mp4，测时长 / 分辨率 / 有无烧录字幕 / 有无音轨。

为什么不许用 stdout 的原始 OCR 文本判「有没有字幕」
------------------------------------------------------------------
tesseract 在复杂背景（商品画面、人脸、门店背景）上会自信地把噪点认成字，
直接读 stdout 会吐出 `加if\\swNy\\*i*X"ee.a、AWTR1` 这种乱码，
字符数还不少（实测单次 52~98 字符）。**按字符数判「有字幕」必然 100% 误报**。

判据必须是 TSV 的 conf 列：真字幕 OCR 置信度通常 >= 75，背景噪点 < 60。
本脚本用 conf>=60 过滤后再要求「整帧累计可信字数 >= 阈值」才算有字幕。

用法
----
    python3 video_subtitle_probe.py <mp4路径> [<mp4路径>...]
    # 输出 JSON 数组，每个元素：
    # {"path","ok","durationSec","width","height","hasAudio","subtitle":true/false,
    #  "words":["词1","词2"],"reason":"出错原因（仅 ok=false 或非 null 时）"}

exit code 恒为 0：单个文件解析失败不影响整体，失败项在各自的 reason 里。
这是给 Java 进程调用的，不能靠 exit code 表达业务结果。
"""
import json
import os
import subprocess
import sys
import tempfile
import csv
import io

# ── 可调参数（改动这些值必须同步改 Java 侧文案）─────────────────────────────
SAMPLES = 8            # 均匀抽多少帧
BAND_TOP = 0.55        # 只取画面高度的 55%~100%（中文字幕几乎都在这条带里）
SCALE = 2.0            # 抽帧后放大倍数，提升小字识别率
CONF_MIN = 60.0        # tesseract 单字置信度下限
WORD_MIN = 6           # 一帧里至少几个**含汉字的有效字符**才算「这帧有字」
HIT_FRAMES_MIN = 3     # 至少几帧有字才算「视频有字幕」（成句字幕会跨多帧持续出现）
LANG = "chi_sim"
PSM = "6"              # 假设是一块统一文本块，适合字幕条
TESS_TIMEOUT = 25      # 单帧 OCR 超时秒数

# ── OCR 噪声过滤 ─────────────────────────────────────────────────────────────
# 实测：把背景当字识别时，tesseract 会吐出 '人' '、' '，' '和' '一' '-' 这类
# **标点 + 孤立单字**，字符数还不小。若只按字数做阈值，会把噪声判成字幕。
# 所以：先剥掉所有标点/符号，只留中日韩汉字与字母数字；再要求有效字符达标。
_NOISE_CHARS = set("，。、！？；：""''（）《》〈〉【】[]{}()~!@#$%^&*"
                   "_+-=/\\|<>\"'`.,;:?-—…·　 　")
import unicodedata


def _effective(text):
    """返回去掉标点后仍然有意义的内容。空字符串代表这一「词」其实是噪声。"""
    kept = []
    for ch in text:
        if ch in _NOISE_CHARS:
            continue
        cat = unicodedata.category(ch)
        # Lo=汉字  Nd=数字  Lu/Ll=英文字母
        if cat in ("Lo", "Nd", "Lu", "Ll"):
            kept.append(ch)
    return "".join(kept)


def has_cjk(s):
    return any("一" <= c <= "鿿" for c in s)


def _has_audio_track(path):
    """有没有音轨。没有 ffmpeg 二进制时用另一种办法：靠 OpenCV 的 -- 不行，
    所以这里扫 mp4 的 box 找 'soun' handler —— 纯读字节，零依赖。"""
    try:
        with open(path, "rb") as f:
            head = f.read(8)
            if len(head) < 8:
                return None
            # 只需确认文件里存在 soun handler type（mp4 里每个 trak 的 hdlr）
            # 全文件搜 'soun' 不严谨但足够：它是 4 字节常量且极少出现在 mdat 外
            rest = f.read()
            return b"soun" in (head + rest)
    except Exception:
        return None


def _ocr_sound_words(png_path):
    """跑 tesseract TSV，返回置信度达标且在 band 区域内的词列表。"""
    try:
        r = subprocess.run(
            ["tesseract", png_path, "stdout", "-l", LANG, "--psm", PSM, "tsv"],
            capture_output=True, timeout=TESS_TIMEOUT)
    except subprocess.TimeoutExpired:
        return None, "OCR 超时"
    except FileNotFoundError:
        return None, "tesseract 未安装"
    if r.returncode != 0:
        return None, "tesseract 返回 %d" % r.returncode

    text = r.stdout.decode("utf-8", "ignore")
    words = []
    try:
        rows = list(csv.DictReader(io.StringIO(text), delimiter="\t",
                                   quoting=csv.QUOTE_NONE))
    except Exception:
        return None, "TSV 解析失败"
    for row in rows:
        try:
            conf = float(row.get("conf"))
        except (TypeError, ValueError):
            continue
        w = (row.get("text") or "").strip()
        # tesseract 在空白格上会输出 conf=-1 且 text 为空，必须双过滤
        if conf >= CONF_MIN and len(w) >= 1:
            words.append(w)
    return words, None


def probe(path):
    out = {"path": path, "ok": False, "durationSec": 0.0, "width": 0,
           "height": 0, "hasAudio": None, "subtitle": None,
           "words": [], "reason": None}

    if not os.path.isfile(path):
        out["reason"] = "文件不存在"
        return out

    try:
        import cv2
        import numpy as np
    except ImportError as e:
        out["reason"] = "cv2 不可用: %s" % e
        return out

    cap = cv2.VideoCapture(path)
    if not cap.isOpened():
        out["reason"] = "无法解码（文件损坏或编码不受支持）"
        return out
    try:
        total = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))
        fps = cap.get(cv2.CAP_PROP_FPS)
        w = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
        h = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
        out["width"], out["height"] = w, h
        out["durationSec"] = round(total / fps, 2) if fps and fps > 0 else 0.0
        if total <= 0:
            out["reason"] = "无有效帧"
            return out

        y0 = int(h * BAND_TOP)
        hit_frames = 0
        all_words = []
        err = None
        tmp = None
        try:
            fd, tmp = tempfile.mkstemp(suffix=".png")
            os.close(fd)
            for i in range(SAMPLES):
                pos = int(total * (i + 0.5) / SAMPLES)
                cap.set(cv2.CAP_PROP_POS_FRAMES, pos)
                ok, frame = cap.read()
                if not ok or frame is None:
                    continue
                band = frame[y0:, :]
                gray = cv2.cvtColor(band, cv2.COLOR_BGR2GRAY)
                gray = cv2.resize(gray, None, fx=SCALE, fy=SCALE,
                                  interpolation=cv2.INTER_CUBIC)
                _, bw = cv2.threshold(
                    gray, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)
                cv2.imwrite(tmp, bw)
                words, e = _ocr_sound_words(tmp)
                if words is None:
                    err = e
                    break
                # 剥掉标点、只留含汉字的片段 —— 否则 '人''、''，' 这种
                # 背景噪声会被当成字幕（实测踩到：6 个视频里 2 个因此误判）
                cjk = [x for x in (_effective(w) for w in words)
                       if x and has_cjk(x)]
                chars = sum(len(x) for x in cjk)
                if chars >= WORD_MIN:
                    hit_frames += 1
                    if len(all_words) < 12:
                        all_words.extend(cjk[:4])
            else:
                if err is None:
                    out["ok"] = True
        finally:
            if tmp and os.path.exists(tmp):
                try:
                    os.remove(tmp)
                except OSError:
                    pass

        if err:
            out["reason"] = err
            return out

        out["hasAudio"] = _has_audio_track(path)
        out["words"] = all_words[:12]
        out["subtitle"] = hit_frames >= HIT_FRAMES_MIN
        if not out["subtitle"]:
            out["reason"] = ("%d 帧采样中仅 %d 帧检出可信文字（阈值 %d 帧）"
                             % (SAMPLES, hit_frames, HIT_FRAMES_MIN))
    finally:
        cap.release()
    return out


def main():
    paths = sys.argv[1:]
    if not paths:
        print("usage: video_subtitle_probe.py <file.mp4> [...]", file=sys.stderr)
        print("[]")
        return
    result = [probe(p) for p in paths]
    print(json.dumps(result, ensure_ascii=False))


if __name__ == "__main__":
    main()
