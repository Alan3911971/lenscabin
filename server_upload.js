// 服务器版 miniprogram-ci 上传（1.0.106）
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
  version: '1.0.106',
  desc: '结算页优惠券三项修复：选券面板标注当前选中项、券行显示券名与抵扣金额、无券时不再显示误导箭头；叠加分享有礼全量（好友授权得10元券、首购得30元券、同手机号多微信合并、分享落地页商城口径、每单限用一券）。',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
