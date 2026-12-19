# -*- coding: utf-8 -*-
"""落地后生产链路真实渲染复验：_perpage 快照 + 新增 3 层 CSS，无头 Edge 截图 + 像素审计。"""
import json, re, subprocess, sys
from pathlib import Path
ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "_preview" / "_perpage"
OUT = ROOT / "_preview" / "_perpage_v2_landed"
SHOTS = ROOT / "_preview" / "_shots-v2-landed"
sys.path.insert(0, str(ROOT / "_tools"))
from verify_ybg_v3_live_pixels import decode_png

CSS = ["sidebar-v2.css", "sidebar-v2-fix.css", "design-v2-system.css"]
LINK = "\n".join('    <link rel="stylesheet" href="../../mod-merchant/src/main/resources/static/merchant/%s">' % c for c in CSS)
ANCHOR = '<link rel="stylesheet" href="../../mod-merchant/src/main/resources/static/merchant/design-ybg-v3.css">'
PAGES = ["store-board-fullscreen.html","merchant-board-fullscreen.html","ai__workbench.html",
         "orders.html","login.html","ai__pipeline.html","erp__kanban.html","marketing__dashboard.html",
         "finance.html","roles.html","store-ranking.html","monitor.html"]
EDGE = r"C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe"
OLD = [(179,50,42),(179,58,58),(200,169,106),(212,168,83),(160,125,58),(10,14,26),(7,14,26),(124,58,237),(219,39,119)]

def stats(path):
    w,h,bpp,px = decode_png(str(path))
    n=black=light=old=0
    for y in range(0,h,6):
        base=y*w*bpp
        for x in range(0,w,6):
            i=base+x*bpp; r,g,b=px[i],px[i+1],px[i+2]
            L=(77*r+150*g+29*b)>>8; n+=1
            if L<64: black+=1
            if L>=232: light+=1
            if any(all(abs(px[i+k]-t[k])<=6 for k in range(3)) for t in OLD): old+=1
    return {"black_pct":round(100*black/n,2),"light_pct":round(100*light/n,2),"old_pct":round(100*old/n,3)}

def main():
    OUT.mkdir(parents=True,exist_ok=True); SHOTS.mkdir(parents=True,exist_ok=True)
    rows=[]
    for name in PAGES:
        src=SRC/name
        if not src.exists(): print("MISSING",name); continue
        t=src.read_text(encoding="utf-8",errors="ignore")
        if ANCHOR not in t: print("NO_ANCHOR",name); continue
        t=t.replace(ANCHOR, ANCHOR+"\n"+LINK, 1)
        (OUT/name).write_text(t,encoding="utf-8")
        png=SHOTS/(name.replace(".html","")+"-landed.png")
        subprocess.run([EDGE,"--headless","--disable-gpu","--no-sandbox","--hide-scrollbars",
                        "--window-size=1440,900","--virtual-time-budget=3000",
                        "--screenshot="+str(png),"file:///"+str(OUT/name).replace("\\","/")],
                       stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,timeout=60)
        if not png.exists(): print("SHOT_FAIL",name); continue
        s=stats(png)
        ok = s["black_pct"]<8 and s["old_pct"]<1.0 and s["light_pct"]>40
        rows.append({"page":name,**s,"pass":ok})
        print("%-38s black=%5.2f%% light=%5.2f%% old=%5.3f%% %s"%(name,s["black_pct"],s["light_pct"],s["old_pct"],"PASS" if ok else "FAIL"))
    (SHOTS/"audit.json").write_text(json.dumps({"total":len(rows),"pass":sum(1 for r in rows if r["pass"]),"rows":rows},ensure_ascii=False,indent=2),encoding="utf-8")
    print("TOTAL",len(rows),"PASS",sum(1 for r in rows if r["pass"]),"FAIL",sum(1 for r in rows if not r["pass"]))

if __name__=="__main__": main()
