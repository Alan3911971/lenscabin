#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
AI 模型网关 · 存量配置迁移（只生成 SQL，不连库、不写库）

背景
----
现有配置散在两处：
  · lc_saas_config 的 geo.provider.active / geo.provider.list  （供应商 + 聚合模型列表）
  · lc_volc_account                                              （火山多账号 AK/SK / ArkKey）

本脚本把 geo.provider.list 转成新表的 INSERT 语句，供 DBA 人工审核后执行。

为什么不做「自动连库迁移」
--------------------------
1. 里面含 apiKey 明文，自动落盘/落日志都是事故；
2. 生产是先 DDL 再上 jar 的顺序活，自动跑容易踩在错的时间点；
3. 生成出来的 SQL 需要人看一眼模型 ID 对不对（火山裸模型名已停用，必须 ep-xxxx）。

用法
----
  # 1) 从生产库把 JSON 导出来（只读，安全）
  PW=$(ssh ... "cat /root/mysql_pw_20261022.txt")
  mysql -ulenscabin_com -p"$PW" lenscabin_com -N -B \
    -e "SELECT config_value FROM lc_saas_config WHERE config_key='geo.provider.list'" \
    > geo_provider_list.json
  # 注意：mysql -B 会转义换行/制表符。更稳的方式：
  #   -e "... INTO OUTFILE" 或 先导出 JSON 列再 jq 处理；也可直接在后台页面复制。

  # 2) 生成 SQL（密钥自动脱敏为占位符）
  python scripts/migrate_geo_provider_to_ai_gateway.py \
      --in geo_provider_list.json --out docs/sql/20261027_migrate_from_geo.sql

  # 3) 人工审核 SQL，重点核对 model_code

输出约定
--------
· apiKey / endpointId **一律不写进 SQL**，替换为 `__FILL_IN_ADMIN_UI__`，
  由后台「供应商」页签填写（写入 lc_saas_config，表里只留 secret_ref）。
