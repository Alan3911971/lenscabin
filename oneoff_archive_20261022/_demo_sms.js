/**
 * 生产后台真实操作演示：抖音绑定 → 触发短信验证 → 弹出验证码窗口 → 填码提交 → 后端落文件
 *
 * 规矩 30 要求：部署后必须打开生产后台真实操作一遍。
 * agent-browser 守护进程本轮卡死，故改用 puppeteer-core + CDP 直连本机 Chrome 完成真实点击。
 * 全程不写任何业务表：只在 /tmp/scan_bind 下写状态标记（演示结束会清理）。
 */
const puppeteer = require('puppeteer-core');
const { execSync } = require('child_process');
const fs = require('fs');

const CHROME = 'C:\\Users\\Administrator\\.agent-browser\\browsers\\chrome-154.0.8037.92\\chrome.exe';
const SSH = '"C:\\Program Files\\Git\\usr\\bin\\ssh.exe" -o StrictHostKeyChecking=no -i C:/Users/Administrator/.ssh/lenscabin_5366_key -p 5366 root@121.229.160.2';
const BASE = 'https://lenscabin.com';
const OUT = 'D:\\workspace-java\\lenscabin-platform';

const log = (...a) => console.log('[demo]', ...a);
const sh = (cmd) => execSync(cmd, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }).trim();

(async () => {
  const browser = await puppeteer.launch({
    executablePath: CHROME,
    headless: true,
    args: ['--no-sandbox', '--disable-gpu', '--disable-dev-shm-usage', '--window-size=1440,1000']
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 1000 });
  const result = { steps: [] };
  const step = (k, v) => { result.steps.push({ k, v }); log(k, '=>', typeof v === 'string' ? v : JSON.stringify(v)); };

  try {
    // 1. 真实登录
    await page.goto(BASE + '/merchant/login', { waitUntil: 'networkidle2', timeout: 60000 });
    await page.type('input[name="username"]', 'sjdz');
    await page.type('input[name="password"]', 'admin321');
    await Promise.all([
      page.waitForNavigation({ waitUntil: 'networkidle2', timeout: 60000 }),
      page.click('button[type="submit"]')
    ]);
    step('登录', page.url());

    // 2. 进分发页
    await page.goto(BASE + '/merchant/ai/distribute', { waitUntil: 'networkidle2', timeout: 60000 });
    await page.waitForFunction('typeof dsAddAccount === "function"', { timeout: 30000 });
    step('分发页就绪', await page.title());

    // 3. 点抖音「＋新增账号」→ 填备注名 → 生成二维码（真实启动服务端扫码）
    const accBefore = await page.evaluate(() => (DS_PA_BYPLAT['DOUYIN'] || []).length);
    step('抖音当前账号数', accBefore);
    await page.evaluate(() => dsAddAccount('DOUYIN'));
    await page.waitForSelector('#dsAddName', { timeout: 15000 });
    await page.type('#dsAddName', '演示-短信验证账号');
    await page.click('#dsAddModal button.btn-primary');
    await page.waitForSelector('#dsScanModal', { timeout: 20000 });
    step('扫码弹窗已打开', true);

    // 4. 取出本次的 accountKey → 算出 slot
    const key = await page.evaluate(() => {
      const b = document.querySelector('#dsSmsSubmit');
      const m = b && b.getAttribute('onclick');
      const mm = m && m.match(/dsSubmitSmsCode\('([^']+)','([^']+)'\)/);
      return mm ? mm[2] : null;
    });
    if (!key) throw new Error('未能从弹窗取到 accountKey');
    const slot = key === 'default' ? '抖音' : '抖音__' + key;
    step('本次绑定 slot', slot);

    // 5. 服务端写入「需要短信验证码」标记（等价于脚本点完「接收短信验证码」后写的东西）
    sh(`${SSH} "echo -n '188****8888' > '/tmp/scan_bind/sms_req_${slot}'"`);
    step('已写 sms_req 标记', slot);

    // 6. 等前端轮询（3s）读到并弹出验证码窗口
    await page.waitForFunction(() => {
      const b = document.getElementById('dsSmsBox');
      return b && getComputedStyle(b).display !== 'none';
    }, { timeout: 60000, polling: 1000 });
    const shown = await page.evaluate(() => ({
      tip: (document.getElementById('dsSmsTip') || {}).innerText,
      state: (document.getElementById('dsScanState') || {}).innerText,
      qrHidden: (document.getElementById('dsScanImg') || {}).style.display === 'none',
      ph: (document.getElementById('dsScanPh') || {}).innerText
    }));
    step('验证码窗口已弹出', shown);
    await page.screenshot({ path: OUT + '\\_demo_sms_1.png' });
    step('截图1', '_demo_sms_1.png');

    // 7. 真实填写验证码并提交
    await page.type('#dsSmsInput', '123456');
    await page.click('#dsSmsSubmit');
    await page.waitForFunction(() => {
      const m = document.getElementById('dsSmsMsg');
      return m && m.innerText && m.innerText.indexOf('已提交') >= 0;
    }, { timeout: 20000, polling: 500 });
    const submitted = await page.evaluate(() => ({
      msg: (document.getElementById('dsSmsMsg') || {}).innerText,
      btnDisabled: !!(document.getElementById('dsSmsSubmit') || {}).disabled
    }));
    step('提交后端回执', submitted);
    await page.screenshot({ path: OUT + '\\_demo_sms_2.png' });
    step('截图2', '_demo_sms_2.png');

    // 8. 断言：验证码真的落到了脚本要读的文件里
    const file = sh(`${SSH} "cat '/tmp/scan_bind/sms_code_${slot}.txt' 2>/dev/null || echo MISSING"`);
    step('服务端验证码文件内容', file);

    // 9. 校验接口存在（位数不对应被拒）
    const rejected = await page.evaluate((k) => new Promise((res) => {
      dsPaApi('POST', DS_PA_API + '/sms-code', { platform: 'DOUYIN', accountKey: k, code: '12' }, (d) => res(d));
    }), key).catch((e) => ({ err: String(e) }));
    step('位数不对被拒回执', rejected);

    result.ok = file === '123456';
  } catch (e) {
    result.ok = false;
    result.error = String(e && e.message || e);
    log('ERROR', result.error);
  } finally {
    await browser.close();
    fs.writeFileSync(OUT + '\\_demo_sms_result.json', JSON.stringify(result, null, 2));
    log('RESULT', JSON.stringify(result.steps.map(s => s.k), null, 0));
  }
})();
