---
layout: doc
title: French lessons
description: Playable draft French letter-sound lessons with bundled audio, Three.js word animations, optional vocal answers, and mobile-first fallbacks.
permalink: /docs/french-lessons/
---

# French lessons

The webapp now includes a playable `fr-FR` draft with three lessons and 42 exercises:

1. **Les 36 sons du français** — 36 foundation exercises covering 20 consonants, 12 oral vowels, and 4 nasal vowels, with upper- and lowercase graphemes and whole-word examples.
2. **Mots courts avec « oi »** — intermediate work with `moi`, `toi`, and `roi`.
3. **Mots avec « ou », « ain » et « eau »** — intermediate work with `jour`, `pain`, and `beau`.

Every target sound is taught before it appears in a short word or sound sequence. Lessons are untimed and use large touch-friendly choices. The session engine follows versioned exercise references, scores deterministic answers, applies each lesson's `required-correct` rule, and restarts the current lesson without losing the selected lesson index.

## Sound inventory

The foundation uses a common 36-phoneme classroom inventory; it is not a universal count for every French accent:

- **20 consonants:** `/p/` (papa), `/b/` (bébé), `/t/` (tulipe), `/d/` (diamant), `/k/` (cas), `/ɡ/` (gare), `/f/` (famille), `/v/` (vallée), `/s/` (salut), `/z/` (zèbre), `/ʃ/` (chat), `/ʒ/` (jour), `/m/` (maman), `/n/` (non), `/ɲ/` (gnome), `/l/` (lune), `/ʁ/` (rouge), `/j/` (yeux), `/w/` (week-end), and `/ɥ/` (huit).
- **12 oral vowels:** `/i/` (ici), `/y/` (lune), `/u/` (jou), `/e/` (été), `/ø/` (peu), `/o/` (beau), `/ə/` (le), `/ɛ/` (père), `/œ/` (peur), `/ɔ/` (porte), `/a/` (papa), and `/ɑ/` (pâte).
- **4 nasal vowels:** `/ɛ̃/` (pain), `/ɑ̃/` (ange), `/ɔ̃/` (nom), and `/œ̃/` (brun).

`/w/` and `/ɥ/` are glides. The foundation teaches `/w/` with `week-end`. In `moi`, `oi` represents the sequence `/w/` + `/a/`; in `huit`, `ui` represents `/ɥ/` + `/i/`. These sequences are not counted as additional phonemes. The later `oi` word lesson combines the previously taught `/w/` and `/a/` into the complete `/wa/` sequence.

The `/a/`–`/ɑ/` and `/ɛ̃/`–`/œ̃/` distinctions vary by accent, and `/ə/` is often elided in rapid speech. These cases are marked in the pack as draft metadata. Audio uses natural words because isolated consonants and glides cannot be pronounced without a supporting vowel. Consonant prompts say **“Écoute le premier son de …”** and vowel prompts say **“Écoute la voyelle de/d’…”**, with elision where required, so the target is explicit in both modes.

## Run and validate

```bash
clojure -M:cli validate docs/packs/french-foundations.edn
npm test
npm run build:pages
jekyll build --source docs --destination /tmp/gaming-learning-site
```

The versioned source pack is `docs/packs/french-foundations.edn`. Generic pack validation checks identities, references, locales, choices, and assets. Reading validation also checks prompt/reference speech text, locale matching, declared audio engines, complete voice aliases, blank aliases, and normalized aliases that ambiguously map to multiple choices. The app requires reference answers for this pack; legacy packs without that optional metadata remain valid. Pack tests verify every referenced file, byte length, file SHA-256, source-text digest, duration, and answer-key redaction.

Regenerate the bundled draft audio and its pack metadata from the repository root:

```bash
scripts/download_mediapipe_tts.sh
export MEDIAPIPE_PYTHON=/tmp/gaming-learning-mediapipe-venv/bin/python
export MEDIAPIPE_KOKORO_MODEL=/tmp/gaming-learning-mediapipe/kokoro_int8_fp16.litertlm
clojure -M:scripts -m generate-french-audio
clojure -M:scripts -m generate-word-animations
```

