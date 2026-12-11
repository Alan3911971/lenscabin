# -*- coding: utf-8 -*-
"""落地后真实点击复验：无头 Edge 点「工厂店装修」分组头，断言 .open 0→1。"""
import sys
from pathlib import Path
ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "_tools"))
import diag_sidebar_v2_clicks as diag
OUT = ROOT / "_preview/_design/sidebar-v2-landed-click.html"
src = (ROOT / "mod-merchant/src/main/resources/templates/merchant/layout.html").read_text(encoding="utf-8")
i = src.index('<div th:fragment="sidebar">'); a = src.index("<nav>", i); b = src.index("</nav>", a) + 6
nav = src[a:b]
css = ["merchant.css","theme.css","layout-v2.css","theme-ybg-v3.css","design-ybg-v3.css","sidebar-v2.css","sidebar-v2-fix.css","design-v2-system.css"]
links = "\n".join(f'<link rel="stylesheet" href="_prod/{c}">' for c in css)
panels=[]
for name, role in diag.ROLES.items():
    panels.append(f'<section data-role="{name}"><h2>{name}</h2><div class="admin-sidebar" id="sb">{diag.expand(nav, role)}</div></section>')
js = """<script>
const R={};
document.querySelectorAll('section[data-role]').forEach(sec=>{
  sec.querySelectorAll('.menu-group .menu-toggle').forEach(btn=>btn.addEventListener('click',function(e){e.stopPropagation();this.parentElement.classList.toggle('open');}));
  const name=sec.dataset.role, sb=sec.querySelector('.admin-sidebar');
  const groups=[...sb.querySelectorAll('.menu-group')];
  const before=groups.filter(g=>g.classList.contains('open')).length;
  const btn=[...sb.querySelectorAll('.menu-toggle')].find(b=>b.textContent.includes('工厂店装修'));
  let clicked='NOT_FOUND';
  if(btn){btn.click();clicked='clicked';}
  const after=groups.filter(g=>g.classList.contains('open')).length;
  const links=[...sb.querySelectorAll('a.nav-link')];
  R[name]={links:links.length,open_before:before,open_after:after,click:clicked,
    shop_templates:links.some(a=>(a.getAttribute('href')||'').includes('/merchant/shop-templates')),
    proc_factories:links.some(a=>(a.getAttribute('href')||'').includes('/merchant/proc-factories')),
    roles:links.some(a=>(a.getAttribute('href')||'').includes('/merchant/roles')),
    devices:links.some(a=>(a.getAttribute('href')||'').includes('/merchant/devices'))};
});
document.title='VERIFY'+JSON.stringify(R);
</script>"""
html = f'<!doctype html><html><head><meta charset="utf-8">{links}<style>body{{margin:0;background:#F4F7F7;font:13px sans-serif}}section{{padding:12px;border-bottom:2px solid #ccc}}.admin-sidebar{{position:static!important;width:260px!important;height:auto!important}}</style></head><body>{"".join(panels)}{js}</body></html>'
OUT.write_text(html, encoding="utf-8")
print("WROTE", OUT)
