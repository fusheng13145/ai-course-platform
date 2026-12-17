# docs/operations 索引

> `docs/` 根目录只放 12 份主文档（加 `README.md` 索引页）；本目录放**运行期材料与治理计划**，历史证据不再保留（原文查 Git 历史）。

## 1. active/（当前任务仍在用，需维护）

| 文件 | 用途 | 状态 / 备注 |
| --- | --- | --- |
| `kg-annotation-4178.md` | K-01 知识图谱标注模板（114 条） | 待真人评分；AI 预填仅参考 |
| `kg-annotation-4178-ai-prefill.md` | K-01 AI 预填参考 | 不计入指标，不得冒充真人 |
| `kg-adjudication-4178.md` | K-02 逐条裁决清单（154 条，2026-12-17 按生产快照重生成） | 待教师逐条裁决签收 |
| `kpi-measurement-report-4178-draft.md` | K-01 三指标报告草稿 | 数值留空待实测 |
| `satisfaction-survey-4178.md` | K-01 满意度问卷模板（S01–S40） | 待真人填写 |
| `k05-textbook-main-table-runbook.md` | K-05 教材主表接入手册 | 生产已执行，保留复核/回滚路线 |
| `graduation/` | K-04 结题初稿（9 份 + README） | 继续维护至结题 |

## 2. plans/（治理记录）

- `repository-governance-plan.md`：仓库治理方案（Phase 0–6）。
- `asset-inventory.csv`：治理前资产盘点清单（历史基线）。

## 3. 清理规则

- 一次性验证/演练证据不落库，结论并入主文档与提交信息，原文查 Git 历史。
- 备份只保留一份当前生产库快照：`data/backups/current-20261217.sql.gz`；更早的一次性备份已清理。
- `logs/` 只保留当前运行中的 `api.log` / `hub.log` / `minio.log` / `web.log`；`logs/test-runs/` 等历史测试日志不保留。
- 不把密钥、口令、Cookie、连接串写入任何文档或证据文件。