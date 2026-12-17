# 《计算机网络》AI 助教三指标实测报告（草稿 · 待真人数据）

> 课程 4178｜起草时间：2026-12-17｜生成方式：人工整理，数据位引用仓库内可重放命令
> **状态**：草稿。目前**尚无任何真人评分/问卷数据**，三指标均不得宣称达标。

## 1. 口径

| 指标 | 定义 | 达标线 | 数据来源（唯一合法） |
| --- | --- | --- | --- |
| R-K1 知识图谱准确率 | 三人独立判定取多数票，✓ 条数 / 114 | ≥85% | `docs/operations/calibration/kg-annotation-4178.md` 的 A/B/C 栏 |
| R-K2 问答正确率 | 100 题三人独立判定取多数票，✓ 题数 / 100 | ≥90% | `tools/evaluation/kpi-qa-rater-sheet-4178.csv` 的 A/B/C 栏 |
| R-K3 满意度 | (4+5 分人数)/有效样本，Q1–Q3 总体满意度 | ≥85%，有效样本 ≥30 | `tools/evaluation/survey-responses-4178.csv` |

汇总命令（未填完自动输出“未完成”）：

```bash
python tools/evaluation/kpi-summary.py
```

## 2. 当前可用读数（非指标结论）

| 项 | 读数 | 时点/来源 | 说明 |
| --- | --- | --- | --- |
| 检索召回 `retrieval-hit-eval-4178.json` | 10/10 题命中（top_k=5），关键词命中 9/10 | 2026-12-12，`tools/calibration/retrieval-hit-eval-4178.json` | 规则化近似，不能替代 R-K2 |
| 自动判分 `run-k01-cn10-final.json` | 10/10 判对，召回@k 0.66 | 2026-12-05，`tools/evaluation/results/run-k01-cn10-final.json` | `CN-004` 事实错误仍判对，**不可作结论** |
| R-K1 真人标注 | 0/114 条（A/B/C 全空） | 2026-12-17 核对 | AI 预填参考稿见 `kg-annotation-4178-ai-prefill.md`，**不计入** |
| R-K2 真人判定 | 0/100 题（A/B/C 全空） | 2026-12-17 | 100 题评测集 `tools/evaluation/qa-set-4178-100.json` 已备好（90 题为 AI 起草，待审题复核） |
| R-K3 问卷 | 0/30 份有效问卷 | 2026-12-17 | 回收模板 `survey-responses-4178.csv`（S01–S40） |
| DeepSeek 生成链路 | 402/401 阻塞（据项目主台账） | — | 不解决额度，R-K2 实测拿不到真实生成质量 |

## 3. 已完成的准备工作

1. **100 题评测集**：`tools/evaluation/qa-set-4178-100.json`（既有 10 题 + AI 起草 90 题，覆盖 9 章与综合题；每题带 `origin`、`human_reviewed=false`）。构建脚本 `tools/evaluation/build-qa-set-4178.py`。
2. **KG 三人评分表**：`tools/evaluation/kpi-kg-rater-sheet-4178.csv`（114 行，A/B/C 留空；AI 预判列仅作参考）。
3. **QA 三人评分表**：`tools/evaluation/kpi-qa-rater-sheet-4178.csv`（100 行，A/B/C 留空）。
4. **问卷回收模板**：`tools/evaluation/survey-responses-4178.csv`（S01–S40，Q1–Q10 + 开放题必填）。
5. **问卷口径统一**：`satisfaction-survey-4178.md` 的最低样本由 ≥20 统一为 **≥30**，与结题口径一致；`S01…S30`。
6. **AI 预填参考**：`docs/operations/calibration/kg-annotation-4178-ai-prefill.md`。AI 预判 ✓ 占比 82.5%（94/114），其中 4 条知识点被 AI 判为重复/错误（7000126/7000127/7000129/7000130），9 条为部分成立。**该数字只用于提示正式标注前可清理重复节点，不是 R-K1**。

## 4. 待补（必须由真人完成）

| 项 | 负责人 | 截止建议 | 完成判据 |
| --- | --- | --- | --- |
| 3 名判定人完成 114 条 KG 标注 | 项目主指定 | 12-21 | `kpi-summary.py` 输出 k1 complete=114 |
| 审题人复核 100 题（尤其 90 道 AI 起草题） | 项目主/指导教师 | 12-21 | qa-set 中 `human_reviewed` 更新或形成复核记录 |
| 3 名判定人完成 100 题判定（需真实生成链路） | 项目主指定 | 12-22 | `kpi-summary.py` 输出 k2 complete=100 |
| 发放并回收 ≥30 份问卷（开放题必填） | 团队 | 12-22 | `kpi-summary.py` 输出 k3 有效样本 ≥30 |
| 处理 DeepSeek 额度 | 项目主 | 12-19 | `/ask` 返回真实生成而非降级/402 |
| 用真人数据填充本报告第 2/5 节并裁定是否达标 | 项目主 | 12-23 | 本报告去掉“草稿”标记 |

## 5. 指标结论（占位，待填）

| 指标 | 有效样本 | 结果 | 达标线 | 判定 |
| --- | --- | --- | --- | --- |
| R-K1 | 0/114 | — | ≥85% | 未测 |
| R-K2 | 0/100 | — | ≥90% | 未测 |
| R-K3 | 0/30 | — | ≥85% | 未测 |

> 不可宣称：在 `kpi-summary.py` 输出三项均“达标”之前，任何材料不得写“三指标已达标”。