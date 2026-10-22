const fs = require('fs');
const html = fs.readFileSync('_preview_distribute.html', 'utf8');
const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

const els = {};
function el(id) {
  if (!els[id]) els[id] = { id, innerHTML: '', textContent: '', value: '', style: {}, classList: { add() {}, remove() {} } };
  return els[id];
}
global.document = {
  getElementById: el,
  querySelectorAll: () => [],
  createElement: () => ({ style: {}, appendChild() {}, classList: { add() {}, remove() {} }, remove() {} }),
  body: { appendChild() {} }
};
global.location = { href: '', search: '' };
global.window = { innerWidth: 1200 };

eval(js);

setTimeout(() => {
  const g = els['platGrid'], s = els['pubStats'], c = els['pubChips'], t = els['taskTbody'];
  const all = [g.innerHTML, s.innerHTML, c.innerHTML, t.innerHTML].join('');
  console.log('platGrid:', g.innerHTML.length, '| pubStats:', s.innerHTML.length, '| pubChips:', c.innerHTML.length, '| taskTbody:', t.innerHTML.length);
  console.log('--- 统计卡 ---');
  console.log(s.innerHTML.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim());
  console.log('--- 平台卡(前2) ---');
  const cards = g.innerHTML.split('</div></div>').slice(0, 2).join('</div></div>').replace(/<[^>]+>/g, '|').replace(/\|+/g, '|');
  console.log(cards);
  console.log('--- 台账首行 ---');
  console.log(t.innerHTML.slice(0, 520).replace(/<[^>]+>/g, '|').replace(/\|+/g, '|'));
  console.log('--- 失败行示例 ---');
  const fail = t.innerHTML.split('<tr>').filter(x => x.indexOf('tag-red') >= 0)[0];
  console.log(fail ? fail.slice(0, 400).replace(/<[^>]+>/g, '|').replace(/\|+/g, '|') : '无');
  console.log('BAD_TOKEN(undefined/NaN/[object):', /undefined|NaN|\[object/.test(all));
  console.log('rows:', (t.innerHTML.match(/<tr>/g) || []).length);
}, 500);
