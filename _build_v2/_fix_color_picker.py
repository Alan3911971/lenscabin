# -*- coding: utf-8 -*-
"""
PC 站加「颜色选择」（对齐小程序 detail 页固定 4 色板）
改三个文件：
  1) js/lenscabin-common.js  -> window.addToCart 带 color
  2) index.html              -> 商品卡色点行 + CSS + 点击切换 + 加购/立即购买带色
  3) product.html            -> 「选择颜色」色板区块 + CSS + JS + 加购/立即购买带色
每个替换都校验锚点出现次数，不符合预期即整体放弃（不写文件）。
"""
import shutil, sys, time, io

TS = time.strftime('%Y%m%d-%H%M%S')
PICK = "[['#1a1a1a','黑色'],['#8b7355','棕色'],['#c0c0c0','银色'],['#d4a574','金色']]"

jobs = []   # (path, [(old, new, expect_count), ...])

# ---------- 1. common.js ----------
jobs.append(('js/lenscabin-common.js', [
    ("    if (existing) { existing.qty = (existing.qty || 1) + 1; }",
     "    // 2026-10-22：加购支持 color（PC 站颜色选择，色值来自色板）\n"
     "    if (existing) { existing.qty = (existing.qty || 1) + 1; if (product.color) existing.color = product.color; }", 1),
    ("    else { cart.push({ id: product.id, name: product.name, price: product.price, image: product.image, qty: 1 }); }",
     "    else { cart.push({ id: product.id, name: product.name, price: product.price, image: product.image, qty: 1, color: product.color || '' }); }", 1),
]))

# ---------- 2. index.html ----------
IDX_CSS_OLD = ".pcard .pmeta{font-size:11.5px;color:var(--ink3);margin:0 0 8px;letter-spacing:.3px}"
IDX_CSS_NEW = IDX_CSS_OLD + """
/* 2026-10-22 颜色选择（对齐小程序 detail 页固定 4 色板）
   色点 20px 圆 + 2px 灰边，选中改黑边；小程序是 72rpx 外圈 / 48rpx 内点，PC 卡片内等比缩小 */
.pcard .pcolors{display:flex;gap:9px;align-items:center;margin:0 0 10px}
.pcard .pcolors .cdot{width:20px;height:20px;border-radius:50%;border:2px solid #e5e5e5;
  box-sizing:border-box;cursor:pointer;display:inline-block;transition:border-color .15s,transform .15s;flex:0 0 auto}
.pcard .pcolors .cdot:hover{transform:scale(1.08)}
.pcard .pcolors .cdot.on{border-color:#1a1a1a}"""

IDX_META_OLD = """    var metaHtml = metaParts.length
      ? '<div class="pmeta">' + esc(metaParts.join(' · ')) + '</div>'
      : '';"""
IDX_META_NEW = IDX_META_OLD + """
    // 2026-10-22 颜色选择：与小程序 detail 页对齐的【固定 4 色板】（小程序的 colors 是硬编码
    // ['#1a1a1a','#8b7355','#c0c0c0','#d4a574']，不是商品数据；门店商品每款只有单色、无多色 SKU）。
    // 默认选中第 1 个；点击切换 on；加购 / 立即购买读取选中色值带上。
    var PICK_COLORS = """ + PICK + """;
    var colorsHtml = '<div class="pcolors">' + PICK_COLORS.map(function(c, i) {
      return '<span class="cdot' + (i === 0 ? ' on' : '') + '" data-color="' + c[0] +
             '" title="' + c[1] + '" style="background:' + c[0] + '"></span>';
    }).join('') + '</div>';"""

IDX_RENDER_OLD = """        metaHtml +
        '<div class="pprice"><span class="cur">¥' + money(price) + '</span>' + origHtml + '</div>' +"""
IDX_RENDER_NEW = """        metaHtml +
        colorsHtml +
        '<div class="pprice"><span class="cur">¥' + money(price) + '</span>' + origHtml + '</div>' +"""

IDX_EVT_OLD = """      var add = e.target.closest ? e.target.closest('.btn-add-cart') : null;"""
IDX_EVT_NEW = """      var dot = e.target.closest ? e.target.closest('.cdot') : null;
      if (dot) {
        e.preventDefault(); e.stopPropagation();
        var box = dot.closest('.pcolors');
        if (box) {
          var ds = box.querySelectorAll('.cdot');
          for (var di = 0; di < ds.length; di++) ds[di].classList.remove('on');
        }
        dot.classList.add('on');
        return;
      }
      var add = e.target.closest ? e.target.closest('.btn-add-cart') : null;"""

IDX_ADD_OLD = """        window.addToCart({
          id: parseInt(add.dataset.id, 10),
          name: add.dataset.name,
          price: parseFloat(add.dataset.price),   // 单位：分
          image: add.dataset.image
        });"""
IDX_ADD_NEW = """        var cardEl = add.closest('.pcard');
        var picked = cardEl ? cardEl.querySelector('.cdot.on') : null;
        window.addToCart({
          id: parseInt(add.dataset.id, 10),
          name: add.dataset.name,
          price: parseFloat(add.dataset.price),   // 单位：分
          image: add.dataset.image,
          color: picked ? picked.getAttribute('data-color') : ''
        });"""

IDX_BUY_OLD = """        if (window.buyNow) window.buyNow(pid);
        else location.href = '/checkout.html?productId=' + pid + '&quantity=1&directBuy=1';"""
