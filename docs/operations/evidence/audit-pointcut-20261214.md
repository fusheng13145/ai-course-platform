# 操作日志切点修复 · 真实取证（2026-12-14）

## 问题

`OperationLogAspect` 原本写死：

```
execution(* com.aicourse.controller..*.*(..))
```

B4 结构迁移后控制器已在 `com.aicourse.<域>.api`，仓库里已经没有 `com.aicourse.controller` 包。切点失配不会报错：编译通过、单测通过、接口正常，唯一后果是 `operation_logs` 悄悄不再写入——审计能力被静默关闭。

## 修复

- 切点改为 `execution(* com.aicourse..*Controller.*(..))`，抽成 `OperationLogAspect.CONTROLLER_POINTCUT`。
- 新增 `OperationLogAspectPointcutTest`：
  - 正样本：`SampleController#save` 命中；
  - 负样本：`SampleService#save` 不命中。

## 真实取证

```powershell
# 起后端（functional）
python tools\ops\run-backend-for-e2e.py functional

# admin 登录后执行一次写操作：PUT /api/system-configs/key/ai.safety.enabled
python logs\test-runs\audit_aspect_check.py
```

实测新增记录（`operation_logs` 最新 3 条中的第一条）：

```
(427770, 1, '1', 'SystemConfig', 'UPDATE',
 'SystemConfigController.updateByKey(..)', None, '127.0.0.1',
 'Python-urllib/3.11', 'PUT', '["ai.safety.enabled",{"value":"true"}]',
 14, 'SUCCESS', None, datetime(2026, 12, 14, 23, 33, 23))
```

同时可见同一次登录产生的 `Auth / CREATE / AuthController.login(..)` 记录，说明切面已覆盖真实控制器。

## 可主张 / 不可主张

- 可主张：结构迁移后，写操作审计重新落库；切点按类名后缀匹配，不再依赖具体包路径。
- 不可主张：这不是“审计全覆盖”——切面只记录 POST/PUT/DELETE/PATCH；GET 与异步内部调用不在范围内。
- 不可主张：这次没有回放全部控制器，只抽了 1 个真实写端点；覆盖由切点表达式与正/负样本守卫保证。