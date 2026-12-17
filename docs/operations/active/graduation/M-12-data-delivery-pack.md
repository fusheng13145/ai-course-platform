# 数据交付包清单（M-12）

> 初稿 · 2026-12-17｜校验脚本：`tools/evaluation/verify-delivery-pack.py`

## 1. 交付内容

| 类别 | 路径 | 内容/规模 | 状态 |
| --- | --- | --- | --- |
| 知识图谱数据包（只读基准） | `tools/evaluation/source/computer-network-4178/` | 563 节点、2094 关系、10 章节、384 挂接；含 manifest 与隐私声明 | 2026-12-17 生产快照 |
| 图谱质量报告 | `tools/evaluation/source/computer-network-4178/quality-report.{md,json}` | P0=0、P1=3 类（75/36/42）、P2=1（章节级先修边），门禁 PASS | 2026-12-17（`data/kg-audit/` 为 2026-12-12 旧快照历史报告） |
| 数据集（K-03） | `tools/evaluation/datasets/4178/` | `entities.csv` 563 行、`relations.csv` 2094 行、`chapters.csv` 10、`chapter-points.csv` 384、`qa-pairs.jsonl` 100、数据字典/标注规范/质量摘要/README | 本轮生成 |
| 评测集（K-01） | `tools/evaluation/qa-set-4178-100.json` | 100 题（既有 10 + AI 起草 90，全部待复核） | 本轮生成 |
| 评分表/问卷模板 | `tools/evaluation/kpi-kg-rater-sheet-4178.csv`、`kpi-qa-rater-sheet-4178.csv`、`survey-responses-4178.csv` | 114 行 / 100 行 / S01–S40 | 本轮生成（空白待真人） |
| 三指标汇总脚本 | `tools/evaluation/kpi-summary.py` | 读取上述 CSV，未填完输出“未完成” | 本轮 |
| 人工标注模板 | `docs/operations/active/kg-annotation-4178.md`、`satisfaction-survey-4178.md` | 114 条三栏空 / 10 题问卷 | 既有 |
| 图谱裁决清单（K-02） | `docs/operations/active/kg-adjudication-4178.md`、`tools/evaluation/kg-adjudication-4178.csv` | 现有 155 条仍基于旧快照；脚本 `kg-adjudication-4178.py` 路径失效，需按生产图重生成（应为 75/36/42/1 并随质量报告核对） | **待重生成** |
| 生成/校验脚本 | `tools/evaluation/build-qa-set-4178.py`、`kg-prefill-4178.py`、`kg-adjudication-4178.py`、`build-dataset-4178.py`、`verify-delivery-pack.py` | 可重放；`kg-adjudication-4178.py` 依赖路径失效待修 | 本轮 |

## 2. 交付前校验

```bash
python tools/evaluation/verify-delivery-pack.py
```

校验内容：文件存在、行数/题数/章节数、JSON 可解析、无“已达标/已验收”等越线措辞、dataset 与只读基准一致。输出 `PASS` 才可打包。

## 3. 打包与边界

1. 校验通过后压缩 `tools/evaluation/datasets/4178/` 与评测/评分模板；**不打包** `.env`、密钥、会话夹具、日志。
2. 隐私：数据集不含教师/学生身份、账号、选课成绩与 AI 对话（与 manifest.privacy 一致）。
3. 交付状态：**工作底稿版**。问答集 90 题为 AI 起草待审题复核；标注/问卷/教师签收均未完成，不得在交付说明写“已验收/已达标”。