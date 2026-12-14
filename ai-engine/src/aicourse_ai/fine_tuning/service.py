"""
LoRA 真实微调引擎（PEFT 低秩适配：数据集构建 → 训练 → 导出 → 加载推理）
====================================================================
本模块是**用例门面**：只做重导出，不持有实现。实现按用例拆在
`config`（配置/依赖）、`state`（存储表与缓存）、`corpus`（讲义来源）、
`datasets`（数据集）、`tasks`（任务状态机）、`training`（训练）、
`inference`（推理）、`artifacts`（权重导出）。

对外口径不变：
- 重依赖（torch / transformers / peft / datasets / accelerate）**全部懒加载**，
  缺任一项 `engine_available()` 返回 False，契约层据此按手册 §38 返回
  `code=503 / mode=UNAVAILABLE` 的降级响应——这样 CI（只装 fastapi/pytest）
  无需下载模型即可保持全绿，且**降级不是占位成功**：任何契约字段都不编造假值。
- 基座模型默认**离线**：`base_model_cached()` 只做本地缓存判定（不触发联网），
  未缓存即诚实失败；仅 `FT_ALLOW_DOWNLOAD=1` 才允许首次联网拉取。
- 存储为文件持久化（数据集表 + 任务表 + 样本目录 + adapter + zip），目录由
  `FT_DATA_DIR` 指定；未设时按统一数据路径回退旧
  `python-services/fine_tune_service/data/`（已 gitignore，迁移期不搬数据），测试可用该变量隔离。

训练口径（loss 掩码取舍，显式记录）：采 completion-only 整理器
（`DataCollatorForLanguageModeling(mlm=False)`）对「指令+回答」**整段**计损失，
不给 prompt 段做掩码。理由：对 0.5B 基座做部分掩码依赖对话模板的 token 一致性，
掩错会静默学成「复读指令」且训练不报错；截断风险改由样本构造侧的 `max_seq_length`
兜住。此取舍同步登记在手册 §46.2。

环境变量（引擎只读进程环境、不读 `.env`，同手册 DR-39 口径）：
  FT_DATA_DIR          数据目录（默认 ./data）
  FT_CORPUS_DIR        每课程一文件的讲义目录（<course_id>.json/.md/.txt），回落链优先级最高
  FT_CORPUS_JSON       讲义派生数据集的回落语料（默认 ../../scripts/rag_corpus.json）
  FT_DEFAULT_BASE_MODEL 别名表未命中时的兜底 HF 模型 ID（默认 Qwen/Qwen2.5-0.5B）
  FT_MODEL_MAP         业务名=HF_ID 别名表，分号分隔（如 qwen-7b=Qwen/Qwen2.5-0.5B）
  FT_MAX_SAMPLES       单次训练样本上限（默认 200，CPU 可行性护栏）
  FT_MAX_SEQ_LEN       截断长度（默认 512）
  FT_TRAIN_STEPS       钉死 max_steps（本机分钟级取证用；未设时按 epochs/batch 估完整轮步数）
  FT_ALLOW_DOWNLOAD    0=基座未本地缓存即失败（默认）；1=允许首次联网拉取。
                       按次判定，无需重启：已缓存时按本地 snapshot 目录加载，压根不发 Hub 请求。
  FT_DEVICE            训练/推理设备（默认自动：有 cuda 用 cuda）
  FT_PUBLIC_BASE       download_url 拼接基址（默认 http://localhost:8600，经 EngineHub 转发）
  FT_ENGINE_READY      CI 结构开关（默认 0）：**只**影响 /start 是否启动训练线程
"""
from __future__ import annotations

from . import config, corpus, datasets, state, tasks, training
from .artifacts import export_weights, weights_dir
from .config import (ENGINE_VERSION, as_dict, dep_errors, device, format_size,
                     engine_available, known_models, model_aliases, normalize_config,
                     resolve_base_model)
from .corpus import corpus_catalog, corpus_source
from .dataset import build_samples, validate_samples
from .datasets import (add_dataset, build_course_dataset, delete_dataset, get_dataset,
                       latest_dataset_id, list_datasets, load_samples)
from .errors import ConfigError, StoreCorruptedError, UnknownModelError
from .inference import _adapter_cache_matches, infer
from .models import base_model_cached, base_model_snapshot, load_target
from .state import (_CANCEL_FLAGS, _DATASET_SEQ, _DATASETS, _LOCK, _MODEL_HOLDER,
                    _TASK_SEQ, _TASKS, data_dir, load_store, next_dataset_id, next_task_id,
                    now_iso, reset_store)
from .tasks import (_progress_pct, _record_progress, cancel_task, create_task, delete_task,
                    get_task, list_tasks, task_error, update_task)
from .training import _TrainingCancelled, _format_sample, run_training, start_training

# 仓库根：兼容既有导入方（派生语料的默认回落路径在 `corpus` 内实现）
REPO_ROOT = corpus.REPO_ROOT

# 旧私有名的门面别名：外部若仍按 `service._xxx` 引用，语义保持不变。
# 注意：monkeypatch 应打到底层模块（`state._today_str` / `corpus._corpus_dir_or_none` /
# `config.engine_available`），打门面别名不会传导到实现——这是拆分后唯一需要调整的测试面。
_today_str = state._today_str
_corpus_dir_or_none = corpus.corpus_dir_or_none
_repo_corpus_path = corpus.repo_corpus_path
_docs_to_text = corpus.docs_to_text
_load_store = state.load_store
_save_datasets = state.save_datasets
_save_tasks = state.save_tasks
_datasets_path = state.datasets_path
_tasks_path = state.tasks_path
_data_dir = state.data_dir

__all__ = [
    "ENGINE_VERSION", "ConfigError", "StoreCorruptedError", "UnknownModelError",
    "as_dict", "engine_available", "dep_errors", "known_models", "normalize_config",
    "resolve_base_model", "format_size", "device", "model_aliases",
    "data_dir", "now_iso", "reset_store", "next_dataset_id", "next_task_id",
    "load_store", "corpus_source", "corpus_catalog", "validate_samples", "build_samples",
    "add_dataset", "build_course_dataset", "list_datasets", "get_dataset",
    "latest_dataset_id", "load_samples", "delete_dataset",
    "task_error", "create_task", "get_task", "update_task", "list_tasks",
    "cancel_task", "delete_task", "_progress_pct", "_record_progress",
    "_format_sample", "run_training", "start_training", "infer",
    "weights_dir", "export_weights", "base_model_cached", "base_model_snapshot",
    "load_target", "REPO_ROOT",
]
