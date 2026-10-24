/* 页面内执行的对比度巡检函数（供 audit_*.js 通过 page.evaluate 注入）
 * 返回 { theme, items:[{text,sel,fg,bg,cr,lightBg,size}] } —— items 只含 <3.0 的失败项
 *
 * 修正记录 2026-10-24：旧版遇 gradient 时把「最亮色标」当作不透明色，忽略真实 alpha，
 * 导致 rgba(207,61,44,0.14)→#16181d 这类渐变被误判成实心红底，
 * 把实际 5.6:1 的正常文字报成 1.52:1。现改为：收集每层的所有候选色并保留 alpha，
 * 逐层向上合成，对同一元素取「所有候选背景中最差」的对比度作为结论。
 */
module.exports = () => {
  function parseColor(c) {
    const m = String(c).match(/rgba?\(([^)]+)\)/);
    if (!m) return null;
    const p = m[1].split(',').map(s => parseFloat(s.trim()));
    return { r: p[0], g: p[1], b: p[2], a: p.length > 3 ? p[3] : 1 };
  }
  const ch = v => { v /= 255; return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); };
  const lum = c => 0.2126 * ch(c.r) + 0.7152 * ch(c.g) + 0.0722 * ch(c.b);
  const comp = (f, b) => ({ r: f.r * f.a + b.r * (1 - f.a), g: f.g * f.a + b.g * (1 - f.a), b: f.b * f.a + b.b * (1 - f.a), a: 1 });
  const ctr = (f, b) => { const L1 = lum(f), L2 = lum(b); return (Math.max(L1, L2) + 0.05) / (Math.min(L1, L2) + 0.05); };
  const rgb = c => `rgb(${c.r | 0},${c.g | 0},${c.b | 0})`;

  /* 返回该元素背后所有可能的背景色（已保留 alpha 并逐层合成到不透明），找不到返回 [] */
  function bgCandidates(el) {
    const layers = [];
    let e = el;
    while (e && e.nodeType === 1) {
      const cs = getComputedStyle(e);
      const bi = cs.backgroundImage;
      const cands = [];
      if (bi && bi !== 'none') {
        if (bi.indexOf('url(') >= 0) return [];      // 图片底不可知
        if (bi.indexOf('gradient') >= 0) {
          (bi.match(/rgba?\([^)]+\)/g) || []).map(parseColor).filter(Boolean)
            .forEach(c => cands.push(c));            // 关键：保留真实 alpha
        }
      }
      const bc = parseColor(cs.backgroundColor);
      if (bc && bc.a > 0) cands.push(bc);
      if (cands.length) layers.push(cands);
      if (bc && bc.a >= 1) break;                    // 不透明背景，下面被完全遮住
      e = e.parentElement;
    }
    if (!layers.length) return [];
    let bases = [{ r: 255, g: 255, b: 255, a: 1 }];  // 页面兜底
    for (let i = layers.length - 1; i >= 0; i--) {
      const next = [];
      for (const base of bases) {
        for (const c of layers[i]) {
          next.push(c.a >= 1 ? { r: c.r, g: c.g, b: c.b, a: 1 } : comp(c, base));
        }
      }
      bases = next.slice(0, 60);                     // 防组合爆炸
    }
    return bases;
  }

  function vis(el) {
    if (!el || el.nodeType !== 1) return false;
    const cs = getComputedStyle(el);
    if (cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity) === 0) return false;
    const r = el.getBoundingClientRect();
    return r.width >= 2 && r.height >= 2;
  }
  function sel(el) {
    let s = el.tagName.toLowerCase();
    if (el.id) return s + '#' + el.id;
    if (el.className && typeof el.className === 'string') s += '.' + el.className.trim().split(/\s+/).slice(0, 3).join('.');
    return s;
  }

  /* 对所有候选背景取最差对比度 */
  function worst(fg, el) {
    const cands = bgCandidates(el);
    let best = null;
    for (const bg of cands) {
      const eff = fg.a < 1 ? comp(fg, bg) : fg;
      const c = ctr(eff, bg);
      if (!best || c < best.cr) best = { cr: c, bg };
    }
    return best;
  }

  const out = [];
  const push = (el, txt, cs, fg, w) => {
    out.push({
      text: String(txt).slice(0, 24), sel: sel(el),
      fg: rgb(fg), bg: rgb(w.bg),
      cr: Math.round(w.cr * 100) / 100, lightBg: lum(w.bg) > 0.55, size: cs.fontSize
    });
  };

  const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  while (w.nextNode()) {
    const t = w.currentNode;
    const txt = (t.textContent || '').trim();
    if (!txt) continue;
    const el = t.parentElement;
    if (!vis(el)) continue;
    if (/^(svg|path|circle|canvas|img|i|use|script|style|title)$/i.test(el.tagName)) continue;
    const cs = getComputedStyle(el);
    const fg = parseColor(cs.color);
    if (!fg) continue;
    const res = worst(fg, el);
    if (res && res.cr < 3.0) push(el, txt, cs, fg, res);
  }

  document.querySelectorAll('input,select,textarea').forEach(el => {
    if (!vis(el)) return;
    const cs = getComputedStyle(el);
    const fg = parseColor(cs.color);
    if (!fg) return;
    const res = worst(fg, el);
    if (res && res.cr < 3.0) push(el, (el.placeholder || el.value || el.tagName), cs, fg, res);
  });

  return { theme: document.documentElement.getAttribute('data-theme'), items: out };
};
