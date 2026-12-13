"""微调数据集样本的校验与确定性派生。

从 ``engine.py`` 拆出：只做纯函数（输入文本/行 → 规范样本），不碰存储与训练状态。
"""
from __future__ import annotations

import os
import re

_SENT_SPLIT = re.compile(r"(?<=[。！？；!?;\n])")


def _env_int(name: str, default: int) -> int:
    try:
        return int(os.getenv(name, str(default)))
    except ValueError:
        return default


def validate_samples(rows: list) -> list[dict]:
    """任意来源的样本 → 规范形状（校验放引擎，路由层保持"不做计算"）。

    接受三种写法：`{instruction,input,output}`、`{question,answer}`、对话 `messages[]`
    （取首条 user 为指令、末条 assistant 为回答）。错误文案带 **1 基行号**，
    调用方可直接把用户上传的 JSONL 第几行有问题报回去。
    """
    out: list[dict] = []
    for i, r in enumerate(rows or [], 1):
        if not isinstance(r, dict):
            raise ValueError(f"第 {i} 条样本必须是对象，实际为 {type(r).__name__}")
        row = dict(r)
        msgs = row.get("messages")
        if isinstance(msgs, list) and msgs:
            user = next((m.get("content", "") for m in msgs
                         if isinstance(m, dict) and m.get("role") == "user"), "")
            asst = next((m.get("content", "") for m in reversed(msgs)
                         if isinstance(m, dict) and m.get("role") == "assistant"), "")
            row.setdefault("instruction", user)
            row.setdefault("output", asst)
        instruction = str(row.get("instruction") or row.get("question") or "").strip()
        output = str(row.get("output") or row.get("answer")
                     or row.get("completion") or "").strip()
        if not instruction or not output:
            raise ValueError(f"第 {i} 条样本缺少 instruction/output（或 question/answer、"
                             f"messages 里的 user/assistant）")
        out.append({"instruction": instruction[:2000],
                    "input": str(row.get("input") or "")[:2000],
                    "output": output[:4000],
                    "derived_from": str(row.get("derived_from") or "上传")})
    if not out:
        raise ValueError("样本为空：至少需要一条 instruction/output 对")
    return out


def _heading_title(line: str) -> str:
    return re.sub(r"^#+\s*", "", line).strip()


def build_samples(text: str, source_name: str, limit: int = 400) -> list[dict]:
    """把讲义切成**确定性**指令样本（可复现、可溯源，绝不依赖随机数或 LLM）。

    规则：`#` 标题行设定当前小节；正文按句聚合为 ≤560 字一段，每段一条样本；
    指令为「请讲解「<小节>」的核心要点。」，无小节时回落到该段首句；
    每条带 `derived_from` 供人工检视（手册 §4 的溯源要求）。
    """
    limit = max(1, min(int(limit), _env_int("FT_MAX_SAMPLES", 200)))
    samples: list[dict] = []
    topic = ""

    def emit(body: str):
        body = re.sub(r"\s+", " ", body).strip()
        if not body:
            return
        first = next((s.strip() for s in _SENT_SPLIT.split(body) if s.strip()), body)[:80]
        samples.append({
            "instruction": f"请讲解「{topic}」的核心要点。" if topic else first,
            "input": "",
            "output": body[:560],
            "derived_from": source_name,
        })

    buf = ""
    for raw_line in (text or "").splitlines():
        if len(samples) >= limit:
            break
        line = raw_line.strip()
        if not line:
            continue
        if line.startswith("#"):
            emit(buf)
            buf = ""
            new_topic = _heading_title(line)
            if new_topic:      # 空标题行不改变当前小节
                topic = new_topic
            continue
        for sent in (s for s in _SENT_SPLIT.split(line) if s.strip()):
            if buf and len(buf) + len(sent) > 560:
                emit(buf)
                buf = sent
            else:
                buf += sent
    emit(buf)
    return samples[:limit]
