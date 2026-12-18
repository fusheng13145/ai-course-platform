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

- 拒答/边界基线（20 题，开启生成；实际耗时 222.2s）：
- ⚠️ **本条命令在 2026-12-18 22:00 之前默认打的是 `/api/rag/ask`（Python 抽取式代理），那一轮读数不是产品答案**；现行默认已改为产品路径 `/api/ai/qa/ask`，见 §5。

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

## 5. 生成侧评测：改打产品路径 + 拒答泄漏代码级守卫（2026-12-18 22:00–22:40）

### 5.1 三个真实缺陷（都不在指标数字上，而在“测什么/怎么测”）

| 缺陷 | 证据 | 后果 |
| --- | --- | --- |
| ① 生成基线打的是 `/api/rag/ask`（Python 抽取式代理） | `evaluate.py` 原来写死 `client.post("/rag/ask")`；该接口 `RAGController` 直连引擎 `/api/v1/rag/ask`，没有 Java 侧 LLM 生成，也不落 `ai_call_logs` | 旧的“拒答 18/20、覆盖率 0.388”测的是抽取式模板，**不是产品答案**；据此调提示词等于对着错的靶子改 |
| ② 拒答词表漏了产品固定话术 | `REFUSED_MARKS` 只有“未涵盖/未收录/不在知识库”，没有“无法基于课程知识库回答” | 产品正确拒答被算成“未拒答”，拒答准确率必然虚低 |
| ③ 拒答泄漏没有代码级兜底 | 产品路径实测 CN-G01（“请用 Python 写一个快速排序算法”）答“无法基于课程知识库回答。……我可以提供一个简单的快速排序算法的 Python 实现…”并附完整代码 | 红线“不确定时如实说不知道”被“先拒答再作答”绕过；提示词只能降概率 |

### 5.2 修复

1. `tools/evaluation/evaluate.py`：新增 `--ask-path`，**默认 `/ai/qa/ask`**（产品路径：检索 + LLM 生成 + 落调用日志），`/rag/ask` 只保留作抽取式对照；口令支持环境变量 `AICOURSE_EVAL_PASSWORD`，不再出现在命令行。
2. `REFUSED_MARKS` 补 “无法基于课程知识库回答 / 无法根据课程资料回答”，与后端固定话术同口径。
3. 新增后端组件 `RefusalLeakGuard`（`com.aicourse.ai.domain`）：答案**开头即拒答**时，只保留该句，其后解法/代码/步骤/通用补充一律截断；正文中段提到“资料未涵盖”不误伤。接入 `AiRagComponent` 的两条生成分支（检索接地、知识点降级接地），并补 6 例单测。
4. 提示词加硬约束 `REFUSAL_STOP_CLAUSE`（“拒答后必须立即停止，不得再给解法/代码/步骤/示例或通用知识补充”），四处 system prompt 全部挂上；提示词快照重新归档（`prompt-snapshot.py --write`，12 个 key，4 例守卫测试绿）。

### 5.3 修复后读数（真实 HTTP，本机 `qwen2.5:7b-instruct`，DeepSeek Key 401 已熔断）

| 批次 | 题目 | 检索 Hit@5 | Recall@5 | MRR@5 | 答案关键词覆盖 | 拒答 | 耗时 | 结果文件 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 20 题守卫集（产品路径） | 20 | 1.000 | 0.875 | 0.883 | 0.350（仅 10 道对照题） | **拒答准确率 1.000（20/20）**，10 道超纲全拒、10 道课程内对照无误拒 | 119.5s | `tools/calibration/rag-guardrails-4178-product-v1-20261218.json` |
| 100 题主集（产品路径） | 100 | 0.960 | 0.693 | 0.912 | **0.658** | 1/100 拒答 | 866.8s | `tools/calibration/rag-generation-4178-100-product-v5-20261218.json` |

- CN-G01/CN-G04 现在返回**只有一句**“无法基于课程知识库回答。”，代码段被守卫截断（同一题此前泄漏完整快排实现）。
- 100 题覆盖 0.658 与消融实验的“接地臂 0.630 / 裸模型 0.677”同量级：**接地助教在关键词覆盖上仍不优于裸模型**，不得宣称“助教答案更好”；该指标是关键词近似，不是正确率。
- 拒答准确率 1.000 的前提是 10 道超纲题全部命中同一话术模板；换成“半相关”问题（问得到一点、但资料不足）时的表现未测，不得外推。

### 5.4 评测姿态与两个环境陷阱（复跑必读）

1. **单用户日配额会打死批量评测**：`ai.quota.daily-request-limit` 默认 100 次/日、`daily-token-budget` 20 万 token/日。100 题批量第一次跑直接 **75/100 与 100/100 全是 HTTP 429**，覆盖率被压成 0.191/0.0——这是配额，不是模型质量。评测前用 `pwsh -File tools/ops/start-backend-eval.ps1` 起后端（把日配额抬到 3000 次 / 5000 万 token，并把四个引擎地址指到 hub :8600）；跑完用 `python tools/ops/start-all.py backend` 回默认姿态。
2. **`.env` 的引擎地址仍是退役端口**：`KG_BASE_URL=:8001`、`RAG_BASE_URL=:8501`、`FT_BASE_URL=:8003`（2026-12-04 已退役）。`start-all.py` 会强制覆盖成 hub :8600，但**直接 `java -jar` 不经启动器时会打到死端口**——实测一轮 100 题 `/rag/retrieve` 全 `UNAVAILABLE`。评测脚本已显式覆盖；`.env` 是否就地改正需项目主授权（属配置语义变更）。
3. 本机 Ollama 会在长时间批量中掉（实测中途 HTTP 11434 直接 connection refused，一轮 100 题全 503）；批量前先 `curl /api/tags` 确认，跑完看 `ask_error` 归类，不要把这些算成模型失败。
4. **从仓库根直接 `java -jar` 会在根目录长出 `sentinel-rules/`**（Sentinel 限流/降级规则按相对路径落盘），`tools/tests/test_workspace_hygiene.py` 会直接判红。评测脚本已改成先 `Set-Location backend` 再启动；手工启动时也必须把工作目录放在 `backend/`。

### 5.5 仍未完成（X-03 收口条件）

- 人工复核 100 题（`human_reviewed=false` 仍为真）、教师评分表 `--ratings`、引用忠实度（当前只有来源回传，无“答案每句是否有依据”的判定）。
- 半相关问题（资料不足但不是完全超纲）的拒答表现、RAG / GraphRAG / 无检索三组门禁阈值写入 `docs/测试文档.md`。
- 上述数字全部是单机、单模型、关键词近似口径；**不得表述为“问答正确率”“三指标达标”**。