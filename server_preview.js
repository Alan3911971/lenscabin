// 服务器 preview：生成真机预览二维码（1.0.98 全站视觉重设计）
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
  desc: '1.0.98 全站视觉重设计预览',
  version: '1.0.98',
  setting: { es6: true, minify: false, es7: true },
  qrcodeFormat: 'image',
  qrcodeOutputDest: '/tmp/qrcode-1098.jpg',
  pagePath: 'pages/index/index',
  robot: 1
}).then(res => {
  console.log('SERVER_PREVIEW_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('SERVER_PREVIEW_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
