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

## 4. 文档图策略检索基线与可用性修复（2026-12-18）

### 4.1 初始阻塞与根因

- 初始实测 `GET /api/rag/deepgraph/documents?courseId=4178` 可列 11 篇，但每篇 `hasGlobalGraph=false`、`chaptersCount=0`；`POST /api/rag/deepgraph/retrieve` 返回 HTTP 503；Hub 直接调用返回“课程 4178 尚未构建文档检索索引”。
- 定位到两个真实缺陷：
  1. `persistence.faiss_dir()` 把中文文档名拼进 FAISS 目录路径（Windows 下 FAISS C++ 文件 API 报 `Illegal byte sequence`），而且 `rebuild_pipeline_from_disk` 对加载异常静默返回 None；
  2. `api.py:list_documents` 的 `has_faiss_index` 实际检查的是原文文件是否存在，不是 FAISS 索引，导致页面/接口误报“有索引”。
- 修复：
  - `faiss_dir` 改为纯 ASCII 的 `safe_hash_name`；新增 `has_faiss_index` 检查 `index.faiss` + `index.pkl` 真实存在；列表接口改用它；
  - `OllamaEmbedder.embed_documents` 按 16 条分批提交，避免 655 KB 教材整本一次嵌入压垮本地 `llama-server`（实测未分批时 `/tokenize` 连接被拒）；
  - 用修复后代码重算 4178 的 11 篇文档索引（仅向量索引，未构建章节/全局图），`rebuild_pipeline_from_disk` 恢复为 **799 块**、11/11 文档有 FAISS。
- 验证：Hub 重启后 `POST /api/v1/deepgraph/retrieve` 与后端 `POST /api/rag/deepgraph/retrieve` 均返回 200 / `mode=ENGINE`。

### 4.2 120 题文档图策略检索基线

- 命令（`--strategy deepgraph`，不生成答案；结果 JSON `tools/calibration/rag-retrieval-deepgraph-4178-120-v1-20261218.json`）：

```bash
python tools/evaluation/evaluate.py --base http://localhost:8080/api \
  --username teacher --password <redacted> --course 4178 --topk 5 \
  --tag retrieval-deepgraph-120-v1 --strategy deepgraph \
  --qa-set tools/evaluation/qa-set-4178-100.json tools/evaluation/qa-set-4178-guardrails.json \
  --sleep 0 --out tools/calibration/rag-retrieval-deepgraph-4178-120-v1-20261218.json
```

| 策略 | 可答题数 | 检索 Hit@5 | Recall@5 | MRR@5 | 耗时 |
| --- | --- | --- | --- | --- | --- |
| 语料 RAG（`rag-retrieval-4178-120-v1`） | 110 | **0.964**（106/110） | **0.710** | **0.909** | 31.3s |
| 文档图策略（`retrieval-deepgraph-120-v1`，当前 0 图边） | 110 | 0.900（99/110） | 0.589 | 0.760 | 124.7s |

- 文档图策略未命中（11 题）：`CN-009`、`CN-019`、`CN-024`、`CN-027`、`CN-029`、`CN-039`、`CN-069`、`CN-081`、`CN-095`、`CN-097`、`CN-100`；无请求错误。
- **诚实口径**：该轮文档图的 `chaptersCount=0`、`hasGlobalGraph=false`，所以这轮实际是“文档图策略的向量检索面”，**不是带章节图/全局图上下文的 GraphRAG 效果**；需要 X-01 构建章节图后再跑一次带图上下文的对照，不能把 0.900 当作 GraphRAG 上限。
- 本轮修复与基线已记录，但仍未完成：无检索裸模型对照、人工复核与评分、引用忠实度、回归阈值写入 `docs/测试文档.md`。