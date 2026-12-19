// wxml -> html 近似渲染器（本地冒烟用，非运行时）
// 只用于判断「版式/配色是否按设计稿生效」，不替代真机。
const fs = require('fs');
const path = require('path');

const TAGMAP = {
  view: 'div', text: 'span', image: 'img', swiper: 'div', 'swiper-item': 'div',
  'scroll-view': 'div', button: 'button', navigator: 'a', icon: 'span',
  input: 'input', textarea: 'textarea', picker: 'div', form: 'form',
  label: 'label', 'rich-text': 'div', video: 'video', canvas: 'div',
  'movable-area': 'div', 'movable-view': 'div', 'cover-view': 'div',
  checkbox: 'span', radio: 'span', switch: 'span', slider: 'div', progress: 'div'
};

function tokenize(src) {
  src = src.replace(/<!--[\s\S]*?-->/g, '');
  const nodes = [];
  const re = /<\s*(\/?)\s*([A-Za-z][\w-]*)((?:"[^"]*"|'[^']*'|[^>"'])*?)(\/?)\s*>/g;
  let last = 0, m;
  function pushText(t) {
    if (t && t.trim()) nodes.push({ type: 'text', text: t });
    else if (t && t.trim() === '' && /\n| /.test(t)) nodes.push({ type: 'space' });
  }
  while ((m = re.exec(src))) {
    pushText(src.slice(last, m.index));
    const [full, closing, name, attrsRaw, selfClose] = m;
    if (closing) {
      nodes.push({ type: 'close', name });
    } else {
      const attrs = {};
      const ar = /([\w:@.-]+)(?:\s*=\s*"([^"]*)"|\s*=\s*'([^']*)')?/g;
      let a;
      while ((a = ar.exec(attrsRaw))) {
        attrs[a[1]] = a[2] !== undefined ? a[2] : (a[3] !== undefined ? a[3] : '');
      }
      nodes.push({ type: 'open', name, attrs, selfClose: !!selfClose });
    }
    last = m.index + full.length;
  }
  pushText(src.slice(last));
  // 建树
  const root = { type: 'root', children: [] };
  const stack = [root];
  for (const n of nodes) {
    if (n.type === 'space') continue;
    if (n.type === 'text') { stack[stack.length - 1].children.push({ type: 'text', text: n.text }); continue; }
    if (n.type === 'close') { if (stack.length > 1) stack.pop(); continue; }
    const el = { type: 'el', name: n.name, attrs: n.attrs, children: [] };
    stack[stack.length - 1].children.push(el);
    if (!n.selfClose) stack.push(el);
  }
  return root.children;
}

function interp(str, scope) {
  if (typeof str !== 'string' || !str.includes('{{')) return str;
  return str.replace(/\{\{([\s\S]*?)\}\}/g, (_, expr) => {
    try {
      // eslint-disable-next-line no-new-func
      const v = new Function('__s', 'with(__s){ return (' + expr + ') }')(scope);
      return v === undefined || v === null ? '' : String(v);
    } catch (e) { return ''; }
  });
}

function truthy(expr, scope) {
  if (!expr) return false;
  if (!expr.includes('{{')) return !!expr;
  const inner = expr.replace(/^\{\{|\}\}$/g, '');
  try {
    // eslint-disable-next-line no-new-func
    return !!new Function('__s', 'with(__s){ return (' + inner + ') }')(scope);
  } catch (e) { return false; }
}

const PH = 'data:image/svg+xml;charset=utf8,' + encodeURIComponent(
  '<svg xmlns="http://www.w3.org/2000/svg" width="300" height="300"><rect width="300" height="300" fill="#dcd8d0"/><text x="150" y="155" font-size="16" fill="#8b877f" text-anchor="middle">图片</text></svg>');

