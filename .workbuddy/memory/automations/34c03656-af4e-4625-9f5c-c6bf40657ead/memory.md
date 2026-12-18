# 自动化执行记忆：智能体降本包越窗发版（2026-11-10 17:05）

## 结论
降本包（OPERATIONS 1万 / MARKETING 2万 / 子任务 2万 token 上限 + MARKETING 人设精简17%）已成功部署至生产 admin(8089)+merchant(8090)，生产健康，复测 n=20 均值对比基线↓7%，记账已落库（本地+NAS）。

## 关键事实
- 门禁 pre-deploy-verify.sh 两服务 FAIL=0（WARN×2：个人钥指纹未登记 + 窗口外 APPROVED=1）。
- 上传：ssh stdin（禁 scp/显式 -i），SHA 双端逐字符一致。
  - admin=eac91dd82a55bd97be25e9e18d6ed4b334b45af29febc5e2b8e89eebc9651978
  - merchant=bffbae9faa3e76ba8e66e54741cab3686e5db0ce7184ca8f77488be60c1dfa84
- 部署：admin 用 deploy_admin.sh（DEPLOY_TS=20261110-172014，备份=旧 jar）；merchant 手动 备份旧→轮换→restart（DEPLOY_TS=20261110-172026，备份=旧 jar）。
- 验收：两服务 active / NRestarts=0 / admin /admin=302、merchant /merchant/login=200、api /actuator/health=200。无需回滚。
- 复测 n=20：均值5,509 中位5,879 p90 8,940 max 8,967 总量110,181；基线 5,923/5,720/10,032/10,279/118,472；均值↓7.0% 总量↓7.0%。无用例触顶 10k/20k 上限（样本低于上限，正常）。
- 记账：task_board LC-AGENT-COST-1029→done(100)，新增 LC-AGENT-COST-DEPLOY-1110(done)；工作面板.md 重跑；记忆 2026-11-10.md §二十四。
- 推送：commit 2cbfa795 + 9aebec8d。nas(main) 成功（527e0143..9aebec8d）。origin(main) 4 次均失败（github.com:443 连接超时，坑#228 类）—— **待补推**。

## 注意
- origin 推送待补：本机→GitHub 网络不可达，非 502 瞬断；网络恢复后需 `git push origin main`。
- 未触碰 112 个 WIP 文件；未动数据库（CHANGE_TYPE=java）。
