# 课程交接与协作 · 真实演练取证（2026-12-17）

> 任务：SC-09 课程交接与协作（负责人移交 / 分权编辑 / 审计）。
> 结论：**A–E 全链路断言全部通过**（脚本 `logs/test-runs/sc09_drill.py` 退出码 0，输出重定向至 `logs/test-runs/20261217/sc09-drill.log`），演练后 4178 已恢复原状。

## 1. 设计口径

| 身份 | 能做什么 | 不能做什么（负责人专属治理） |
| --- | --- | --- |
| 课程负责人 | 全部 | — |
| 课程协作者（`course_collaborators`） | 章节 / 章节任务点 / 资源与资源版本 / 课程分组 / 讨论 / 公告 / 题库 / 作业与任务内容 / 知识图谱与语料 / AI 配置；查看本课程教学班列表 | 移交、增删协作者、查协作者名单与移交流水、删课、结课/撤销、启停、审批提交、审批流水、统计；教学班名单与成绩；考试组织与批阅；作业提交列表与批改（`submissions`/`grade`） |
| 教学班主讲（既有） | 本人教学班名单/成绩 + 本课程内容面（既有语义不变） | 同上 |

- **数据模型**：V80 新增两张表——`course_collaborators`（`UNIQUE(course_id,user_id)`）、`course_handover_records`（只增不改的流水，`reason VARCHAR(500)`、`transferred_classes`）。
- **移交语义**：仅负责人（或管理员），同事务 ① `courses.teacher_id` → 新负责人；② 原负责人任主讲的该课程教学班 `teaching_classes.lead_teacher_id` 一并转移（本次 `transferredClasses=1`）；③ 新负责人若原在协作者名单则清理冗余行；④ 写移交流水；⑤ evict `courses` 缓存（`#courseId` 与 `'all'`）。已结课课程不做拦截（既有行为）。
- **同院规则唯一实现**：`CourseTeacherPolicy`（存在、TEACHER 角色、与课程同院；课程学院为空回退负责人学院），主讲指派 / 协作者授权 / 负责人移交三处共用；错误文案 `roleName+"不存在："+id`、`roleName+"必须是教师账号"`、`"只能指派本院教师为"+roleName`。
- **接口**：`GET/POST /courses/{id}/collaborators`、`DELETE /courses/{id}/collaborators/{userId}`、`POST /courses/{id}/handover`、`GET /courses/{id}/handover-records`；均 `@PreAuthorize("hasAnyRole('TEACHER','ADMIN')")`，服务层 `assertCourseOwner` 二次校验（管理员仍按学院作用域收口）。

## 2. 真实取证（functional 后端 :8080 + 真实 MySQL + 真实登录 Cookie）

前置：`python tools\ops\run-backend-for-e2e.py functional`（启动日志显示 Flyway `Migrating schema ... to version "80 - course collaboration handover"` → `Successfully applied 1 migration ... now at version v80`）。

演练对象：课程 4178《计算机网络》（原负责人 `teacher` id=2，学院 1）；同院教师 `ts02` id=1002（学院 1）；学生 `student` id=4；教学班 76；选课 60 条。

```powershell
python logs\test-runs\sc09_drill.py
```

实测输出（节选，完整见 `logs/test-runs/20261217/sc09-drill.log`）：

```
[baseline-db] {'teacher_id': 2, 'lead_teacher_id': 2, 'enrollments': 60}
[A1] owner lists collaborators -> 200 empty
[A2] ts02 before collaboration: /teacher/courses 403, classes 403, /courses/my excludes 4178
[B1] add cross-college teacher -> 403: 只能指派本院教师为协作者
[B2] add owner self -> 400: 课程负责人无需添加为协作者
[B3] add collaborator without userId -> 400
[C1] add collaborator -> 200 id=2
[C2] add collaborator again -> idempotent, same id=2
[C3] list collaborators -> 1 row
[C4] ts02 /courses/my includes 4178
[C5] collaborator cannot list collaborators -> 403
[C6] collaborator can view teaching classes of the course -> 200
[C7] collaborator creates chapter -> 200 id=7203080
[C8] collaborator updates chapter -> 200
[C9] collaborator denied governance (handover / remove / records) -> 403
[C10] collaborator deletes temp chapter -> 200
[D1] owner hands over 4178 -> ts02: transferredClasses=1
[D2] db after handover: {'teacher_id': 1002, 'lead_teacher_id': 1002, 'enrollments': 60}
[D3] db: collaborators cleaned, handover record persisted: (2, 1002, 1, 2, 'SC-09 演练：负责人移交')
[D4] /courses/4178 reflects new teacher (cache evicted)
[D5] old owner loses content access: detail 403, chapter 403, /courses/my excludes 4178
[D6] new owner: /courses/my ok, records visible, chapter create/delete ok
[D7] student unaffected: /courses/enrolled still has 4178, course detail 200
[D8] operation_logs: collaborator/handover success & denied attempts all recorded
[E] restored: {'teacher_id': 2, 'lead_teacher_id': 2, 'enrollments': 60}
[done] SC-09 drill passed
```

