# X-05 《计算机网络》学科纵深 v1（2026-12-18）

- 对应专项：X-05（`docs/功能设计与迭代路线.md` §8.3）
- 本轮范围：误解库、协议排错案例、三级苏格拉底式提示、计算题生成与步骤评分；前端嵌入既有 AI 助教页（`/student/assistant`）顶部「学科工具」弹层，不新增独立扩展页。
- 结论先行：**开发侧第一版已落地并通过真实接口验证**；400 余项全量测试与前端构建通过后本地提交。教师抽检、与裸模型的同集对照、基于 4178 真实错题/讨论统计的误解权重仍待补，不得宣称“X-05 已达标”。

## 1. 后端能力与接口（`/api/ai/network`）

| 能力 | 接口 | 实现与口径 |
| --- | --- | --- |
| 高频误解库 | `GET /ai/network/misconceptions?q=` | `resources/network/computer-network-misconceptions.json` 20 条，含错误表现/纠正要点/关联知识点/验证题；关键词过滤 |
| 协议排错案例 | `GET /ai/network/troubleshooting?q=` | `resources/network/computer-network-troubleshooting.json` 6 个案例（DHCP、DNS、VLAN、握手失败、重传拥塞、静态路由），含步骤/预期/结论/关联概念 |
| 三级分层提示 | `POST /ai/network/hints` | `NetworkTutorService.generateHint`：真实 `AiCoreComponent` LLM 调用 + 课程检索（top5）与知识图谱节点接地；L1 只给思路与引导问题、L2 给关键步骤/公式不给结果、L3 给完整解析；记录 `ai_hint_logs(user_id,course_id,question,level,created_at)`；prompt 登记 `hint_l1/l2/l3`；课程 ACL 校验 |
| 计算题生成 | `POST /ai/network/calc/generate` | `SUBNET`（5 组子网题）与 `SLIDING_WINDOW`（5 组滑动窗口题，含满窗口不可发送场景）；只返回题干、参数与步骤要求，不下发答案 |
| 计算题步骤评分 | `POST /ai/network/calc/grade` | 确定性规则计算每步参考答案，按步骤给分（每步 25，总分 100，≥60 为掌握）并输出错因分类（如 `MASK_CALC_ERROR`/`USABLE_RANGE_ERROR`/`SEND_DECISION_ERROR`），不依赖 LLM 判分 |

- 迁移：`V90__ai_hint_logs.sql` 新增 `ai_hint_logs` 表，并为 `HINT_L1/L2/L3` 追加 `ai_scene_thresholds` 默认阈值（成功率 0.9 / 平均耗时 30s / 回落率 0.3 / 日成本 10）。
- 安全：`SecurityConfig` 学生可用 POST 白名单补 `/ai/network/hints`、`/ai/network/calc/generate`、`/ai/network/calc/grade`；提示接口在异步线程内校验课程可读性。
- Prompt 登记：`prompt-registry.json` 新增 `hint_l1`、`hint_l2`、`hint_l3` 1.0.0。

## 2. 前端落点

- 组件：`frontend/src/features/ai/views/NetworkTutorPanel.vue`（Modal 弹层，四个页签：分层提示 / 高频误解 / 计算练习 / 协议排错）。
- 入口：`StudentAssistantView.vue` 顶部动作区「学科工具」，自动携带当前所选课程 `courseId`；不新增路由与导航项。
- API：`frontend/src/features/ai/api/ai.ts` 新增五个方法并同步默认导出对象。

## 3. 验证证据（2026-12-18）

- 后端定向：`NetworkTutorServiceTest`（7 例，含资源加载/过滤、L1/L3 提示词约束与日志、子网全对/错步错因、满窗口判定、非法入参）、`PromptRegistryTest`、`IndexSqlMigrationGuardTest`、`ContractTestSchemaBootstrapTest`、`DemoSeedMigrationIsolationTest`、`ArchitectureTest`、`SilentCatchGuardTest` 全部通过（`logs/test-runs/20261218-backend-x05-targeted.log`）。
- 后端重启迁移：Flyway `Current version 90` 前为 89 → `Migrating ... to version "90 - ai hint logs"` → `Successfully applied 1 migration ... now at version v90`（`logs/test-runs/20261218-start-backend-x05-v90.out.log`）。
- 真实 HTTP（演示学生账号，`courseId=4178`）：
  - `GET /ai/network/misconceptions` HTTP 200 共 20 条；`?q=子网` 返回 2 条；`GET /ai/network/troubleshooting` 返回 6 条。
  - `POST /ai/network/calc/generate` `SUBNET/seed=0` 返回 `{ip: 192.168.1.130, prefix: 26}`、步骤 `mask/network/broadcast/usableRange`；提交正确答案 `score=100/passed=true/全部步骤正确`；提交 `mask=255.255.255.0` 与错误范围 `score=50/causes=[MASK_CALC_ERROR, USABLE_RANGE_ERROR]`。
  - `POST /ai/network/hints` L1 问题“为什么 TCP 建立连接需要三次握手？” HTTP 200（8.5s），返回 `level=1/levelLabel=思路/sources=5`，回答只给思路与引导提问，未直接给完整答案。
  - 数据库落库：`ai_hint_logs` 新增 `id=1,user_id=4,course_id=4178,level=1`；`ai_call_logs` 新增 `scene=HINT_L1, provider=ollama, model=qwen2.5:7b-instruct, success=1, retrieval_mode=ENGINE, source_count=5, prompt_key=hint_l1, prompt_version=1.0.0`。
- 前端：`npm run typecheck` EXIT=0、`npm run lint` EXIT=0；`vitest run` 涉及 AI/设计守卫 5 个文件 78 例全部通过（`logs/test-runs/20261218-frontend-vitest-x05.log`）；`npm run build` 通过。

## 4. 边界与不可宣称

- **误解库来源**：v1 为开发侧按《计算机网络》常见高频错因整理的 20 条，**尚未**用 4178 实际题库/错题/讨论/教师反馈统计做权重排序；不称“基于真实学情提炼 Top 20”。教师抽检与签字挂起。
- **对照验收未做**：尚未在同一组计网典型题上跑“裸模型 vs 助教模式”的盲评/量化对照，不称“已明显优于裸模型”。
- **提示层级有效性未证**：已记录提示层级日志，但“提示层级 → 后续独立作答正确率”需要真实学生样本累计，当前无数据。
- **L2/L3 真实生成**：L2/L3 提示词约束与拼装已单测覆盖，真实 HTTP 只实测了 L1；L3 完整解析仍受本地 Ollama 生成质量限制，需人工复核。
- 计算题覆盖子网划分与滑动窗口/窗口余量两类固定模板，尚未覆盖 CIDR 聚合与拥塞窗口慢开始全过程步骤；不称“覆盖全部计算题型”。