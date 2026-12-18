# X-02 图谱驱动可解释诊断契约评审（Phase A）

- 日期：2026-12-18
- 范围：`knowledge/domain/KnowledgePointServiceImpl.java`、`learning/domain/KnowledgeMasteryComponent.java`、`LearningPathMasteryComponent.java`、`LearningPathGenerateComponent.java`、`WrongQuestionServiceImpl.java`、`LearningRiskServiceImpl.java`、`communication/domain/InterventionServiceImpl.java` 及相关 VO/Controller。
- 结论先行：已有“掌握度/薄弱先修/错题分组/学习路径/风险预测/教师干预”的零部件，且掌握度已做到“无证据不算 0/100、仅直接前置归因”；但缺**统一的可解释诊断契约、错误归因、多跳先修传播、未评估/证据不足语义以及补救后再测闭环**。本文件完成 Phase A 契约评审与 Phase B 任务拆解，不改现有实现，不把现有页面称为“已实现图谱诊断”。

## 1. 已有能力（代码核对）

| 能力 | 代码位置 | 当前事实 | 边界/风险 |
| --- | --- | --- | --- |
| 知识点掌握度 | `KnowledgeMasteryComponent` | 按课程批量加载题库/错题/考试/练习证据；同一题优先级：**最近已阅卷考试得分比例 > 最新练习 `PRACTICE_ANSWER` > 错题本 `mastered`**；无证据返回 `answered=false, score=null, level=未评估`；薄弱阈值 60；返回总题/已答/答对/未完全答对数 | 只做直接一层 `PREREQUISITE` 归因，且要求当前点与前置点都判弱；不递归、不改分；无错误原因字段 |
| 薄弱先修 | `MasteryVO.weakPrerequisites` + `WeakPrerequisiteVO` | 当前点与直接前置点均弱时返回前置 ID/名称/掌握度/等级 | 只输出前置点本身，不输出完整先修路径/跳数/证据链；未评估前置不会显示 |
| 错题按知识点分组 | `WrongQuestionServiceImpl.getByKnowledgePoints`、`WrongQuestionGroupVO` | 从题目 `knowledgePoints` JSON 提取名称分组；回填知识点 ID；列出错题与掌握率 | 与掌握度组件使用的 `question_knowledge_points` 显式绑定可能口径不一致；分组只有 mastered 率，无错因/误解分类 |
| 学习路径生成 | `LearningPathMasteryComponent`、`LearningPathGenerateComponent` | 错题分组 → 按名称匹配课程知识点 → 复用 `calculateMastery`；无证据不伪造 50 分；生成最多 16→8 个节点，弱项优先并追加“[学情诊断：掌握度约 X%，建议优先补强]”文案 | 名称匹配失败只 WARN 跳过；诊断信息只是文本拼在 `description`，不是结构化字段；无证据/薄弱状态无法在路径节点上机器区分；无再测更新 |
| 学情风险预测 | `LearningRiskServiceImpl` | 按成绩快照（<60 +35）、进度（<30% +25 / <50% +15 / 缺失 +15）、登录活跃度、近 14 天学习行为、累计时长加权，分 HIGH/MID/LOW | 活动/成绩风险，**不使用知识图谱掌握度**；权重固定且未说明与认知诊断关系；风险分数是快照，不随补救自动复评 |
| 教师干预 | `InterventionServiceImpl`、`InterventionController` | 教师按风险学生发起通知/面谈/加练（7 天待复核，关闭需结论）；加练优先错题组卷，不足 3 题时随机补课程题库 | 选题基于错题/随机，不显式绑定“诊断出的薄弱知识点/先修缺失”；关闭只写人工结论，不自动采集再测或掌握度对比 |
| 知识点学习上下文 | `KnowledgeController` / `KnowledgeExtractionController.path/plan` | 提供知识点详情、学习上下文、图谱最短路径规划、掌握度查询 | 未把这些能力组合成“学生本次诊断卡”：无统一诊断 VO/API |

## 2. 关键缺口（按影响排序）

