// 服务器版 miniprogram-ci 上传（1.0.102）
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
  version: '1.0.105',
  desc: '分享有礼新增：好友首次购买成功后分享人再得30元无门槛券（与授权登录得10元券并行，各发各的）；分享卡片落地页改为商城首页口径（原先标题写AI试戴，好友误以为是试戴工具）；结算页每次下单限用一张优惠券；同手机号绑定多个微信号在后台合并为同一条会员记录且两个微信都能正常登录。',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
