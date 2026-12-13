# SC-03d 引擎侧 chunk 权限过滤 · 4178 运行态取证（2026-12-13）

## 结论

`knowledge_engine.search` 已支持 `document_names` 白名单，并在 **BM25/向量候选截断之前**按文档名过滤；4178 实际索引（1447 chunks）上可复现：

- 无白名单：top5 同时命中第 5 章教材、`[资源] 实验指导-Wireshark抓包分析TCP三次握手.docx`、`[章节] 5.1 TCP连接与可靠传输`；
- 白名单只给 `[章节] 计算机网络（第8版）第5章 运输层`：top5 全部落在该章教材，资源包与标记章节均不出现；
- 空白名单：返回 `[]`，不退化成全课程检索。Java 服务层对空白名单进一步短路为 `UNAVAILABLE/503`，不把“无上下文”送进 LLM。

## 可重放命令

```powershell
cd C:\Users\ASUS\Desktop\大创赛\ai-course-platform\python-services\deepgraph_rag
$env:RAG_DATA_DIR='C:\Users\ASUS\Desktop\大创赛\ai-course-platform\python-services\deepgraph_rag\data\knowledge'
$env:RAG_HYDE_ENABLED='0'
$env:RAG_RERANK_ENABLED='0'
& 'C:\Users\ASUS\AppData\Local\Programs\Python\Python311\python.exe' -c "import knowledge_engine as ke; allr=ke.search('TCP 三次握手',4178,5) or []; print('all', [(r['document_name'], round(r['relevance_score'],3)) for r in allr]); filt=ke.search('TCP 三次握手',4178,5,document_names=['[章节] 计算机网络（第8版）第5章 运输层']) or []; print('filtered', [(r['document_name'], round(r['relevance_score'],3)) for r in filt]); print('empty', ke.search('TCP 三次握手',4178,5,document_names=[]))"
```

## 实测输出（关键行）

```text
functional True
status {'indexed_chunks': 1447, ...}
all [('计算机网络（第8版）第5章 运输层', 1.0), ('[资源] 实验指导-Wireshark抓包分析TCP三次握手.docx', 0.976), ('计算机网络（第8版）第5章 运输层', 0.976), ('[章节] 5.1 TCP连接与可靠传输', 0.946), ('计算机网络（第8版）第5章 运输层', 0.946)]
filtered [('计算机网络（第8版）第5章 运输层', 1.0), ('计算机网络（第8版）第5章 运输层', 0.984), ('计算机网络（第8版）第5章 运输层', 0.968), ('计算机网络（第8版）第5章 运输层', 0.911), ('计算机网络（第8版）第5章 运输层', 0.878)]
empty []
```

## 边界与未覆盖

- 本次取证直接调用引擎 `search`，未启动 Java/EngineHub HTTP 全链路；HTTP 字段透传由 `HttpRagProviderDocumentNamesTest` 与 `test_chunk_visibility.py::test_http_retrieve_forwards_document_names` 覆盖。
- DeepGraph 支路仍是 Java 侧后置过滤，未做引擎侧 chunk 过滤；本批不宣称 DeepGraph 已按班级收窄。
- 白名单过滤后结果可能少于 `topK`（可见文档本身不足），这是预期行为，不应从受限文档补足。
- 向量支路在带白名单时对 `index.ntotal` 全量搜索后过滤，优先保证“可见文档不被 topK 截断挤掉”；课程 chunk 规模上万时需再评估延迟，当前 4178 为 1447 chunks。
