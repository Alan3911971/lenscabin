# -*- coding: utf-8 -*-
"""在真实视口（默认 1416x908 = 1440 窗口减边框）里量元素盒模型 / 计算样式。

为什么不用截图目测：2026-12-12 发现「截图尺寸 ≠ 视口尺寸」会让判断全错
（--dump-dom 不带 --window-size 时视口是 756px，窄屏布局被当成宽屏看）。

用法：
  python _tools/measure_page_1212.py <html> ".admin-main" ".workbench-container" ".card"
  python _tools/measure_page_1212.py <html> --js "return {...}"     # 自定义取值
输出：每行 JSON（元素 → rect + 关键计算样式）
"""
import json, re, subprocess, sys, tempfile, pathlib

EDGE = r"C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe"
ROOT = pathlib.Path(__file__).resolve().parent.parent


def measure(html_path, sels=(), js_expr=None, width=1440, height=1000):
    src = pathlib.Path(html_path).resolve()
    t = src.read_text(encoding="utf-8", errors="ignore")
    if js_expr:
        body_js = "window.__OUT=(function(){%s})();" % js_expr
    else:
        body_js = """
        var out=[];
        %s.forEach(function(s){
          var list=document.querySelectorAll(s);
          if(!list.length){ out.push({sel:s, miss:true}); return; }
          Array.prototype.slice.call(list,0,6).forEach(function(e,i){
            var b=e.getBoundingClientRect(), c=getComputedStyle(e);
            out.push({sel:s, i:i, x:Math.round(b.x), y:Math.round(b.y),
              w:Math.round(b.width), h:Math.round(b.height),
              disp:c.display, pos:c.position, mw:c.maxWidth, pad:c.padding,
              bg:c.backgroundColor, color:c.color, fs:c.fontSize, fw:c.fontWeight,
              ov:c.overflow, fx:c.flex, ml:c.marginLeft});
          });
        });
        window.__OUT = out;
        """ % json.dumps(list(sels))
    inject = ("<script>window.addEventListener('load',function(){try{%s}catch(e){window.__OUT={err:String(e)};}"
              "var p=document.createElement('pre');p.id='MEASURE_OUT';"
              "p.textContent='MEASURE='+JSON.stringify(window.__OUT||null);document.body.appendChild(p);});</script>") % body_js
    tmp = pathlib.Path(tempfile.gettempdir()) / ("measure_%d.html" % abs(hash(str(src))))
    tmp.write_text(t.replace("</body>", inject + "</body>"), encoding="utf-8")
    res = subprocess.run([EDGE, "--headless", "--disable-gpu", "--no-sandbox", "--hide-scrollbars",
                          "--window-size=%d,%d" % (width, height), "--virtual-time-budget=3000",
                          "--dump-dom", "file:///" + str(tmp).replace("\\", "/")],
                         capture_output=True, timeout=120)
    dom = res.stdout.decode("utf-8", "ignore")
    m = re.search(r"MEASURE=(\{.*?\}|\[.*?\]|null)</pre>", dom, re.S)
    if not m:
        return {"error": "no MEASURE output", "dom_len": len(dom)}
    return json.loads(m.group(1))


if __name__ == "__main__":
    args = sys.argv[1:]
    if not args:
        print(__doc__)
        sys.exit(1)
    target = args[0]
    rest = args[1:]
    if rest and rest[0] == "--js":
        print(json.dumps(measure(target, js_expr=" ".join(rest[1:])), ensure_ascii=False, indent=1))
    else:
        for row in measure(target, rest):
            print(json.dumps(row, ensure_ascii=False))
