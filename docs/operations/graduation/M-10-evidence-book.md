# 证据册索引（M-10）

> 初稿 · 2026-12-17｜每条证据 = 可重放命令 + 产物路径 + 读数（带时点/口径）+ 状态。

| 编号 | 主张 | 可重放命令 | 产物 | 读数（时点） | 状态 |
| --- | --- | --- | --- | --- | --- |
| E-01 | 后端单测/覆盖率/静态门达标 | `cd backend && mvn -B -o clean verify -DskipITs` | `logs/test-runs/20261217/backend-verify-sc09-2.log` | 5353 例 / 0 失败 / 0 错误 / 1 跳过；LINE 91.050% / BRANCH 77.074%；SpotBugs 0；ArchUnit 32 | 已取证（2026-12-17） |
| E-02 | 前端单测/e2e/体积门通过 | `cd frontend && npm run test && npm run build && npm run size:gate`；`PW_PORT=5174 npx playwright test` | 测试日志 | 1714 例；e2e 69 passed；体积 1544.84/1545 KB | 已取证（2026-12-14） |
| E-03 | 全栈四件套通过 | `run-backend-for-e2e.py functional` → 三脚本 → `secure` → 安全 | 脚本输出 | 主链 78/78、深度 55/55、压力 67,767 请求 5xx 0、安全 7/7 | 已取证（2026-12-14） |
| E-04 | Python 引擎与脚本套件通过 | `python -m pytest ai-engine/tests -q`；`python -m pytest scripts/tests -q` | 终端输出 | 267 passed/1 skipped；302 passed/3 skipped | 已取证（2026-12-14 / 12-17） |
| E-05 | 图谱数据质量门禁 PASS | `python scripts/kg-quality-report.py` | `data/kg-audit/computer-network-4178/quality-report.{md,json}` | P0=0、P1=3、P2=2（2026-12-12） | 已取证；P1/P2 待教师裁决 |
| E-06 | 检索回归（近似） | `python tools/evaluation/retrieval-hit-eval.py`（按脚本参数） | `tools/calibration/retrieval-hit-eval-4178.json` | 10/10 召回、9/10 关键词（2026-12-12） | 已取证（非结论） |
| E-07 | 三指标实测 | `python tools/evaluation/kpi-summary.py` | `docs/operations/calibration/kpi-measurement-report-4178-draft.md` | 0/114、0/100、0/30 | **未完成（待真人）** |
| E-08 | 图谱 P1/P2 逐条清单 | `python tools/evaluation/kg-adjudication-4178.py` | `docs/operations/calibration/kg-adjudication-4178.md`、`tools/evaluation/kg-adjudication-4178.csv` | 155 条（75/36/42/1/1） | 已生成；待教师签收 |
| E-09 | 教材主表技术准备与演练 | `python scripts/k05-textbook/generate.py`；临时库演练见 runbook §3 | `scripts/k05-textbook/*.sql`、`docs/operations/calibration/k05-textbook-main-table-runbook.md` | 9 章、514,073 字；幂等/备份/回滚/恢复通过 | 演练完成；生产未执行、待签收 |
| E-10 | 数据交付包 | `python tools/evaluation/verify-delivery-pack.py` | `tools/evaluation/dataset-4178/` | 564/2095/10/385/100 | 已校验 PASS |
| E-11 | 文档事实守卫 | `python -m pytest scripts/tests -q` | 终端输出 | 302 passed / 3 skipped（2026-12-17 本轮复跑见收尾） | 已取证 |

**缺口（必须如实说明）**：IT 16 例未跑；无远端 CI；无 Trivy 读数；无障碍非 axe；视觉仅 5 锚点；压力为笔记本单实例；上线闭环未完成；三指标零真人数据。