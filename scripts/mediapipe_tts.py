#!/usr/bin/env python3
import hashlib
import json
import re
import sys
import wave
from pathlib import Path

import numpy as np


def main():
    if len(sys.argv) != 3:
        raise SystemExit("Usage: mediapipe_tts.py <input.json> <output-dir>")

    input_path = Path(sys.argv[1])
    output_dir = Path(sys.argv[2])
    payload = json.loads(input_path.read_text(encoding="utf-8"))
    required_keys = {
        "sdk_version", "model_path", "model_sha256", "voice_id", "locale",
        "speaking_rate", "sample_rate_hz", "cpu_num_threads", "cache_dir", "texts",
    }
    missing_keys = sorted(required_keys - payload.keys())
    if missing_keys:
        raise RuntimeError(f"Missing synthesis payload keys: {missing_keys}")
    output_dir.mkdir(parents=True, exist_ok=True)

    import mediapipe as mp

    if mp.__version__ != payload["sdk_version"]:
        raise RuntimeError(
            f"MediaPipe {payload['sdk_version']} is required, found {mp.__version__}"
        )

    model_path = Path(payload["model_path"])
    with model_path.open("rb") as model_file:
        model_digest = hashlib.file_digest(model_file, "sha256").hexdigest()
    if model_digest != payload["model_sha256"]:
        raise RuntimeError(
            f"Model SHA-256 mismatch: expected {payload['model_sha256']}, got {model_digest}"
        )

    cache_dir = Path(payload["cache_dir"])
    cache_dir.mkdir(parents=True, exist_ok=True)
    options = mp.tasks.audio.TextToSpeechOptions(
        base_options=mp.tasks.BaseOptions(
            model_asset_path=str(model_path),
            delegate=mp.tasks.BaseOptions.Delegate.CPU,
            cpu_num_threads=int(payload["cpu_num_threads"]),
        ),
        default_voice_id=payload["voice_id"],
        default_locale=payload["locale"],
        speaking_rate=float(payload["speaking_rate"]),
        cache_dir=str(cache_dir),
    )
    expected_rate = int(payload["sample_rate_hz"])
    texts = payload["texts"]

    with mp.tasks.audio.TextToSpeech.create_from_options(options) as tts:
        voices = tts.list_voices()
        voice = next(
            (item for item in voices if item.voice_id == payload["voice_id"]), None
        )
        if voice is None:
            raise RuntimeError(f"Voice {payload['voice_id']} is absent from the model")

        for index, item in enumerate(texts, start=1):
            asset_id = item["id"]
            text = item["text"]
            if not re.fullmatch(r"audio-fr-kokoro-[a-f0-9]{12}", asset_id):
                raise RuntimeError(f"Unsafe asset ID: {asset_id}")
            if not isinstance(text, str) or not text.strip():
                raise RuntimeError(f"Blank speech text for {asset_id}")

            result = tts.synthesize(text)
            samples = np.asarray(result.samples, dtype=np.float32)
            sample_rate = int(result.sample_rate_hz)
            if sample_rate != expected_rate:
                raise RuntimeError(
                    f"Expected {expected_rate} Hz for {asset_id}, got {sample_rate}"
                )
            if samples.ndim != 1 or not len(samples):
                raise RuntimeError(f"Empty PCM result for {asset_id}")
            if not np.all(np.isfinite(samples)):
                raise RuntimeError(f"Non-finite PCM result for {asset_id}")

            peak = float(np.max(np.abs(samples)))
            rms = float(np.sqrt(np.mean(samples * samples)))
            if peak <= 0.00001 or rms <= 0.000001:
                raise RuntimeError(f"Silent PCM result for {asset_id}")

            pcm = (np.clip(samples, -1.0, 1.0) * 32767.0).round().astype("<i2")
            output_path = output_dir / f"{asset_id}.wav"
            with wave.open(str(output_path), "wb") as output:
                output.setnchannels(1)
                output.setsampwidth(2)
                output.setframerate(sample_rate)
                output.writeframes(pcm.tobytes())

            print(
                json.dumps(
                    {
                        "index": index,
                        "total": len(texts),
                        "id": asset_id,
                        "duration-ms": round(len(samples) * 1000 / sample_rate),
                        "peak": peak,
                        "rms": rms,
                    },
                    ensure_ascii=False,
                ),
                file=sys.stderr,
                flush=True,
            )

    print(
        json.dumps(
            {
                "audio-files": len(texts),
                "sdk-version": mp.__version__,
                "model-sha256": model_digest,
                "voice-id": payload["voice_id"],
                "sample-rate-hz": expected_rate,
            }
        )
    )


if __name__ == "__main__":
    main()
