// miniprogram-ci 上传脚本（1.0.94）
const ci = require('miniprogram-ci');

const project = new ci.Project({
  appid: 'wx9f54c7127b829f57',
  type: 'miniProgram',
  projectPath: 'D:\\workspace-java\\lenscabin-platform\\lenscabin-miniapp',
  privateKeyPath: 'D:\\workspace-java\\lenscabin-platform\\private.wx9f54c7127b829f57.key',
  ignores: ['node_modules/**/*', '**/*.bak*/**', '**/*.sql/**', '**/*.log/**',
    'custom-tab-bar-hidden-test/**', 'custom-tab-bar.bak-*/**', 'upload_history.log']
});

ci.upload({
  project,
  version: '1.0.98',
  desc: '24 页视觉重设计全量上线：①统一米白底 #f8f7f5 + 墨黑 #1a1a1a + 砖红 #b3322a，卡片改 28rpx 圆角 + 双层阴影（去灰边框）；②AI 试戴全流程重做——罗马数字步骤条、白卡参数 chip、未选性别主按钮禁用态、点「拍照试戴」自动 5 秒倒计时拍摄、分析中/脸型卡/试戴中/出图评分四态；③新增独立微信授权页 pages/wx-auth（原扫码试戴内嵌弹窗迁出，头像昵称自动带出）；④删除试戴充值页与试镜舱确认页，「我的」会员码只保留一个且默认收起；⑤修复 tryon.wxss 注释内 */ 提前闭合导致的 WXSS 编译失败。',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
