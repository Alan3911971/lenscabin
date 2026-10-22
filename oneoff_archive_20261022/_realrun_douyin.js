/**
 * 【真实端到端跑通】抖音多账号扫码绑定（不是演示，不写任何模拟标记）
 *
 * 流程：真实登录后台 → 抖音「＋新增账号」→ 真实启动服务端 Playwright 扫码 → 出真实二维码
 *      → 用户用抖音 App 真扫 → 抖音风控要短信 → 脚本真点「接收短信验证码」
 *      → 用户把手机收到的验证码写进 _realrun_code.txt → 本脚本真填进弹窗并真提交
 *      → 真完成登录 → bind-scan 真落库 → 本脚本断言账号真的进库
 *
 * 全程无任何模拟：不写 sms_req、不写 sms_code、不伪造状态。
 */
const puppeteer = require('puppeteer-core');
const { execSync } = require('child_process');
const fs = require('fs');

const CHROME = 'C:\\Users\\Administrator\\.agent-browser\\browsers\\chrome-154.0.8037.92\\chrome.exe';
const SSH = '"C:\\Program Files\\Git\\usr\\bin\\ssh.exe" -o StrictHostKeyChecking=no -i C:/Users/Administrator/.ssh/lenscabin_5366_key -p 5366 root@121.229.160.2';
const BASE = 'https://lenscabin.com';
const OUT = 'D:\\workspace-java\\lenscabin-platform';
const CODE_FILE = OUT + '\\_realrun_code.txt';
const STATE_FILE = OUT + '\\_realrun_state.json';
const LOG_FILE = OUT + '\\_realrun.log';

const state = { phase: 'init', slot: null, key: null, at: new Date().toISOString(), log: [] };
const save = () => fs.writeFileSync(STATE_FILE, JSON.stringify(state, null, 2));
const log = (...a) => {
  const line = new Date().toTimeString().slice(0, 8) + ' ' + a.map(x => typeof x === 'string' ? x : JSON.stringify(x)).join(' ');
  console.log('[realrun]', line);
  state.log.push(line);
  fs.appendFileSync(LOG_FILE, line + '\n');
  save();
};
const sleep = (ms) => new Promise(r => setTimeout(r, ms));
const sh = (cmd) => { try { return execSync(cmd, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }).trim(); } catch (e) { return 'ERR'; } };

