/* page-goods-add.js —— 商品页「新增商品」抽屉（2027-01-01，LC-APP-GOODS-OPS-0101）
 *
 * 纯增量：不动 page-goods.js 任何业务口径，只新增一次建档写入 + 成功后广播 goods:reload。
 * 数据源（全部走 app-core.js 已登记的真实路径）：
 *   上传  AppApi.aiUploadImage(file)        → POST /merchant/api/app/ai/upload
 *   建档  AppApi.quickCreateProduct(body)   → POST /merchant/api/app/products/quick-create
 * 后端 @RequireAppRole(OPERATOR) + 必填「商品名 / 售价 / 标签照」，
 * 服务端 message 一律原样回显，前端不改写、不吞掉、不预判成功。
 */
(function () {
  'use strict';

  function el(id) { return document.getElementById(id); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function showErr(m) {
    var box = el('gdAddErr');
    if (!box) return;
    if (m) { box.textContent = m; box.hidden = false; }
    else { box.textContent = ''; box.hidden = true; }
  }
  function val(id) { var e = el(id); return e ? String(e.value || '').trim() : ''; }

  var photoUrl = '';
  var busy = false;

  function open() {
    showErr('');
    var mask = el('gdAddMask');
    if (mask) mask.hidden = false;
  }
  function close() {
    var mask = el('gdAddMask');
    if (mask) mask.hidden = true;
  }
  function reset() {
    photoUrl = '';
    for (var i = 0; i < ['gdAddName', 'gdAddPrice', 'gdAddCost', 'gdAddBarcode', 'gdAddNo', 'gdAddBrand'].length; i++) {
      var e = el(['gdAddName', 'gdAddPrice', 'gdAddCost', 'gdAddBarcode', 'gdAddNo', 'gdAddBrand'][i]);
      if (e) e.value = '';
    }
    var prev = el('gdAddPhotoPrev');
    if (prev) { prev.removeAttribute('src'); prev.hidden = true; }
    var tip = el('gdAddPhotoTip');
    if (tip) tip.textContent = '未上传 · 标签照是事后核价的唯一依据';
    showErr('');
  }

  function upload(file) {
    if (!file) return;
    if (typeof AppApi === 'undefined' || !AppApi.aiUploadImage) {
      showErr('上传接口不可用，请刷新页面重试');
      return;
    }
    showErr('');
    var tip = el('gdAddPhotoTip');
    if (tip) tip.textContent = '上传中…';
    AppApi.aiUploadImage(file).then(function (url) {
      photoUrl = url;
      var prev = el('gdAddPhotoPrev');
      if (prev) { prev.src = url; prev.hidden = false; }
      if (tip) tip.textContent = '标签照已上传';
    }).catch(function (err) {
      photoUrl = '';
      if (tip) tip.textContent = '未上传 · 标签照是事后核价的唯一依据';
      showErr((err && err.message) || '标签照上传失败');
    });
  }

  function submit() {
    if (busy) return;
    if (typeof AppApi === 'undefined' || !AppApi.quickCreateProduct) {
      showErr('建档接口不可用，请刷新页面重试');
      return;
    }
    var body = {
      name: val('gdAddName'),
      retailPrice: val('gdAddPrice'),
      tagPhotoUrl: photoUrl,
      type: val('gdAddCat'),
      productCategory: val('gdAddCat'),
      barcode: val('gdAddBarcode'),
      productNo: val('gdAddNo'),
      brand: val('gdAddBrand')
    };
    var cost = val('gdAddCost');
    if (cost) body.costPrice = cost;

    busy = true;
    var btn = el('gdAddSubmit');
    if (btn) { btn.disabled = true; btn.textContent = '建档中…'; }
    showErr('');
    AppApi.quickCreateProduct(body).then(function (r) {
      busy = false;
      if (btn) { btn.disabled = false; btn.textContent = '确认建档'; }
      if (!r || !r.success) {
        showErr((r && (r.message || r.error)) || '建档失败');
        return;
      }
      toast(r.message || '已建档，可直接开单');
      close();
      reset();
      try {
        document.dispatchEvent(new CustomEvent('goods:reload'));
      } catch (e) {
        if (typeof AppGo === 'function') AppGo('goods.html#s-goods');
      }
    }).catch(function (err) {
      busy = false;
      if (btn) { btn.disabled = false; btn.textContent = '确认建档'; }
      showErr((err && err.message) || '建档失败，请重试');
    });
  }

  document.addEventListener('click', function (e) {
    if (!e || !e.target || !e.target.closest) return;
    var t = e.target;
    if (t.closest('#gdAddBtn')) { e.preventDefault(); open(); return; }
    if (t.closest('#gdAddClose') || t.id === 'gdAddMask') { e.preventDefault(); close(); return; }
    if (t.closest('#gdAddPhotoBtn')) {
      e.preventDefault();
      var f = el('gdAddPhoto');
      if (f) f.click();
      return;
    }
    if (t.closest('#gdAddSubmit')) { e.preventDefault(); submit(); }
  });

  document.addEventListener('change', function (e) {
    if (e && e.target && e.target.id === 'gdAddPhoto') {
      var f = e.target;
      upload(f.files && f.files[0]);
      f.value = '';
    }
  });

  document.addEventListener('keydown', function (e) {
    if (e && e.key === 'Escape') close();
  });
})();
