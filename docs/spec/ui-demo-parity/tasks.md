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

## 第三轮（2026-12-03 晚，宽度与壳层对齐）
- [x] 壳层改为 demo `.frame` 同口径：`max-width:1380` 居中、左右 22px；1920 下 frame/topbar/rail/main/课程卡宽度与 demo 逐项相等（1380/1336/226/1090/353）
- [x] `.main-inner` 用 `[data-style][data-context]` 提权，清掉旧 28px 内边距；学生全局页与教师页同宽
- [x] 教师一级页顶栏加全局导航（工作台/课程/批阅/班级），其余页保留路径；≤760 隐藏
- [x] 侧栏底部补「学期 · 第 N 教学周」真实推算
- [x] 账号下拉宽度修复（172px，不再一字一列）
- [x] 工作台课程卡去编号、元信息补待批数；待批阅行去头像/按钮，整行可点
- [x] 课程总览按 demo 重排：facts + 继续学习/课程信息两列 + 课程简介 + 章节导览；移除教学班/待批阅面板
- [x] 移动端 390 溢出清零（顶栏收搜索/主题、AI 入口图标化、隐藏全局导航）
- [x] 圆角字面量改令牌；adminGovernance 选择器随用户页结构更新
- [x] 视觉基线二次重录并复跑 10/10；`docs/开发规范.md`、`AGENTS.md` 同步壳层宽度口径
- 已知遗留：`notProvided.test.ts` 期望教师侧栏含 `resources`，与当前 `nav.json` 不一致；该文件本批未改，属 HEAD 既有红灯，待单独裁定

## 第四轮（2026-12-04，管理端按 demo 重建）
- [x] 管理端侧栏收为「治理 6 项 + 系统 3 项」，其余 14 项进「更多功能 14」折叠，不再铺满整列
- [x] 管理端工作台课程目录改用课程卡：编号、审批状态、学期/学生数、三行章节、页脚查看
- [x] 课程卡 admin 分支显示审批芯片（待审批/已驳回/已通过），无进度时不画空进度条
- [x] 管理员课程列表与课程目录合并，补齐学期/教师（同源真实数据）
- [x] 重录管理端 2 张视觉基线，视觉套件 10/10 一致

## 第五轮（2026-12-04，壳层骨架按 demo 重写）
- [x] `Shell.vue` 改为 demo 结构：`.shell`（frame）→ `.topbar` → `.layout` → 侧栏 + `main.main`，不再用壳层栅格摆位
- [x] `space.css` 壳层段重写：`.shell` block + 1380/18/22/64，`.layout` 226 + 1fr / 20px gap / margin-top 20，顶栏 sticky 14、侧栏 sticky 84，`main-inner` 内边距归零
- [x] 壳层与主区背景改透明，渐变地由 body 单一承担，去掉壳层实色覆盖
- [x] ≤960 分栏收单列；≤900 侧栏显式 `position: fixed` 抽屉，修复移动端被 sticky 规则接管而占掉 394px 高度
- [x] 课程空间：状态芯片回到标题下 chips 行并常显（进行中/学期/编号/学分/学生数），状态优先 `status`、审批结果回退
- [x] 1920 实测几何与 demo 逐项相等：frame 270/1380、topbar 292/1336/56、侧栏 292/226、主区 538/1090；390 无横向溢出
- [x] 视觉基线重录（登录 2 张未变，其余 8 张更新）并二次复跑 10/10
- [x] 前端全量单测 510/511（唯一红为既有 `notProvided` 教师 resources 入口缺失，与本次壳层无关）

## 第六轮（2026-12-04，资源入口口径 + 非核心页复核）
- [x] 资源入口口径裁定：`/teacher/resources` 是重定向，资源库按课程组织，面板在课程空间「章节与资料 → 课程资源」（`ChaptersTab`）；侧栏不挂会重定向的死入口
- [x] 修正 `notProvided.test.ts` 的过期断言（原先要求教师侧栏含 resources，与 `nav.test` 的 IA 守卫直接冲突），改为断言「重定向到 `/teacher/courses` + 处置为 provided」；两条守卫同时转绿
- [x] 指标栅格 `.kpi-grid` 改 `repeat(auto-fit, minmax(180px, 1fr))`：4 张仍四列，学生任务 3 张均分整行、考试 5 张不换行（既有 10 张视觉基线 10/10 不变）
- [x] 课程审批空态给「最近通过」列表补可见标签，避免在「待审批课程 0 门」下误读为待审批数据
- [x] 复核页签：教师 `classes / chapters / tasks / exams / grades / analytics / interaction / bank / knowledge`、学生 `tasks / academic / messages / profile`、管理端 `approvals / courses / system / users`、课程空间 `ai / graph / pending`
- [x] 390 实测学生任务与管理端系统设置 `scrollWidth = clientWidth = 390`，无横向溢出
- [ ] 遗留待裁定：`/student/exams`（侧栏「我的考试」）与资源中心同类——路由重定向到课程中心，属死入口；处理方式二选一：移出侧栏并同步守卫，或实现跨课程考试汇总页

