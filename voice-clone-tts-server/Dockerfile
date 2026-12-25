FROM python:3.11-slim
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg libsndfile1 curl git build-essential && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
# Piper Bengali fallback voice
RUN mkdir -p /models && curl -L -o /models/bn_BD-google-medium.onnx https://huggingface.co/rhasspy/piper-voices/resolve/main/bn/bn_BD/google/medium/bn_BD-google-medium.onnx && curl -L -o /models/bn_BD-google-medium.onnx.json https://huggingface.co/rhasspy/piper-voices/resolve/main/bn/bn_BD/google/medium/bn_BD-google-medium.onnx.json
COPY app ./app
COPY static ./static
ENV PORT=8000 HF_HOME=/tmp/hf COQUI_TOS_AGREED=1
EXPOSE 8000
CMD ["sh","-c","uvicorn app.main:app --host 0.0.0.0 --port ${PORT:-8000}"]
