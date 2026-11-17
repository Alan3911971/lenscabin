// 服务器版 miniprogram-ci 上传（1.0.99）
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
  version: '1.0.100',
  desc: '我的页统计五缺陷修复（LC-MP-COUNTER-1117）：①我的页试戴次数/优惠券数/积分改走后端统一统计接口 /member/stats（token 鉴权，一次补齐，原为前端写死 0）；②优惠券页弃用本地 5 张演示假券，改调真实卡券接口 /coupons（状态后端判定，过期券不再混入可用）；③积分商城与我的页积分同源（lc_store_member.points），签到/兑换走后端原子落账（/points/sign 当日幂等 +5、/points/exchange 带余额守卫防负积分）；④会员中心累计消费弃用写死 ¥5280，按已支付订单真实汇总，等级按消费门槛动态判定；⑤试戴记录页登录态下只查自己的记录（原按门店查会看到全店记录）。',
  setting: { es6: true, minify: true, es7: true, minifyWXSS: true }
}).then(res => {
  console.log('UPLOAD_OK');
  console.log(JSON.stringify(res));
}).catch(err => {
  console.error('UPLOAD_FAIL');
  console.error(err && err.message ? err.message : JSON.stringify(err));
  process.exit(1);
});
