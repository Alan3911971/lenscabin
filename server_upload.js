// 服务器版 miniprogram-ci 上传（1.0.92）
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
  version: '1.0.92',
  desc: '①「加工中」改名「加工进度」，订单详情页新增加工进度条（待确认处方10%/待加工20%/加工中50%/质检完成80%/待取货100%/已发货100%，取后端 processing_status，无数据不显示）②知遇会员分享卡片补封面图（网络图片，修复转发红色感叹号）③知遇会员页访问鉴权（未登录或未购买会员不放行）④头像授权隐私指引未就绪时的降级提示',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
