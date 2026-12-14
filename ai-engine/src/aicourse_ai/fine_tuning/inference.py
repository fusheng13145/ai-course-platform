"""已训练 adapter 的推理用例。"""
from __future__ import annotations

import os

from . import config, state
from .models import base_model_cached, base_model_snapshot, load_target  # noqa: F401
from .tasks import get_task


def _adapter_cache_matches(task_id: str) -> bool:
    """缓存中的模型是否就是本次要用的 adapter。

    单独成函数是为了让「换任务必须重载 adapter」在 CI 里可断言：缓存键若漏掉
    task_id，推理任务 B 会静默使用任务 A 的权重并照样回报 `-lora-B`。
    """
    return state._MODEL_HOLDER["model"] is not None and state._MODEL_HOLDER.get("task_id") == task_id


def infer(task_id: str, prompt: str, params: dict) -> dict:
    """真实推理：基座 + adapter 载入后 generate，tokens_used 取实际生成 token 数。"""
    rec = get_task(task_id)
    if not rec:
        return {"error": "任务不存在", "code": 404, "mode": "UNAVAILABLE"}
    if rec["status"] != "completed":
        return {"error": f"任务 {task_id} 未完成（{rec['status']}），adapter 不可用于推理",
                "code": 503, "mode": "UNAVAILABLE"}
    if not config.engine_available():
        return {"error": "引擎依赖未安装：" + "; ".join(config.dep_errors())
                + "。请 pip install -r requirements-engine.txt 后重试。",
                "code": 503, "mode": "UNAVAILABLE"}
    p = config.as_dict(params)
    temperature = float(p.get("temperature", 0.7))
    max_tokens = int(p.get("max_tokens", 512))
    hf_id = rec["hf_model_id"]
    cached = base_model_cached(hf_id)
    if not cached and os.getenv("FT_ALLOW_DOWNLOAD", "0") != "1":
        return {"error": f"基座模型 {hf_id} 未本地缓存且未允许下载（FT_ALLOW_DOWNLOAD=1）",
                "code": 503, "mode": "UNAVAILABLE"}
    try:
        from transformers import AutoModelForCausalLM, AutoTokenizer
        from peft import PeftModel
        target = load_target(hf_id)
        tokenizer = state._MODEL_HOLDER["tokenizer"] or AutoTokenizer.from_pretrained(
            target, local_files_only=cached)
        if not _adapter_cache_matches(task_id):
            base = AutoModelForCausalLM.from_pretrained(
                target, local_files_only=cached,
                torch_dtype=config._torch.float16 if config.device() == "cuda" else config._torch.float32)
            state._MODEL_HOLDER.update({"model": PeftModel.from_pretrained(base, rec["adapter_dir"]),
                                        "tokenizer": tokenizer, "hf_id": hf_id, "task_id": task_id})
        if tokenizer.pad_token is None:
            tokenizer.pad_token = tokenizer.eos_token
        model = state._MODEL_HOLDER["model"].to(config.device())
        messages = [{"role": "user", "content": prompt}]
        if tokenizer.chat_template:
            text = tokenizer.apply_chat_template(messages, tokenize=False,
                                                add_generation_prompt=True)
        else:
            text = f"### 指令:\n{prompt}\n### 回答:\n"
        inputs = tokenizer(text, return_tensors="pt").to(config.device())
        new_tokens = max(1, min(max_tokens, 1024))
        gen = model.generate(
            **inputs, max_new_tokens=new_tokens,
            do_sample=temperature > 0, temperature=max(0.1, temperature),
            pad_token_id=tokenizer.pad_token_id, eos_token_id=tokenizer.eos_token_id)
        prompt_len = int(inputs["input_ids"].shape[1])
        answer = tokenizer.decode(gen[0][prompt_len:], skip_special_tokens=True).strip()
        return {"answer": answer, "tokens_used": int(gen.shape[1]) - prompt_len,
                "model": f"{rec['base_model']}-lora-{task_id}", "code": 200, "mode": "ENGINE"}
    except Exception as exc:
        return {"answer": None, "error": f"推理失败：{type(exc).__name__}: {exc}",
                "code": 503, "mode": "UNAVAILABLE",
                "model": f"{rec['base_model']}-lora-{task_id}", "tokens_used": 0}