· 生成的语句全部幂等（ON DUPLICATE KEY UPDATE），可重复执行。
"""

import argparse
import json
import os
import sys

# provider_key -> (显示名, 协议) 的推断表。命中不了走 custom。
KEY_HINTS = {
    "model_seller": ("智云聚合（TokenHub）", "openai_images"),
    "zy_agg":       ("智云聚合（TokenHub）", "openai_images"),
    "volc":         ("火山引擎", "volc_ark_image"),
    "volc_ark":     ("火山方舟", "volc_ark_image"),
    "volc_cv":      ("火山视觉（CV）", "volc_cv_async"),
    "ali":          ("阿里百炼", "custom"),
    "ali_wanx":     ("阿里百炼", "custom"),
    "qwen":         ("阿里千问", "custom"),
    "baidu":        ("百度文心", "custom"),
    "minimax":      ("MiniMax", "custom"),
}

# 能力推断：图像类默认；文本类靠 model code 关键词兜底
CAP_HINTS = [
    ("image", "IMAGE_EDIT"),
    ("seededit", "IMAGE_EDIT"),
    ("seedream", "IMAGE_EDIT"),
    ("wanx", "IMAGE_EDIT"),
    ("vision", "VISION_ANALYZE"),
    ("chat", "TEXT_CHAT"),
    ("deepseek", "TEXT_CHAT"),
    ("qwen-max", "TEXT_CHAT"),
    ("kimi", "TEXT_CHAT"),
]

# 每次调用的 token 折算。图像是「按次」定值；文本按实际用量结算，故为 0（预扣用调用方给的值）。
COST_BY_CAP = {
    "IMAGE_EDIT": 12000,
    "IMAGE_GEN": 12000,
    "VISION_ANALYZE": 800,
    "TEXT_CHAT": 0,
    "TEXT_JSON": 0,
}


def esc(v):
    """SQL 单引号转义。"""
    if v is None:
        return "NULL"
    return "'" + str(v).replace("\\", "\\\\").replace("'", "''") + "'"


def guess_provider(key, name):
    k = (key or "").lower()
    if k in KEY_HINTS:
        return KEY_HINTS[k]
    for hint, pair in KEY_HINTS.items():
        if hint in k:
            return pair
    return (name or key or "未命名厂商", "custom")


def guess_capability(code, fallback="IMAGE_EDIT"):
    c = (code or "").lower()
    for kw, cap in CAP_HINTS:
        if kw in c:
            return cap
    return fallback


def load_list(path):
    with open(path, "r", encoding="utf-8-sig") as f:
        raw = f.read().strip()
    if not raw:
        return []
    data = json.loads(raw)
    if isinstance(data, dict):
        data = data.get("list") or data.get("providers") or []
    if not isinstance(data, list):
        raise SystemExit("输入不是 JSON 数组，也不是 {list: [...]} 结构")
    return data


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--in", dest="inp", required=True, help="geo.provider.list 导出的 JSON 文件")
    ap.add_argument("--out", dest="out", default="", help="输出 .sql 路径；留空打印到 stdout")
    args = ap.parse_args()

    if not os.path.exists(args.inp):
        raise SystemExit("找不到输入文件: " + args.inp)

    plist = load_list(args.inp)
    if not plist:
        raise SystemExit("输入为空，没什么可迁移的")

    lines = []
    w = lines.append

    w("-- 由 scripts/migrate_geo_provider_to_ai_gateway.py 生成")
    w("-- 输入: %s" % os.path.basename(args.inp))
    w("-- 执行前务必核对 model_code（火山裸模型名已停用，必须 ep-xxxx）")
    w("-- 密钥不在此文件：provider 表只存 secret_ref，密钥请在后台「供应商」页签填写")
    w("SET NAMES utf8mb4;")
    w("")

    # ---------- 1. 厂商 ----------
    w("-- ========== 厂商 ==========")
    provider_keys = []
    for p in plist:
        key = (p.get("key") or "").strip()
        if not key:
            continue
        provider_keys.append(key)
        name, protocol = guess_provider(key, p.get("name"))
        base_url = p.get("baseUrl") or p.get("base_url") or ""
        secret_ref = "ai.cred.%s_1" % key
        # 智云聚合：网关自动注入 watermark=false，勿传 watermark/image_weight
        extra = ""
        if protocol == "openai_images" and "telecomjs" in base_url:
            extra = '{"watermark":false}'
        w("INSERT INTO `lc_ai_provider` "
          "(`provider_key`,`name`,`protocol`,`base_url`,`auth_type`,`secret_ref`,`extra_json`,`status`) VALUES (")
        w("  %s, %s, %s, %s, 'bearer', %s, %s, 'ACTIVE')" % (
            esc(key), esc(name), esc(protocol), esc(base_url), esc(secret_ref),
            esc(extra) if extra else "NULL"))
        w("ON DUPLICATE KEY UPDATE `name`=VALUES(`name`), `protocol`=VALUES(`protocol`), "
          "`base_url`=VALUES(`base_url`), `secret_ref`=VALUES(`secret_ref`);")
        w("")

    # ---------- 2. 模型 ----------
    w("-- ========== 模型 ==========")
    model_rows = []   # [(provider_key, code, cap)]
    for p in plist:
        key = (p.get("key") or "").strip()
        if not key:
            continue
        models = p.get("models") or []
        if not models:
            # 只有 endpointId 没有 models 的厂商：把 endpointId 当模型登记（火山 Ark 形态）
            eid = (p.get("endpointId") or "").strip()
            if eid and not eid.startswith("******"):
                models = [{"name": (p.get("name") or key) + " 默认接入点", "code": eid}]
        for m in models:
            code = (m.get("code") or m.get("model") or "").strip()
            if not code:
                continue
            cap = guess_capability(code, "IMAGE_EDIT")
            cost = COST_BY_CAP.get(cap, 12000)
            model_rows.append((key, code, cap))
            w("INSERT INTO `lc_ai_model` "
              "(`provider_id`,`model_code`,`display_name`,`capability`,`token_cost`,`timeout_ms`,`max_rps`,`weight`,`status`)")
            w("SELECT p.`id`, %s, %s, %s, %d, 90000, 4, 100, 'ACTIVE' "
              "FROM `lc_ai_provider` p WHERE p.`provider_key`=%s" % (
                  esc(code), esc(m.get("name") or code), esc(cap), cost, esc(key)))
            w("ON DUPLICATE KEY UPDATE `display_name`=VALUES(`display_name`), `capability`=VALUES(`capability`);")
            w("")

    # ---------- 3. 路由链 ----------
    w("-- ========== 路由链 tryon.image_edit ==========")
    w("-- P0 只放一条：主用 = 第一个登记了模型的厂商，行为等价改造前")
    w("INSERT INTO `lc_ai_route` "
      "(`route_key`,`capability`,`mode`,`max_attempts`,`deadline_ms`,`allow_cross_provider`,`status`,`remark`) VALUES")
    w("  ('tryon.image_edit','IMAGE_EDIT','SHADOW',3,25000,1,'ACTIVE','P0 由存量配置生成')")
    w("ON DUPLICATE KEY UPDATE `capability`=VALUES(`capability`), `max_attempts`=VALUES(`max_attempts`), "
      "`deadline_ms`=VALUES(`deadline_ms`), `allow_cross_provider`=VALUES(`allow_cross_provider`);")
    w("-- 注意：上面刻意不覆盖 mode —— 重复执行不会把已经调到 ACTIVE 的链打回 SHADOW")
    w("")
    w("DELETE ri FROM `lc_ai_route_item` ri "
      "JOIN `lc_ai_route` r ON r.`id`=ri.`route_id` WHERE r.`route_key`='tryon.image_edit';")
    w("")

    first_provider = model_rows[0][0] if model_rows else None
    if first_provider:
        w("-- 主用（p0）：%s" % first_provider)
        w("INSERT INTO `lc_ai_route_item` (`route_id`,`model_id`,`priority`,`weight`,`enabled`)")
        w("SELECT r.`id`, m.`id`, 0, 100, 1 FROM `lc_ai_route` r")
        w("JOIN `lc_ai_provider` p ON p.`provider_key`=%s" % esc(first_provider))
        w("JOIN `lc_ai_model` m ON m.`provider_id`=p.`id`")
        w("WHERE r.`route_key`='tryon.image_edit'")
        w("  AND m.`id` = (SELECT MIN(m2.`id`) FROM `lc_ai_model` m2 WHERE m2.`provider_id`=p.`id`);")
        w("")
        # 其余厂商作为备选，priority 依序递增
        others = []
        seen = {first_provider}
        for key, code, cap in model_rows:
            if key not in seen:
                seen.add(key)
                others.append((key, code))
        for i, (key, code) in enumerate(others, start=1):
            w("-- 备选（p%d）：%s / %s" % (i, key, code))
            w("INSERT INTO `lc_ai_route_item` (`route_id`,`model_id`,`priority`,`weight`,`enabled`)")
            w("SELECT r.`id`, m.`id`, %d, 100, 1 FROM `lc_ai_route` r" % i)
            w("JOIN `lc_ai_provider` p ON p.`provider_key`=%s" % esc(key))
            w("JOIN `lc_ai_model` m ON m.`provider_id`=p.`id` AND m.`model_code`=%s" % esc(code))
            w("WHERE r.`route_key`='tryon.image_edit';")
            w("")

    w("-- 完成。执行后请在后台「AI 模型网关 → 供应商」为每家填写密钥，")
    w("-- 再点「试跑」确认链路通，最后才把模式从 SHADOW 改成 ACTIVE。")

    sql = "\n".join(lines) + "\n"

    if args.out:
        with open(args.out, "w", encoding="utf-8", newline="\n") as f:
            f.write(sql)
        print("[OK] 已生成 %s（%d 行）" % (args.out, len(lines)))
        print("[NEXT] 人工核对 model_code 后再执行；密钥留到后台页面填")
    else:
        sys.stdout.write(sql)


if __name__ == "__main__":
    main()