1. **没有统一诊断契约**：掌握度、薄弱先修、错题、路径、干预分散在不同 VO/页面；无法回答“这个学生当前最该补什么、为什么、依据哪次作答、补完怎么算有效”。
2. **没有错误归因**：当前只区分“答对/未完全答对/未掌握”，没有 `errorCause`、误解点、题目步骤/知识点证据；不能把 `错题` 与 `图谱边` 形成可解释路径。
3. **先修传播仅一层且语义不足**：只返回直接前置薄弱点，无法输出“先修链/根因节点”；同时“未评估”与“已评估薄弱”在路径与前置归因里没有统一区分。
4. **题目—知识点口径可能分裂**：掌握度用显式 `question_knowledge_points` 绑定（及题目索引），错题分组用题目 JSON 内名称；同一题可能在两套口径得到不同知识点集合，需统一并留兼容回退规则。
5. **风险预测与认知诊断脱节**：风险分来自成绩/进度/登录/行为，不能说明“哪个知识点不会”；诊断结果也未回流到风险/干预策略。
6. **补救闭环缺再测证据**：干预加练不绑定诊断目标知识点；关闭仅人工结论；没有“补救前基线 → 补救动作 → 再测 → 掌握度变化”的可复算记录。
7. **无“证据不足”降级语义**：风险 LOW 易被误读为“学得好”；无作答记录的未评估点、无图谱边的点、无证据的错因必须显式标注，不能用 0 分/低风险掩盖。

## 3. 诊断契约（设计草案，Phase B 实施，评审后再定 API 路径）

### 3.1 统一出参：`DiagnosisResult`

> 原则：先**只读派生**（不新建诊断主表；若 Phase B 需要留存再评审迁移），所有结论必须带 `evidenceRefs`；证据不足返回 `UNASSESSED/INSUFFICIENT_EVIDENCE`，不得编造。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `studentId` / `courseId` | Long | 诊断对象与课程边界；权限复用 `CourseAccessControl`（学生仅看自己，教师仅看所管课程） |
| `generatedAt` | datetime | 本次派生时间 |
| `overallStatus` | enum | `EVALUATED` / `PARTIAL`（部分点未评估）/ `INSUFFICIENT_EVIDENCE`（无可用作答证据） |
| `knowledgePoints` | list | 每个知识点的诊断项，按“薄弱优先→重要度”排序；未评估项不伪造分数 |
| `remediationPlan` | object? | 由最薄弱/根因节点生成的 1–3 步补救建议（见 3.3），可为空但必须给原因 |
| `limitations` | list[string] | 数据缺口与不可宣称项（如：只覆盖有题库绑定的知识点） |

单知识点诊断项 `KnowledgeDiagnosisItem`：

- `knowledgePointId` / `name` / `pointType` / `importance`
- `mastery`：复用/对齐 `MasteryVO`（`score` 可空、`level`、`answered`、`totalQuestions`、`answeredQuestions`、`correctQuestions`、`wrongQuestions`、`note`）
- `status`：`WEAK`（score < 60 且有证据）/ `PROFICIENT`（有证据且 ≥60）/ `UNASSESSED`（无作答证据）
- `evidenceRefs`：至少能追到来源记录，字段 `{type: EXAM_QUESTION|PRACTICE_ANSWER|WRONG_QUESTION, id, questionId, scoreRatio?, wrongAnswer?, recordedAt?}`；不得只给总结文案
- `errorCauses`：list `{code, label, evidenceRefs, source: DETERMINISTIC|TEACHER|LLM_SUGGESTED, confidence: HIGH|MEDIUM|LOW}`；首期仅纳入可确定规则（如未作答、部分得分、错题本未掌握），LLM 只能给候选且标记 `LLM_SUGGESTED`，不得冒充教师结论
- `prerequisitePath`：list `{knowledgePointId, name, score, depth, relation: PREREQUISITE, status}`；首期最多 1 层（与现实现一致），Phase B 评估多跳后再放开，未评估节点显式 `UNASSESSED`
- `confidence`：`HIGH` / `MEDIUM` / `LOW` / `UNKNOWN`（按证据数量/是否有最近考试等规则给出，不凭空写高）
- `recommendedActions`：list `{action: REVIEW_RESOURCE|PRACTICE|RETEST|TEACHER_INTERVENTION, targetId?, reason, estimatedMinutes?}`，始终带 `reason` 与关联知识点

### 3.2 错误归因规则（首期最小集）

