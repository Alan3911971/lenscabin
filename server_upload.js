// 服务器版 miniprogram-ci 上传（1.0.97）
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
  version: '1.0.97',
  desc: '门店装修+登录授权修复：①新增 utils/share-cover.js 统一读取「门店后台→店铺装修→页面装修」下发的小程序分享封面，首页/知遇会员邀请/AI试戴推广/裂变活动四个分享入口接入，修复首页转发卡片被 5:4 裁切导致只显示一半（封面仅接受 https 网络图，后台未配置时回退 banner4_share.jpg）；②修正隐私授权 API 名与协议未勾选时的红框提示；③修复 logging 死锁导致授权按钮点击无反应。',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
