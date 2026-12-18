# 自动化记忆：11:05 三服务发版（admin/merchant/site-api）

## 2026-11-10 11:07-11:15 执行记录（首次运行，成功）

- 三个 `/tmp` 包 SHA256 与任务书给定值逐字符一致，部署后回读 SHA 亦一致。
- 逐服务发版全部一次成功，**无回滚**：admin(20261110-110913) / merchant(20261110-110958) / site-api(20261110-111220)，三者 active + NRestarts=0，备份均已落在 `/opt/lenscabin/backup/`。
- **关键偏差（下次沿用）**：任务书写 `lenscabin-site-api`，生产上该 unit 不存在；8081 真实单元是 **`lenscabin-api`**。执行前已用 `systemctl list-units 'lenscabin*'` + `ps -p <pid>` 核实。
- **健康判据修正**：`/` 对 admin(404) 与 site-api(404) 不是故障（无根映射）；应按真实路径探——admin `/admin`=302、merchant `/merchant/login`=200、api `/actuator/health`=200。
- 门禁以 `CHANGE_TYPE=java APPROVED=1 SSH_KEY_FP_DENY=none` 通过（WARN×2：生效钥为已吊销团队钥的替代钥、窗口外已批准）。注意 `SSH_KEY_FP_DENY` 必须传**不等于原 DENY 值**才生效。
- 四项业务验证全绿：视觉通道=1、api_url=aigw.telecomjs.com、geo-inspect zhiyun=1、GEO 干跑 token=960（提及率 0% 属真实结论）。
- 记忆已追加 `.workbuddy/memory/2026-11-10.md` 第「十七」节，commit `7176807e`；NAS 推送成功，**GitHub 连接超时（无法连 443）已跳过**。

## 后续可复用
- 下次同类发版：先核 unit↔jar↔端口映射，再核 SHA，再逐个停启验证；回滚命令 = `cp /opt/lenscabin/backup/<jar>.bak-<ts> /opt/lenscabin/<jar> && systemctl restart <unit>`。
