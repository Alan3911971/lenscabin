
(function () {
  var KEY = 'lenscabinAiMode';
  var mode = 'real';
  try { mode = localStorage.getItem(KEY) || 'real'; } catch (e) {}
  var API = '/merchant/api/ai/member';
  var D = null, EDIT_ID = null, REMOVE_ID = null;

  function $(s, r) { return (r || document).querySelector(s); }
  function $$(s, r) { return Array.prototype.slice.call((r || document).querySelectorAll(s)); }
  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"]/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c];
    });
  }
  function toast(msg) { if (window.showToast) window.showToast(msg); }
  function modal(id, show) {
    var el = document.getElementById(id);
    if (!el) return;
    el.style.display = show ? 'flex' : 'none';
  }
  function txt(id, text) {
    var f = document.getElementById(id);
    if (!f) return;
    f.textContent = text;
    f.className = (text.indexOf('失败') >= 0 || text.indexOf('错误') >= 0) ? 'demo' : 'real';
  }
  /** 按可见文字定位按钮（原版按钮没有 id，只能这样定位，避免改动原版 HTML） */
  function btnIn(rootId, text) {
    var root = document.getElementById(rootId);
    if (!root) return null;
    var bs = root.getElementsByTagName('button');
    for (var i = 0; i < bs.length; i++) {
      if ((bs[i].textContent || '').trim() === text) return bs[i];
    }
    return null;
  }

  function post(path, params) {
    var body = new URLSearchParams();
    for (var k in params) { if (Object.prototype.hasOwnProperty.call(params, k)) body.append(k, params[k]); }
    return fetch(path, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: body.toString()
    }).then(function (r) { return r.json(); }).catch(function (e) {
      return { success: false, error: String(e) };
    });
  }

  function findMember(id) {
    if (!D || !D.members) return null;
    for (var i = 0; i < D.members.length; i++) {
      if (String(D.members[i].id) === String(id)) return D.members[i];
    }
    return null;
  }

  /* ---------- 渲染 ---------- */

  function renderMembers(list) {
    var tb = $('#panel-members tbody');
    if (!tb) return;
    if (!list || !list.length) {
      tb.innerHTML = '<tr><td colspan="6" style="padding:20px 0;text-align:center;color:#71717a;font-size:13px;">'
        + '本门店暂无成员</td></tr>';
      return;
    }
    var html = '';
    for (var i = 0; i < list.length; i++) {
      var m = list[i];
      var color = m.active ? '#2563eb' : '#d4d4d8';
      html += '<tr style="border-bottom:1px solid #f4f4f5;">'
        + '<td style="padding:16px 0;"><div style="display:flex;align-items:center;gap:12px;">'
        + '<div style="width:40px;height:40px;background:' + color + ';border-radius:50%;display:flex;'
        + 'align-items:center;justify-content:center;color:#fff;font-weight:600;">' + esc((m.name || '?').charAt(0)) + '</div>'
        + '<div><div style="font-weight:500;color:#09090b;">' + esc(m.name) + '</div>'
        + '<div style="font-size:12px;color:#71717a;">' + esc(m.role) + (m.wxBound ? ' · 微信已绑定' : '') + '</div></div></div></td>'
        + '<td style="padding:16px 0;color:#374151;">' + esc(m.phone) + '</td>'
        + '<td style="padding:16px 0;"><span class="badge" style="background:#f4f4f5;color:#374151;'
        + 'border:1px solid #e4e4e7;">' + esc(m.role) + '</span></td>'
        + '<td style="padding:16px 0;">' + (m.active
            ? '<span class="badge badge-success">正常</span>'
            : '<span class="badge badge-warning">已停用</span>') + '</td>'
        + '<td style="padding:16px 0;color:#71717a;">' + esc(m.joined) + '</td>'
        + '<td style="padding:16px 0;">'
        + '<button data-act="edit" data-id="' + m.id + '" style="padding:4px 12px;background:#f4f4f5;color:#374151;'
        + 'border:none;border-radius:6px;font-size:12px;cursor:pointer;margin-right:4px;">编辑</button>'
        + '<button data-act="toggle" data-id="' + m.id + '" style="padding:4px 12px;background:'
        + (m.active ? '#fef2f2;color:#ef4444' : '#dcfce7;color:#16a34a')
        + ';border:none;border-radius:6px;font-size:12px;cursor:pointer;">' + (m.active ? '停用' : '启用') + '</button>'
        + '</td></tr>';
    }
    tb.innerHTML = html;
    $$('button[data-act]', tb).forEach(function (b) {
      b.onclick = function () {
        var id = b.getAttribute('data-id');
        if (b.getAttribute('data-act') === 'edit') openEdit(id);
        else toggleMember(id);
      };
    });
  }

  function renderBinds(list) {
    var tb = $('#panel-wx tbody');
    if (!tb) return;
    if (!list || !list.length) {
      tb.innerHTML = '<tr><td colspan="6" style="padding:20px 0;text-align:center;color:#71717a;font-size:13px;">'
        + '暂无微信绑定记录<br><span style="font-size:12px;">员工在公众号发送「绑定 手机号」后会自动出现在这里</span></td></tr>';
      return;
    }
    var html = '';
    for (var i = 0; i < list.length; i++) {
      var b = list[i];
      html += '<tr style="border-bottom:1px solid #f4f4f5;">'
        + '<td style="padding:14px 0;font-weight:500;color:#09090b;">' + esc(b.name) + '</td>'
        + '<td style="padding:14px 0;color:#374151;">' + esc(b.phone) + '</td>'
        + '<td style="padding:14px 0;color:#71717a;font-size:12px;">' + esc(b.openid) + '</td>'
        + '<td style="padding:14px 0;">' + (b.on
            ? '<span class="badge badge-success">已绑定</span>'
            : '<span class="badge" style="background:#f4f4f5;color:#71717a;">已解绑</span>') + '</td>'
        + '<td style="padding:14px 0;color:#71717a;">' + esc(b.bindAt) + '</td>'
        + '<td style="padding:14px 0;">' + (b.on
            ? '<button data-act="unbind" data-id="' + b.id + '" style="padding:4px 12px;background:#fef2f2;'
              + 'color:#ef4444;border:none;border-radius:6px;font-size:12px;cursor:pointer;">解绑</button>'
            : '<span style="font-size:12px;color:#a1a1aa;">—</span>') + '</td></tr>';
    }
    tb.innerHTML = html;
    $$('button[data-act="unbind"]', tb).forEach(function (b) {
      b.onclick = function () { unbind(b.getAttribute('data-id')); };
    });
  }

  function renderStats(st) {
    var box = document.getElementById('aiMemberStat');
    if (!box) {
      var f = document.getElementById('aiModeFlag');
      box = document.createElement('span');
      box.id = 'aiMemberStat';
      box.style.cssText = 'margin-left:8px;font-size:12px;color:#8a94a6;font-weight:400';
      if (f && f.parentNode) f.parentNode.insertBefore(box, f.nextSibling);
      else document.body.appendChild(box);
    }
    if (!st) { box.textContent = ''; return; }
    box.textContent = '成员 ' + st.total + ' · 在职 ' + st.active + ' · 已绑微信 ' + st.bound;
  }

  /* ---------- 动作 ---------- */

  function openEdit(id) {
    var m = findMember(id);
    if (!m) return;
    EDIT_ID = id;
    var root = document.getElementById('editMemberModal');
    if (root) {
      var inp = root.getElementsByTagName('input')[0];
      if (inp) inp.value = m.name || '';
      var sel = root.getElementsByTagName('select')[0];
      if (sel) sel.value = m.roleCode || '';
    }
    modal('editMemberModal', true);
  }

  function saveEdit() {
    if (!EDIT_ID) { modal('editMemberModal', false); return; }
    var root = document.getElementById('editMemberModal');
    var name = '', role = '';
    if (root) {
      var inp = root.getElementsByTagName('input')[0];
      var sel = root.getElementsByTagName('select')[0];
      if (inp) name = inp.value;
      if (sel) role = sel.value;
    }
    if (!name.trim()) { toast('请填写成员名称'); return; }
    post(API + '/save', { id: EDIT_ID, realName: name, role: role }).then(function (j) {
      if (j && j.success) { toast(j.message || '已保存'); modal('editMemberModal', false); load(); }
      else toast('保存失败：' + ((j && j.error) || '未知错误'));
    });
  }

  function toggleMember(id) {
    var m = findMember(id);
    if (!m) return;
    var on = !m.active;
    if (!on && !confirm('停用「' + m.name + '」？\n\n停用后该成员无法登录后台。'
      + '记录会保留，可随时重新启用（不做物理删除，避免丢失历史归属）。')) return;
    post(API + '/status', { id: id, enable: on ? 'true' : 'false' }).then(function (j) {
      if (j && j.success) { toast(j.message || '已更新'); load(); }
      else toast('操作失败：' + ((j && j.error) || '未知错误'));
    });
  }

  function unbind(id) {
    if (!confirm('解除该员工的微信绑定？\n\n解绑后需要重新发送「绑定 手机号」才能恢复。')) return;
    post(API + '/wx/unbind', { id: id }).then(function (j) {
      if (j && j.success) { toast(j.message || '已解绑'); load(); }
      else toast('解绑失败：' + ((j && j.error) || '未知错误'));
    });
  }

  function invite() {
    var root = document.getElementById('inviteModal');
    if (!root) return;
    var ins = root.getElementsByTagName('input');
    var sel = root.getElementsByTagName('select')[0];
    var phone = ins[0] ? ins[0].value.trim() : '';
    var name = ins[1] ? ins[1].value.trim() : '';
    var role = sel ? sel.value : 'GUIDE';
    if (!phone) { toast('请填写手机号'); return; }
    if (!/^1[3-9]\d{9}$/.test(phone)) { toast('手机号格式不正确'); return; }
    post(API + '/save', { username: phone, phone: phone, realName: name || phone, role: role })
      .then(function (j) {
        if (j && j.success) {
          modal('inviteModal', false);
          alert('成员已创建\n\n登录账号：' + phone + '\n初始密码：' + (j.initPassword || '123456')
            + '\n\n请告知本人尽快登录并修改密码（首次登录会强制修改）。');
          load();
        } else {
          toast('创建失败：' + ((j && j.error) || '未知错误'));
        }
      });
  }

  /** 真实角色枚举写回弹窗下拉（原版 option 是 editor/admin/viewer，与库内真实枚举不符） */
  function fillRoles() {
    /* 注意：这里不能写成「紧挨着的两个左中括号」开头的数组字面量 —— 那种写法会被 Thymeleaf 当内联表达式，把整段脚本吞掉（2026-10-11 线上实锤） */
    var map = [];
    map.push(['GUIDE', '导购']);
    map.push(['OPTICIAN', '验光师']);
    map.push(['MANAGER', '店长']);
    map.push(['STORE_ADMIN', '门店管理员']);
    if (D && D.roles && D.roles.length) {
      var real = [];
      for (var i = 0; i < D.roles.length; i++) real.push([D.roles[i].code, D.roles[i].name]);
      map = real;
    }
    ['editMemberModal', 'inviteModal'].forEach(function (id) {
      var root = document.getElementById(id);
      if (!root) return;
      var sel = root.getElementsByTagName('select')[0];
      if (!sel) return;
      sel.innerHTML = '';
      for (var i = 0; i < map.length; i++) {
        var o = document.createElement('option');
        o.value = map[i][0];
        o.textContent = map[i][1];
        sel.appendChild(o);
      }
    });
  }

  /** 原版文案是按「短信邀请 / 不可撤销」写的，与真实实现不符，必须改成实话 */
  function fixCopy() {
    // 顶部「共 N 名成员」原版写死 3，改成真实人数
    if (D && D.stats) {
      var ds = document.getElementsByTagName('div');
      for (var k = 0; k < ds.length; k++) {
        if ((ds[k].textContent || '').indexOf('名成员') >= 0
            && ds[k].getElementsByTagName('span').length === 1) {
          ds[k].getElementsByTagName('span')[0].textContent = D.stats.total;
          break;
        }
      }
    }
    var root = document.getElementById('inviteModal');
    if (root) {
      for (var i = 0; i < root.getElementsByTagName('div').length; i++) {
        var d = root.getElementsByTagName('div')[i];
        if ((d.textContent || '').indexOf('短信') >= 0 && d.children.length === 0) {
          d.textContent = '将直接创建成员账号并生成初始密码（系统未接短信通道，请手动告知本人）';
          break;
        }
      }
    }
    // 原版编辑弹窗预填了「张运营」，不清掉会让人以为还能编辑那个不存在的演示成员
    var em = document.getElementById('editMemberModal');
    if (em) {
      var ei = em.getElementsByTagName('input')[0];
      if (ei) ei.value = '';
    }
    var rm = document.getElementById('removeMemberModal');
    if (rm) {
      for (var j = 0; j < rm.getElementsByTagName('div').length; j++) {
        var d2 = rm.getElementsByTagName('div')[j];
        if ((d2.textContent || '').indexOf('不可撤销') >= 0 && d2.children.length === 0) {
          d2.textContent = '停用后该成员将无法登录后台。记录保留，可随时重新启用（不做物理删除）。';
          break;
        }
      }
    }
  }

  function bindPageButtons() {
    // 「邀请成员」主按钮（不在任何弹窗内）
    $$('button').forEach(function (b) {
      var t = (b.textContent || '').trim();
      if (t.indexOf('邀请') >= 0 && t.indexOf('发送') < 0 && !b.closest('#inviteModal')) {
        b.onclick = function () { modal('inviteModal', true); };
      }
      if (t.indexOf('刷新') >= 0) b.onclick = function () { load(); };
    });
    var se = btnIn('editMemberModal', '保存');
    if (se) se.onclick = saveEdit;
    var si = btnIn('inviteModal', '发送邀请');
    if (si) { si.textContent = '创建成员'; si.onclick = invite; }
    var sr = btnIn('removeMemberModal', '确认移除');
    if (sr) sr.textContent = '确认停用';
  }

  /* ---------- 载入 ---------- */

  function restoreDemo() {
    var tb = $('#panel-members tbody');
    if (tb && window.__aiMemberOrig) tb.innerHTML = window.__aiMemberOrig;
    var tw = $('#panel-wx tbody');
    if (tw && window.__aiBindOrig) tw.innerHTML = window.__aiBindOrig;
    txt('aiModeFlag', '演示数据');
  }

  function load() {
    fetch(API).then(function (r) { return r.json(); }).then(function (j) {
      if (!j || !j.success) {
        txt('aiModeFlag', '加载失败');
        toast('成员数据加载失败：' + ((j && j.error) || '接口异常'));
        return;
      }
      D = j;
      var tb = $('#panel-members tbody');
      if (tb && window.__aiMemberOrig === undefined) window.__aiMemberOrig = tb.innerHTML;
      var tw = $('#panel-wx tbody');
      if (tw && window.__aiBindOrig === undefined) window.__aiBindOrig = tw.innerHTML;
      txt('aiModeFlag', '真实数据');
      fillRoles();
      fixCopy();
      renderMembers(j.members);
      renderBinds(j.bindings);
      renderStats(j.stats);
      bindPageButtons();
    }).catch(function (e) {
      txt('aiModeFlag', '加载失败');
      toast('请求失败：' + e);
    });
  }

  var btn = document.getElementById('aiModeBtn');
  if (btn) {
    btn.onclick = function () {
      var next = (mode === 'real') ? 'demo' : 'real';
      try { localStorage.setItem(KEY, next); } catch (e) {}
      location.reload();
    };
    btn.textContent = (mode === 'real') ? '切到演示数据' : '切到真实数据';
  }
  var wm = document.getElementById('aiDemoWatermark');
  if (wm && mode === 'demo') wm.className = 'on';

  if (mode === 'real') {
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', load);
    else load();
  } else {
    txt('aiModeFlag', '演示数据');
  }
})();
