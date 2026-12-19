/**
 * utils/share-cover.js —— 小程序分享卡片封面统一读取
 *
 * 2026-10-22 起，分享封面由「门店后台 → 工厂店装修 → 页面装修」下发，四个入口共用同一张：
 *   首页 index / 知遇会员邀请 zhiyu-promo / AI 试戴推广 scan-tryon / 裂变活动 fission
 *
 * ★ 规矩 95：imageUrl 只认网络图片 URL，base64 与本地临时文件真机转发必然红感叹号。
 *   所以这里只接受 http(s) 开头的地址，其余一律当没配。
 *
 * ★ 兜底策略：接口慢/失败/后台没配 → 用各页自带的 FALLBACK，绝不让卡片缺封面。
 *   因此这里**不阻塞分享**：命中缓存立即返回，没缓存就先用兜底值，
 *   同时后台静默拉一次接口，下次分享就用上新的（用户无感知）。
 */

var CACHE_KEY = 'lc_share_cover';
var CACHE_TTL = 10 * 60 * 1000; // 10 分钟，够用且不至于后台改了半天不生效

function isNetworkImage(u) {
  return typeof u === 'string' && /^https?:\/\//i.test(u);
}

function readCache() {
  try {
    var o = tt.getStorageSync(CACHE_KEY);
    if (o && o.t && Date.now() - o.t < CACHE_TTL && typeof o.url === 'string') return o.url;
  } catch (e) {}
  return null;
}

function writeCache(url) {
  try {
    tt.setStorageSync(CACHE_KEY, { url: url || '', t: Date.now() });
  } catch (e) {}
}

/**
 * 拿分享封面地址
 * @param {string} fallback 后台没配时用的兜底网络图（可传空串 = 不带封面，走微信自动截图）
 * @returns {string} 网络图 URL，或空串
 */
function get(fallback) {
  var fb = isNetworkImage(fallback) ? fallback : '';
  var cached = readCache();
  if (cached !== null) {
    // 缓存里明确是空串 = 后台已停用，尊重它，但仍用兜底避免卡片空白
    return cached || fb;
  }
  // 首次：先用兜底，后台异步刷新
  refresh();
  return fb;
}

/** 静默拉一次后台配置，写缓存。失败不抛错。 */
function refresh() {
  try {
    var app = getApp();
    var base = (app && app.globalData && app.globalData.apiBase) || 'https://lenscabin.com/api/v1';
    var storeId = (app && app.globalData && app.globalData.storeId) || 1;
    tt.request({
      url: base + '/store/share-config?storeId=' + storeId,
      method: 'GET',
      timeout: 5000,
      success: function (res) {
        var d = (res && res.data) || {};
        if (d.success) {
          var u = isNetworkImage(d.imageUrl) ? d.imageUrl : '';
          writeCache(u);
        }
      },
      fail: function () { /* 拉不到就继续用兜底，不打扰用户 */ }
    });
  } catch (e) {}
}

/** 组装分享对象：自动把封面塞进 imageUrl（只认网络图） */
function applyShare(share, fallback) {
  var s = share || {};
  var cover = get(fallback);
  if (cover) s.imageUrl = cover;
  // 2026-11-17 分享有礼：登录态下所有走本工具的分享路径统一附加 inviter=<userId>，
  // 好友点开并授权成功后分享人自动得 ¥10 券（后端 inviteBy 首次锁定 + 幂等发券）。
  // 没登录不带参数（后端 promoterId 为空不锁关系，不会误绑）。
  try {
    if (s.path && s.path.indexOf('inviter=') === -1) {
      var uid = tt.getStorageSync('userId');
      if (uid) {
        s.path = s.path + (s.path.indexOf('?') === -1 ? '?' : '&') + 'inviter=' + uid;
      }
    }
  } catch (e) { /* 分享本身绝不能被这个参数搞挂 */ }
  return s;
}

module.exports = {
  get: get,
  refresh: refresh,
  applyShare: applyShare,
  isNetworkImage: isNetworkImage,
  FALLBACK: 'https://lenscabin.com/uploads/banners/banner4_share.jpg'
};
