# 证据册索引（M-10）

> 初稿 · 2026-12-17｜每条证据 = 可重放命令 + 产物路径 + 读数（带时点/口径）+ 状态。

| 编号 | 主张 | 可重放命令 | 产物 | 读数（时点） | 状态 |
| --- | --- | --- | --- | --- | --- |
| E-01 | 后端单测/覆盖率/静态门达标 | `cd backend && mvn -B -o clean verify -DskipITs` | `logs/test-runs/20261217/backend-verify-l1c.log` | 5426 例 / 0 失败 / 0 错误 / 1 跳过；LINE 90.691% / BRANCH 77.359%；SpotBugs 0；ArchUnit 32 | 已取证（2026-12-18） |
| E-02 | 前端单测/体积门通过 | `cd frontend && npm run lint && npm run typecheck && npm run lint:api-refs && npm run test && npm run build && npm run size:gate` | `logs/test-runs/20261217/frontend-*-l1.log` | 149 文件 / 1736 例；体积 1603.12 / 1610 KB；JS 2424.06 / 3400 KB；lint/typecheck/api-refs/build/size:gate 全过；e2e 74/74、视觉 10/10 | 已取证（2026-12-18） |
| E-03 | 全栈四件套通过 | `run-backend-for-e2e.py functional` → 三脚本 → `secure` → 安全 | 脚本输出 | 主链 78/78、深度 55/55、压力 67,767 请求 5xx 0、安全 7/7 | 已取证（2026-12-14） |
| E-04 | Python 引擎与脚本套件通过 | `python -m pytest ai-engine/tests -q`；`python -m pytest tools/tests -q` | 终端输出 | 267 passed / 1 skipped；325 passed / 3 skipped / 15 subtests | 已取证（2026-12-18） |
| E-05 | 图谱数据质量门禁 PASS | `python tools/db/kg-quality-report.py` | `tools/evaluation/source/computer-network-4178/quality-report.{md,json}` | 563/2094/384；P0=0、P1=3 类（75/36/42）、P2=1（2026-12-17）；`data/kg-audit/` 已刷新为同口径报告 | 已取证；P1/P2 待教师裁决 |
| E-06 | 检索回归（近似） | `python tools/evaluation/retrieval-hit-eval.py`（按脚本参数） | `tools/calibration/retrieval-hit-eval-4178.json` | 10/10 召回、9/10 关键词（2026-12-12） | 已取证（非结论） |
| E-07 | 三指标实测 | `python tools/evaluation/kpi-summary.py` | `docs/operations/active/kpi-measurement-report-4178-draft.md` | 0/114、0/100、0/30 | **未完成（待真人）** |
| E-08 | 图谱 P1/P2 逐条清单 | `python tools/evaluation/kg-adjudication-4178.py` | `docs/operations/active/kg-adjudication-4178.md`、`tools/evaluation/kg-adjudication-4178.csv` | 154 条（75/36/42/1），与生产图质量报告逐类校验一致；`verify-delivery-pack.py` PASS | 已重生成并校验；待教师签收 |
| E-09 | 教材主表接入与演练 | `python tools/db/k05-textbook/generate.py`；执行记录见 runbook | `tools/db/k05-textbook/*.sql`、`docs/operations/active/k05-textbook-main-table-runbook.md` | 9 章、514,073 字；2026-12-17 生产库 00/04/05/01→02→03 已执行并校验通过 | 已完成；教师签收可选留档 |
| E-10 | 数据交付包 | `python tools/evaluation/verify-delivery-pack.py` | `tools/evaluation/datasets/4178/` | 563/2094/10/384/100；校验 PASS | 已校验 PASS |
| E-11 | 文档事实守卫 | `python -m pytest tools/tests -q` | 终端输出 | 325 passed / 3 skipped / 15 subtests（2026-12-18，含 L1 演练与结构/文档事实守卫） | 已取证 |
| E-12 | 扩展能力信息架构收口 | `cd frontend && npm run test && npm run lint && npm run typecheck && npm run build && npm run size:gate` | `logs/test-runs/20261217/frontend-*-l1.log`、`logs/test-runs/20261217/e2e-full-l2.log` | 独立扩展页取消；84 动作嵌入 23 业务页；前端 149 文件 / 1736 例；e2e 74/74、视觉 10/10 | 已取证（2026-12-18） |

**缺口（必须如实说明）**：IT 16 例未跑；无远端 CI；无 Trivy 读数；无障碍非 axe；视觉仅 5 锚点；压力为笔记本单实例；上线闭环未完成；三指标零真人数据；K-02 裁决清单已按生产图重生成并校验，仅待教师签收。