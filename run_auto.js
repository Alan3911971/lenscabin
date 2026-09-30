// 连接微信开发者工具，打开首页，读取运行数据/console/截图
const automator = require('miniprogram-automator');
const fs = require('fs');

(async () => {
  const miniProgram = await automator.launch({
    projectPath: 'D:/workspace-java/lenscabin-platform/lenscabin-miniapp',
    cliPath: 'D:/Program Files (x86)/Tencent/微信web开发者工具/cli.bat',
    port: 9420,
    timeout: 60000
  });
  console.log('[launch] ok');

  miniProgram.on('console', (msg) => {
    console.log('[console]', msg && msg.message ? msg.message : JSON.stringify(msg));
  });

  // 重新打开首页
  const page = await miniProgram.reLaunch('/pages/index/index');
  console.log('[open] index ok, route=' + page.path);

  // 等待数据加载
  await new Promise(r => setTimeout(r, 6000));

  // 读取页面数据
  try {
    const data = await page.data();
    const keys = ['hotProducts', 'newProducts', 'recommendProducts', 'categories', 'banners', 'showHot', 'showNew', 'showRecommend', 'aiTryon'];
    const summary = {};
    keys.forEach(k => {
      const v = data[k];
      if (Array.isArray(v)) summary[k] = v.length;
      else summary[k] = v;
    });
    console.log('[data-summary]', JSON.stringify(summary));
    if (data.hotProducts && data.hotProducts.length) {
      console.log('[hot-0]', JSON.stringify(data.hotProducts[0]).substring(0, 300));
    }
  } catch (e) {
    console.log('[data-error]', e.message);
  }

  // 截图首页
  try {
    const shot = await page.screenshot();
    fs.writeFileSync('D:/workspace-java/lenscabin-platform/auto_home.png', shot);
    console.log('[shot] saved auto_home.png ' + shot.length + ' bytes');
  } catch (e) {
    console.log('[shot-error]', e.message);
  }

  await miniProgram.close();
  console.log('[done]');
})().catch(e => {
  console.error('[FAIL]', e && e.message ? e.message : e);
  process.exit(1);
});