建议首期只落可解释、可复核的归因，不在 Phase A 写死全部：

| code | 触发证据（可确定） | 说明 |
| --- | --- | --- |
| `UNANSWERED` | 该题无考试/练习/错题证据 | 不是“答错”，进入未评估，不算错因 |
| `WRONG_ANSWER` | 考试题目得分 0 或错题本未掌握 | 确定答错；不自动臆测概念/计算原因 |
| `PARTIAL_SCORE` | 考试题目得分比例 0<r<1 | 部分得分，单独标记，不等同全错 |
| `MASTERED_VIA_WRONG_BOOK` | 错题本已标掌握且无更近考试证据 | 作为正向证据，不当错因 |
| `PREREQUISITE_WEAK` | 当前点弱且直接前置点弱（有证据） | 图谱先修归因，输出边与证据 |
| `CONCEPT_CONFUSION` / `CALCULATION_ERROR` / `PROTOCOL_FLOW` | 教师标注或题目 rubric/错因字段（当前模型未统一存储，Phase B 设计存储后启用） | 不能从答错文本自动判定；LLM 仅可建议且需人工确认 |

### 3.3 补救与再测闭环（Phase B）

1. 选取 1–3 个目标：优先 `WEAK` 且先修缺失的节点；无证据则给“先测/补学”而不是直接下结论。
2. 每个动作绑定 `knowledgePointId`，复用既有资源挂接、题库/变式、`LearningPathNode` 或 `InterventionRecord`，不新建重复任务系统。
3. 再测条件：完成补救动作后，用同知识点变式/题库题生成再测；记录 `preScore → postScore` 与证据 ID；掌握度按既有优先级重新计算，保留前后两次快照供对比。
4. 教师干预加练优先从诊断目标知识点绑定的题目中抽题；不足时显式提示“覆盖不足”，不静默用随机题冒充精准加练。
5. 页面落点：嵌入现有学生学习/错题/学习路径页与教师学情/干预页；**不新增独立扩展页**。

### 3.4 API 与权限草案（Phase B 评审）

- 学生读取自己的课程诊断：`GET /learning/diagnosis?courseId=...`（或既有 mastery/path 端点增量扩展，优先复用现有前缀与响应封装 `ApiResponse`）。
- 教师读取课程内学生诊断/班级薄弱聚合：复用教师学情权限与 `CourseAccessControl`，不新增绕过课程归属的入口。
- 本节仅是契约草案，字段/路径在 Phase B 实现前需评审并由测试锁定。

## 4. Phase B 实施拆解与验收

