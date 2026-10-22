/**
 * 【真实扫码·只负责开码】登录生产后台 → 抖音「＋新增账号」→ 真实启动服务端扫码 → 等真实二维码 → 截图 → 退出
 *
 * 与 _realrun_douyin.js 的区别：不做长跑轮询（长跑实例会互相写同一批日志/状态文件，实测会打架）。
 * 服务端扫码进程是 nohup python3 独立运行的，本脚本退出后它照样活着、二维码照样有效。
 * 后续（是否触发风控、是否绑定成功）由人用 ssh 看 /tmp/scan_bind_<slot>.log 与标记文件。
 */
const puppeteer = require('puppeteer-core');
const fs = require('fs');

const CHROME = 'C:\\Users\\Administrator\\.agent-browser\\browsers\\chrome-154.0.8037.92\\chrome.exe';
const BASE = 'https://lenscabin.com';
const OUT = 'D:\\workspace-java\\lenscabin-platform';
const STATE_FILE = OUT + '\\_scan_session.json';

const log = (...a) => console.log('[startscan]', new Date().toTimeString().slice(0, 8), ...a);

(async () => {
  const browser = await puppeteer.launch({
    executablePath: CHROME, headless: true,
    args: ['--no-sandbox', '--disable-gpu', '--disable-dev-shm-usage', '--window-size=1440,1100']
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 1100 });
  const out = { ok: false };
  try {
    await page.goto(BASE + '/merchant/login', { waitUntil: 'networkidle2', timeout: 60000 });
    await page.type('input[name="username"]', 'sjdz');
    await page.type('input[name="password"]', 'admin321');
    await Promise.all([page.waitForNavigation({ waitUntil: 'networkidle2', timeout: 60000 }), page.click('button[type="submit"]')]);
    log('登录成功');

    await page.goto(BASE + '/merchant/ai/distribute', { waitUntil: 'networkidle2', timeout: 60000 });
    await page.waitForFunction('typeof dsAddAccount === "function"', { timeout: 30000 });

    await page.evaluate(() => dsAddAccount('DOUYIN'));
    await page.waitForSelector('#dsAddName', { timeout: 15000 });
    const nickname = '真机' + new Date().toTimeString().slice(0, 5).replace(':', '');
    await page.type('#dsAddName', nickname);
    await page.click('#dsAddModal button.btn-primary');
    await page.waitForSelector('#dsScanModal', { timeout: 20000 });
    log('弹窗已打开 备注名=' + nickname);

    const key = await page.evaluate(() => {
      const b = document.querySelector('#dsSmsSubmit');
      const m = b && b.getAttribute('onclick');
      const mm = m && m.match(/dsSubmitSmsCode\('([^']+)','([^']+)'\)/);
      return mm ? mm[2] : null;
    });
    if (!key) throw new Error('未取到 accountKey');
    out.key = key;
    out.slot = key === 'default' ? '抖音' : '抖音__' + key;
    out.nickname = nickname;
    log('slot=' + out.slot);

    await page.waitForFunction(() => {
      const i = document.getElementById('dsScanImg');
      return i && i.naturalWidth > 0 && i.style.display !== 'none';
    }, { timeout: 120000, polling: 1000 });
    const info = await page.evaluate(() => {
      const i = document.getElementById('dsScanImg');
      return { w: i.naturalWidth, h: i.naturalHeight };
    });
    log('二维码已出图', JSON.stringify(info));

    const modal = await page.$('#dsScanModal');
    await modal.screenshot({ path: OUT + '\\_realrun_qr.png' });
    // 同时把二维码单独裁一张大的，方便手机扫
    try {
      const img = await page.$('#dsScanImg');
      const el = await img.boundingBox();
      await page.screenshot({ path: OUT + '\\_qr_big.png', clip: { x: el.x - 6, y: el.y - 6, width: el.width + 12, height: el.height + 12 } });
    } catch (e) { log('大图裁剪失败', String(e).slice(0, 60)); }

    out.ok = true;
    out.qr = info;
    out.at = new Date().toISOString();
    log('截图已保存 _realrun_qr.png / _qr_big.png');
  } catch (e) {
    out.error = String(e && e.message || e);
    log('ERROR', out.error);
  } finally {
    fs.writeFileSync(STATE_FILE, JSON.stringify(out, null, 2));
    await browser.close();
    log('RESULT', JSON.stringify(out));
    process.exit(out.ok ? 0 : 1);
  }
})();
