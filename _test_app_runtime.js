/**
 * 模拟微信小程序运行时，执行 app.js 的 onLaunch（含隐私授权注册）
 * 目的：验证 app.js 改动后不会抛运行时异常导致页面白屏
 */
const fs = require('fs');
const path = require('path');
const vm = require('vm');

// ---- 构造一个足够真实的 wx 对象 ----
const calls = [];
const wx = {
  // 关键：隐私授权 API 必须存在且可调用
  onNeedPrivacyAuthorization: function (cb) {
    calls.push(['onNeedPrivacyAuthorization:register', typeof cb]);
    if (typeof cb !== 'function') throw new Error('onNeedPrivacyAuthorization 回调不是函数');
    // 保存起来，稍后模拟微信触发
    wx.__privacyCb = cb;
  },
  getSystemInfoSync: () => ({ platform: 'devtools', windowWidth: 375, windowHeight: 667 }),
  getMenuButtonBoundingClientRect: () => ({ top: 24, height: 32 }),
  getStorageSync: () => '',
  setStorageSync: () => {},
  removeStorageSync: () => {},
  request: (o) => { calls.push(['request', o.url]); o.fail && o.fail({ errMsg: 'mock' }); },
  showModal: (o) => { calls.push(['showModal', o.title]); o.success && o.success({ confirm: true }); },
  showToast: () => {},
  switchTab: () => {},
  navigateTo: () => {},
  reLaunch: () => {},
  login: (o) => { o.success && o.success({ code: 'mock' }); },
  getPrivacySetting: (o) => { o.success && o.success({ needAuthorization: false }); },
  openPrivacyContract: (o) => { o.success && o.success(); },
  uploadFile: (o) => { o.fail && o.fail({}); },
  getAccountInfoSync: () => ({ miniProgram: { envVersion: 'develop', version: '1.0.96' } }),
  onError: () => {},
  onUnhandledRejection: () => {},
  nextTick: (fn) => fn(),
  canIUse: () => true,
  getUpdateManager: () => ({ onCheckForUpdate: () => {}, onUpdateReady: () => {}, applyUpdate: () => {} }),
};

// ---- 构造 App() 与 getApp() ----
let appInstance = null;
const sandbox = {
  wx,
  console,
  setTimeout,
  clearTimeout,
  setInterval,
  clearInterval,
  module: { exports: {} },
  exports: {},
  require: (m) => {
    // 小程序里 require 相对路径；这里给个宽松替身
    return {};
  },
  App: function (opts) {
    appInstance = opts;
  },
  getApp: () => appInstance,
  Page: function () {},
  Component: function () {},
  getCurrentPages: () => [],
  Date,
  Math,
  JSON,
  String,
  Number,
  Object,
  Array,
  Boolean,
  Error,
  RegExp,
  isNaN,
  parseInt,
  parseFloat,
  encodeURIComponent,
  decodeURIComponent,
};
sandbox.global = sandbox;
sandbox.wx.env = { USER_DATA_PATH: '/tmp' };

const code = fs.readFileSync('lenscabin-miniapp/app.js', 'utf8');

console.log('=== 1. 加载 app.js ===');
try {
  vm.createContext(sandbox);
  vm.runInContext(code, sandbox, { filename: 'app.js' });
  console.log('  加载成功');
} catch (e) {
  console.log('  ★ 加载失败:', e.message);
  console.log(e.stack.split('\n').slice(0, 5).join('\n'));
  process.exit(1);
}

console.log('\n=== 2. App() 是否成功注册 ===');
if (!appInstance) {
  console.log('  ★ App() 未被调用');
  process.exit(1);
}
console.log('  App 实例已注册，方法数:', Object.keys(appInstance).length);

console.log('\n=== 3. 执行 onLaunch() ===');
try {
  appInstance.globalData = appInstance.globalData || {};
  appInstance.onLaunch.call(appInstance, {});
  console.log('  onLaunch 执行成功，无异常');
} catch (e) {
  console.log('  ★ onLaunch 抛异常:', e.message);
  console.log(e.stack.split('\n').slice(0, 8).join('\n'));
  process.exit(1);
}

console.log('\n=== 4. 隐私授权回调是否注册 ===');
const reg = calls.find((c) => String(c[0]).startsWith('onNeedPrivacyAuthorization'));
if (reg) {
  console.log('  PASS 已注册，回调类型 =', reg[1]);
} else {
  console.log('  ★ FAIL 未注册 —— 隐私接口会被微信静默拦截');
  process.exit(1);
}

console.log('\n=== 5. 模拟微信触发隐私授权（用户点同意）===');
try {
  let resolved = null;
  wx.__privacyCb((r) => { resolved = r; }, { referrer: 'getPhoneNumber' });
  console.log('  resolve 结果:', JSON.stringify(resolved));
  if (resolved && resolved.event === 'agree') {
    console.log('  PASS 同意分支正确回传 agree');
  } else {
    console.log('  ★ FAIL 同意分支未正确 resolve');
    process.exit(1);
  }
} catch (e) {
  console.log('  ★ 回调执行异常:', e.message);
  process.exit(1);
}

console.log('\n=== 6. 模拟用户点「暂不使用」（验证不会挂起）===');
// 换一个会走 cancel 分支的 showModal
wx.showModal = (o) => { calls.push(['showModal-cancel', o.title]); o.success && o.success({ confirm: false, cancel: true }); };
try {
  let resolved2 = null;
  wx.__privacyCb((r) => { resolved2 = r; }, { referrer: 'chooseAvatar' });
  console.log('  resolve 结果:', JSON.stringify(resolved2));
  if (resolved2 && resolved2.event === 'disagree') {
    console.log('  PASS 拒绝分支正确回传 disagree（不会永久挂起）');
  } else {
    console.log('  ★ FAIL 拒绝分支未 resolve —— 微信侧会永久挂起');
    process.exit(1);
  }
} catch (e) {
  console.log('  ★ 回调执行异常:', e.message);
  process.exit(1);
}

console.log('\n===== app.js 运行时检查：全部通过 =====');
