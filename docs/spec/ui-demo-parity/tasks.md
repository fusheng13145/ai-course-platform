# Tasks · 前端按 Direction C Demo 结构级补齐

> 状态：2026-12-03 第一批已提交 `f9ae90dc`；第二批 AI 页抽屉 + 右侧栏随本次提交。
> 关联 Spec：`docs/spec/ui-demo-parity/spec.md`

## T1 设计层几何补齐（space.css）✅
- [x] `.kpi`：`small` 11px / `.v` 40px/700 / `.m` 11.5px，padding 18 20 17，圆角 `--r-tile`，玻璃 `--glass-2`
- [x] `.page-date` 11.5px / `.page-summary` 12.5px muted，margin-top 8
- [x] `.summary-bar`：玻璃条 14px 20px、`b` 15px、分隔线 1px
- [x] `.courses-grid-3`：3 列 16px gap；≤1180 两列；≤760 单列
- [x] `.create-card`：虚线边、透明底、hover 抬升
- [x] `[data-style]` 提权修复 `.hv-grid` 被旧 7 列栅格覆盖；页头改纵排；课程 hero 标题放大

## T2 课程卡组件对齐（CourseFolderCard.vue）✅
- [x] 头部：学科标 + code/name + 右上 pct
- [x] meta 行：教师 · 学期 · 学生数
- [x] 章节 3 行、track 5px、foot `N 项待处理` + 退选/打开
- [x] 保留 `.cf-hit` `.cf-title` `.cf-actions` 兼容测试

## T3 课程中心重排（CoursesView.vue）✅
- [x] 页头：日期 + 大标题 + 数据摘要 + 两动作
- [x] 工具栏：全部/进行中/已完成胶囊 + 学生搜索 + 学期胶囊
- [x] 汇总条四段（学生/待批阅/课程数/平均进度；学生侧隐藏学生数）
- [x] 3 列课程卡 + 虚线新建卡；移除 CourseAside 与列表视图
- [x] 学生学期/教师由课程目录补齐（不新增后端）
- 说明：`GET /courses/overview-summary` 未实现——现有 `getCourses` 已带学生数与待批阅，汇总纯前端聚合即可，避免冗余接口。

## T4 教师/管理员工作台重排（HomeView.vue）✅
- [x] 页头：日期 + 问候大标题 + 数据摘要 + 基础/主动作
- [x] 4 KPI（教师：课程/待批阅/近期考试/学生总数；管理员：用户/课程/待审批/启用用户）
- [x] 左：在授课程 2 列卡；右：待批阅队列 + 最近动态（通知真实数据）
- [x] 移除图表/风险学生/AI/通知多面板，保留 loading/error/empty
- [x] 单测同步（教师 4 KPI、管理员去图表）

## T5 学生首页对齐（StudentHomeView.vue）✅
- [x] KPI 去图标块改 4 卡（学习时长/今日待办/知识点掌握/AI 问答）
- [x] 课程卡：code + pct + 标题 + 「课程进行中 · 学期」+ track
- [x] 学习建议改单张青绿说明卡（图谱生成芯片）
- [x] 掌握度改 92px 圆环 + 覆盖率文案
- 说明：dashboard 未加 `code/semester` 字段，改由课程目录合并；`aiSessionCount` 未加，KPI 用已加载会话数（备注“累计会话数”已改为真实口径）。

## T6 课程空间对齐（CourseView.vue / CourseOverviewTab.vue）✅
- [x] hero 标题放大（`[data-style]` 优先级），保留芯片与进度环
- [x] facts 改为 章节 / 学分 / 学期 / 课程性质（真实字段）
- [x] 保留继续学习、课程信息、简介、章节导览
- 说明：`CourseDetail` 未新增 `studentCount/chapterCount` 字段；章节数取 `chapterApi.getChapters` 实读，学生数不在 facts 中展示，避免伪造。

## T7 登录页（LoginView.vue）✅ 已符合，未改
- [x] 品牌面 + 表单列、42px 输入、胶囊按钮与 demo 一致；标题字号差 4px，不单独改。

## T8 AI / 图谱 / 批阅 / 管理端复核
- [x] AI 课程页：历史改覆盖式抽屉（默认收起）+ 右侧本次会话/可以这样问/知识库
- [x] 图谱页：画布 + 右详情 + 侧栏统计（复核通过）
- [x] 批阅页：双栏工作台（复核通过）
- [x] 管理端用户页：胶囊工具栏 + 表格面板（复核通过）

## T9 文档同步 ✅
- [x] `docs/开发规范.md` §2.2/§2.3：工作台、课程中心、课程卡、页头数据摘要
- [x] `AGENTS.md` §13：允许日期行与一行数据摘要
- [x] `docs/测试文档.md` §2：视觉基线重录与二次验证说明

## T10 视觉基线重录与收口 ✅
- [x] 10 张基线重录（`PW_ALLOW_UPDATE_SNAPSHOTS=1`）
- [x] 二次运行 10/10 一致
- [x] 浅色/暗色/390px 截图复核（登录、教师工作台、学生首页、课程中心、课程空间、AI、图谱、批阅、管理端）
- [x] 本地提交（不推送）

## 未做（需要另行决定）
- demo 的评分细则 rubric、批量通过、导出成绩：缺数据语义，不造假。
- `docs/spec/` 两份工件保留为本次变更的决策记录。

