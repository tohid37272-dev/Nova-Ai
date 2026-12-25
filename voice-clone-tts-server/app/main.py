import os, io, wave, struct, math, tempfile, subprocess, shutil
from fastapi import FastAPI, UploadFile, File, Form, HTTPException
from fastapi.responses import Response, FileResponse
from fastapi.middleware.cors import CORSMiddleware
from fastapi.staticfiles import StaticFiles

app = FastAPI(title="Md Voice Clone TTS")
app.add_middleware(CORSMiddleware, allow_origins=["*"], allow_methods=["*"], allow_headers=["*"])

MOCK = os.getenv("MOCK_TTS", "0") == "1"
ENGINE = os.getenv("TTS_ENGINE", "auto")  # auto|indicf5|xtts|piper|mock
_models = {}

XTTS_LANGS = {"en","es","fr","de","it","pt","pl","tr","ru","nl","cs","ar","zh-cn","ja","hu","ko","hi"}
INDIC_LANGS = {"bn","as","gu","hi","kn","ml","mr","or","pa","ta","te"}

def mock_wav(text=""):
    sr=22050; dur=min(5.0, 0.6+len(text)*0.05); buf=io.BytesIO()
    with wave.open(buf,"wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(sr)
        frames=b"".join(struct.pack("<h", int(6000*math.sin(2*math.pi*220*i/sr))) for i in range(int(sr*dur)))
        w.writeframes(frames)
    return buf.getvalue()

def load_indicf5():
    if "indicf5" not in _models:
        from transformers import AutoModel
        _models["indicf5"] = AutoModel.from_pretrained("ai4bharat/IndicF5", trust_remote_code=True)
    return _models["indicf5"]

def load_xtts():
    if "xtts" not in _models:
        os.environ.setdefault("COQUI_TOS_AGREED","1")
        from TTS.api import TTS
        _models["xtts"] = TTS("tts_models/multilingual/multi-dataset/xtts_v2")
    return _models["xtts"]

def piper_wav(text):
    # Piper Bengali fallback (not a clone). Voice downloaded in Docker build to /models.
    voice = os.getenv("PIPER_VOICE", "/models/bn_BD-google-medium.onnx")
    if not os.path.exists(voice) or not shutil.which("piper"):
        raise RuntimeError("Piper voice/binary not available")
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as f:
        out=f.name
    subprocess.run(["piper","--model",voice,"--output_file",out], input=text.encode(), check=True, timeout=120)
    data=open(out,"rb").read(); os.unlink(out); return data

@app.get("/api/health")
def health():
    return {"ok": True, "mock": MOCK, "engine": ENGINE,
            "bengali_clone": "IndicF5 (needs ref_text transcript of sample)",
            "xtts_languages": sorted(XTTS_LANGS), "note": "XTTS-v2 does NOT support Bengali"}

@app.post("/api/clone-tts")
async def clone_tts(sample: UploadFile = File(...), text: str = Form(...),
                    language: str = Form("bn"), ref_text: str = Form("")):
    text=text.strip()
    if not text: raise HTTPException(400, "text is empty")
    if len(text) > 1000: raise HTTPException(400, "text too long (max 1000 chars, split it)")
    data = await sample.read()
    if len(data) < 1000: raise HTTPException(400, "sample audio too small; record 6-15 seconds clear voice")
    if MOCK or ENGINE=="mock":
        return Response(mock_wav(text), media_type="audio/wav", headers={"X-Engine":"mock"})
    lang = language.lower().strip()
    suffix = os.path.splitext(sample.filename or "sample.wav")[1] or ".wav"
    with tempfile.NamedTemporaryFile(suffix=suffix, delete=False) as f:
        f.write(data); sample_path=f.name
    try:
        # Bengali / Indic -> IndicF5 real clone
        if lang in INDIC_LANGS and ENGINE in ("auto","indicf5"):
            if not ref_text.strip():
                raise HTTPException(400, "ref_text lagbe: sample-e ja bolso sei lekha ta dao (IndicF5 clone er jonno)")
            model = load_indicf5()
            import soundfile as sf
            audio = model(text, ref_audio_path=sample_path, ref_text=ref_text.strip())
            buf=io.BytesIO(); sf.write(buf, audio, 24000, format="WAV")
            return Response(buf.getvalue(), media_type="audio/wav", headers={"X-Engine":"indicf5-clone"})
        # XTTS languages -> real clone
        if lang in XTTS_LANGS and ENGINE in ("auto","xtts"):
            tts = load_xtts()
            with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as f: out=f.name
            tts.tts_to_file(text=text, speaker_wav=sample_path, language=lang, file_path=out)
            wav=open(out,"rb").read(); os.unlink(out)
            return Response(wav, media_type="audio/wav", headers={"X-Engine":"xtts-clone"})
        # Fallback: Piper Bengali (fixed voice, NOT clone)
        return Response(piper_wav(text), media_type="audio/wav", headers={"X-Engine":"piper-fallback-not-clone"})
    except HTTPException:
        raise
    except Exception as e:
        # last resort piper for bn
        if lang=="bn":
            try:
                return Response(piper_wav(text), media_type="audio/wav",
                                headers={"X-Engine":"piper-fallback-not-clone","X-Clone-Error":str(e)[:200]})
            except Exception:
                pass
        raise HTTPException(500, f"TTS failed: {e}")
    finally:
        try: os.unlink(sample_path)
        except Exception: pass

if os.path.isdir("static"):
    app.mount("/", StaticFiles(directory="static", html=True), name="static")
