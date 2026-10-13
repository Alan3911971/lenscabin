import json, io, os
d = json.load(open(r'D:/workspace-java/lenscabin-platform/_geo/_geo_source_catalog.json', encoding='utf-8'))
def esc(s): return str(s).replace('\\', '\\\\').replace("'", "''")
L = []
L.append("-- GEO 初始数据：信源库（平台目录，26 条）+ 竞品名单（项目 5）")
L.append("-- 生成时间 2026-10-13，来源 _geo/_geo_source_catalog.json（用户已确认信源扩边界全量纳入）")
L.append("DELETE FROM lc_geo_source WHERE deleted=0;")
seen = set()
n = 0
for c in d['categories']:
    tm = json.dumps(c.get('target_models', []), ensure_ascii=False)
    for s in c['sources']:
        key = (s['name'], c['code'])
        if key in seen: continue
        seen.add(key)
        n += 1
        L.append("INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted)"
                 " VALUES ('%s','%s',%d,'%s','%s','%s',0);"
                 % (esc(s['name']), c['code'], int(s.get('weight', 50)), esc(s.get('fit', '')), esc(tm), esc(c.get('publish_mode', 'MANUAL'))))
L.append("-- 信源条数 = %d" % n)
L.append("DELETE FROM lc_geo_competitor WHERE project_id=5;")
comps = [('宝岛眼镜', '全国连锁，南京多家门店，主推专业验光'),
         ('博士眼镜', 'A股上市连锁，南京有门店'),
         ('亮视点', '国际连锁，主打时尚镜框'),
         ('LOHO眼镜生活', '快时尚连锁，性价比路线'),
         ('木九十', '设计感镜框连锁'),
         ('JINS睛姿', '日系快时尚连锁，南京有门店')]
for nm, note in comps:
    L.append("INSERT INTO lc_geo_competitor (project_id, competitor_name, note, deleted) VALUES (5,'%s','%s',0);" % (esc(nm), esc(note)))
L.append("SELECT COUNT(*) AS source_cnt FROM lc_geo_source WHERE deleted=0;")
L.append("SELECT COUNT(*) AS comp_cnt FROM lc_geo_competitor WHERE project_id=5 AND deleted=0;")
open(r'D:/workspace-java/lenscabin-platform/_geo/seed_geo_data.sql', 'w', encoding='utf-8').write('\n'.join(L) + '\n')
print('lines=', len(L), 'sources=', n)
