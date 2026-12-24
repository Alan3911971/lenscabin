/*!
 * 商家后台图片加载失败统一兜底（2026-12-22 像素君）
 * 背景：线上排查发现两类历史图片失效——
 *   1) 早期试戴记录引用火山引擎临时签名 URL（X-Tos-Expires=86400），签名已过期返回 403；
 *   2) 个别运营图片文件缺失（如 /uploads/cs/butler-qr.png）返回 404。
 * 原图无法凭空恢复，至少不再让用户看到浏览器裂图 / 空白，而是给出可读说明。
 * 用法：在 layout :: baseHead 引入一次，捕获阶段监听，覆盖静态与 JS 动态插入的 <img>。
 */
(function () {
  if (window.__lcImageFallbackInstalled) return;
  window.__lcImageFallbackInstalled = true;
  window.__lcBrokenImages = window.__lcBrokenImages || [];

  function esc(s) {
    return String(s || '').replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  function placeholder(label, small) {
    var w = small ? 48 : 240, h = small ? 48 : 160;
    var svg;
    if (small) {
      svg = '<svg xmlns="http://www.w3.org/2000/svg" width="48" height="48" viewBox="0 0 48 48">'
        + '<rect width="48" height="48" rx="8" fill="#EEF3F1"/>'
        + '<path d="M12 32l8-9 6 6 4-4 6 7z" fill="#B6C8C2"/>'
        + '<circle cx="18" cy="16" r="3" fill="#B6C8C2"/></svg>';
    } else {
      svg = '<svg xmlns="http://www.w3.org/2000/svg" width="240" height="160" viewBox="0 0 240 160">'
        + '<rect width="240" height="160" rx="10" fill="#F2F6F4"/>'
        + '<rect x="0.5" y="0.5" width="239" height="159" rx="10" fill="none" stroke="#DCE8E3"/>'
        + '<g transform="translate(96,44)" fill="none" stroke="#A8C0B8" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round">'
        + '<rect x="0" y="0" width="48" height="38" rx="5"/>'
        + '<circle cx="14" cy="13" r="4"/>'
        + '<path d="M4 32l13-13 9 9 7-6 11 10"/></g>'
        + '<text x="120" y="110" text-anchor="middle" font-family="system-ui,-apple-system,sans-serif" font-size="14" fill="#6E8A82">'
        + esc(label) + '</text></svg>';
    }
    return 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg);
  }

  function labelFor(src) {
    if (/X-Tos-Date=|X-Tos-Signature=|tos-cn-beijing/.test(src)) return '原图已过期';
    if (/butler-qr|qrcode|qr[_-]/i.test(src)) return '二维码待更新';
    return '图片暂不可用';
  }

  function handle(img) {
    if (!img || img.tagName !== 'IMG' || img.getAttribute('data-lc-fallback')) return;
    var src = img.getAttribute('src') || img.currentSrc || '';
    if (!src || src.indexOf('data:image/') === 0) return;
    // 已有页面自定义 onerror 的，交由原逻辑处理，避免双重替换
    if (img.getAttribute('onerror')) return;
    window.__lcBrokenImages.push({ src: src, at: new Date().toISOString() });
    img.setAttribute('data-lc-failed-src', src);
    img.setAttribute('data-lc-fallback', '1');
    var box = img.getBoundingClientRect();
    var small = (box.width > 0 && box.width <= 56) || (box.height > 0 && box.height <= 56);
    img.src = placeholder(labelFor(src), small);
  }

  document.addEventListener('error', function (e) {
    if (e.target && e.target.tagName === 'IMG') handle(e.target);
  }, true);

  // 补扫：脚本在 head 执行时，Body 中部分图片可能已加载失败
  document.addEventListener('DOMContentLoaded', function () {
    document.querySelectorAll('img').forEach(function (img) {
      if (img.complete && img.naturalWidth === 0) handle(img);
    });
  });
})();
