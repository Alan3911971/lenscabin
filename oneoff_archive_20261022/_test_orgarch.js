// CDP 实测：点击绑定按钮 → 校验弹窗、员工下拉、绑定后状态变化
const http = require('http');
const { spawn } = require('child_process');

const CHROME = 'C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT = 9333;
const URL = 'file:///D:/workspace-java/lenscabin-platform/_preview_orgarch_v2.html';

function get(path) {
  return new Promise((res, rej) => {
    http.get({ host: '127.0.0.1', port: PORT, path }, r => {
      let d = ''; r.on('data', c => d += c); r.on('end', () => res(JSON.parse(d)));
    }).on('error', rej);
  });
}
const sleep = ms => new Promise(r => setTimeout(r, ms));

(async () => {
  const proc = spawn(CHROME, [
    '--headless=new', '--disable-gpu', '--no-sandbox', '--no-first-run',
    '--remote-debugging-port=' + PORT, '--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_orgarch',
    'about:blank'
  ], { stdio: 'ignore' });

  try {
    let tabs = null;
    for (let i = 0; i < 40; i++) {
      try { tabs = await get('/json/list'); if (tabs.length) break; } catch (e) {}
      await sleep(300);
    }
    if (!tabs) throw new Error('CDP 未就绪');

    const WS = require('ws');
    const ws = new WS(tabs[0].webSocketDebuggerUrl, { perMessageDeflate: false });
    let id = 0; const pending = new Map(); const consoleErrors = []; const pageErrors = [];

    const send = (method, params) => new Promise((res, rej) => {
      const mid = ++id; pending.set(mid, { res, rej });
      ws.send(JSON.stringify({ id: mid, method, params: params || {} }));
    });

    await new Promise(r => ws.on('open', r));
    ws.on('message', raw => {
      const m = JSON.parse(raw);
      if (m.id && pending.has(m.id)) {
        const p = pending.get(m.id); pending.delete(m.id);
        m.error ? p.rej(new Error(JSON.stringify(m.error))) : p.res(m.result);
      } else if (m.method === 'Runtime.consoleAPICalled' && m.params.type === 'error') {
        consoleErrors.push((m.params.args || []).map(a => a.value || a.description).join(' '));
      } else if (m.method === 'Runtime.exceptionThrown') {
        pageErrors.push(m.params.exceptionDetails.text + ' ' +
          (m.params.exceptionDetails.exception ? m.params.exceptionDetails.exception.description : ''));
      }
    });

    await send('Runtime.enable');
    await send('Page.enable');
    await send('Page.navigate', { url: URL });
    await sleep(2500);

    const evalJs = async expr => {
      const r = await send('Runtime.evaluate', { expression: expr, returnByValue: true });
      if (r.exceptionDetails) throw new Error(r.exceptionDetails.text + ' ' + JSON.stringify(r.exceptionDetails.exception || {}));
      return r.result.value;
    };

    const results = [];

    // 1. 页面加载无 JS 错误
    results.push(['页面加载 JS 错误', pageErrors.length === 0 && consoleErrors.length === 0 ? 'PASS' : 'FAIL',
      JSON.stringify({ pageErrors, consoleErrors })]);

    // 2. 三态状态
    const three = await evalJs(`(function(){
      var out={};
      ['order','goods','service','tech'].forEach(function(k){
        var s=document.getElementById('s-'+k), c=document.getElementById('f-'+k);
        out[k]=(s?s.textContent.trim():'-')+' / '+(c?c.textContent.trim():'-');
      });
      return JSON.stringify(out);
    })()`);
    results.push(['三态状态渲染', three.includes('运作中') && three.includes('待授权') && three.includes('待绑定员工') ? 'PASS' : 'FAIL', three]);

    // 3. 点「＋绑定」打开弹窗
    const opened = await evalJs(`(function(){
      var btn=[].find.call(document.querySelectorAll('#card-service .bind-btn'),function(b){return true;});
      if(!btn) return 'NO_BTN';
      btn.click();
      var m=document.getElementById('bindStaffMask');
      return m && m.style.display==='flex' ? 'OPENED:'+document.getElementById('bsSub').textContent : 'NOT_OPEN';
    })()`);
    results.push(['点＋绑定打开弹窗', String(opened).indexOf('OPENED') === 0 ? 'PASS' : 'FAIL', String(opened)]);

    // 4. 弹窗内提示文案已动态填充
    const hint = await evalJs(`(function(){
      var h=document.getElementById('bsHint');
      return h ? h.textContent.replace(/\\s+/g,' ').trim().slice(0,120) : 'NULL';
    })()`);
    results.push(['弹窗团队说明已填充', hint.indexOf('业务客服') >= 0 ? 'PASS' : 'FAIL', hint]);

    // 5. 员工下拉已加载
    const sel = await evalJs(`(function(){
      var s=document.getElementById('bsStaffSel');
      return s ? s.options.length + '|' + s.options[0].textContent : 'NULL';
    })()`);
    results.push(['员工下拉加载', String(sel).split('|')[0] > 1 ? 'PASS' : 'FAIL', String(sel)]);

    // 6. 确认绑定 → service 状态应变为运作中
    const bound = await evalJs(`(function(){
      var s=document.getElementById('bsStaffSel');
      s.value = s.options[1].value;
      confirmBindStaff();
      var st=document.getElementById('s-service'), c=document.getElementById('f-service');
      var who=(document.getElementById('v-members')||{}).textContent||'';
      return (st?st.textContent.trim():'-')+'|'+who.replace(/\\s+/g,' ').trim().slice(0,40);
    })()`);
    results.push(['确认绑定后状态变化', /运作中/.test(String(bound)) ? 'PASS' : 'FAIL', String(bound)]);

    // 7. 点击成员 → 成员详情弹窗
    const person = await evalJs(`(function(){
      var row=document.querySelector('#v-members .tm-row');
      if(!row) return 'NO_ROW';
      row.click();
      var m=document.getElementById('personMask');
      var c=(document.getElementById('pContent')||{}).textContent||'';
      return (m&&m.style.display==='flex'?'OPENED':'CLOSED')+'|'+document.getElementById('pTitle').textContent+'|'+c.replace(/\\s+/g,' ').trim().slice(0,60);
    })()`);
    results.push(['点成员开详情', String(person).indexOf('OPENED') === 0 ? 'PASS' : 'FAIL', String(person)]);

    // 8. 假人名零残留（DOM 可见文本层面）
    const fake = await evalJs(`(function(){
      var txt=document.body.innerText||'';
      var names=['张伟','李娜','王强','赵敏','钱磊','孙悦','周杰'];
      return names.filter(function(n){return txt.indexOf(n)>=0;}).join(',')||'NONE';
    })()`);
    results.push(['旧演示人名可见残留', fake === 'NONE' ? 'PASS' : 'FAIL', fake]);

    // 9. 幂等性：连续跑两次 loadAllOrgStaffs，成员数不变
    const idem = await evalJs(`(function(){
      function cnt(){ var e=document.querySelectorAll('#v-members .tm-row').length; return e; }
      var a=cnt(); loadAllOrgStaffs(); var b=cnt(); loadAllOrgStaffs(); var c=cnt();
      return a+'/'+b+'/'+c;
    })()`);
    results.push(['重复渲染幂等', idem.split('/')[0] === idem.split('/')[2] ? 'PASS' : 'FAIL', idem]);

    // 10. KPI 真实数据渲染
    const kpi = await evalJs(`(function(){
      var out={};
      ['order','goods','stock','service','data','finance'].forEach(function(k){
        var b=document.getElementById('kpi-'+k);
        out[k]=b?b.innerText.replace(/\\s+/g,' ').trim():'MISSING';
      });
      return JSON.stringify(out);
    })()`);
    results.push(['KPI 真实值渲染', /58/.test(kpi) && /11/.test(kpi) && /3/.test(kpi) && /88/.test(kpi) ? 'PASS' : 'FAIL', kpi]);

    // 11. 无通道显示「—」（含 kpi-none 类）
    const dash = await evalJs(`(function(){
      loadOrgKpiDemoNoChannel();
      var goods=document.getElementById('kpi-goods');
      var txt=goods?goods.innerText.replace(/\\s+/g,' ').trim():'';
      var cls=goods?goods.querySelector('.kpi-item').className:'';
      var order=document.getElementById('kpi-order').innerText;
      loadOrgKpi();
      return txt+'|'+cls+'|'+order.replace(/\\s+/g,' ').trim();
    })()`);
    results.push(['无通道显示 —', /—/.test(dash) && /kpi-none/.test(dash) && /58/.test(dash) ? 'PASS' : 'FAIL', dash]);

    // 12. 0 值必须显示 0 而不是 —（有通道且真为 0）
    const zero = await evalJs(`(function(){
      renderOrgKpi({order:{todayOrders:0,pendingProcess:58}});
      var t=document.getElementById('kpi-order').innerText.replace(/\\s+/g,' ').trim();
      var none=document.querySelectorAll('#kpi-order .kpi-none').length;
      loadOrgKpi();
      return t+'|kpi-none数='+none;
    })()`);
    results.push(['0 值不误显为 —', /^0/.test(zero) && /kpi-none数=0/.test(zero) ? 'PASS' : 'FAIL', zero]);

    // 13. KPI 口径备注可见
    const note = await evalJs(`(function(){
      var d=document.getElementById('kpinote-data'), f=document.getElementById('kpinote-finance');
      return (d?d.textContent.trim():'-')+' ||| '+(f?f.textContent.trim():'-');
    })()`);
    results.push(['无通道口径备注', /暂无数据采集通道/.test(note) ? 'PASS' : 'FAIL', note]);

    console.log('\n================ 实测结果 ================');
    let pass = 0;
    results.forEach(([name, st, detail]) => {
      console.log((st === 'PASS' ? '  [PASS] ' : '  [FAIL] ') + name.padEnd(22) + ' | ' + detail);
      if (st === 'PASS') pass++;
    });
    console.log('=========================================');
    console.log('通过 ' + pass + '/' + results.length);
    console.log('运行期 JS 错误: ' + (pageErrors.length + consoleErrors.length));

    ws.close();
  } finally {
    proc.kill();
  }
})().catch(e => { console.error('测试脚本异常:', e.message); process.exit(1); });
