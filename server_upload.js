// 服务器版 miniprogram-ci 上传（1.0.109）
const ci = require('/opt/lenscabin/miniapp-ci/node_modules/miniprogram-ci');

const project = new ci.Project({
  appid: 'wx9f54c7127b829f57',
  type: 'miniProgram',
  projectPath: '/opt/lenscabin/miniapp-ci/lenscabin-platform/lenscabin-miniapp',
  privateKeyPath: '/opt/lenscabin/miniapp-ci/lenscabin-platform/private.wx9f54c7127b829f57.key',
  ignores: ['node_modules/**/*', '**/*.bak*/**', '**/*.sql/**', '**/*.log/**',
    'custom-tab-bar-hidden-test/**', 'custom-tab-bar.bak-*/**', 'upload_history.log']
});

ci.upload({
  project,
  version: '1.0.109',
  desc: '各门店小程序口径跟随进店门店：修售后退款单挂错店（原先写死平台店，改取订单所属门店），商品页装修与试戴参数也改为跟随扫码进店的门店，二级店不再显示旗舰店口径。',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
