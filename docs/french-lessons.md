---
layout: doc
title: French lessons
description: Selectable French lessons with configurable timers and scoring, local DataScript/SQLite diagnostics, prosody-aware audio, Three.js hints, optional vocal answers, and mobile-first fallbacks.
permalink: /docs/french-lessons/
---

# French lessons

The webapp includes a playable `fr-FR` draft with **four lessons and 68 exercises**:

1. **Les 36 sons du français** — 36 foundation exercises covering 20 consonants, 12 oral vowels, and 4 nasal vowels, with upper- and lowercase graphemes and whole-word examples.
2. **Mots courts avec « oi »** — three intermediate exercises with `moi`, `toi`, and `roi`.
3. **Mots avec « ou », « ain » et « eau »** — three intermediate exercises with `jour`, `pain`, and `beau`.
4. **Les 26 lettres — écoute et choisis** — 26 spoken French letter names, four visible choices per exercise, a 60-second countdown, retries, and score bonuses.

Every target sound is taught before it appears in an intermediate word. By default, the first three lessons are untimed and unscored; the alphabet has the timed scoring rules below. All four lessons are directly selectable, and each has independent timer and scoring controls. A correct answer advances immediately in every lesson; the alphabet lesson also requires a correct answer before advancement and offers **Réessayer** after a mistake.

## Sound inventory

The foundation uses a common 36-phoneme classroom inventory; it is not a universal count for every French accent:

- **20 consonants:** `/p/` (papa), `/b/` (bébé), `/t/` (tulipe), `/d/` (diamant), `/k/` (camion), `/ɡ/` (gare), `/f/` (famille), `/v/` (vallée), `/s/` (salut), `/z/` (zèbre), `/ʃ/` (chat), `/ʒ/` (jour), `/m/` (maman), `/n/` (non), `/ɲ/` (gnome), `/l/` (lune), `/ʁ/` (rouge), `/j/` (yeux), `/w/` (week-end), and `/ɥ/` (huit).
- **12 oral vowels:** `/i/` (ici), `/y/` (lune), `/u/` (jou), `/e/` (été), `/ø/` (peu), `/o/` (beau), `/ə/` (le), `/ɛ/` (père), `/œ/` (peur), `/ɔ/` (porte), `/a/` (papa), and `/ɑ/` (pâte).
- **4 nasal vowels:** `/ɛ̃/` (pain), `/ɑ̃/` (ange), `/ɔ̃/` (nom), and `/œ̃/` (brun).

`/w/` and `/ɥ/` are glides. In `moi`, `oi` represents `/w/` + `/a/`; in `huit`, `ui` represents `/ɥ/` + `/i/`. These sequences are not counted as additional phonemes. The later `oi` lesson combines the previously taught sounds into `/wa/`.

The `/a/`–`/ɑ/` and `/ɛ̃/`–`/œ̃/` distinctions vary by accent, and `/ə/` is often elided in rapid speech. These cases remain draft metadata. Audio uses natural words because isolated consonants and glides cannot be pronounced without a supporting vowel.

Prompt MP3s say **only the example word at 1x**, with a smooth gain envelope around the draft target region. They no longer say “Écoute le premier son…” or other spoken instructions. Visible instructions remain in the UI. The C example and both related `/k/` voice-alias sets use **camion**; the D example uses **diamant**.

## Run and validate

```bash
clojure -M:cli validate docs/packs/french-foundations.edn
npm test
npm run build:pages
jekyll build --source docs --destination /tmp/gaming-learning-site
```

The versioned source pack is `docs/packs/french-foundations.edn`. Generic validation checks identities, references, locales, choices, difficulty profiles, and assets. Reading validation checks prompt/reference speech text, locale matching, audio engines, complete and unambiguous voice aliases, and required reference answers. Pack tests verify every referenced file, byte length, file SHA-256, source-text digest, prosody digest, duration, animation descriptor, and answer-key redaction.

Regenerate content, bundled draft audio, and animations from the repository root:

```bash
clojure -M:scripts -m generate-lesson-content
scripts/download_mediapipe_tts.sh
export MEDIAPIPE_PYTHON=/tmp/gaming-learning-mediapipe-venv/bin/python
export MEDIAPIPE_KOKORO_MODEL=/tmp/gaming-learning-mediapipe/kokoro_int8_fp16.litertlm
clojure -M:scripts -m generate-french-audio
clojure -M:scripts -m generate-word-animations
```

