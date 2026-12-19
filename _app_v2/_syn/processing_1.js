

function toast(el, msg){
  var sc = el.closest('.screen') || document.querySelector('.screen');
  var t = sc.querySelector('.mini-toast');
  if (!t) { t=document.createElement('div'); t.className='mini-toast'; sc.appendChild(t); }
  if (t._tm) { clearTimeout(t._tm); t._tm=null; }
  t.textContent=''; t.style.display='block';
  void t.offsetWidth;
  t.textContent = msg;
  t._tm = setTimeout(function(){ t.textContent=''; t.style.display='none'; }, 1700);
}

function tgFlip(el){
  var on = el.classList.toggle('on');
  var t = document.getElementById('swT3');
  var d = document.getElementById('swD3');
  var of = document.getElementById('outF');
  var ow = document.getElementById('ownF');
  if (on) {
    t.textContent = '🚚 是 · 送到外面磨';
    d.textContent = '例外通道 · 需填外包方与原因';
    of.style.display = '';
    ow.style.display = 'none';
    toast(el, '切换为外包 · 需补齐外包信息');
  } else {
    t.textContent = '🏪 否 · 本店自己加工';
    d.textContent = '默认选项。本店师傅磨边装配，最快最省';
    of.style.display = 'none';
    ow.style.display = '';
    toast(el, '切回本店自己加工（推荐）');
  }
}

function okOut(){
  var who = document.getElementById('who3');
  var cost = document.getElementById('cost3');
  var why = document.getElementById('why3');
  var ok = document.getElementById('ok3');
  var miss = [];
  if (!who.value.trim()) miss.push('外包方');
  if (!cost.value.trim()) miss.push('单价');
  if (isNaN(parseFloat(cost.value))) miss.push('单价得是数字');
  if (!why.value) miss.push('原因');
  /* 外包方不能填演示数据里那条唯一记录 */
  if (who.value.indexOf('Demo眼镜工厂') > -1) {
    toast(ok, '⛔「Demo眼镜工厂」是系统演示数据，不是真实外包方，换个真名');
    return;
  }
  if (miss.length) {
    /* 不禁用按钮，点了明确说差什么（禁用点了没反应= 静默失败） */
    toast(ok, '还差：' + miss.join(' / '));
    return;
  }
  toast(ok, '已标记为外包，记得登记寄出并跟踪');
}

window.__READY = true;

