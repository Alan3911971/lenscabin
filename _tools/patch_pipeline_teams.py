# -*- coding: utf-8 -*-
"""重构 pipeline.html 的 Agent 组织架构：
1) 内容运营组：内容创作 + 配图视频 + 审核 + 分发   合并为「内容创作 Agent」
2) 业务运营组：商品录入 + 仓管                    合并为「进销存 Agent」
3) 财务辅助 Agent                                 改名为「GEO Agent」（可进 GEO 工作台）
4) 所有团队名去掉「团队」二字，统一 XXX Agent

二进制读写 —— Windows 上 write_text 会把 LF 改成 CRLF（历史踩过，diff 曾从 152 行涨到 7722 行）。
"""
import pathlib, sys

F = pathlib.Path(r"D:\workspace-java\lenscabin-platform\mod-merchant\src\main"
                 r"\resources\templates\merchant\ai\pipeline.html")
orig = F.read_bytes()
src = orig.decode("utf-8")
fail = []


def rep(old, new, expect=1, label=""):
    global src
    n = src.count(old)
    if n != expect:
        fail.append(f"[{label}] expected {expect} got {n} :: {old[:80]!r}")
        return
    src = src.replace(old, new)


def rep_all(old, new, label=""):
    global src
    n = src.count(old)
    if n == 0:
        fail.append(f"[{label}] not found :: {old[:80]!r}")
        return 0
    src = src.replace(old, new)
    return n


def cut(start_marker, end_marker, label=""):
    """删除 [start, end) 区间的整块 TODO"""
    global src
    try:
        i = src.index(start_marker)
        j = src.index(end_marker, i)
    except ValueError as e:
        fail.append(f"[{label}] marker not found: {e}")
        return
    src = src[:i] + src[j:]


def insert_before(anchor, block, label=""):
    """在 anchor（以 \\n 开头）之前插入 block（block 不含末尾换行）"""
    global src
    if anchor not in src:
        fail.append(f"[{label}] anchor missing :: {anchor[:60]!r}")
        return
    src = src.replace(anchor, "\n" + block + anchor, 1)


# ================= 1. HTML 卡片区 =================
cut('<div class="team-card" id="card-visual"',
    '<div class="team-card" id="card-wechat"',
    "删除 配图视频/审核/分发 三张卡")
if 'id="card-visual"' in src or 'id="card-audit"' in src or 'id="card-publish"' in src:
    fail.append("[card] 三张卡未删干净")

rep('<div><div class="team-name">内容创作 Agent 团队</div><div class="team-desc">关键词 → 选题 → 文章/脚本</div></div>',
    '<div><div class="team-name">内容创作 Agent</div><div class="team-desc">选题 → 创作 / 配图视频 → 审核 → 分发</div></div>',
    1, "content 卡标题")

more = (
    '                            <div class="tm-row"><span class="tm-avatar" style="background:var(--surface-3);color:var(--text-2);">赵</span><div class="tm-info"><span class="tm-name">赵敏</span> <span class="tm-role">视觉设计</span></div><span class="tm-doing">生成 2 张配图</span></div>\n'
    '                            <div class="tm-row"><span class="tm-avatar" style="background:var(--surface-3);color:var(--text-2);">周</span><div class="tm-info"><span class="tm-name">周杰</span> <span class="tm-role">平台分发</span></div><span class="tm-doing">发布中 12 篇</span></div>\n'
)
rep('                            <div class="tm-row"><span class="tm-avatar" style="background:var(--surface-3);color:var(--text-2);">王</span><div class="tm-info"><span class="tm-name">王强</span> <span class="tm-role">内容编辑</span></div><span class="tm-doing">待审核 3 篇</span></div>\n',
    '                            <div class="tm-row"><span class="tm-avatar" style="background:var(--surface-3);color:var(--text-2);">王</span><div class="tm-info"><span class="tm-name">王强</span> <span class="tm-role">内容编辑</span></div><span class="tm-doing">待审核 3 篇</span></div>\n' + more,
    1, "content 卡成员合并")