The downloader pins MediaPipe 1.5.0 and the [Kokoro-82M model](https://huggingface.co/litert-community/Kokoro-82M) at revision `8129e71b215716f408fc459ffc4b39cb98c9b8e0`, then verifies the model's SHA-256. The 294,783,298-byte model is cached under `/tmp` by default and is intentionally not committed to Git. Synthesis runs locally with the French `ff_siwis` neural voice at normal rate `1`; no cloud inference is used. The same model and voice were also verified through the [MediaPipe Web SDK](https://developers.google.com/edge/mediapipe/solutions/audio/text_to_speech#web) with self-hosted WASM, while batch generation uses the local Python runtime for speed.

The generator replaces the previous robotic eSpeak audio with 24 kHz mono PCM encoded as 64-kbit/s MP3. Engine-specific `audio-fr-kokoro-<digest>` IDs prevent stale browser caches. The current run produces 73 unique files totaling 986,112 bytes. Changing `dune` to `diamant` replaced only the two D audio files; every other MP3 hash remained identical. Provenance and the review requirement are recorded in `docs/assets/audio/fr/LICENSE.md` and in each pack asset. `lame` must be on `PATH`.

## Three.js word animations

Every exercise has a word hint, covering 42 exercises and 37 unique example words; repeated words such as `papa`, `lune`, `jour`, `pain`, and `beau` reuse the same asset. The D exercise now uses **diamant**, with newly generated prompt and reference audio. Scenes are original low-poly geometric art: for example, a spinning faceted diamond, a tulip, a station train, blinking eyes, and a rising sun. No downloaded models, textures, or font files are used.

The renderer is topic-independent. `docs/packs/french-foundations.edn` embeds generic nested objects, geometry, colors, camera settings, transforms, and keyframes in each `:animation/scene`; French words exist only in content and captions. `src/app/animation.cljs` interprets those descriptors with pinned Three.js 0.180.0. Its MIT license is included at `docs/assets/three-LICENSE.txt`, and each scene/fallback records its license, review status, byte length, and SHA-256.

- Standard and immersive **Lettres** modes display the scene and word caption with the lower/uppercase grapheme. **Son** mode hides both the grapheme and word hint so the visual cannot reveal the answer.
- Authored HTMLAudio is the synchronization master. The renderer reads `currentTime` and normalizes it by the active clip duration, so prompt and reference playback seek the same keyframe timeline rather than running an unrelated timer. Without an authored-audio clock, including browser-TTS fallback, the scene remains on its static first frame.
- `prefers-reduced-motion: reduce` displays a generated SVG fallback and does not start WebGL. WebGL initialization failure or context loss also falls back to the SVG. The word caption remains visible.
- Changing exercises or leaving the lesson cancels animation frames and disconnects observers/listeners; geometries, materials, the renderer, and canvas are disposed. Layouts stack on narrow screens and place the letter and scene side-by-side when space permits.

Regenerate only the hints, embedded scenes, and SVG fallbacks with:

```bash
clojure -M:scripts -m generate-word-animations
```

The audio generator preserves non-audio assets and refreshes word-hint audio IDs, so audio regeneration alone also leaves a valid pack. These procedural visuals and their simplified SVG fallbacks remain draft until French and accessibility review; validation does not prove that every metaphor is clear to every learner.

## Immersive first lesson

**Les 36 sons du français** offers **Commencer en plein écran**. This initial gesture is required by browser fullscreen and audio policies. Its immersive layout is intentionally minimal:

- **Lettres** shows the lower/uppercase grapheme, its captioned Three.js word scene, and the phoneme answers. Activating the grapheme replays the word and drives the animation from the audio clock.
- **Son** hides the grapheme and word hint, plays the positioned audio cue, and asks for the matching lower/uppercase grapheme. A replay icon remains available.
- Only essential mode, microphone, replay, next, restart, and exit icons supplement the learning content and word visual. Verbose instructions, metadata, draft notices, and visual feedback paragraphs are hidden; screen-reader status text remains available.
- Leaving immersive mode restores the full standard manual view and the letter mode. Sound mode needs authored prompt audio or a suitable local voice; this draft includes authored audio, so it remains available when device TTS has no voice.

Once started, the first lesson:

- Automatically plays every exercise prompt and each reference answer after the learner chooses an answer.
- Advances automatically 2.5 seconds after the reference sound ends or fails, leaving visible feedback during the delay.
- Uses the native Fullscreen API when available and a scrollable fixed-viewport immersive layout otherwise, including safe-area padding for mobile devices.
- Keeps a next-arrow control available for immediate manual advancement. The exit control or leaving native fullscreen cancels pending audio/timers and restores manual controls.

The other two lessons retain manual audio and navigation. Automatic playback never determines correctness: the versioned `choice-ids` and expected grapheme/phoneme data remain authoritative.

## Authored audio and browser TTS fallback

- Authored MP3 audio is the default. The player resolves the prompt or reference `:audio-asset/id` and plays its bundled `:media/uri` first, so the draft does not depend on a device voice being installed, enabled, or audible.
- Browser `SpeechSynthesis` is only a fallback for a missing asset, unsupported HTMLAudio, a file error, or a rejected `.play()` promise. It selects a French voice only when the browser reports `localService=true`, preferring exact `fr-FR` and then another French locale. There is no silent cloud-TTS fallback.
- Voice lists are refreshed through `voiceschanged`; fallback playback uses rate `0.85` and can be replayed or cancelled in manual mode. If neither authored audio nor a suitable local voice exists, audio controls are disabled and visible text plus choices remain fully usable.
- No audio plays before the learner activates an audio control or the immersive start button. Navigation, exit, or a new playback/recognition request cancels stale audio, speech, and recognition; navigation and new recognition also cancel pending timers. Automatic advancement is scheduled exactly once after reference audio ends or all fallbacks fail.
- The bundled voice is neural Kokoro `ff_siwis`, generated locally rather than with eSpeak. It remains a draft until French pronunciation review. Neural synthesis and bundled playback do not prove pronunciation quality or audible output on every learner device.

Verification includes JVM/CLJS adapter tests, all 36 foundation exercises, forced file-error fallback, mobile layouts at 320 pixels, and real Chromium Web Audio analysis. All 73 MP3s decode to non-silent PCM; sampled app playback also produces non-zero analyser data. These checks do not replace testing on the learner's phone or browser.

## Optional vocal answers

Letter-to-sound exercises show **Micro** when the browser exposes `SpeechRecognition` or `webkitSpeechRecognition` and every visible choice has voice aliases. Sound-to-grapheme exercises retain visible grapheme choices. Microphone denial, an unsupported browser, or an uncertain transcript leaves the visible choices usable.

The provisional adapter uses the browser's recognition provider. Depending on the browser and device, that provider may process audio on-device or send it to a remote service; the app cannot guarantee which applies. The app stores no microphone audio and keeps no recognition transcript after the answer transition. Learners should use the visible-choice mode if they do not want browser-provided recognition.

Only final recognition results are considered; interim results are ignored. A final result or error clears the active recognizer immediately, and a later `onend` cannot duplicate callbacks. Recognition alternatives are normalized only for case, surrounding whitespace, punctuation, and repeated whitespace; accents remain significant. An answer is accepted only when all matching alternatives identify one unambiguous choice alias. Unknown, blank, or conflicting alternatives do not grade an answer. Accepted answers retain the authoritative choice ID and record `:input/method :voice`; automatic reference playback and advancement then follow the same path as a visible-choice answer.

This is **not** an on-device MediaPipe/LiteRT transcription claim. The production recognizer remains a Phase 4 gate: explicit permission and privacy disclosure, structured alternatives/confidence/provenance, an evaluated on-device model, uncertainty testing by locale and accent, and no raw-audio retention without separate consent.

## Draft and privacy boundaries

This static draft contains answer keys so the browser can grade local, provisional practice. Anyone who downloads the EDN can read those answers; the file is not an access-control boundary. The app stores no attempts and awards no credits or rankings.

Before publication:

- A French reviewer must approve every mapping, word, prompt, generated prompt, and reference answer on representative devices.
- Answer keys must move behind an authorized service, with learners receiving redacted views.
- Runtime on-device TTS playback must be evaluated only if the pregenerated Kokoro audio and local browser voices are insufficient; offline MediaPipe generation is already implemented.
- The production on-device recognizer, structured confidence/provenance, privacy review, and accent/device evaluation remain mandatory for vocal answers.
- Generic lesson-upload caching, retention controls, and license workflows remain open; the bundled generator already records source-text digests, file checksums, engine/voice/rate, durations, and draft review status.

## Implementation map

- `docs/packs/french-foundations.edn` — versioned draft curriculum, voice aliases, answer metadata, and authored-audio provenance.
- `docs/assets/audio/fr/` — 73 generated MP3 files and their license/review guide.
- `docs/assets/animations/fr/` — 37 generated SVG fallbacks and their license/review guide.
- `scripts/generate_word_animations.clj` and `scripts/pack_edit.clj` — reproducible original scene/SVG generation and form-preserving pack updates.
- `scripts/download_mediapipe_tts.sh` and `scripts/requirements-mediapipe.txt` — pinned local SDK/model download and SHA-256 verification.
- `scripts/mediapipe_tts.py` — local Kokoro synthesis with SDK/model/voice/PCM validation.
- `scripts/generate_french_audio.clj` — reproducible batch orchestration, MP3 encoding, and pack asset metadata.
- `src/learning/reading.cljc` — localized labels, deterministic choice checks, exact voice-alias matching, speech text, and reading metadata validation.
- `src/learning/animation.cljc` — portable playback normalization, keyframe sampling, and scene validation.
- `src/learning/session.cljc` — versioned exercise selection, answers with optional input method, scoring, progression, and restart behavior.
- `src/app/audio.cljs` — authored HTMLAudio playback, rejection/error handling, stale-callback isolation, and playback-position reporting.
- `src/app/animation.cljs` — generic Three.js scene construction, audio-clock rendering, reduced-motion fallback, and resource cleanup.
- `src/app/tts.cljs` — local-voice selection, voice loading, fallback playback, and unsupported states.
- `src/app/voice_input.cljs` — provisional browser SpeechRecognition configuration and transcript alternatives.
- `src/app/core.cljs` — pack loading, authored-first playback, vocal answers, and the mobile-first Reagent lesson player.
