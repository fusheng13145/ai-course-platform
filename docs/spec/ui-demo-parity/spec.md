# Spec · 前端按 Direction C Demo 结构级补齐

> 依据：`frontend/ui-demos/`（`c-system.css` + 9 个页面）与当前 `frontend/src/ui` 实现逐页比对。
> 授权：项目主已明确「允许补录视觉基线、补接口、按 demo 设计补全页面」。
> 目标：页面结构与几何与 demo 一致；数据与交互仍走真实接口，不造假数据。

## 1. 现状与差距（只列实测差距）

| 页面 | 现状 | Demo 结构 | 差距 |
| --- | --- | --- | --- |
| 壳层 `Topbar/Sidebar/space.css` | 已改 56px 胶囊顶栏、226px 玻璃侧栏、38px 导航项、24px 图标底 | 同 | 基本一致，仅细节 |
| 教师工作台 `HomeView.vue` | 12 栅格：课程 + 待批阅 + 图表 + 风险学生 + AI + 通知 | 页头（日期/大标题/数据摘要/两动作）+ 4 KPI + 左「在授课程」2 列卡 + 右「待批阅」+「最近动态」 | **结构不同**，需重排 |
| 学生首页 `StudentHomeView.vue` | 页头 + 4 指标（带图标块）+ 左待办/课程 + 右建议/问答/环 | 页头 + 4 KPI（无图标块，标签/大数/备注）+ 左待办/课程（2 列卡：code+pct+标题+meta+track）+ 右建议（青绿说明卡）/最近问答/掌握度环 | 指标与课程卡内部结构不同 |
| 课程中心 `CoursesView.vue` + `CourseFolderCard.vue` | 页头（仅标题）+ 筛选 + 2 列卡 + 右 `CourseAside` | 页头（日期/大标题/数据摘要/两动作）+ 工具栏（筛选胶囊 + 学期胶囊）+ 四段汇总条 + 3 列卡（mark + code/name + pct，meta，3 行章节，track，foot）+ 虚线新建卡 | **列数、汇总条、右侧栏多出** |
| 课程空间 `CourseView.vue` | 自有 hero/tab 栏 | hero（超大标题 + 5 芯片 + 进度环 + 3 按钮）+ 4 facts + 两列（继续学习 / 课程信息 kv）+ 课程简介 + 章节导览两列 | 需逐块对齐 |
| 登录 `LoginView/AuthShell` | 左侧品牌面 + 右侧表单（用户名/密码/记住我） | 同左 + 右侧角色胶囊、26px 标题、44px 主按钮 | 基本一致，微调 |
| AI 助手 / 图谱 / 批阅 / 管理端用户 | 上一批已按 demo 重排 | — | 复核残余几何 |

## 2. 决策（含被否方案）

1. **页头**：demo 的日期行 + 数据摘要行属于「数据」而非解释层，采用；类名用 `page-date` / `page-summary`，不引入 `page-sub` / `lede`（`copyLaw.test.ts` 仍全绿）。不改 `PageHead.vue` 的 `title` 单入参约定。
2. **教师工作台**：按 demo 只保留「在授课程 + 待批阅 + 最近动态」。风险学生、AI 总览、审批分布属于分析页能力，从首页移除（`/teacher/analytics`、课程学情页仍有），**不做假面板**。
3. **课程中心**：移除右栏 `CourseAside` 与列表视图，改 3 列 demo 卡；保留搜索/排序/退选/加入课程等真实能力（收进工具栏）。`CourseAside.vue` 文件与测试暂留（删除跟踪文件需另行授权）。
4. **补接口（必要且最小）**：
   - `GET /student/dashboard` 的 `courses[]` 增加 `code`、`semester`、`lastLearnedAt`（课程字段 + 学习记录最近时间），用于课程卡 code 与「最近学习 MM-DD」。
   - 新增 `GET /courses/overview-summary`（教师/管理员作用域）：返回 `studentCount`、`pendingGradingCount`、`resourceCount`、`averageProgress`，供课程中心四段汇总条；复用现有服务，避免前端 N 次聚合请求。
   - `GET /student/dashboard.summary` 增加 `aiSessionCount`（AI 会话累计数），用于学生 KPI「AI 问答」。
   - `CourseDetail` 增加 `studentCount`、`chapterCount`（课程空间 facts），优先复用已有查询。
5. **视觉基线**：允许重录 `frontend/e2e/visual/__snapshots__/v2-anchors.spec.ts` 的 10 张图；重录后必须再跑一次视觉套件确认 10/10 与基线逐字节一致。
6. **不做**：不新增 demo 中的假 rubric、批量通过、导出成绩；不改 `.env`/密钥；不改后端既有契约字段语义（只做增量字段）。

## 3. 变更清单（文件级）

### 3.1 前端