## Local MediaPipe audio and prosody

The downloader pins MediaPipe 1.5.0 and the [Kokoro-82M model](https://huggingface.co/litert-community/Kokoro-82M) at revision `8129e71b215716f408fc459ffc4b39cb98c9b8e0`, then verifies the model's SHA-256. The 294,783,298-byte model is cached under `/tmp` by default and is intentionally not committed to Git. Synthesis runs locally with the French `ff_siwis` neural voice; no cloud inference is used.

The generator uses whole-word or whole-letter-name synthesis rather than concatenated fragments:

| Audio | Speaking rate | Emphasis |
| --- | ---: | --- |
| Foundation and intermediate prompts | 1 | Draft target-region gain envelope |
| Alphabet letter-name prompts | 1 | Full-clip gain 1.1 |
| Reference answers | 1 for every exercise | None |

The Python helper validates every rate and region, applies a smoothstep gain ramp, limits emphasized peaks to 0.95, rejects silent/non-finite PCM, and preserves 24 kHz mono output. LAME encodes 64-kbit/s MP3. These procedures reduce robotic artifacts but do **not** prove perceived pronunciation or emphasis quality; regions, letter names, and every clip remain subject to French listening review.

The current run produces **129 unique MP3s totaling 1,084,032 bytes** at 1x: 40 distinct word prompts, 37 matching-rate word references, 26 letter-name prompts, and 26 matching-rate letter-name references. Engine-specific `audio-fr-kokoro-<digest>` IDs use NFC-normalized text plus prosody. Prompt and reference rates match for each exercise; prompt IDs also include emphasis, while reference IDs include rate only. Each asset retains separate source-text and prosody SHA-256 values, preventing clips with different prosody from sharing cache entries. Provenance and review requirements are recorded in `docs/assets/audio/fr/LICENSE.md` and in every pack asset. `lame` must be on `PATH`.

## Alphabet countdown and scoring

The alphabet lesson opens on a start screen. The deadline is created only when the learner activates **Commencer**, which also satisfies browser audio-gesture requirements. Its rules are:

- 60-second countdown and 26 required correct answers.
- **+10** for each correct attempt and **−3** for each mistake; the score may become negative.
- **+50** completion bonus, applied exactly once.
- **+1** per remaining whole second, rounded up with `(quot (+ remaining-ms 999) 1000)`.
- A wrong answer shows **Réessayer** and a prompt-replay control without naming or highlighting the correct choice. Retry clears only the current answer state; all attempts and penalties remain.
- A correct answer cancels the current playback/recognition path and advances immediately. The next letter name plays automatically.
- Timer expiry ends the attempt with **no completion or time bonus**. Restart resets the score, attempts, deadline, and current exercise.

The completion view separates attempt points, completion bonus, and time bonus. This is local practice scoring only: it awards no credits and creates no ranking entry.

## Lesson selection, rules, and local diagnostics

The lesson picker exposes all four lessons directly instead of requiring linear progression. **Minuteur et score** edits the selected lesson independently of the others:

| Lesson | Default timer | Default scoring |
| --- | --- | --- |
| 36 foundation sounds | Off | Off |
| Short `oi` words | Off | Off |
| `ou`, `ain`, and `eau` words | Off | Off |
| 26 letter names | 60 seconds | +10 correct, −3 mistake, +50 completion, +1/second |

Scoring and the timer have separate switches, so a lesson can be scored without a deadline or timed without points. Correct points and mistake points may be zero; bonuses and the time multiplier are non-negative. **Appliquer et recommencer** validates the integer bounds, saves the rules for that lesson, and starts a fresh session. Applying rules or changing lessons during an active run marks that run **Interrompue** rather than silently discarding it.

Every answer records its run, lesson, exercise ID/version, choice ID, correctness, input method, response mode, points delta, timestamp, and whether it is a retry. Runs record attempt points, correct/total answers, completion and time bonuses, remaining time, and one of **En cours**, **Terminée**, **Temps écoulé**, or **Interrompue**. Correct-answer advancement does not erase the attempt. Restart and lesson changes close an active run as interrupted; startup also reconciles any previously active run left by a reload as interrupted, preserving its attempts and penalties.

`src/learning/diagnostics.cljc` uses **DataScript 1.8.1 and Datalog** for overall totals, per-lesson accuracy/best scores, score evolution, recent runs, and answer history. DataScript is an in-memory query database, not a SQL database and not durable by itself. `src/app/storage.cljs` synchronizes the same entities to the official **SQLite WASM 3.55.0-build1** `JsStorageDb` local key/value filesystem. The `gl_runs`, `gl_attempts`, and `gl_settings` tables use transactional writes and stable unique IDs, making retries and restores idempotent. Startup loads SQLite rows into DataScript; subsequent mutations update DataScript immediately and SQLite transactionally.

The Pages build copies the pinned native ES modules, WASM binary, and license into `docs/assets/js/sqlite/` with `scripts/copy_sqlite_wasm.clj`. A small native bootstrap loads SQLite without asking Closure to transpile `import.meta`; DataScript’s required externs are configured on each affected shadow-cljs build. This works on static GitHub Pages without COOP/COEP headers. Browser-local storage is origin-scoped: clearing site data removes the history, and there is no account, server synchronization, credit award, or ranking entry.

If SQLite WASM or its local storage cannot initialize or write, the app keeps DataScript usable in memory and displays an explicit warning that **new results will not survive reload**. It does not claim durable persistence in that mode.

## Three.js word animations

The 42 foundation/intermediate word exercises reference **37 original scenes and 37 SVG fallbacks**. Repeated words reuse assets. Alphabet exercises intentionally have no animation hint because a pictured word could reveal the letter answer. The C exercise has a moving cargo-truck scene for **camion**, and the D exercise has a faceted **diamant** scene.

The renderer is topic-independent. The pack embeds generic nested objects, geometry, colors, camera settings, transforms, and keyframes; French words exist only in content and captions. `src/app/animation.cljs` interprets these descriptors with pinned Three.js 0.180.0.

- Standard and immersive **Lettres** modes display the scene and word caption with the lower/uppercase grapheme. **Son** mode and sound-to-grapheme prompts hide the grapheme and word hint.
- Authored HTMLAudio is the synchronization master. The renderer normalizes `currentTime` by the active clip duration. Without an authored-audio clock, the scene remains on its static first frame.
- `prefers-reduced-motion: reduce`, WebGL initialization failure, and context loss use the generated SVG fallback. Captions remain visible.
- Exercise changes, completion, restart, and exit cancel animation frames and disconnect observers/listeners; geometries, materials, renderers, and canvases are disposed.

Regenerate only hints, embedded scenes, and SVG fallbacks with `clojure -M:scripts -m generate-word-animations`. Procedural visuals and simplified fallbacks remain draft until French and accessibility review.

## Immersive and manual playback

**Les 36 sons du français** offers **Commencer en plein écran**. Its minimal layout keeps the grapheme or replay control, word visual, answers, and essential mode/microphone/exit controls.

- Automatic prompts begin only after the immersive start gesture.
- A correct answer advances immediately without reference audio or a delay.
- An incorrect immersive answer retains the existing reference-audio feedback path and 2.5-second automatic advancement delay; a manual next control remains available.
- Leaving immersive mode restores the standard manual view and letter mode, and cancels pending playback/recognition work.

The two intermediate word lessons retain manual audio and wrong-answer navigation, with immediate correct-answer advancement. The alphabet uses the standard four-choice layout, explicit start, automatic letter-name prompts, and its countdown.

Authored MP3 audio is always preferred. Browser `SpeechSynthesis` is only a fallback for a missing asset, unsupported HTMLAudio, a file error, or rejected playback, and only when a suitable local French voice exists. There is no silent cloud-TTS fallback. No audio plays before a learner activates an audio control, **Commencer**, or the immersive start button.

## Optional vocal answers

Letter-to-sound exercises show **Micro** only when the browser exposes SpeechRecognition and every visible choice has voice aliases. Alphabet letter-name choices do not enable microphone input. Denial, an unsupported browser, or an uncertain transcript leaves visible choices usable.

The provisional adapter uses the browser's recognition provider, which may process audio on-device or remotely. The app stores no microphone audio or raw transcript; local diagnostics retain only the authoritative choice ID and input method after the answer transition. Only final results are considered; case, surrounding whitespace, punctuation, and repeated whitespace are normalized without removing accents. Conflicting alternatives do not answer. Accepted answers retain the authoritative choice ID and `:input/method :voice`, then follow the same immediate-correct or incorrect-feedback path as visible choices.

This is **not** an on-device MediaPipe/LiteRT transcription claim. Production recognition still requires explicit permission and privacy disclosure, structured alternatives/confidence/provenance, an evaluated on-device model, and locale/accent/device uncertainty testing.

## Verification and draft boundaries

JVM and ClojureScript tests cover schema/PBT contracts, pack/media checksums, prosody IDs, alphabet composition, deterministic session scoring, independent learner rules, retry history, deadline expiry, one-time bonuses, immediate advancement, DataScript queries/restores, SQLite row conversion/fallback, and learner-view redaction. The current suites pass 85 JVM tests with 5,777 assertions and 128 ClojureScript tests with 551 assertions. All 68 prompt/reference pairs have identical durations at 1x. Loopback Chromium completed all 68 exercises with 74 layout audits at 320 pixels, no horizontal overflow or undersized targets, and no unexpected page, console, or HTTP errors. Correct-answer transitions completed in under 500 ms including browser actions. The same run verified countdown expiry with zero bonuses, retry penalties, completion scoring, sound-mode answer keys, reduced motion, context loss, and WebGL failure.

Real Chromium HTMLAudio/Web Audio playback produced non-zero analyser data for `papa`, `bébé`, `tulipe`, `diamant`, and `camion`, without inserting reference clips after correct answers. A separate incorrect-answer check measured the `papa` prompt and reference at rate 1 and exactly 0.9 seconds each (0 ms duration difference), then advanced to the next prompt. Chromium decoded all 129 MP3s (1,084,032 bytes) to non-silent PCM; independent LAME decoding also passed. These checks establish playable non-silent output, not perceptual quality or audibility on every phone.

A separate loopback Chromium diagnostics flow selected all four lessons, applied custom rules, and completed a three-exercise lesson with one mistake for an exact 32-point result and 2/3 accuracy. Direct SQL inspection confirmed one completed run, three attempts with deltas −2/+7/+7, and the saved rules. Reload restored the same DataScript diagnostics and settings. Another run reloaded after a mistake/retry/correct sequence and restored 50% accuracy, the retry marker, and an interrupted outcome. Blocking SQLite produced the disclosed memory fallback and no durable claim. The advanced release build completed with zero warnings; these flows reported no page, console, or unexpected HTTP errors and no 320-pixel root overflow. Selected-lesson hover contrast measured 4.94:1.

This static draft contains answer keys so the browser can grade local provisional practice. Anyone who downloads the EDN can read those answers; it is not an access-control boundary. Attempts, runs, and per-lesson rules are stored only in the browser-local SQLite WASM store described above, with the disclosed in-memory fallback. The app awards no credits and creates no rankings.

Before publication, a French reviewer must approve every mapping, word, letter name, emphasis region, prompt, and reference answer on representative devices. Answer keys must move behind an authorized service, with learners receiving redacted views. Generic lesson-upload caching, retention controls, license workflows, production on-device recognition, and authorized/ranked delivery remain open.

## Implementation map

- `docs/packs/french-foundations.edn` — four-lesson curriculum, voice aliases, scoring metadata, answer metadata, and asset provenance.
- `docs/assets/audio/fr/` — 129 generated MP3 files and their license/review guide.
- `docs/assets/animations/fr/` — 37 generated SVG fallbacks and their license/review guide.
- `scripts/generate_lesson_content.clj` and `scripts/audio_metadata.clj` — reproducible word prompts, alphabet content, and text/prosody IDs.
- `scripts/generate_french_audio.clj` and `scripts/mediapipe_tts.py` — local synthesis, rate grouping, emphasis, PCM validation, MP3 encoding, and pack updates.
- `scripts/generate_word_animations.clj` and `scripts/pack_edit.clj` — reproducible scenes/SVG assets and structured, idempotent EDN updates.
- `src/learning/session.cljc` — versioned selection, independent learner rules, attempts, retries, scoring, countdown ticks, expiry, progression, and restart.
- `src/learning/diagnostics.cljc` — run/attempt transitions, DataScript schema, restores, and Datalog diagnostic queries.
- `src/app/storage.cljs` — transactional SQLite WASM writes, local settings, startup reconciliation, and memory fallback.
- `src/app/core.cljs` — lesson picker, configurable rules, authored-first playback, immediate advancement, diagnostics, vocal answers, and the mobile-first player.
- `scripts/copy_sqlite_wasm.clj` and `scripts/sqlite_bootstrap.mjs` — pinned native SQLite asset copying and browser module initialization.
- `src/app/audio.cljs` and `src/app/animation.cljs` — stale-callback isolation, audio-clock rendering, fallbacks, and resource cleanup.
