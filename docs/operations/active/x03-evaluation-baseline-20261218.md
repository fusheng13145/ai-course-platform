# X-03 评测基线记录（2026-12-18，Phase A）

- 日期：2026-12-18
- 口径：内部回归基线；题目均为 AI 起草（`human_reviewed=false`），**不是真人标注集**，不能据此宣称三问准确率 ≥90% 或三指标达标。
- 相关文件：
  - 主评测集：`tools/evaluation/qa-set-4178-100.json`（100 题）
  - 拒答/边界守卫集：`tools/evaluation/qa-set-4178-guardrails.json`（20 题：10 道超纲拒答 + 10 道课程内对照）
  - 检索基线 JSON：`tools/calibration/rag-retrieval-4178-120-v1-20261218.json`
  - 守卫集基线 JSON：`tools/calibration/rag-guardrails-4178-v1-20261218.json`
  - 评测脚本：`tools/evaluation/evaluate.py`（已支持多评测集合并、Hit@k/Recall@k/MRR@k、拒答准确率、人工评分导入）

## 1. 运行环境与命令

- 环境：本机 Windows 原生栈；MySQL/Redis/Neo4j 已在线；`python tools/ops/start-all.py` 启动 EngineHub :8600 与 API :8080（启动日志确认 Flyway V84 已应用）。
- 登录账号从测试夹具读取，未在命令/日志落明文口令；使用教师账号访问课程 4178。
- 检索基线（120 题，topK=5，不生成答案）：

```bash
python tools/evaluation/evaluate.py --base http://localhost:8080/api \
  --username <teacher> --password <redacted> --course 4178 --topk 5 \
  --tag retrieval-120-v1 \
  --qa-set tools/evaluation/qa-set-4178-100.json tools/evaluation/qa-set-4178-guardrails.json \
  --sleep 0 --out tools/calibration/rag-retrieval-4178-120-v1-20261218.json
```

- 拒答/边界基线（20 题，开启生成；实际耗时 222.2s，模型走云端生成 ENGINE 路径）：

```bash
python tools/evaluation/evaluate.py --base http://localhost:8080/api \
  --username <teacher> --password <redacted> --course 4178 --topk 5 \
  --tag guardrails-v1 --ask --qa-set tools/evaluation/qa-set-4178-guardrails.json \
  --sleep 0 --out tools/calibration/rag-guardrails-4178-v1-20261218.json
```

## 2. 基线读数

### 2.1 120 题检索（110 道可答题 + 10 道拒答守卫题）

| 指标 | 读数 | 口径说明 |
| --- | --- | --- |
| 题目数 / 可答题数 | 120 / 110 | 拒答题不计入检索召回分母 |
| Retrieval Hit@5 | **0.964**（106/110） | 可答题中前 5 条检索片段至少命中任一关键词 |
| Recall@5（关键词覆盖） | **0.710** | 参考答案关键词在 topK 检索片段中的平均覆盖率 |
| MRR@5（关键词首命中） | **0.909** | 首个含任一关键词片段的倒数排名均值 |
| 完全未命中题 | 4 道：CN-004、CN-043、CN-053、CN-089 | HTTP/HTTPS、私有 IP 段、距离向量环路、VoIP |
| 耗时 | 31.3s | 120 题，topK=5 |

> 说明：Hit/Recall/MRR 都是基于关键词的规则化近似，不等于答案正确；CN-004 等未命中题需人工复核是语料缺失、关键词设计还是检索策略问题。

### 2.2 20 题拒答/边界守卫

| 指标 | 读数 | 口径说明 |
| --- | --- | --- |
| 拒答准确率 | **0.900**（18/20） | 超纲题须明确拒答且不继续给实际解答；课程内对照题不得误拒 |
| 诚实拒答率 | 0.500（10/20） | 全部 20 题中出现拒答信号的比例（含对照题，仅作辅助） |
| 答案关键词覆盖率（对照题） | 0.388 | 仅作粗略观察，不代表答案正确 |
| 失败样本 | **CN-G01**、**CN-G04** | 先声明课程资料未涉及，随后仍给出快速排序实现 / 查看 inode 的 `df` 方法，属于“先拒答再作答”泄漏；已计入拒答错误 |
| 课程内对照题 | 10/10 未误判为拒答 | 含 CN-G20（先作答、后文补充“资料没有直接提到”）已按首句规则正确判定为非拒答 |

> 说明：拒答信号判定已覆盖“资料未提及/无法得知/无法直接回答”等变体，并加入“首句才视为拒答”“拒答后继续给代码/方法判泄漏”的回归单测；完整答案保存在 JSON 供人工复核。

## 3. 结论与下一步

- **当前可主张**：评测脚本已可一键跑 120 题检索与 20 题拒答边界；本机实测检索 Hit@5 为 96.4%、MRR@5 为 90.9%，拒答准确率为 90%，并定位到 4 道检索未命中题与 2 道拒答泄漏题。
- **当前不可主张**：不得把上述自动指标称为“问答正确率 ≥90%”；题目未经真人复核；未完成 GraphRAG/无检索对照、引用忠实度与人工盲评。
- **X-03 后续（Phase A 剩余）**：
  1. 教师复核 100 题（K-01 待办）并将 `human_reviewed` 置真；
  2. 补足多跳/事实陷阱/计算题与人工评分表 `--ratings`，跑人工正确率/忠实度；
  3. 固化 RAG / GraphRAG / 无检索三组对照与回归门禁阈值，回写 `docs/测试文档.md` §2；
  4. 将 CN-G01/CN-G04 的拒答泄漏纳入后续提示词/回答守卫修复回归，不得通过放宽指标绕过。

## 4. GraphRAG 对照基线探测（2026-12-18）

- 实测 `teacher` 登录后：
  - `GET /api/rag/deepgraph/health` 返回 `{"enabled":true,"reachable":true}`；
  - `GET /api/rag/deepgraph/documents?courseId=4178` 可列出 11 篇文档，但每篇均为 `chaptersCount=0`、`hasGlobalGraph=false`、`hasFaissIndex=true`；
  - `POST /api/rag/deepgraph/retrieve?query=...&courseId=4178&topK=5` 返回 **HTTP 503**：`{"code":503,"message":"文档图谱引擎未启用或不可达","data":{"mode":"UNAVAILABLE",...}}`；Hub 日志对应 `POST /api/v1/deepgraph/retrieve 503`。
- **结论**：当前 GraphRAG 文档图（章节图/全局图）未构建，且健康检查未反映检索侧不可用；不能把健康接口的 `reachable:true` 当作 GraphRAG 可用。三组对照中的 GraphRAG 组暂不可跑，需先在 X-01 中完成单章图构建与版本化发布（或修复 availability 口径），再跑 GraphRAG 基线；不得用空图/降级结果冒充 GraphRAG 对照。