| 文件 | 变更 |
| --- | --- |
| `src/ui/styles/space.css` | 增补 `.kpi` 对齐（标签 11px / 数值 40px / 备注 11.5px，无图标位）、`.page-date`、`.page-summary`、`.summary-bar`、`.courses-grid-3`、`.create-card`；保持唯一最终层，不新增第二套令牌 |
| `src/ui/views/CoursesView.vue` | 页头改 demo 结构；工具栏=筛选胶囊 + 搜索 + 学期胶囊；新增汇总条；3 列卡；移除 `CourseAside`、`viewMode`、快捷键提示；保留加入/退选/新建/管理/课程库 |
| `src/ui/components/CourseFolderCard.vue` | 头部改 `mark + code/name + pct`；meta 行；章节 3 行；track；foot=`N 项待处理 + 退选/打开`；保留 `.cf-hit/.cf-title/.cf-actions` 选择器 |
| `src/ui/views/HomeView.vue` | 教师/管理员重排：页头 + 4 KPI + 2 列（在授课程 2 列卡 / 待批阅 + 最近动态）；移除图表/风险/AI/通知多面板；保留加载/错误/空态 |
| `src/ui/views/student/StudentHomeView.vue` | KPI 去图标块改 demo；课程卡改 code+pct+meta+track；学习建议改单张青绿说明卡 + 图谱生成芯片；掌握度环形改 demo 圆环+文案 |
| `src/ui/views/course/CourseView.vue` + `course/tabs/CourseOverviewTab.vue` | hero（标题/芯片/进度环/动作）+ 4 facts + 两列概览 + 简介 + 章节导览两列；tab 栏保留但收敛为 demo 侧栏等价层级 |
| `src/ui/views/auth/LoginView.vue` | 标题 26px、输入 42px、主按钮 44px、提示行（真实演示账号语义：不写死假密码），不改认证逻辑 |
| `src/ui/__tests__/studentCoursesJoin.test.ts` | 选择器随结构更新（`.page-head-actions`、`.cf-*` 保持，新增汇总条断言） |
| `src/ui/__tests__/courseraLaw.test.ts` / `visualLaw.test.ts` | 仅在令牌/几何变更处同步；守卫不放宽 |

### 3.2 后端（增量字段/单接口）

| 文件 | 变更 |
| --- | --- |
| `service/component/student/StudentDashboardComponent.java` | courses[] 增 `code/semester/lastLearnedAt`；summary 增 `aiSessionCount` |
| `service/component/teacher/TeacherDashboardComponent.java` 或课程聚合组件 | 新增 overview-summary 聚合方法（学生数/待批阅/资源/平均进度） |
| `controller/CourseController.java` + `service/CourseService` | 暴露 `GET /courses/overview-summary` |
| `service/impl/CourseServiceImpl.java`（或既有课程详情组装处） | `CourseDetail` 增 `studentCount/chapterCount` |
| 对应单测 | `StudentDashboardComponentTest`、`CourseControllerTest` 增量断言 |

### 3.3 文档与基线

| 文件 | 变更 |
| --- | --- |
| `docs/开发规范.md` §2.2、`AGENTS.md` §13 | 记录页头「日期 + 数据摘要」为允许的数据文案，禁止解释性副标题不变 |
| `frontend/e2e/visual/__snapshots__/v2-anchors.spec.ts/*.png` | 重录 10 张（浅/暗 × 5 锚点） |
| `docs/测试文档.md` §2 读数 | 更新视觉与前端单测读数 |

## 4. 验证（每条可重放）

```bash
# 前端静态与单测（按改动面）
cd frontend && npx eslint src/ui --ext .vue,.ts
cd frontend && npx vue-tsc --noEmit
cd frontend && npx vitest run src/ui/__tests__/studentCoursesJoin.test.ts src/ui/__tests__/teacherHomeInbox.test.ts src/ui/__tests__/copyLaw.test.ts src/ui/__tests__/visualLaw.test.ts src/ui/__tests__/courseraLaw.test.ts
# 后端
cd backend && mvn --% -Dtest=StudentDashboardComponentTest,CourseControllerTest -Djacoco.skip=true test
# 视觉（5174 Vite + 8081 API 在线）
cd frontend && PW_PORT=5175 npx playwright test -c playwright.visual.ts --update-snapshots
cd frontend && PW_PORT=5175 npx playwright test -c playwright.visual.ts
```

页面截图复核：登录 / 教师工作台 / 学生首页 / 课程中心 / 课程空间 / AI / 图谱 / 批阅 / 管理端，各取浅色 1440、暗色、390px。

## 5. 出口条件

1. 上述 9 类页面在浅色/暗色/390px 下结构与 demo 一致，无溢出、无白底白字。
2. 新增后端字段与汇总接口有单测，`mvn -Dtest=... test` 通过。
3. 前端相关 vitest、eslint、vue-tsc、prettier 通过。
4. 视觉基线重录后二次运行 10/10 一致。
5. 本地提交（不推送），提交信息 `style(ui): 按 demo 结构补齐工作台/课程中心/课程空间`。

## 6. 风险与回滚

- 结构改动面大：每页独立提交，失败可单页回退（`git revert` 对应提交）。
- 后端增量字段不影响旧消费方；汇总接口为新增路径，不改既有响应。
- 视觉基线重录后需二次运行确认，避免把渲染回归固化进基线。
