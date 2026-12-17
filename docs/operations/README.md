# docs/operations 索引

> `docs/` 根目录只放 12 份主文档（加 `README.md` 索引页）；本目录放**运行期材料与证据**，按生命周期分层。
> 更新规则：活跃材料结项后移入 `evidence/` 或按归并规则删除（原文靠 Git 历史）；不要在本目录新增 `*-YYYY-MM-DD.md` 一次性批次记录。

## 1. active/（当前任务仍在用，需维护）

| 文件 | 用途 | 状态 / 备注 |
| --- | --- | --- |
| `kg-annotation-4178.md` | K-01 知识图谱标注模板（114 条） | 待真人评分；AI 预填仅参考 |
| `kg-annotation-4178-ai-prefill.md` | K-01 AI 预填参考 | 不计入指标，不得冒充真人 |
| `kg-adjudication-4178.md` | K-02 逐条裁决清单 | 待按生产图复核；历史口径需核对 |
| `kpi-measurement-report-4178-draft.md` | K-01 三指标报告草稿 | 数值留空待实测 |
| `satisfaction-survey-4178.md` | K-01 满意度问卷模板（S01–S40） | 待真人填写 |
| `k05-textbook-main-table-runbook.md` | K-05 教材主表接入手册 | 生产已执行，保留复核/回滚路线 |
| `k05-structure-alignment-20261217.md` | K-05 结构对齐执行证据 | 已执行记录（2026-12-17） |
| `graduation/` | K-04 结题初稿（9 份 + README） | 继续维护至结题 |

## 2. evidence/（冻结证据，只读；不再作为任务状态来源）

| 文件 | 说明 |
| --- | --- |
| `ai-trace-4178-20261212.md` | AI 调用链取证 |
| `ALERT_CALIBRATION_REPORT.md` | 告警口径校准 |
| `audit-pointcut-20261214.md` | 端点审计切片 |
| `corpus-lifecycle-4178-20261212.md` | 语料生命周期验证 |
| `d04-course-pipeline-20261217.md` | 课程建图流水线预演 |
| `engine-structure-n12-20261214.md` | 引擎结构冒烟 |
| `sc03c-runtime-20261212.md` | SC-03 运行态验证 |
| `sc03d-engine-chunk-filter-20261213.md` | SC-03 引擎过滤验证 |
| `sc05b-lifecycle-4178-20261212.md` | SC-05 生命周期验证 |
| `sc05c-chapter-visibility-4178-20261212.md` | SC-05 章节可见性验证 |
| `sc06-batch-ops-4178-20261212.md` | SC-06 批量运维验证 |
| `sc08-ai-guard-drill-20261214.md` | SC-08 AI 防护演练 |
| `sc09-collaboration-handover-20261217.md` | SC-09 课程协作移交验证 |
| `sc10-second-course-20261217.md` | SC-10 第二门课验证 |

## 3. backup-drill/ 与 plans/

- `backup-drill/`：备份恢复演练原始输出（只读）。
- `plans/`：治理方案与资产清单（`repository-governance-plan.md`、`asset-inventory.csv`）。

## 4. 禁止项

- 不在本目录重复维护线程状态表（唯一来源：`docs/当前状态与待办.md`）。
- 不把密钥、口令、Cookie、连接串写入任何文档或证据文件。
- 新的验证结论优先并入主文档，只保留可复现命令与必要证据文件。