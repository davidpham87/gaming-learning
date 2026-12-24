# Generated French draft audio

These MP3 files are generated from the pack's prompt and reference text with eSpeak NG text-to-speech: 1.52.0  Data at: /usr/lib/x86_64-linux-gnu/espeak-ng-data and LAME 3.100. Voice: `fr-fr`; rate: 145.

The audio is synthetic and remains a draft until a French reviewer approves pronunciation and curriculum mappings. Review engine and output licensing before publication.

Each asset records its source-text SHA-256, file SHA-256, byte length, duration, engine, voice, and rate in `docs/packs/french-foundations.edn`. Asset IDs are derived from the normalized source text.

Regenerate from the repository root:

```bash
clojure -M:scripts -m generate-french-audio
```

Requires `espeak-ng` and `lame` on PATH. This run generated 73 unique audio files.