| 任务 | 交付 | 验收 |
| --- | --- | --- |
| X-02-1 统一题目—知识点口径 | 明确 `question_knowledge_points` 与题目 JSON 的优先级/回退；修正错题分组/掌握度/路径的不一致，补测试 | **已完成（2026-12-18）**：`WrongQuestionServiceImpl` 与 `KnowledgeMasteryComponent` 统一为“显式绑定优先、无绑定才回退题目 JSON”；绑定存在但课程不符/已删时不回退旧名称；新增 2 例测试（显式优先、无绑定兼容）。`mvn -Dtest=WrongQuestionKnowledgePointMappingTest,... test` 47 passed |
| X-02-2 诊断 VO 与只读服务 | 新增/扩展诊断组件输出 `DiagnosisResult`；复用 `KnowledgeMasteryComponent` 证据优先级；补单测 | **已完成（2026-12-18）**：新增 `DiagnosisResultVO`、`DiagnosisApplicationService`、`GET /learning/diagnosis?courseId=&studentId=`（`DiagnosisController`，学生仅本人、教师/管理员课程可读且目标学生有已通过选课）；`KnowledgeMasteryComponent.linkedQuestionIds` 挂题目证据链，只读聚合错题/练习/已阅卷考试；无证据返回 `UNASSESSED`/`score=null`/`confidence=UNKNOWN`，薄弱点先修、确定性归因与建议动作输出；新增 5 例测试（弱项+先修+未评估、全未评估、未选课拒绝、学生越权拒绝、学生本人/教师代查）；定向 5 passed，后端全量 5434 例 / 0 失败 / 0 错误 / 1 跳过（431 个测试类，日志 `logs/test-runs/20261218-backend-full-x02-2.log`） |
| X-02-3 错误归因与先修路径 | 首期确定性归因码 + 直接先修边/路径；未评估节点显式标记；LLM 仅候选且有标记 | **已完成（2026-12-18，确定性规则部分）**：无任何可追溯证据时不再凭掌握度数字生成错因（补 `noEvidenceDoesNotFabricateErrorCause` 测试）；真实样本 `student`(id=4) / 课程 4178 冒烟：返回 563 个知识点，WEAK 8 / PROFICIENT 6 / UNASSESSED 549，`overallStatus=PARTIAL`；弱项证据条数 1–3、归因为 `PARTIAL_SCORE`/`WRONG_ANSWER`，`物理层与数据通信基础` 命中 `PREREQUISITE_WEAK` 且先修路径给出 `网络体系结构与分层模型`；学生查他人 `403`、教师代查 `200`。LLM 候选归因本轮未接入 |
| X-02-4 补救与再测 | 目标知识点绑定动作/加练/再测；记录前后掌握度；教师干预关闭可引用再测证据 | **已完成（2026-12-18，第一版闭环）**：①`QuestionPracticeResultVO` 增加 `previousMastery/masteryDelta/retestOutcome`（`BASELINE/IMPROVED/DECLINED/UNCHANGED/UNKNOWN`），`QuestionPracticeServiceImpl.checkAnswer` 在写入练习记录前后各算一次掌握度并输出差值，新增 2 例测试（40→70 记 IMPROVED +30；无基线记 BASELINE 不伪造提升）；②`InterventionServiceImpl` 加练只取未掌握错题，不足 3 道明确报错，不再随机补题（新增拒绝测试并把原补齐测试改为只使用错题）；③新增 `GET /interventions/{id}/retest`（仅课程负责人）汇总干预发起后的 `PRACTICE_ANSWER` 次数/答对次数/覆盖知识点，`close` 响应同时附带 `retest` 摘要，新增 2 例测试 |

> 说明：本版“补救再测”复用已有 `PRACTICE_ANSWER` 学习记录与掌握度重算，不新增数据库表/列；教师干预目标知识点与再测基线仍在 X-02-5 页面嵌入时按现有字段呈现。
| X-02-5 页面嵌入与验收 | 嵌入现有学习/错题/路径/教师学情页；真数据演练 + 回归 | **已完成（2026-12-18）**：①错题本「画像」页嵌入「图谱诊断」卡片，展示已评估/薄弱/已掌握/未评估数量、薄弱点分数、归因、先修路径、证据条数与建议动作；诊断失败独立报错，不拖垮画像表；②学生练习页提交后展示「再测：40 分 → 70 分（提升 30 分）」前后对比；③教师干预面板关闭弹窗自动拉取 `GET /interventions/{id}/retest` 并显示“干预后练习 N 次、答对 M 次”再测证据；④未新增独立页面；定向 Vitest 3 文件 35 例通过、`npm run typecheck` 与 `npm run lint` 通过 |

## 5. 待项目主/教师确认

- 薄弱阈值是否继续沿用 60（现实现）；是否需要区分“未评估”和“评估为低”在前端的主文案。
- 题目—知识点唯一事实源：是否以 `question_knowledge_points` 为准、题目 JSON 仅兼容回退。
- 错误归因码表是否需要教师自定义；Phase B 是否先只做确定性归因，LLM 候选严格标记待确认。
- 单章/单课程试点样本（4178）与教师抽检时间窗。

## 6. 当前边界

- 当前已交付 X-02-1 至 X-02-5：统一口径、只读诊断接口、确定性归因/先修路径、补救再测闭环（练习前后掌握度 + 教师再测证据）以及错题本画像/学生练习/教师干预三处页面嵌入；未新增独立页面。
- 可主张“已具备图谱诊断只读接口、确定性归因、直接先修路径、练习再测前后对比与干预再测证据摘要”；**仍不可主张**“LLM 语义归因”“多跳先修传播”或“三指标已达标”。
- 现有代码可主张“已有掌握度/薄弱先修/错题分组/风险预测/干预记录基础，以及只读诊断 VO 与证据链接口”；**不可主张**“错误归因与补救后再测闭环已完成”或“页面已展示诊断证据链”。