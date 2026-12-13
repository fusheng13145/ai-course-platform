# 单端口 AI 引擎镜像：知识图谱 + 知识库 RAG + 文档图谱 RAG + LoRA。
# 构建上下文为 ai-engine/：
#   docker build -f deploy/Dockerfile -t aicourse/ai-engine:local ai-engine/
FROM python:3.11.9-slim-bookworm

ARG TORCH_CPU_INDEX=https://download.pytorch.org/whl/cpu

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    TZ=Asia/Shanghai \
    PYTHONPATH=/app/src \
    DG_DATA_DIR=/app/data/document_graph \
    RAG_DATA_DIR=/app/data/knowledge_base \
    FT_DATA_DIR=/app/data/fine_tuning \
    HF_HOME=/models/hf \
    AI_ENGINE_PORT=8600

WORKDIR /app

COPY deploy/requirements/ /app/req/
RUN set -e; for f in base.txt retrieval.txt fine_tuning.txt all.txt; do \
      test -s "/app/req/$f" || { echo "missing or empty /app/req/$f"; exit 1; }; done \
 && pip install --upgrade pip \
 && pip install --no-cache-dir "torch==2.11.0+cpu" --index-url ${TORCH_CPU_INDEX} \
 && pip install --no-cache-dir -r /app/req/all.txt

COPY src/ /app/src/
COPY pyproject.toml /app/pyproject.toml

RUN mkdir -p /app/data/document_graph /app/data/knowledge_base /app/data/fine_tuning \
 && useradd --create-home --uid 10001 app \
 && chown -R app:app /app
USER app

EXPOSE 8600

HEALTHCHECK --interval=30s --timeout=8s --start-period=180s --retries=5 \
  CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8600/health', timeout=6).status == 200 else 1)"

CMD ["python", "-m", "uvicorn", "aicourse_ai.main:app", "--host", "0.0.0.0", "--port", "8600"]