审计留痕（`operation_logs`，`target` 列）：

```
(427804, 2,    'POST',   'CourseController.handover(..)',          'SUCCESS')
(427802, 1002, 'DELETE', 'CourseController.removeCollaborator(..)', 'FAILED')
(427801, 1002, 'POST',   'CourseController.handover(..)',          'FAILED')
(427798, 2,    'POST',   'CourseController.addCollaborator(..)',    'SUCCESS')
(427796, 2,    'POST',   'CourseController.addCollaborator(..)',    'FAILED')  # 跨院 403
(427795, 2,    'POST',   'CourseController.addCollaborator(..)',    'FAILED')  # 加负责人自己 400
```

- 学生无感：`/courses/enrolled` 仍含 4178、课程详情 200、`course_enrollments` 计数 60 前后一致（移交不改选课、教学班成员与学习记录；图谱/语料按 `course_id` 挂载不搬动）。
- 缓存失效：移交后立即 `GET /courses/4178` 返回 `teacherId=1002`（若缓存未清会仍是 2）。
- 现场恢复：`sc09_restore.py` 已把负责人交还原账（`courses.teacher_id=2`、`teaching_classes.lead_teacher_id=2`），删除演练产生的 `course_handover_records` / `course_collaborators` 临时行与临时章节；`course_collaborators`、`course_handover_records` 当前行数均为 0。
- 演练的恢复阶段由 `ts02`（现新负责人）调用移交把课程交还原负责人并成功，证明治理权随 `courses.teacher_id` 实时切换（`operation_logs` 有 `user_id=1002, CourseController.handover(..), SUCCESS`）。

## 3. 单测与门禁

```powershell
cd backend; mvn -B -o clean verify -DskipITs
```

- **5353 例 / 0 失败 / 0 错误 / 1 跳过**；LINE **91.050%**（34519/37912）、BRANCH **77.074%**（14224/18455）；SpotBugs 0；ArchUnit 32 例全绿（日志 `logs/test-runs/20261217/backend-verify-sc09-2.log`）。
- 新增测试：`CourseCollaborationServiceImplTest`（17 例：幂等添加 / 负责人不能加自己 / 移交四步 / 原因归一化与 500 字上限 / 空参短路 / 跨院拒绝传播）、`CourseTeacherPolicyTest`（5 例）、`TeacherAccessGuardTest`（6 例：内容面 vs 负责人面）、`CourseControllerTest` 新增 9 例（新端点 200/400/403/缺参）、`CourseAccessControlTest` 新增 4 例（协作者放行、仅限名单课程、可读课程并集、空参短路）。
- 机械同步的既有测试：`CourseApplicationServiceTest`、`CourseChapterServiceImplTest`、`ResourceAccessSupportTest`、`ResourceControllerCoverageTest`、`ActivityVisibilityGuard*Test`、`TeachingClassAccessControl*Test`、`TeacherQuestionApplicationServiceTest`、`TeachingClassControllerTest`（`canViewAllCourseClasses` 桩）、`TeacherController*Test` / `CourseController*Test`（新增 `@MockitoBean CourseCollaborationService`）。
- 结构守卫：`python tools/ci/check-structure.py` → 2309 个跟踪文件 0 违规。

## 4. 可主张 / 不可主张

- 可主张：负责人移交与协作者授权已在真实后端 + 真实数据库上跑通，权限面、缓存失效、审计留痕、学生无感均有实测；协作者不能进入治理面（移交/移除/名单/流水）有 403 实测与审计 FAILED 行。
- 可主张：主讲指派、协作者授权、负责人移交共用同一份同院规则（`CourseTeacherPolicy`），旧 3 参 `assertTeacherInCourseCollege` 已删，不存在第二套实现。
- 不可主张：**前端页面未提供协作者/移交的 UI 入口**（本批只交付后端接口与权限面；节点图/语料迁移不涉及物理搬迁，未做跨课程搬运）。
- 不可主张：协作者未开放教学班名单/成绩、考试组织与批阅、作业提交列表与批改（负责人专属，属有意收口，不是遗漏）。
- 不可主张：集成层 IT 未跑（本机不跑 Docker），跨层由上述真实演练覆盖。