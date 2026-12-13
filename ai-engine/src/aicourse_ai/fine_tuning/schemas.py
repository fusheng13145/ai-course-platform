"""LoRA 微调服务的请求/响应模型。"""
from __future__ import annotations

from typing import Optional, Union

from pydantic import BaseModel, Field


class StartIn(BaseModel):
    course_id: int = Field(ge=1)
    base_model: str = Field("qwen-7b", min_length=1, max_length=120)
    # Java 发 JSON 字符串、§37 示例是对象（DR-79）：形状在此放宽，归一交给引擎的 as_dict
    config: Union[dict, str, None] = None


class InferIn(BaseModel):
    prompt: str = Field(min_length=1, max_length=4000)
    params: Union[dict, str, None] = None


class DatasetIn(BaseModel):
    course_id: int = Field(ge=1)
    samples: Optional[list[dict]] = None
    jsonl: Optional[str] = None


class BuildIn(BaseModel):
    source: Optional[str] = None


class TaskOut(BaseModel):
    task_id: str
    course_id: Optional[int] = None
    base_model: Optional[str] = None
    dataset_id: Optional[str] = None
    status: str
    progress: float = 0.0
    current_epoch: int = 0
    total_epochs: int = 0
    loss: Optional[float] = None
    error: Optional[str] = None
    created_at: Optional[str] = None
    updated_at: Optional[str] = None
    mode: str = "ENGINE"
    code: int = 200


class InferOut(BaseModel):
    answer: Optional[str] = None
    tokens_used: int = 0
    model: Optional[str] = None
    mode: str = "UNAVAILABLE"
    # 当前生效的生成路径：engine（LoRA 真实推理）/ ollama（本机 Ollama）
    provider: Optional[str] = None
    elapsed_ms: Optional[int] = None
    error: Optional[str] = None
    code: int = 503


class ExportOut(BaseModel):
    download_url: Optional[str] = None
    file_size: Optional[str] = None
    size_bytes: Optional[int] = None
    format: Optional[str] = None
    mode: str = "UNAVAILABLE"
    error: Optional[str] = None
    code: int = 503