IDX_BUY_NEW = """        var bCard = buy.closest('.pcard');
        var bPicked = bCard ? bCard.querySelector('.cdot.on') : null;
        var bColor = bPicked ? bPicked.getAttribute('data-color') : '';
        if (bColor) { try { localStorage.setItem('lenscabin_pick_color_' + pid, bColor); } catch (e2) {} }
        if (window.buyNow) window.buyNow(pid);
        else location.href = '/checkout.html?productId=' + pid + '&quantity=1&directBuy=1' +
          (bColor ? '&color=' + encodeURIComponent(bColor) : '');"""

jobs.append(('index.html', [
    (IDX_CSS_OLD, IDX_CSS_NEW, 1),
    (IDX_META_OLD, IDX_META_NEW, 1),
    (IDX_RENDER_OLD, IDX_RENDER_NEW, 1),
    (IDX_EVT_OLD, IDX_EVT_NEW, 1),
    (IDX_ADD_OLD, IDX_ADD_NEW, 1),
    (IDX_BUY_OLD, IDX_BUY_NEW, 1),
]))

# ---------- 3. product.html ----------
PRD_HTML_OLD = """          <div class="info-row"><span class="row-label">镜框颜色</span><span class="row-value" id="colorValue"></span></div>"""
PRD_HTML_NEW = PRD_HTML_OLD + """
          <div class="info-row"><span class="row-label">选择颜色</span><span class="row-value"><span class="color-options" id="colorOptions"></span></span></div>"""

PRD_CSS_OLD = """.spec-item .value{font-size:14px;font-weight:500}"""
PRD_CSS_NEW = PRD_CSS_OLD + """
/* 2026-10-22 颜色选择：对齐小程序 detail 页（外圈 72rpx / 内点 48rpx，PC 取 34/22px） */
.color-options{display:flex;gap:14px;align-items:center;padding:2px 0}
.color-options .c-item{width:34px;height:34px;border-radius:50%;border:2px solid #e5e5e5;background:#fff;
  display:inline-flex;align-items:center;justify-content:center;cursor:pointer;transition:border-color .15s,transform .15s}
.color-options .c-item:hover{transform:scale(1.06)}
.color-options .c-item.on{border-color:#1a1a1a}
.color-options .c-dot{width:22px;height:22px;border-radius:50%;display:block}"""

PRD_JS_OLD = """  loadDetail();"""
PRD_JS_NEW = """  // 2026-10-22 颜色选择：与小程序 detail 页同款固定 4 色板（小程序 colors 为硬编码，
  // 门店商品每款只有单色、无多色 SKU，故此处同样不取自商品数据）
  var PICK_COLORS=""" + PICK + """;
  function renderColorOptions(){
    var box=document.getElementById('colorOptions');
    if(!box)return;
    box.innerHTML=PICK_COLORS.map(function(c,i){
      return '<span class="c-item'+(i===0?' on':'')+'" data-color="'+c[0]+'" title="'+c[1]+
             '" onclick="pickColor(this)"><span class="c-dot" style="background:'+c[0]+'"></span></span>';
    }).join('');
  }
  window.pickColor=function(el){
    var box=document.getElementById('colorOptions');
    if(box){var a=box.querySelectorAll('.c-item');for(var i=0;i<a.length;i++)a[i].classList.remove('on')}
    el.classList.add('on');
  };
  window.pickedColor=function(){
    var el=document.querySelector('#colorOptions .c-item.on');
    return el?el.getAttribute('data-color'):'';
  };
  renderColorOptions();
  loadDetail();"""

PRD_ADD_OLD = """    addToCart({id:parseInt(productId),name:nm,price:pr,image:img,qty:qty});"""
PRD_ADD_NEW = """    addToCart({id:parseInt(productId),name:nm,price:pr,image:img,qty:qty,color:pickedColor()});"""

PRD_CART_OLD = """      if(ex){ex.qty=(ex.qty||1)+q;ex.image=item.image||ex.image}
      else{cart.push({id:id,name:item.name,price:item.price,qty:q,image:item.image||''})}"""
PRD_CART_NEW = """      if(ex){ex.qty=(ex.qty||1)+q;ex.image=item.image||ex.image;if(item.color)ex.color=item.color}
      else{cart.push({id:id,name:item.name,price:item.price,qty:q,image:item.image||'',color:item.color||''})}"""

jobs.append(('product.html', [
    (PRD_HTML_OLD, PRD_HTML_NEW, 1),
    (PRD_CSS_OLD, PRD_CSS_NEW, 1),
    (PRD_JS_OLD, PRD_JS_NEW, 1),
    (PRD_ADD_OLD, PRD_ADD_NEW, 2),   # detailAddToCart + buyNow 两处
    (PRD_CART_OLD, PRD_CART_NEW, 1),
]))

ROOT = '/www/wwwroot/lenscabin.com/'

def main():
    # 先整体预检：所有锚点次数必须命中预期，否则一处都不改
    for rel, subs in jobs:
        path = ROOT + rel
        with io.open(path, 'r', encoding='utf-8', errors='replace') as f:
            src = f.read()
        for i, (old, new, exp) in enumerate(subs):
            cnt = src.count(old)
            if cnt != exp:
                print('ABORT %s #%d expect=%d actual=%d' % (rel, i, exp, cnt))
                print('  anchor head: %r' % old[:70])
                sys.exit(1)
        print('PRECHECK OK: %s (%d 处替换)' % (rel, len(subs)))

    for rel, subs in jobs:
        path = ROOT + rel
        bak = path + '.bak-colorpick-' + TS
        shutil.copy2(path, bak)
        with io.open(path, 'r', encoding='utf-8', errors='replace') as f:
            src = f.read()
        for old, new, exp in subs:
            src = src.replace(old, new)
        with io.open(path, 'w', encoding='utf-8', newline='') as f:
            f.write(src)
        print('APPLIED: %s  backup=%s' % (rel, bak.split('/')[-1]))

main()