rep('<div class="team-foot"><span class="tm-count">已绑定 3 名员工</span><span class="team-status" style="background:var(--success-dim);color:var(--success-text);">● 运作中</span></div>',
    '<div class="team-foot"><span class="tm-count">已绑定 7 名员工</span><span class="team-status" style="background:var(--success-dim);color:var(--success-text);">● 运作中</span></div>',
    1, "content 卡 foot 改 7 名")

cut('<div class="team-card" onclick="showDetail(\'stock\')">',
    '<div class="team-card" onclick="showDetail(\'service\')">',
    "删除 仓管 卡")
rep('<div><div class="team-name">商品录入 Agent 团队</div><div class="team-desc">图片 / Excel → 上架草稿</div></div>',
    '<div><div class="team-name">进销存 Agent</div><div class="team-desc">商品录入 · 出入库 / 调拨 / 盘点</div></div>',
    1, "商品录入 -> 进销存")

rep("onclick=\"showDetail('finance')\"", "onclick=\"showDetail('geo')\"", 1, "finance 卡 onclick")
rep('<div class="team-icon" style="background:var(--accent-dim);color:var(--accent-text);">💰</div>',
    '<div class="team-icon" style="background:var(--accent-dim);color:var(--accent-text);">🌐</div>',
    1, "GEO 图标")
rep('<div><div class="team-name">财务辅助 Agent 团队</div><div class="team-desc">财务核算与报表辅助</div></div>',
    '<div><div class="team-name">GEO Agent</div><div class="team-desc">AI 搜索可见度 · 提及率/推荐率优化</div></div>',
    1, "GEO 标题")

# ================= 2. TEAMS 数据字典 =================
NEW_CONTENT = """    content: { icon:'📝', iconBg:'var(--success-dim)', iconFg:'var(--success)', title:'内容创作 Agent', sub:'选题 → 创作 / 配图视频 → 审核 → 分发 · 已绑定 7 名员工',
        members:[
            {id:'zhangwei', avatar:'张', avatarBg:'var(--success-dim)', avatarFg:'var(--success)', name:'张伟', role:'内容策划', doing:'正在创作《秋季新款镜架上新推文》', done:'2', total:'5', recent:'最近完成：朋友圈早安海报'},
            {id:'lina', avatar:'李', avatarBg:'var(--success-dim)', avatarFg:'var(--success)', name:'李娜', role:'文案撰写', doing:'撰写中《护眼小贴士：秋冬镜片保养》', done:'1', total:'3', recent:'最近完成：商品详情页文案'},
            {id:'wangqiang', avatar:'王', avatarBg:'var(--success-dim)', avatarFg:'var(--success)', name:'王强', role:'内容编辑', doing:'待审核草稿 3 篇', done:'0', total:'2', recent:'最近完成：公众号图文排版'},
            {id:'zhaomin', avatar:'赵', avatarBg:'var(--info-dim)', avatarFg:'var(--info)', name:'赵敏', role:'视觉设计', doing:'生成中：推文配图 2 张', done:'1', total:'4', recent:'最近完成：商品主图优化'},
            {id:'qianlei', avatar:'钱', avatarBg:'var(--info-dim)', avatarFg:'var(--info)', name:'钱磊', role:'视频剪辑', doing:'渲染中：新品 15s 短视频', done:'1', total:'2', recent:'最近完成：产品 360° 视频'},
            {id:'sunyue', avatar:'孙', avatarBg:'var(--warning-dim)', avatarFg:'var(--warning)', name:'孙悦', role:'内容审核', doing:'待处理：3 篇内容待审核', done:'0', total:'3', recent:'最近完成：已审核 5 篇'},
            {id:'zhoujie', avatar:'周', avatarBg:'var(--info-dim)', avatarFg:'var(--info)', name:'周杰', role:'平台分发', doing:'发布中：本周 12 篇 / 目标 15 篇', done:'12', total:'15', recent:'最近完成：抖音已发布'}
        ]},"""

