# evaluation · RAG 评测与回归

本目录只放“怎么跑评测、怎么判回归”的最小说明；评测结果落 `tools/calibration/`，冻结基线落 `tools/evaluation/baselines/`。

## 1. 前置

- EngineHub :8600 已启动（知识库随该进程）；课程 4178 的语料已导入。
- Python 3.11；脚本只用标准库。

## 2. 跑一次检索评测

```bash
python tools/evaluation/retrieval-hit-eval.py --course-id 4178 --course-name 计算机网络 --top-k 5
```

输出：控制台读数 + `tools/calibration/retrieval-hit-eval-4178.json`。

口径：

- **召回率**：`/api/v1/rag/retrieve` 返回 sources 非空的题数 / 总题数。
- **关键词命中率**：top_k 正文出现题目 `keywords` 任一项的题数 / 总题数。这是**规则化近似**，不等于“答案正确率”；最终结论仍以人工或标注集为准。

## 2.5 统一问答/检索评测（X-03 Phase A）

```bash
# 4178 主评测集 + 拒答/边界守卫集（可多选 JSON，ID 必须唯一；需后端 /api/rag/* 已启动）
python tools/evaluation/evaluate.py \
  --base http://localhost:8080/api --username <账号> --password <密码> \
  --course 4178 --topk 5 --ask --tag all-v1 \
  --qa-set tools/evaluation/qa-set-4178-100.json tools/evaluation/qa-set-4178-guardrails.json \
  --out tools/evaluation/results/run-all-v1.json

# 合并语料 RAG / GraphRAG / 无检索对照结果
python tools/evaluation/evaluate.py --merge results/a.json results/b.json results/c.json --out results/report.md
```

- 指标口径：
  - **Hit@k / Recall@k / MRR@k**：对可答题（`expected_refusal != true`）基于关键词匹配检索片段，属于规则化近似；
  - **答案覆盖率 / 诚实拒答率**：沿用原有自动近似指标；
  - **拒答准确率**：仅对显式带 `expected_refusal` 标注的题目计算，同时覆盖超纲拒答与课程内不误拒；
  - **人工正确率 / 忠实度**：通过 `--ratings ratings.json|ratings.csv` 单独输入（`id,correct,faithful`），未输入时为 `null`，不得用自动指标替代。
- `qa-set-4178-guardrails.json`：10 道超纲拒答题 + 10 道课程内对照题（AI 起草、`human_reviewed=false`）；用于边界回归，未经教师复核不得对外称为真人标注集。
- 输出 JSON 保留完整答案、检索片段与题目元信息，供人工盲评和失败案例追溯。

## 3. 判回归

```bash
python tools/evaluation/rag-regression.py
```

- 默认基线：`tools/evaluation/baselines/retrieval-hit-4178-baseline.json`（2026-12-05 冻结，10 题 / 召回 10/10 / 关键词 9/10 / 失败 0）。
- 默认当前：`tools/calibration/retrieval-hit-eval-4178.json`。
- 判定：题目数不得减少；召回率、关键词命中率不得低于基线（`--tolerance` 可放宽比率，默认 0）；调用失败不得增加。
- 退出码：0 无回归；1 有回归；2 输入错误。

## 4. 脏数据回流负向门禁（SC-05b）

```bash
python tools/evaluation/rag-dirty-corpus.py
```

- 案例：`tools/evaluation/dirty-corpus-cases.json`。每条案例是一次“已确认脏/已下线语料”的定向查询，`forbidden_source_contains` 命中任一条来源即 FAIL。
- 输出：控制台 PASS/FAIL + `tools/calibration/dirty-corpus-4178.json`。
- 退出码：0 全部通过；1 脏数据被召回或调用失败；2 输入错误。
- 规则：每发生一次脏数据回流/下线残留，先补一条案例复现 RED，再修数据或状态，复跑转 GREEN；不得为了让门禁变绿而删案例。
- 当前仅 1 条真实案例（`DIRTY-4178-001`），不能据此宣称“全库无脏数据”。

## 5. 基线更新规则

- **只在确认改进后更新**：先复跑、人工核对题目与命中原因，再把新的结果文件复制为基线，并在提交信息里写清“为什么这次下降/上升是合理的”。
- **回归时不得更新基线**：下降先查语料、索引、top_k、权限过滤与引擎版本。
- 基线文件自带 `generated_at` 与 `rows`；更新时保留原文件到 Git 历史，不覆盖式“洗掉”证据。

## 6. 不可宣称

- 检索命中不等于答案正确；关键词命中更不等于语义正确。
- 10 题是小样本；不得用本目录读数宣称“问答准确率 ≥90%”。
