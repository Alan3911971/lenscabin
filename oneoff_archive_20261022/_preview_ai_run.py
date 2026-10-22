# -*- coding: utf-8 -*-
"""
生成「立即执行一次」静态预览页（规矩 2：改完 UI 先给静态预览，确认后再动正式模板/部署）。
基座 = 本地正式模板 ai/automation.html（此时已含新的注入层），
只做两件事：① 把 th:replace 的 head 换成普通 head；② 在注入层之前塞 showToast 桩 + fetch mock。
★ 预览页不连生产、不写任何库表，点「立即执行」返回的是模拟回执。
"""
import re

SRC = 'mod-merchant/src/main/resources/templates/merchant/ai/automation.html'
OUT = '_preview_ai_run.html'

src = open(SRC, encoding='utf-8').read()

src = re.sub(r'<head th:replace="[^"]*">(\s*<title>.*?</title>\s*)</head>',
             lambda m: '<head><meta charset="utf-8">' + m.group(1) + '</head>',
             src, flags=re.S)

STUB = """
<script>
/* ---- 预览桩：仅本预览页生效，不进生产 ---- */
window.showToast = function (m) {
  var d = document.createElement('div');
  d.style.cssText = 'position:fixed;top:20px;left:50%;transform:translateX(-50%);background:#18181b;color:#fff;'
    + 'padding:10px 18px;border-radius:8px;font-size:13px;z-index:9999;white-space:pre-line;max-width:80vw;line-height:1.6';
  d.textContent = m; document.body.appendChild(d); setTimeout(function () { d.remove(); }, 5000);
};
(function () {
  var orig = window.fetch;
  window.fetch = function (u) {
    u = String(u);
    if (u.indexOf('/merchant/api/ai/automation/run') >= 0) {
      return new Promise(function (res) {
        setTimeout(function () {
          res({ json: function () {
            return Promise.resolve({
              success: true,
              message: '已真实生成选题（流水线号 CP8F3A21BC，耗时 18s），去「内容生产流水线」页继续审核',
              preview: '1. 近视镜怎么选？验光师教你 3 步避坑｜2. 防蓝光镜片是不是智商税｜3. 儿童近视防控镜片选购指南'
            });
          } });
        }, 1200);
      });
    }
    if (u.indexOf('/merchant/api/ai/automation') >= 0) {
      return Promise.resolve({ json: function () {
        return Promise.resolve({
          success: true, generatedAt: '2026-10-11 19:20',
          tasks: [
            { id: 12, name: '每日眼镜种草内容生成', type: '定时生成', freq: '每天 09:00',
              keywords: '近视镜 / 防蓝光', contentType: '图文', status: 'RUNNING', lastRun: '—' },
            { id: 13, name: '周末促销活动自动发布', type: '自动发布', freq: '每周一 10:00',
              keywords: '太阳镜 / 偏光', contentType: '视频', status: 'PAUSED', lastRun: '2026-10-10 10:02' }
          ],
          history: [
            { time: '2026-10-11 19:05', task: '[立即执行] 每日眼镜种草内容生成', ok: true, count: '耗时 18s', result: '' }
          ]
        });
      } });
    }
    return orig.apply(window, arguments);
  };
})();
</script>
"""

i = src.find('AI_CENTER_TOGGLE_START')
assert i > 0, '未找到 AI_CENTER_TOGGLE_START 哨兵'
# ★ 哨兵本身写在一个 HTML 注释里（`<!--\n AI_CENTER_TOGGLE_START -->`），
#   直接插在 START 字符串之前 = 插进注释内部 → 整段桩不执行（本轮实踩）。
#   必须向前找到注释起点 `<!--`，插到它前面。
j = src.rfind('<!--', 0, i)
assert j > 0, '未找到哨兵注释起点'
src = src[:j] + STUB + src[j:]

open(OUT, 'w', encoding='utf-8').write(src)
print('written', OUT, len(src))
print('aiTaskRun in page:', 'aiTaskRun' in src)
