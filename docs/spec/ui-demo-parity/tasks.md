# Tasks · 前端按 Direction C Demo 结构级补齐

> 执行顺序即依赖顺序；每完成一项即更新状态并跑该层最小验证。
> 关联 Spec：`docs/spec/ui-demo-parity/spec.md`

## T1 设计层几何补齐（space.css）
- [ ] `.kpi`：`small` 11px / `.v` 40px/700 / `.m` 11.5px，padding 18 20 17，圆角 `--r-tile`，玻璃 `--glass-2`
- [ ] `.page-date` 11.5px / `.page-summary` 12.5px muted，margin-top 8
- [ ] `.summary-bar`：玻璃条 14px 20px、`b` 15px、分隔线 1px
- [ ] `.courses-grid-3`：3 列 16px gap；≤1180 两列；≤760 单列
- [ ] `.create-card`：虚线边、透明底、hover 抬升
- 验证：`npx vitest run src/ui/__tests__/courseraLaw.test.ts src/ui/__tests__/visualLaw.test.ts`

## T2 课程卡组件对齐（CourseFolderCard.vue）
- [ ] 头部：`cc-mark`（34px 青绿软底）+ code/name + 右上 pct（青绿 12.5/650）
- [ ] meta 行：学期 · 教师 · 学生数
- [ ] 章节 3 行（保留 `.cf-chapters` 语义）
- [ ] track 5px 青绿渐变；foot：`N 项待处理` + 退选/打开
- [ ] 保留 `.cf-hit` `.cf-title` `.cf-actions` `.cf-progress` 兼容测试
- 验证：`npx vitest run src/ui/__tests__/studentCoursesJoin.test.ts`

## T3 课程中心重排（CoursesView.vue + 后端汇总接口）
- [ ] 后端：`GET /courses/overview-summary`（教师/管理员），返回 studentCount / pendingGradingCount / resourceCount / averageProgress
- [ ] 后端单测：新增聚合断言
- [ ] 前端页头：日期 + 大标题 + 数据摘要 + 两动作
- [ ] 工具栏：全部/进行中/已完成胶囊 + 学生搜索/排序 + 学期胶囊
- [ ] 汇总条四段
- [ ] 3 列课程卡 + 虚线新建卡；移除 CourseAside 与列表视图
- 验证：`mvn --% -Dtest=CourseControllerTest -Djacoco.skip=true test`；`npx vitest run src/ui/__tests__/studentCoursesJoin.test.ts`

## T4 教师/管理员工作台重排（HomeView.vue）
- [ ] 页头：日期 + 问候大标题 + 数据摘要 + 基础/主动作
- [ ] 4 KPI：我的课程 / 待批阅任务 / 近期考试 / 学生总数（管理员：平台用户/课程总数/待审批/启用用户）
- [ ] 左：在授课程 2 列卡（code + pct + 名称 + meta + track）
- [ ] 右：待批阅队列 + 最近动态（通知真实数据）
- [ ] 移除图表/风险学生/AI/通知多面板，保留 loading/error/empty
- 验证：`npx vitest run src/ui/__tests__/teacherHomeInbox.test.ts src/ui/__tests__/globalPageShell.test.ts`

## T5 学生首页对齐（StudentHomeView.vue + 后端 dashboard 字段）
- [ ] 后端：dashboard.courses[] 增 `code/semester/lastLearnedAt`；summary 增 `aiSessionCount`
- [ ] KPI 改 demo 形态（学习时长/今日待办/知识点掌握/AI 问答）
- [ ] 课程卡：code + pct + 标题 + 「最近学习 MM-DD」+ track
- [ ] 学习建议改单张青绿说明卡（图谱生成芯片）
- [ ] 掌握度改 92px 圆环 + 覆盖率/薄弱节点文案
- 验证：`npx vitest run src/ui/__tests__/studentGlobalPages.test.ts`

## T6 课程空间对齐（CourseView.vue / CourseOverviewTab.vue + CourseDetail 字段）
- [ ] 后端：`CourseDetail` 增 `studentCount`、`chapterCount`
- [ ] hero：大标题 + 5 芯片 + 66px 进度环 + 3 动作
- [ ] 4 facts：章节 / 学分 / 学期 / 课程性质
- [ ] 两列：继续学习（已发布章节/当前进度/按钮）+ 课程信息 kv
- [ ] 课程简介 + 章节导览两列（编号/标题/节数）
- 验证：`npx vitest run src/ui/__tests__/studentCourseTabs.test.ts src/ui/__tests__/courseraComponents.test.ts`

## T7 登录页微调（LoginView.vue）
- [ ] 标题 26px、输入 42px、主按钮 44px
- [ ] 演示账号提示行与法律声明按 demo 层次（不写死假口令）
- 验证：`npx vitest run src/ui/__tests__/profileBody.test.ts`

## T8 AI / 图谱 / 批阅 / 管理端复核
- [ ] AI：三栏 + 历史抽屉几何复核（`ai.html`）
- [ ] 图谱：画布 + 右详情 + 侧栏统计（`graph.html`）
- [ ] 批阅：372px 队列 + 详情两栏（`review.html`）
- [ ] 管理端用户页：工具栏胶囊 + 表格面板（`admin.html`）
- 验证：对应 4 个 vitest 文件

## T9 文档同步
- [ ] `docs/开发规范.md` §2.2：页头「日期 + 数据摘要」为数据文案；结构清单更新
- [ ] `AGENTS.md` §13：同上补充一句
- [ ] `docs/测试文档.md` §2：前端读数

## T10 视觉基线重录与收口
- [ ] `PW_PORT=5175 npx playwright test -c playwright.visual.ts --update-snapshots`
- [ ] 二次运行 `PW_PORT=5175 npx playwright test -c playwright.visual.ts`（10/10 一致）
- [ ] 浅色/暗色/390px 截图复核 9 类页面
- [ ] 本地提交（不推送）
