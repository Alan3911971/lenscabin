// 服务器版 miniprogram-ci 上传（1.0.94）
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
  version: '1.0.95',
  desc: 'G3 登录态安全修复：登录 token 改由后端签发并校验 HMAC 签名（site_{userId}_{ts}_{sig}），前端不再自拼 site_{userId}_{时间戳} 假 token；覆盖微信静默登录/验证码登录/扫码试戴/我的页/自助机 5 处入口（配套 site-api 已上线，旧 token 兼容期内仍可用）',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
