// 服务器版 miniprogram-ci 上传（1.0.99）
const ci = require('/opt/lenscabin/miniapp-ci/node_modules/miniprogram-ci');

const project = new ci.Project({
  appid: 'wx9f54c7127b829f57',
  type: 'miniProgram',
  projectPath: '/opt/lenscabin/miniapp-ci/lenscabin-platform/lenscabin-miniapp',
  privateKeyPath: '/opt/lenscabin/miniapp-ci/lenscabin-platform/private.wx9f54c7127b829f57.key',
  ignores: ['node_modules/**/*']
});

ci.upload({
  project,
  version: '1.0.99',
  desc: '恢复试镜舱扫码授权落地页 pages/kiosk-confirm（10-23 误删导致试戴机扫码后无承接页、iPad 卡在登录页）：①重新加回该页四个文件并在 app.json 注册（24→25 页）；②逻辑照旧——解析小程序码 scene=kiosk:{sessionId}，wx.login 换 code 后调 /kiosk/session/{id}/confirm，成功后静默登录小程序并回首页，试戴机端同步进入试戴；③其余 24 页与业务逻辑零改动。',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
