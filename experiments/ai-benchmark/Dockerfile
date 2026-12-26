FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    INSIGHTFACE_HOME=/models/insightface \
    TORCH_HOME=/models/torch

RUN apt-get update && apt-get install -y --no-install-recommends \
    build-essential g++ libglib2.0-0 libgl1 libgomp1 curl \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /bench
COPY requirements.txt .
RUN pip install --upgrade pip setuptools wheel cython && \
    pip install --extra-index-url https://download.pytorch.org/whl/cpu -r requirements.txt

COPY benchmark_models.py liveness_poc.py ./
CMD ["python", "benchmark_models.py"]

