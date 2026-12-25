// 服务器版 miniprogram-ci 上传（1.0.110）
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
  version: '1.0.110',
  desc: '首页装修支持 17 类真实区块（新增门店入口/活动横幅/搜索栏/主视觉轮播/数据统计/分类宫格/AI试戴），支持隐藏过滤与图片更换；与商家后台小程序首页详情拖拽同源。',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
