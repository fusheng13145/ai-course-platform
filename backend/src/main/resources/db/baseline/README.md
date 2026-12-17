# D-01 数据库结构压缩基线

- `V1__baseline.sql`：由生产库当前完整结构（V1–V83 迁移链已应用）通过 `mysqldump --no-data` 生成，排除 `flyway_schema_history`。
- 现有部署仍沿用 `db/migration/V1…V83` 增量链，不改动已应用迁移的校验和。
- 新部署可直接执行 `V1__baseline.sql` 建结构，再以 `baselineVersion=83` 初始化 Flyway，后续增量从 V84 继续。
- 校验命令（需本机 MySQL）：

```powershell
python tools/db/verify-schema-baseline.py
```

2026-12-17 实测：临时库重建后与生产库 `information_schema` 对比 `PASS`（列 1164 / 索引 358）。