NEW_GOODS = """    goods: {icon:'📦', iconBg:'var(--info-dim)', iconFg:'var(--info)', title:'进销存 Agent', sub:'商品录入 / 出入库 · 调拨 · 盘点 · 一期规划中 · 待绑定员工', members:[],
        workflow:['新品资料（图片/Excel）→ AI 识别生成上架草稿','进货入库 → 库存自动更新','调拨 / 定期盘点，出库自动扣减','出入库与盘点全程草稿可查'], out:['上架商品','库存台账','盘点报表']},"""

NEW_GEO = """    geo: {icon:'🌐', iconBg:'var(--accent-dim)', iconFg:'var(--accent)', title:'GEO Agent', sub:'AI 搜索可见度优化 · 巡检 / 文章 / 报表 · 已上线', members:[],
        workflow:['录入品牌词 / 产品词 / 竞品名单','定期巡检豆包 / 元宝 / Kimi 等 AI 搜索口径','生成 GEO 文章并投放信源','产出提及率 / 推荐率监测报表'], out:['GEO 巡检报告','AI 提及率报表']},"""

cut("\n    content: ", "\n    visual: ", "删 content 旧块")
src = src.replace("\nvar TEAMS = {", "\nvar TEAMS = {\n" + NEW_CONTENT, 1)
if NEW_CONTENT not in src:
    fail.append("[TEAMS] content 插入失败")

cut("\n    visual: ", "\n    audit: ", "删 visual")
cut("\n    audit: ", "\n    publish: ", "删 audit")
cut("\n    publish: ", "\n    wechat: ", "删 publish")

cut("\n    goods: ", "\n    stock: ", "删 goods 旧块")
cut("\n    stock: ", "\n    service: ", "删 stock")
insert_before("\n    order: {icon:'🧾'", NEW_GOODS, "插入 进销存")

cut("\n    finance: ", "\n};", "删 finance 旧块")
insert_before("\nvar PERSONS = {", NEW_GEO, "插入 GEO")

# ================= 3. PERSONS 归属团队改名 =================
c1 = rep_all("team:'配图视频 Agent 团队'", "team:'内容创作 Agent 团队'", "PERSONS 配图视频")
c2 = rep_all("team:'审核 Agent 团队'", "team:'内容创作 Agent 团队'", "PERSONS 审核")
c3 = rep_all("team:'分发 Agent 团队'", "team:'内容创作 Agent 团队'", "PERSONS 分发")

# ================= 4. 全局去「团队」后缀 =================
stripped = src.count(" Agent 团队")
if stripped == 0:
    fail.append("[strip] 未找到 ' Agent 团队'")
src = src.replace(" Agent 团队", " Agent")

# ================= 5. 进入工作台路由：GEO 跳真实页面 =================
rep("        : (key === 'order' || key === 'goods' || key === 'stock' || key === 'service' || key === 'data' || key === 'finance') ? ''",
    "        : (key === 'geo') ? 'geo'\n        : (key === 'order' || key === 'goods' || key === 'service' || key === 'data') ? ''",
    1, "target 映射")
rep("""function enterTeamWork(){
    var go = document.getElementById('mEnter');
    var t = go.getAttribute('data-go');
    closeTeamModal();""",
    """function enterTeamWork(){
    var go = document.getElementById('mEnter');
    var t = go.getAttribute('data-go');
    closeTeamModal();
    if(t === 'geo'){ location.href = '/merchant/ai/geo'; return; }""",
    1, "GEO 跳转")

