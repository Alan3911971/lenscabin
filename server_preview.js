// 服务器 preview：验证 1.0.85 代码微信端编译
const ci = require('/opt/lenscabin/miniapp-ci/node_modules/miniprogram-ci');

const project = new ci.Project({
  appid: 'wx9f54c7127b829f57',
  type: 'miniProgram',
  projectPath: '/opt/lenscabin/miniapp-ci/lenscabin-platform/lenscabin-miniapp',
  privateKeyPath: '/opt/lenscabin/miniapp-ci/lenscabin-platform/private.wx9f54c7127b829f57.key',
  ignores: ['node_modules/**/*']
});

ci.preview({
  project,
  desc: 'CI诊断-服务器预览编译验证 1.0.85',
  version: '1.0.85',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true },
  robot: 1
}).then(res => {
  console.log('SERVER_PREVIEW_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('SERVER_PREVIEW_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