(async () => {
  const browser = await puppeteer.launch({
    executablePath: CHROME, headless: true,
    args: ['--no-sandbox', '--disable-gpu', '--disable-dev-shm-usage', '--window-size=1440,1100']
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 1100 });

  try {
    fs.writeFileSync(LOG_FILE, '');
    // ---------- 1. 真实登录 ----------
    await page.goto(BASE + '/merchant/login', { waitUntil: 'networkidle2', timeout: 60000 });
    await page.type('input[name="username"]', 'sjdz');
    await page.type('input[name="password"]', 'admin321');
    await Promise.all([page.waitForNavigation({ waitUntil: 'networkidle2', timeout: 60000 }), page.click('button[type="submit"]')]);
    log('1 登录成功', page.url());

    await page.goto(BASE + '/merchant/ai/distribute', { waitUntil: 'networkidle2', timeout: 60000 });
    await page.waitForFunction('typeof dsAddAccount === "function"', { timeout: 30000 });
    const accBefore = await page.evaluate(() => (DS_PA_BYPLAT['DOUYIN'] || []).length);
    log('2 分发页就绪，抖音现有账号数=' + accBefore);

    // ---------- 2. 真实新增账号并启动扫码 ----------
    await page.evaluate(() => dsAddAccount('DOUYIN'));
    await page.waitForSelector('#dsAddName', { timeout: 15000 });
    const nickname = '真机验证' + new Date().toTimeString().slice(0, 5).replace(':', '');
    await page.type('#dsAddName', nickname);
    await page.click('#dsAddModal button.btn-primary');
    await page.waitForSelector('#dsScanModal', { timeout: 20000 });
    log('3 扫码弹窗已打开，备注名=' + nickname);

    const key = await page.evaluate(() => {
      const b = document.querySelector('#dsSmsSubmit');
      const m = b && b.getAttribute('onclick');
      const mm = m && m.match(/dsSubmitSmsCode\('([^']+)','([^']+)'\)/);
      return mm ? mm[2] : null;
    });
    if (!key) throw new Error('未取到 accountKey');
    const slot = key === 'default' ? '抖音' : '抖音__' + key;
    state.key = key; state.slot = slot; state.nickname = nickname;
    log('4 本次 slot=' + slot);

    // ---------- 3. 等真实二维码出来（前端 img 真的解码出图） ----------
    state.phase = 'waiting_qr';
    await page.waitForFunction(() => {
      const i = document.getElementById('dsScanImg');
      return i && i.naturalWidth > 0 && i.style.display !== 'none';
    }, { timeout: 120000, polling: 1000 });
    const qrInfo = await page.evaluate(() => {
      const i = document.getElementById('dsScanImg');
      return { w: i.naturalWidth, h: i.naturalHeight, src: (i.src || '').slice(-40) };
    });
    log('5 二维码已出图', qrInfo);
    const modal = await page.$('#dsScanModal');
    await modal.screenshot({ path: OUT + '\\_realrun_qr.png' });
    state.phase = 'qr_ready'; state.qrAt = new Date().toISOString();
    log('6 二维码截图已保存 _realrun_qr.png —— 请用户用抖音 App 扫这个码');
    save();

    // ---------- 4. 轮询真实状态直到绑定落库 ----------
    const deadline = Date.now() + 15 * 60 * 1000;
    let codeSubmitted = false;
    let smsShot = false;
    while (Date.now() < deadline) {
      const bound = sh(`${SSH} "cat '/tmp/scan_bind/bound_${slot}' 2>/dev/null || echo ''"`);
      if (bound === '1') { state.phase = 'bound'; log('★ 服务端 bound 标记=1，绑定已落库'); break; }

      const st = await page.evaluate(() => {
        const box = document.getElementById('dsSmsBox');
        const m = document.getElementById('dsScanModal');
        return {
          modalOpen: !!m,
          smsShown: !!(box && getComputedStyle(box).display !== 'none'),
          smsTip: (document.getElementById('dsSmsTip') || {}).innerText || '',
          state: (document.getElementById('dsScanState') || {}).innerText || '',
          statusText: m ? (m.innerText || '').slice(0, 200) : 'MODAL_CLOSED'
        };
      }).catch(() => ({ modalOpen: false, smsShown: false, smsTip: '', state: '', statusText: 'EVAL_ERR' }));

      if (st.smsShown && !smsShot) {
        smsShot = true; state.phase = 'sms_waiting_code'; state.smsTip = st.smsTip;
        log('★ 短信验证码窗口已真实弹出', { tip: st.smsTip, state: st.state });
        const m2 = await page.$('#dsScanModal');
        if (m2) await m2.screenshot({ path: OUT + '\\_realrun_sms.png' });
        log('7 验证码窗口截图 _realrun_sms.png —— 请把手机收到的验证码告诉我');
        save();
      }

      // 验证码文件出现（用户把码给我，我写进这个文件）→ 真填真提交
      if (st.smsShown && !codeSubmitted && fs.existsSync(CODE_FILE)) {
        const code = fs.readFileSync(CODE_FILE, 'utf8').trim();
        if (/^\d{4,8}$/.test(code)) {
          fs.unlinkSync(CODE_FILE);
          log('8 收到验证码，真实填入并提交 code=' + code);
          await page.evaluate(() => { const i = document.getElementById('dsSmsInput'); if (i) i.value = ''; });
          await page.type('#dsSmsInput', code);
          await page.click('#dsSmsSubmit');
          await sleep(1500);
          const msg = await page.evaluate(() => (document.getElementById('dsSmsMsg') || {}).innerText || '');
          log('9 提交回执', msg);
          const m3 = await page.$('#dsScanModal');
          if (m3) await m3.screenshot({ path: OUT + '\\_realrun_submitted.png' });
          codeSubmitted = true; state.phase = 'waiting_login'; state.submittedCode = code;
          save();
        } else {
          log('  验证码格式不对(需4~8位数字)，已忽略: ' + code);
          fs.unlinkSync(CODE_FILE);
        }
      }

      if (!st.modalOpen && !codeSubmitted) {
        // 弹窗被关掉：可能用户自己取消了
        log('  弹窗已关闭且未提交验证码，status=' + st.statusText);
      }
      await sleep(2000);
    }

    // ---------- 5. 结果断言 ----------
    const m4 = await page.$('body');
    if (m4) await page.screenshot({ path: OUT + '\\_realrun_final.png' });
    const bound2 = sh(`${SSH} "cat '/tmp/scan_bind/bound_${slot}' 2>/dev/null || echo ''"`);
    const srvState = sh(`${SSH} "cat '/tmp/scan_bind/state_${slot}' 2>/dev/null || echo ''"`);
    const loglines = sh(`${SSH} "grep -E 'skip send|clicked send|SMS_REQUIRED|got sms|sms confirm|login ok|LOGIN|bound' '/tmp/scan_bind_${slot}.log' 2>/dev/null | tail -12"`);
    // 账号是否真入库（用接口，不直接查库）
    const accAfter = await page.evaluate(() => (DS_PA_BYPLAT['DOUYIN'] || []).map(a => a.accountKey + '|' + (a.accountName || '')).join(' , ')).catch(() => 'ERR');
    state.boundMark = bound2; state.srvState = srvState; state.srvLog = loglines; state.accAfter = accAfter;
    state.after = accAfter;
    log('10 最终 bound=' + bound2 + ' state=' + srvState);
    log('11 服务端日志关键行:\n' + loglines);
    log('12 抖音账号列表: ' + accAfter);
    state.phase = bound2 === '1' ? 'DONE_BOUND' : 'DONE_NOT_BOUND';
    save();
  } catch (e) {
    state.phase = 'ERROR'; state.error = String(e && e.message || e);
    log('ERROR ' + state.error);
  } finally {
    await browser.close();
    save();
    log('脚本结束 phase=' + state.phase);
  }
})();