function esc(s) { return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;'); }

function renderChildren(children, scope) {
  let out = '';
  let chainTaken = false;   // wx:if / wx:elif / wx:else 链状态
  for (const ch of children) {
    if (ch.type === 'text') { out += esc(interp(ch.text, scope)); continue; }
    const a = ch.attrs || {};
    if ('wx:for' in a) {
      let list;
      try {
        // eslint-disable-next-line no-new-func
        list = new Function('__s', 'with(__s){ return (' + a['wx:for'].replace(/^\{\{|\}\}$/g, '') + ') }')(scope);
      } catch (e) { list = []; }
      if (!Array.isArray(list)) list = list ? Object.values(list) : [];
      const itemName = a['wx:for-item'] || 'item';
      const idxName = a['wx:for-index'] || 'index';
      list.forEach((it, i) => {
        const s2 = Object.create(scope);
        s2[itemName] = it; s2[idxName] = i;
        const attrs2 = Object.assign({}, a); delete attrs2['wx:for'];
        out += renderEl(Object.assign({}, ch, { attrs: attrs2 }), s2);
      });
      chainTaken = false;
      continue;
    }
    if ('wx:if' in a) {
      const ok = truthy(a['wx:if'], scope);
      chainTaken = ok;
      if (ok) out += renderEl(ch, scope);
      continue;
    }
    if ('wx:elif' in a) {
      if (chainTaken) continue;
      const ok = truthy(a['wx:elif'], scope);
      chainTaken = ok;
      if (ok) out += renderEl(ch, scope);
      continue;
    }
    if ('wx:else' in a) {
      if (!chainTaken) out += renderEl(ch, scope);
      chainTaken = false;
      continue;
    }
    chainTaken = false;
    out += renderEl(ch, scope);
  }
  return out;
}

function renderEl(el, scope) {
  const a = el.attrs || {};
  if (el.name === 'block') return renderChildren(el.children, scope);
  if (el.name === 'swiper') {
    // 只渲染第一屏
    const first = el.children.find(c => c.name === 'swiper-item');
    const cls = a.class ? ` class="${esc(interp(a.class, scope))}"` : '';
    return `<div${cls} style="overflow:hidden">${first ? renderChildren(first.children, scope) : ''}</div>`;
  }
  const tag = TAGMAP[el.name] || 'div';
  let attrs = '';
  let styleVal = '';
  let hidden = false;
  for (const [k, v] of Object.entries(a)) {
    if (k.startsWith('wx:') || k.startsWith('bind') || k.startsWith('catch') ||
        k.startsWith('data-') || k === 'open-type' || k === 'wx:key' || k === 'id' ||
        k === 'mode' || k === 'autoplay' || k === 'interval' || k === 'circular' ||
        k === 'enhanced' || k === 'show-scrollbar' || k === 'indicator-dots' ||
        k === 'indicator-color' || k === 'indicator-active-color' || k === 'scroll-x' ||
        k === 'scroll-y' || k === 'maxlength' || k === 'password' || k === 'type' ||
        k === 'placeholder-class' || k === 'animation' || k === 'duration') continue;
    let val = interp(v, scope);
    if (k === 'src' && (tag === 'img' || tag === 'video')) val = PH;
    if (k === 'hidden') { if (truthy(v, scope)) hidden = true; continue; }
    if (k === 'style') { styleVal = val; continue; }
    if (k === 'class') { attrs += ` class="${esc(val)}"`; continue; }
    attrs += ` ${k}="${esc(val)}"`;
  }
  const extra = [];
  if (el.name === 'scroll-view') extra.push('overflow-x:auto', 'overflow-y:hidden');
  if (hidden) extra.push('display:none');
  if (tag === 'img' && !/object-fit/.test(styleVal)) extra.push('object-fit:cover');
  const st = [styleVal, ...extra].filter(Boolean).join(';');
  if (st) attrs += ` style="${esc(st)}"`;
  if (tag === 'img' || tag === 'input') return `<${tag}${attrs} />`;
  return `<${tag}${attrs}>${renderChildren(el.children, scope)}</${tag}>`;
}

function rpx2px(css) {
  return css.replace(/(-?\d*\.?\d+)rpx/g, (_, n) => `${(parseFloat(n) / 2).toFixed(3)}px`)
            .replace(/(^|[\s,}])page(\s*\{)/g, '$1body$2')
            .replace(/\[disabled\]/g, '.is-disabled');
}

function buildHtml({ wxml, wxssList, data }) {
  const tree = tokenize(wxml);
  const body = renderChildren(tree, data || {});
  const css = wxssList.map(rpx2px).join('\n');
  return `<!DOCTYPE html><html><head><meta charset="utf-8">
<style>
html,body{margin:0;padding:0;}
body{width:375px;font-family:-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;-webkit-font-smoothing:antialiased;}
img{max-width:100%;}
${css}
</style></head><body>${body}</body></html>`;
}

module.exports = { buildHtml, rpx2px, tokenize, renderChildren };
