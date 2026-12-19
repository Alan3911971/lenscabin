// 本机 miniprogram-ci preview：验证代码微信端编译（诊断 CI 上传不入库问题）
const ci = require('D:/workspace-java/lenscabin-platform/node_modules/miniprogram-ci');

const project = new ci.Project({
  appid: 'wx9f54c7127b829f57',
  type: 'miniProgram',
  projectPath: 'D:/workspace-java/lenscabin-platform/lenscabin-miniapp',
  privateKeyPath: 'D:/workspace-java/lenscabin-platform/private.wx9f54c7127b829f57.key',
  ignores: ['node_modules/**/*']
});

ci.preview({
  project,
  desc: 'CI诊断-预览编译验证 1.0.85',
  version: '1.0.85',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true },
  robot: 1
}).then(res => {
  console.log('PREVIEW_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('PREVIEW_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