## 第七轮（2026-12-04，两个死入口按“做最好”落地为真页面）
- [x] 学生「我的考试」：新增 `StudentExamsView`，`/student/exams` 不再重定向；`getAllExamPapers`（学生已发布可见范围）+ `getMyExamSessions` 真实数据，按课程分组
- [x] 考试状态机：进行中（STARTED）/ 批阅中（SUBMITTED）/ 已完成（GRADED/TIMEOUT）/ 未开始 / 已结束 / 次数用尽；作答统一跳 `/exam-room/:paperId`，成绩展示最近一次会话总分
- [x] 考试页 KPI：待参加 / 已完成 / 平均得分率（按已出分会话）/ 覆盖课程；状态胶囊 + 关键字搜索 + 课程筛选
- [x] 教师「资源中心」：新增 `TeacherResourcesView` 并恢复侧栏入口；按课程并行加载 `GET /resources/course/{id}`，按课程分组并支持组内上传
- [x] 资源页 KPI：资源总数 / 覆盖课程 / 文件类型 / 近 7 天上传；类型胶囊 + 搜索 + 预览（复用 `ResourcePreviewDialog`）+ 下载；单课程失败只标记该课程
- [x] 守卫口径统一：`nav.test` 把 resources 从「课程级工具」移出（跨课程聚合页保留全局入口）；`notProvided.test` 断言两个路由均为真实组件、无 redirect
- [x] 新增 `studentExamsHub.test.ts`（4 例）与 `teacherResourcesCenter.test.ts`（3 例）；定向 25/25 通过
- [x] 1920 截图复核两页；390 实测 `scrollWidth = clientWidth = 390`，无横向溢出
- [x] 教师侧栏新增入口后重录教师收件箱 2 张基线，全量视觉 10/10 通过

## 第八轮（2026-12-04，登录居中与侧栏折叠动效）
- [x] 登录页改为两栏成组居中（600 / 440），水平垂直居中，去掉贴边品牌面板与底部空洞；≤900 收为单列通栏
- [x] 修复折叠宽度不生效的根因：令牌 `:not([data-theme])` 的 226 压过了 `.is-collapsed` 的 72；新增 `[data-style].is-collapsed` 令牌与 `.layout` 折叠轨道
- [x] 折叠动画移到 `.layout`（0.26s 轨道过渡），侧栏 `width:auto` 跟随轨道，实测 226 → 150（120ms）→ 72
- [x] 导航文字/分组标题/学期线/更多功能改为 DOM 保留 + 透明度与高度过渡，消除 `display:none` 硬切闪屏
- [x] 应用页预留滚动条槽位，认证页不预留；折叠前后 `scrollWidth` 不变，整页不再横向抖动
- [x] 重录 10 张视觉基线并二次复跑 10/10；壳层相关 37 例测试通过；390 登录页无横向溢出

## 第九轮（2026-12-04，剩余非核心页复核）
- [x] 40 个未复核页面批量审计（学生 13 / 教师 13 / 管理员 19）：全部 main 宽 1090、无横向溢出、无 JS 报错、无空页
- [x] 教学班监管：卡片头去掉与页头重复的标题，改为「教学班 N 个」数据标题
- [x] 全局规则：卡片内空态不再套虚线子卡（`card > .empty-state` 扁平化），修复“卡中卡”视觉
- [x] 课程空间 ≤900：标题独占一行、进度与动作另起一行，修复 390 下标题被挤成竖排、chip 竖排的严重错位
- [x] 390 全量复测：表格在 `.table-wrap` 内横向滚动，页面 `scrollWidth=375` 无整页溢出；AI 右栏抽屉为设计内行为
- [x] 视觉套件 10/10；守卫与页面测试 35/35；管理端教学班/内容审核截图复核








