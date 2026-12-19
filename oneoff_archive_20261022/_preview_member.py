# -*- coding: utf-8 -*-
"""成员管理页静态预览：把 /merchant/api/ai/member 打成桩，用生产库真实员工数据渲染。
不连生产、不写库。桩必须插在注入层注释之前，否则会落进 HTML 注释里不执行（见踩坑日志）。
"""
import io, os

SRC = os.path.join('mod-merchant', 'src', 'main', 'resources', 'templates', 'merchant', 'ai', 'member.html')
OUT = '_preview_member.html'

STUB = '''<script>
/* ==== 预览桩：用生产库真实员工数据冒充接口，不连生产、不写库 ==== */
(function () {
  var DATA = {
    success: true,
    storeId: 1,
    members: [
      {id:1, name:'店长张', username:'sjdz', role:'店长', roleCode:'MANAGER', phone:'—', status:'正常', active:true, wxBound:false, openid:'', joined:'2026-07-22 14:19'},
      {id:2, name:'门店管理员', username:'store_admin', role:'门店管理员', roleCode:'STORE_ADMIN', phone:'138****1111', status:'正常', active:true, wxBound:false, openid:'', joined:'—'},
      {id:3, name:'导购小王', username:'guide01', role:'导购', roleCode:'GUIDE', phone:'138****2222', status:'正常', active:true, wxBound:false, openid:'', joined:'—'},
      {id:4, name:'李导购', username:'guide_li', role:'导购', roleCode:'GUIDE', phone:'150****0001', status:'正常', active:true, wxBound:false, openid:'', joined:'2026-08-01 09:00'},
      {id:5, name:'张验光', username:'optician_zhang', role:'验光师', roleCode:'OPTICIAN', phone:'151****1001', status:'正常', active:true, wxBound:false, openid:'', joined:'2026-08-01 09:00'},
      {id:6, name:'王店长', username:'manager_wang', role:'店长', roleCode:'MANAGER', phone:'152****2001', status:'正常', active:true, wxBound:false, openid:'', joined:'2026-08-01 09:00'}
    ],
    bindings: [],
    stats: {total:6, active:6, bound:0},
    roles: [
      {code:'MANAGER', name:'店长', count:2},
      {code:'GUIDE', name:'导购', count:2},
      {code:'STORE_ADMIN', name:'门店管理员', count:1},
      {code:'OPTICIAN', name:'验光师', count:1}
    ],
    generatedAt: '2026-10-11 21:20'
  };
  window.fetch = function (url, opt) {
    var u = String(url || '');
    return Promise.resolve({
      ok: true,
      json: function () {
        if (u.indexOf('/member') >= 0 && (!opt || opt.method !== 'POST')) return Promise.resolve(DATA);
        return Promise.resolve({success: false, error: '预览页不执行写操作'});
      }
    });
  };
})();
</script>
'''

src = io.open(SRC, encoding='utf-8').read()
i = src.find('AI_CENTER_TOGGLE_START')
assert i > 0, '未找到 AI_CENTER_TOGGLE_START 哨兵'
# 往前找到注释起点，插在注释之前（否则桩会落进 HTML 注释内不执行）
j = src.rfind('<!--', 0, i)
assert j > 0, '未找到注释起点'
src = src[:j] + STUB + '\n' + src[j:]

io.open(OUT, 'w', encoding='utf-8').write(src)
print('生成', OUT, len(src), '字符')
print('桩在注入层之前 =', src.find('预览桩') < src.find('AI_CENTER_TOGGLE_START'))
