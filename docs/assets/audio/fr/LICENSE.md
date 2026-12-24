# Generated French draft audio

These MP3 files are generated locally from the pack's prompt and reference text with MediaPipe TextToSpeech 1.5.0 / Kokoro-82M INT8 FP16 CPU. Voice: `ff_siwis`; locale: `fr-FR`; speaking rate: 1. Output is 24 kHz mono PCM encoded with LAME 64bits version 3.100 (http://lame.sf.net) at 64 kbit/s.

Model: `litert-community/Kokoro-82M` at revision `8129e71b215716f408fc459ffc4b39cb98c9b8e0`. Model SHA-256: `e7b931ee5d4b7104012a838c9eee240d19ea69cb3ca269041a3274f83dbb7fa1`. The model and SDK are downloaded locally; synthesis makes no cloud inference requests. Kokoro weights and the runtime are Apache-2.0; review bundled lexicon and encoder notices before publication.

The audio remains a draft until a French reviewer approves pronunciation and curriculum mappings. Neural synthesis reduces robotic artifacts but does not replace listening review.

Each asset records its source-text SHA-256, file SHA-256, byte length, duration, engine, voice, rate, model revision, and encoder in `docs/packs/french-foundations.edn`. Engine-specific asset IDs prevent stale audio caches.

Download the pinned SDK and model, then regenerate from the repository root:

```bash
scripts/download_mediapipe_tts.sh
export MEDIAPIPE_PYTHON=/tmp/gaming-learning-mediapipe-venv/bin/python
export MEDIAPIPE_KOKORO_MODEL=/tmp/gaming-learning-mediapipe/kokoro_int8_fp16.litertlm
clojure -M:scripts -m generate-french-audio
```

Requires `lame` on PATH. The 295 MB model is intentionally not committed to Git. This run generated 73 unique audio files.
