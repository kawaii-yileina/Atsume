# syntax=docker/dockerfile:1.7

FROM python:3.12-slim

WORKDIR /app

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1 \
    AI_PY_PORT=8107

COPY ai-py/requirements.txt /app/requirements.txt

# BuildKit 缓存挂载让依赖包在其他 Docker 层失效时也能复用，不会重复下载。
RUN --mount=type=cache,target=/root/.cache/pip,sharing=locked \
    pip install -r /app/requirements.txt

COPY ai-py/app /app/app

EXPOSE 8107

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8107"]
