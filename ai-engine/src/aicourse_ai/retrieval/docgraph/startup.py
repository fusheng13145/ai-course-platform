"""DeepGraph 进程启动期的部署适配（ASCII 数据目录、嵌入批处理垫片）。"""
from __future__ import annotations

import os

from .pipeline import persistence


def relocate_data_dir_if_non_ascii() -> None:
    """FAISS 的 C++ 文件 API 在含中文的绝对路径上必然读写失败。

    首选做法是在 `.env` 把 `AICOURSE_ENGINE_DATA_DIR` 显式指向纯 ASCII 目录，
    让三能力共享一个可备份的统一根；这里只作为未配置时的最后兜底：把文档图
    模块常量重定位到用户目录下的 ASCII 路径，并打印提示，避免把“统一根”悄悄
    换成第二个数据根。
    """
    try:
        persistence.ensure_dirs()
        base = persistence.DATA_DIR
        try:
            base.encode("ascii")
            return
        except UnicodeEncodeError:
            pass
        new_base = os.path.join(os.path.expanduser("~"), ".aicourse-platform", "deepgraph_rag")
        persistence.DATA_DIR = new_base
        persistence.DOCUMENTS_DIR = os.path.join(new_base, "documents")
        persistence.FAISS_DIR = os.path.join(new_base, "faiss_index")
        persistence.CHAPTERS_DIR = os.path.join(new_base, "chapters")
        persistence.GLOBAL_GRAPH_DIR = os.path.join(new_base, "global_graphs")
        persistence.METADATA_PATH = os.path.join(new_base, "metadata.json")
        persistence.ensure_dirs()
        print(f"[deepgraph] 检测到非 ASCII 安装路径，数据目录重定位: {new_base}")
    except Exception as exc:  # pragma: no cover - 重定位失败时按原路径继续（FAISS 将如实降级）
        print(f"[deepgraph] 数据目录重定位失败: {exc}")


_EMBED_BATCH = max(1, int(os.getenv("DG_EMBED_BATCH", "32") or "32"))


def install_embed_batching_shim() -> None:
    """把 OllamaEmbeddings.embed_documents 按 DG_EMBED_BATCH 分批。

    langchain_ollama 会把全部分块塞进一次 /api/embed 请求；教材级文档（≈1300 块）
    会让 Ollama 内嵌 runner 在 tokenize 巨批时崩溃。此处只改传输层分批，调用方式不变。
    """
    try:
        from langchain_ollama import OllamaEmbeddings

        if getattr(OllamaEmbeddings, "_dg_batch_patched", False):
            return
        original = OllamaEmbeddings.embed_documents

        def batched(self, texts):  # noqa: ANN001 - 与被包装方法同签名
            texts = list(texts)
            if len(texts) <= _EMBED_BATCH:
                return original(self, texts)
            out = []
            for i in range(0, len(texts), _EMBED_BATCH):
                out.extend(original(self, texts[i:i + _EMBED_BATCH]))
            return out

        OllamaEmbeddings.embed_documents = batched
        OllamaEmbeddings._dg_batch_patched = True
        print(f"[deepgraph] 嵌入批处理垫片已启用（每批 {_EMBED_BATCH} 块）")
    except Exception as exc:  # pragma: no cover - langchain 未装时垫片无意义
        print(f"[deepgraph] 嵌入垫片安装失败（不影响其余功能）: {exc}")


def bootstrap() -> None:
    relocate_data_dir_if_non_ascii()
    install_embed_batching_shim()
