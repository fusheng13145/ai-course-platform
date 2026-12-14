# SC-05c 章节语料可见性与事务后同步（4178）

- 日期：2026-12-12
- 环境：本机后端 8080（`start-all.py backend`）+ EngineHub 8600 + MinIO 9000
- 课程：4178《计算机网络》
- 目的：补齐章节 `is_published` 与资源章节归属对共享索引的可见性约束；把审核/章节变更后的重建移到事务提交后。

## 1. 代码口径

`CourseKnowledgeBaseServiceImpl.collectDocuments` 现在按“有效发布”枚举：

- 章节：自身 `is_published=true`，且父链每一级都已发布；父链缺失按不可见处理，环引用判不可见。
- 资源：审核 `NORMAL` + 生命周期 `PUBLISHED`；若 `chapter_id` 非空，该章节必须在有效可见集合内。
- 教师草稿章节、父章节未发布下的子章节、以及绑定这些章节的资源都不进入共享索引。

## 2. 事务后同步

新增 `CourseCorpusChangedEvent` + `CourseCorpusSyncListener`：

- 章节创建（已发布）、更新（发布状态/标题/正文/父章节变化）、删除时发布事件；
- 审核隐藏/恢复/物理删除时发布事件，响应返回 `ragSync=DEFERRED`，不再在事务内同步调用外部引擎；
- 监听器使用 `@TransactionalEventListener(phase=AFTER_COMMIT, fallbackExecution=true)`，事务提交后调用 `ResourceLifecycleService.reconcile`，异常只记日志，不反向把已提交业务判失败。

## 3. 运行态 RED→GREEN

基线（章节全部发布）：

```text
GET /api/rag/course/4178/lifecycle
candidates=51 stale=0 missing=0 unmanaged=9 mode=ENGINE
```

将第 8 章 `7003009` 置为 `isPublished=false`（`PUT /api/chapters/7003009`）：

```text
code=200 isPublished=false
```

提交后自动重建，复查：

```text
candidates=47 stale=0 missing=0 unmanaged=9
```

减少的 4 条正好对应：第 8 章正文、8.1 子章节、8.2 子章节、绑定第 8 章的微课资源 `7205008`。
没有手工调用“重建知识库”，说明章节下线联动生效；`stale=0` 说明旧文档已被清理。

恢复 `isPublished=true` 后：

```text
candidates=51 stale=0 missing=0 unmanaged=9
```

## 4. 自动化门禁

```text
backend: mvn -B -o clean verify -DskipITs
Tests run: 5242, Failures: 0, Errors: 0, Skipped: 1
LINE 90.993% (33781/37125) / BRANCH 77.039% (13877/18013)
All coverage checks have been met / BUILD SUCCESS
```

新增用例覆盖：父章节草稿、父章节缺失、父子环引用、根章节 `parentId=0`、资源绑定草稿章节、`chapterId=0` 未绑定、空标题章节，以及章节标题/正文/父章节变化触发事件、更新落库失败与更新后读取为空。

## 5. 决策记录

- **管理员不获得生命周期写权限**：WP9 矩阵将教学写面限定给课程负责人；管理员的紧急内容处置走现有 `moderation_status=HIDDEN`，同样会触发共享索引清理。生命周期端点保持 `TEACHER` + 课程对象权限。
- **9 篇非托管教材章节不清理**：它们不在资源表/本服务托管范围内，来源与授权需课程负责人确认；本批只把它们持续暴露为 `unmanaged`，不冒充“全库已治理”。
- **不在事务内直接重建**：审核和章节写入统一走提交后事件，避免索引先变、数据库回滚的分叉。

## 6. 边界

- 本批覆盖资源级与章节级；片段级/班级级 RAG 权限仍归 SC-03。
- `stale=0` 是本次运行态快照；引擎不可用时，事件监听器只记失败日志，残留由生命周期检查接口暴露。
- 章节正文修改也会触发重建；若教师高频自动保存，后续需要合并/防抖，当前按显式保存处理。
