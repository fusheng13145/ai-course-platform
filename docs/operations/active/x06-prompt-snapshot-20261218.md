# X-06 提示词全文快照与哈希归档 + X-03 回归附注（2026-12-18）

## 为什么做

`prompt-registry.json` 原先只有 key / version / source / description，没有提示词全文。
后果是：改一句措辞而版本号不动，登记表看不出任何变化；调用日志里 `prompt_key/prompt_version`
照旧，事故复盘时无法确认「当时到底发的是哪段提示词」。本次把全文与哈希固化，并让改动必须显式归档。

## 做了什么

1. **抽取工具** `tools/ai/prompt-snapshot.py`
   - 按 key 定义源码片段（相对文件 + 起止标记），抽取片段内全部 Java 字符串字面量并反转义，按顺序拼接为提示词全文。
   - 只取 `//` 之前的代码部分，注释不参与哈希，避免注释改写导致假变更。
   - `--write` 生成归档；`--check` 与归档比对，`sha256` 或版本号不一致即退出码 1。
2. **归档产物**
   - 机器可读：`docs/operations/active/prompt-snapshots.json`（key / version / files / chars / sha256 / 全文）。
   - 人可读：`docs/operations/active/x06-prompt-snapshots.md`（表格 + 每个 key 的全文代码块）。
3. **机械守卫** `tools/tests/test_prompt_snapshots.py`（4 例）
   - 登记表每个 key 都有快照且版本一致；
   - 归档与当前源码哈希一致；
   - 阴性对照：在原文本后追加一句确实会改变哈希（证明检测器不是恒真）；
   - 未登记 key 必须抛错。
4. **X-03 回归附注写回登记表**
   - 9 个核心 key：改注为“仅检索面有基线（x03-evaluation-baseline-20261218.md：Hit@5 96.4% / Recall@5 71.0% / MRR@5 90.9%），生成提示词未覆盖：X-03 尚无生成侧评测集”。
   - `hint_l1/l2/l3`：改注为“X-03 未覆盖：分层提示为 X-05 新增场景，无对应评测集”，并指向本归档。
   - 顶层 `convention` 补充：版本变更须附 X-03 回归；全文与哈希由 `--write` 生成、`--check` 校验。

## 当前归档读数（12 个 key）

| key | 版本 | 字符数 | SHA-256 前 12 位 |
| --- | --- | --- | --- |
| rag | 1.0.0 | 348 | cf782e61a207 |
| qa_stream | 1.0.0 | 37 | 537e34d6b5fc |
| question | 1.0.0 | 168 | 94c68407f1af |
| chat | 1.0.0 | 38 | 537e34d6b5fc |
| content | 1.0.0 | 280 | 8cabf6fe8c32 |
| plagiarism | 1.0.0 | 37 | 95bac21127f8 |
| recommend | 1.0.0 | 46 | 4d3d68772e93 |
| extract_graph | 1.0.0 | 493 | 238d672dbdac |
| analyze | 1.0.0 | 225 | dd6b206031d4 |
| hint_l1 / hint_l2 / hint_l3 | 1.0.0 | 70 | f8a17d57be8f |

## 验证

```powershell
python tools/ai/prompt-snapshot.py --check      # 校验通过：12 个 key 与归档一致
python -m pytest tools/tests/test_prompt_snapshots.py -q   # 4 passed
```

## 边界与必须说清的事

- **`qa_stream` 与 `chat` 哈希相同、`hint_l1/l2/l3` 哈希相同是真实情况**：`chat` 的
  `joinPrompts` 只有拼接逻辑没有新增字面量；三级提示共用一个 `buildHintPrompt`，层级差异由运行时
  `level` 分支决定。哈希相同只说明“字面量相同”，不说明场景等价。
- **抽取是片段级、按标记定位**：重命名起始/结束方法会使 `--check` 报“未找到标记”，这是有意的失败方式
  （宁红不静默）。
- **X-03 生成侧仍无评测集**：本次只把“没覆盖”写成事实，没有凭空补生成质量读数。检索面基线不能替代
  生成提示词回归；不得据此声称“提示词变更已评测”。
- 归档是文件产物，不是运行时校验：真实调用仍只记 `prompt_key/prompt_version`，不记全文。要复盘到
  “实际发出的全文”，需配合本归档按版本查表。