# ================= 6. 实时刷新：四张卡数据汇总到内容创作卡 =================
NEW_REFRESH = """            /* 内容创作卡（创作 / 配图视频 / 审核 / 分发 汇总） */
            var c = document.getElementById('card-content');
            if(c){
                var cb = document.getElementById('c-members');
                if(cb){
                    var rows = [];
                    d.data.filter(function(t){return t.status==='PENDING';}).slice(0,2).forEach(function(t){
                        rows.push(tmRow('待','var(--surface-2)','var(--text-3)','选题任务', (t.title||'').slice(0,16)+(t.title&&t.title.length>16?'…':''),'待生成'));
                    });
                    d.data.filter(function(t){return t.status==='VIDEO_GENERATING';}).slice(0,1).forEach(function(t){
                        rows.push(tmRow('🎬','var(--info-dim)','var(--info)','视频任务','生成视频中…','生成中'));
                    });
                    d.data.filter(function(t){return t.status==='REVIEW';}).slice(0,2).forEach(function(t){
                        rows.push(tmRow('审','var(--warning-dim)','var(--warning)','待审核', (t.title||'').slice(0,16)+(t.title&&t.title.length>16?'…':''),'待审核'));
                    });
                    d.data.filter(function(t){return t.status==='COMPLETED';}).slice(0,1).forEach(function(t){
                        rows.push(tmRow('✓','var(--info-dim)','var(--info)','已发布', (t.title||'').slice(0,16)+(t.title&&t.title.length>16?'…':''),'已发布'));
                    });
                    if(!rows.length) rows.push('<div class="tm-empty">暂无进行中任务</div>');
                    cb.innerHTML = rows.join('');
                }
                var cf = c.querySelector('.team-foot');
                if(cf) cf.innerHTML = '<span class="tm-count">待生成 ' + pending + ' · 待审核 ' + rev + ' · 已发布 ' + done + '</span><span class="team-status" style="background:var(--success-dim);color:var(--success-text);">● 运作中</span>';
                TEAMS.content.members = d.data.filter(function(t){return t.status==='PENDING'||t.status==='VIDEO_GENERATING'||t.status==='REVIEW'||t.status==='COMPLETED';}).slice(0,8).map(function(t){
                    return realTaskMember(t, t.status==='PENDING'?'待生成':t.status==='VIDEO_GENERATING'?'生成中':t.status==='REVIEW'?'待审核':'已发布');
                });
            }
"""
try:
    i = src.index("            /* 内容创作卡 */")
    j = src.index("        }catch(e){}", i)
    src = src[:i] + NEW_REFRESH + src[j:]
except ValueError as e:
    fail.append(f"[refresh] 锚点缺失: {e}")

rep("""            var pf = document.getElementById('card-publish') ? document.getElementById('card-publish').querySelector('.team-foot') : null;
            if(pf) pf.innerHTML = '<span class="tm-count">已发布 ' + (REAL.doneCount||0) + ' 篇</span><span class="team-status" style="background:var(--info-dim);color:var(--info-text);">● 已绑定 ' + act + ' 平台</span>';""",
    """            var cf = document.getElementById('card-content') ? document.getElementById('card-content').querySelector('.team-foot') : null;
            if(cf) cf.innerHTML = '<span class="tm-count">已发布 ' + (REAL.doneCount||0) + ' 篇 · 绑定 ' + act + ' 平台</span><span class="team-status" style="background:var(--success-dim);color:var(--success-text);">● 运作中</span>';""",
    1, "平台数回填内容创作卡")

# ================= 输出 =================
if fail:
    print("!!! FAILED:")
    for x in fail:
        print("   ", x)
    sys.exit(1)

F.write_bytes(src.encode("utf-8"))
new = F.read_bytes()
print("OK written")
print(f"  bytes {len(orig)} -> {len(new)}")
print(f"  CRLF={new.count(b'\r\n')}  LF={new.count(b'\n') - new.count(b'\r\n')}")
print(f"  ' Agent 团队' -> ' Agent' 共 {stripped} 处；PERSONS 改名 {c1}/{c2}/{c3}")
bad = 0
for probe in ("TEAMS.visual", "TEAMS.audit", "TEAMS.publish", "TEAMS.stock", "TEAMS.finance",
              "card-visual", "card-audit", "card-publish", "showDetail('stock')", "showDetail('finance')"):
    n = src.count(probe)
    if n:
        print(f"  !! residue {probe} x{n}")
        bad += 1
print("  residue scan done" if not bad else f"  {bad} 类残留")
