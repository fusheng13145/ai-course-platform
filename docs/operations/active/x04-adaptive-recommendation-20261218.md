# X-04 学习数据飞轮与自适应推荐（2026-12-18，第一版）

## 已完成

1. **下一步最佳动作（学生侧）**：`GET /api/learning/next-best-actions?courseId=`
   - 复用 X-02 `DiagnosisApplicationService`（已阅卷考试、练习作答、错题本事实），不新建重复事实表。
   - 排序固定为 **先修薄弱（WEAK） > 逾期任务（已发布、截止已过且本人未提交） > 同点巩固（PROFICIENT）**；薄弱知识点按掌握度升序、重要性降序取前 3 个，每个最多给 `REVIEW_RESOURCE` 与 `PRACTICE`；逾期任务取最近 3 个；巩固取前 2 个。
   - 每条动作输出：`actionKey`（幂等键）、`actionType`、`priorityBand`、`targetId/targetName`、`knowledgePointId`、`reason`、`evidenceRefs`、`estimatedMinutes`、`completionRule`。
2. **推荐事件与使用汇总**：V91 `learning_recommendation_events`（唯一键 `dedup_key = studentId:actionKey:eventType`）。
   - `POST /api/learning/next-best-actions/events`（`VIEW/CLICK/COMPLETE`，幂等写入并记录当前诊断总掌握度），已在 `SecurityConfig` 放行学生 POST。
   - `GET /api/learning/next-best-actions/summary?courseId=`：点击/完成计数、完成率=已完成动作数/有事件动作数、首次事件掌握度 vs 当前诊断掌握度；无事件时 `hasEvents=false`，note 明确“使用频次、点击与完成率尚未采集”。
3. **教师侧班级共性薄弱聚合**：`GET /api/learning/next-best-actions/class?courseId=`（教师/管理员，课程可读校验）。
   - 对有效选课（`APPROVED` 且 `isActive`）学生逐个复用诊断，聚合 WEAK 知识点：薄弱人数、薄弱占比、平均掌握度、共性错因计数、最薄弱样本学生（最多 5 人）、确定性干预建议（≥50% 建议班级集中讲评+共性加练）。
   - 限制写清：只统计 WEAK；使用频次/点击/完成率未触发不推断。
4. **前端嵌入既有页面（不新建独立页）**
   - 错题集「掌握画像」页：新增「下一步行动」列表，展示动作/理由/证据数/完成判定/预计时长，支持“开始”（CLICK）与“标记完成”（COMPLETE），顶部显示点击/完成/完成率/掌握度变化或“未采集”；曝光按 VIEW 上报。
   - 教师课程「学情分析-学情干预」面板：新增「班级共性薄弱知识点」区块（前 3 个），展示薄弱人数/占比/均分/共性错因/建议，按钮“按此薄弱点发起加练”预填 PRACTICE 干预。

## 验证记录（2026-12-18）

- 定向单测：`NextBestActionServiceTest`（薄弱 > 逾期 > 巩固排序、证据、完成判定）+ 迁移守卫 3 类，`mvn -q -Dtest=... -Djacoco.skip=true test` EXIT=0。
- 前端：`npx prettier --write` 后 `npm run typecheck` EXIT=0、`npm run lint` EXIT=0。
- 本地重启后端应用 V91：`Successfully applied 1 migration ... now at version v91`，`Started Application`。
- 真实 student E2E（4178）：`GET /learning/next-best-actions` 200 返回 5 条 —— 前 3 条 WEAK_FIRST PRACTICE（第4章 网络层 ev=3/25min、9.1 无线局域网 ev=1、4.2.4 ARP ev=2），第 4 条 CONSOLIDATION（MAC 地址与以太网帧格式 ev=1/10min）；`summary` 首次 `hasEvents=False click=0 complete=0 rate=null note=暂无推荐事件记录…尚未采集`；`POST /events` CLICK 后 `clickCount=1 hasEvents=True masteryBefore=58.9 masteryAfter=58.9`。
- 真实 teacher E2E（4178）：`GET /learning/next-best-actions/class` 200，`approvedStudentCount=60 evaluatedStudentCount=39 weakPoints=10`；Top3：第1章 概述 22 人/56.4%/均分38.6/共性错因 部分作答未完全得分:17、存在答错/未掌握题目:5；第4章 网络层 21 人/53.8%/45.2；5.9 TCP的运输连接管理 21 人/53.8%/47.6。
- 提交前全量（本文件同批提交）见提交说明与 `logs/test-runs/`。

## 边界与不可宣称

- 掌握度“变化”仅为同一学生首次推荐事件时点与当前诊断均值之差，属工程期描述，不构成因果结论；尚无 2–4 周对照实验。
- 推荐事件依赖前端上报 VIEW/CLICK/COMPLETE，非自动埋点全覆盖。
- 班级聚合按学生逐个实时诊断，班级规模增大时需评估性能；当前未做缓存。
- 未实现跨课程的全局推荐排序；未接入既有 `LearningRecommendationServiceImpl` 的 LLM 文案（避免重复入口）。