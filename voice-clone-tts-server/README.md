# Md Voice Clone TTS (no API key, open-source)

FastAPI backend + simple frontend. Clone your own voice and speak Bengali.

## API
- `GET /api/health`
- `POST /api/clone-tts` multipart: `sample` (audio file 6-15s), `text`, `language` (bn/en/...), `ref_text` (exact words spoken in sample — required for Bengali clone). Returns WAV, header `X-Engine`.

## Engines (honest limits)
- **Bengali clone = IndicF5** (AI4Bharat, MIT): supports Bengali + 10 Indic languages, zero-shot clone from reference audio + its transcript.
- **XTTS-v2** (Coqui): clone for en/hi/es/fr/de/it/pt/pl/tr/ru/nl/cs/ar/zh-cn/ja/hu/ko. **XTTS does NOT support Bengali** — that is why Bengali uses IndicF5.
- **Piper bn_BD** fallback: fixed Bengali voice, **not a clone**, used only if clone fails.
- CPU only (Railway has no GPU): first request downloads models (GBs) and can take minutes; each sentence may take 30s-several minutes on CPU. Needs ~4-8GB RAM — Railway free/small plans may OOM or time out; use a bigger plan or split text short.
- Only clone your own voice / with permission.

## Run local (mock, no model)
```
pip install fastapi uvicorn python-multipart
MOCK_TTS=1 uvicorn app.main:app --port 8000
curl localhost:8000/api/health
```

## Railway deploy (Md login needed)
1. railway.com → Login with GitHub (tohid37272-dev)
2. New Project → Deploy from GitHub repo → select this repo/folder
3. Railway reads Dockerfile + railway.json automatically
4. Settings → Networking → Generate Domain
5. Open domain, test /api/health, then upload sample + ref_text + text
6. If OOM/slow: upgrade RAM in Settings → Resources.

Frontend: `static/index.html` served at `/` (placeholder simple UI; pretty site can call same API).
