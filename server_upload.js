// 服务器版 miniprogram-ci 上传（1.0.111）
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
  version: '1.0.111',
  desc: '首页装修支持按区块编辑文案：标题/副标题/描述/标签/搜索提示/更多按钮，以及列表项名称与数量（分类、品牌墙、统计、评价、服务特点、商品名与价格）；商品区块按后台拖拽的标题与商品项渲染，主视觉轮播按每张图显示各自标题与描述。与商家后台「小程序首页 → 文案编辑」同源。',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
