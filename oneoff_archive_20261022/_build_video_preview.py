# -*- coding: utf-8 -*-
"""
在原版（生产基线）基础上生成「内容详情播放审核」页面。
只做增量：新增 plVideoBox() 函数 + 在 renderDetail() 两处 bodyEl.innerHTML 前拼接。
不改动任何原有 DOM / 样式 / 函数名。

用法：
  python _build_video_preview.py                      # 生成预览页 _preview_video.html（带自动选中演示任务脚本）
  python _build_video_preview.py --write              # 直接写入正式模板（不加预览专用脚本）
  python _build_video_preview.py --src X --out Y      # 自定义源/目标
"""
import io
import os
import sys

DEFAULT_SRC = "_prod_base_0825.html"
PREVIEW_OUT = "_preview_video.html"
FORMAL_OUT = os.path.join("mod-merchant", "src", "main", "resources",
                          "templates", "merchant", "ai", "pipeline.html")

VIDEO_BOX = r"""
/* 成片预览：内容详情里直接播放审核（增量新增，不改动原有逻辑） */
function plVideoBox(t) {
    if (!t || !t.videoUrl) return '';
    var vs = t.videoStatus || '';
    var h = '<div style="margin-bottom:14px;padding:12px;background:#fff;border:1px solid #fce7f3;border-radius:10px;">';
    h += '<div style="display:flex;align-items:center;gap:8px;margin-bottom:8px;flex-wrap:wrap;">'
       + '<span style="font-size:13px;font-weight:600;color:#09090b;">🎬 成片预览（播放审核）</span>'
       + '<span style="font-size:11px;padding:2px 6px;background:#fce7f3;color:#db2777;border-radius:4px;">' + plEsc(vs) + '</span>'
       + '</div>';
    h += '<video src="' + plEsc(t.videoUrl) + '" controls preload="metadata" playsinline style="width:100%;max-height:320px;background:#000;border-radius:8px;display:block;"></video>';
    h += '<div style="display:flex;gap:10px;align-items:center;margin-top:8px;flex-wrap:wrap;">'
       + '<a href="' + plEsc(t.videoUrl) + '" target="_blank" style="font-size:12px;color:#db2777;">新窗口打开</a>'
       + '<a href="' + plEsc(t.videoUrl) + '" download style="font-size:12px;color:#2563eb;">下载视频</a>'
       + '<span style="font-size:11px;color:#a1a1aa;word-break:break-all;">' + plEsc(t.videoUrl) + '</span>'
       + '</div></div>';
    return h;
}
"""

AUTO = r"""
<script>
/* 预览页专用：自动进入创作流水线并选中演示任务（正式模板不含此段） */
setTimeout(function(){
  try{ var b=document.getElementById('tabbtn-pipeline'); if(b) b.click(); }catch(e){}
  setTimeout(function(){
    try{ if(typeof loadPipeline==='function') loadPipeline(); }catch(e){}
    setTimeout(function(){ try{ plOpenTask('CP55390A42'); }catch(e){} }, 2200);
  }, 1600);
}, 600);
</script>
"""


def build(src_text, with_auto):
    """在源文本上做 3 处增量，返回新文本。每处替换均带唯一性断言。"""
    out = src_text

    anchor = "/* 发布结果展示：审核通过后到底发到哪了、成功没成功 */"
    assert out.count(anchor) == 1, "锚点不唯一：%s" % anchor
    out = out.replace(anchor, VIDEO_BOX + "\n" + anchor)

    old_b = ("        bodyEl.innerHTML = '<p style=\"color:#71717a;\">该步骤还没有产出。"
             "点下方「✨ 生成这一步」让 AI 生成，或先完成上一步。</p>';")
    assert out.count(old_b) == 1, "无产出分支不唯一"
    out = out.replace(old_b, old_b.replace(
        "bodyEl.innerHTML = '<p", "bodyEl.innerHTML = plVideoBox(PL_TASK) + '<p"))

    old_c = "        bodyEl.innerHTML = h;"
    assert out.count(old_c) == 1, "有产出分支不唯一"
    out = out.replace(old_c, "        bodyEl.innerHTML = plVideoBox(PL_TASK) + h;")

    if with_auto:
        assert out.count("</body>") == 1
        out = out.replace("</body>", AUTO + "</body>")
    return out


def main():
    args = sys.argv[1:]
    write_formal = "--write" in args

    src = DEFAULT_SRC
    out_path = FORMAL_OUT if write_formal else PREVIEW_OUT
    if "--src" in args:
        src = args[args.index("--src") + 1]
    if "--out" in args:
        out_path = args[args.index("--out") + 1]

    if write_formal and os.path.exists(out_path):
        import shutil
        import time
        bak = out_path + ".bak-before-video-" + time.strftime("%Y%m%d-%H%M%S")
        shutil.copy2(out_path, bak)
        print("已备份正式模板 -> %s" % bak)

    src_text = io.open(src, encoding="utf-8").read()
    new_text = build(src_text, with_auto=not write_formal)
    io.open(out_path, "w", encoding="utf-8").write(new_text)

    print("输出：%s（%d 行，源 %d 行）" % (out_path, new_text.count("\n") + 1, src_text.count("\n") + 1))
    print("增量点：plVideoBox x1 定义 + renderDetail 内 x2 调用"
          + ("" if write_formal else " + 预览自动脚本"))
    print("校验：plVideoBox 出现 %d 次（应为 3）" % new_text.count("plVideoBox"))


if __name__ == "__main__":
    main()
