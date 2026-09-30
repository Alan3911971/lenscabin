// miniprogram-ci 上传脚本（1.0.77）
const ci = require('miniprogram-ci');

const project = new ci.Project({
  appid: 'wx9f54c7127b829f57',
  type: 'miniProgram',
  projectPath: 'D:\\workspace-java\\lenscabin-platform\\lenscabin-miniapp',
  privateKeyPath: 'D:\\workspace-java\\lenscabin-platform\\private.wx9f54c7127b829f57.key',
  ignores: ['node_modules/**/*']
});

ci.upload({
  project,
  version: '1.0.77',
  desc: '试戴成功推荐更多眼镜可继续试戴；提交订单首次自动读取后台收货地址；提交订单先微信授权登录再提示填地址',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
