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
  version: '1.0.101',
  desc: '分享有礼上线：登录后将小程序分享给好友，好友授权登录成功即自动获得一张10元无门槛奖励券（上不封顶，同一好友仅计一次）。我的服务新增「分享有礼」入口（邀请记录+规则+一键分享）；所有页面分享卡片自动携带邀请人标识；奖励券实时到账，下单可直接抵扣。',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
