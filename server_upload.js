// 服务器版 miniprogram-ci 上传（1.0.93）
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
  version: '1.0.93',
  desc: '①加工进度改「羊肉串式」步骤条（签子连线 + 节点串起，走过的段与节点点亮；链路长度按配送方式裁剪：快递单 6 段到「已发货」、自提单 5 段到「待取货」）②我的页新增「我的会员码」，按需加载、含重新生成与降级提示③知遇会员分享卡片补封面图（网络图片，修复转发红色感叹号）④知遇会员页访问鉴权（未登录或未购买会员不放行）⑤头像授权隐私指引未就绪时的降级提示',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
