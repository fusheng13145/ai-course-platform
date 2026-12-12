# 4178 课程语料生命周期检查（SC-05a）

- 日期：2026-12-12
- 环境：本机后端 8080（`run-backend-for-e2e.py functional`）+ EngineHub 8600
- 课程：4178《计算机网络》
- 接口：`GET /api/rag/course/4178/lifecycle`（ADMIN；TEACHER 需为课程负责人）

## 实测结果

```text
mode=ENGINE candidates=52 indexed=52 stale=0 missing=0 unmanaged=9 version=1d4573ab0f350561
note=候选集与共享索引一致，未发现已下线内容残留
```

## 口径与边界

- `candidates=52` 与 2026-12-12 重建的 52 篇一致：1 篇课程简介 + 10 个已发布章节 + 41 个 `NORMAL` 资源。
- `stale=0` 只证明**本次检查时**受管前缀（`[课程简介]` / `[章节]` / `[资源]`）没有“已下线但仍留在索引”的文档；它不证明班级级片段权限，也不证明未发布章节将来一定不会被旧索引召回——下线后仍需重建并复查。
- `unmanaged=9` 是引擎里不属于本服务托管前缀的历史/手工文档；本服务不会在重建时删除它们，是否清理需课程负责人确认。
- 语料版本 `1d4573ab0f350561` 是内容指纹，不是 Git commit。
- `teacher` 账号访问该课程返回 404，说明其不是 4178 的负责人；本次用 ADMIN 验证接口链路。规模化交付前应核对每门课的负责人映射。

## 复跑

```powershell
# 1) 起 EngineHub（:8600）与后端（:8080）后
$s=New-Object Microsoft.PowerShell.Commands.WebRequestSession
Invoke-RestMethod -Uri "http://localhost:8080/api/auth/login" -Method Post `
  -ContentType "application/json" -Body '{"username":"admin","password":"123456"}' -WebSession $s | Out-Null
Invoke-RestMethod -Uri "http://localhost:8080/api/rag/course/4178/lifecycle" -WebSession $s
```
