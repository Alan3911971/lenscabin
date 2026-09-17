#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""products.html: 描述区加插入图片按钮 + 粘贴图片支持 + 编辑回显描述（正则版）"""
import io, re

p = r"mod-merchant\src\main\resources\templates\merchant\products.html"
s = io.open(p, encoding="utf-8").read()

# 1. 描述区改造（正则：label 商品描述 + 紧跟的 textarea）
pat = re.compile(r'(<label class="form-label small">商品描述</label>\s*)(<textarea name="description"[^>]*></textarea>)', re.S)
m = pat.search(s)
assert m, "desc area not found"
new = (m.group(1)
       + '\n              <div class="mb-1 d-flex gap-2 align-items-center">\n'
       + '                <button type="button" class="btn btn-sm btn-outline-primary" onclick="insertDescImage()"><i class="fas fa-image me-1"></i>插入图片</button>\n'
       + '                <span class="text-muted" style="font-size:12px">支持 Ctrl+V 直接粘贴图片</span>\n'
       + '              </div>\n'
       + '              <textarea name="description" id="descriptionInput" class="form-control form-control-sm" rows="4" placeholder="简短介绍商品，可直接粘贴图片"></textarea>')
s = s[:m.start()] + new + s[m.end():]

# 2. 编辑弹窗回显 description
old2 = "document.getElementById('priceInput').value = p.price || '0';"
assert old2 in s, "edit fill anchor not found"
new2 = old2 + "\n\n\n      var descEl = document.getElementById('descriptionInput');\n\n\n      if (descEl) descEl.value = p.description || '';"
s = s.replace(old2, new2, 1)

# 3. 追加 JS
append = r'''

/* 商品描述：插入图片（按钮选择 / Ctrl+V 粘贴） */
function insertDescImage() {
  var input = document.createElement('input');
  input.type = 'file';
  input.accept = 'image/*';
  input.onchange = function() {
    if (!this.files || !this.files.length) return;
    var fd = new FormData();
    fd.append('file', this.files[0]);
    fetch('/merchant/media/upload', { method: 'POST', body: fd })
      .then(function(r) { return r.json(); })
      .then(function(d) {
        if (d.url) insertDescHtml('<img src="' + d.url + '" alt="商品图片" style="max-width:100%;border-radius:8px;margin:8px 0">');
        else alert('图片上传失败');
      }).catch(function(e) { alert('图片上传失败：' + e.message); });
  };
  input.click();
}

function insertDescHtml(html) {
  var ta = document.getElementById('descriptionInput');
  if (!ta) return;
  var start = ta.selectionStart != null ? ta.selectionStart : ta.value.length;
  var end = ta.selectionEnd != null ? ta.selectionEnd : ta.value.length;
  var prefix = '';
  if (ta.value.length > 0 && ta.value.charAt(end - 1) !== '\n') prefix = '\n';
  ta.value = ta.value.slice(0, start) + prefix + html + '\n' + ta.value.slice(end);
}

function bindDescPaste() {
  var ta = document.getElementById('descriptionInput');
  if (!ta) return;
  ta.addEventListener('paste', function(e) {
    var items = (e.clipboardData || {}).items || [];
    var imgItem = null;
    for (var i = 0; i < items.length; i++) {
      if (items[i].type && items[i].type.indexOf('image') === 0) { imgItem = items[i]; break; }
    }
    if (!imgItem) return;
    e.preventDefault();
    var file = imgItem.getAsFile();
    if (!file) return;
    var fd = new FormData();
    fd.append('file', file);
    fetch('/merchant/media/upload', { method: 'POST', body: fd })
      .then(function(r) { return r.json(); })
      .then(function(d) {
        if (d.url) insertDescHtml('<img src="' + d.url + '" alt="商品图片" style="max-width:100%;border-radius:8px;margin:8px 0">');
        else alert('图片上传失败');
      }).catch(function(err) { alert('图片上传失败：' + err.message); });
  });
}
if (document.readyState === 'loading') { document.addEventListener('DOMContentLoaded', bindDescPaste); }
else { bindDescPaste(); }
'''
s = s.rstrip() + "\n" + append
io.open(p, "w", encoding="utf-8", newline="").write(s)
print("OK")
