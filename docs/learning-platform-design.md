---
layout: doc
title: Learning and game platform design
description: Topic-independent architecture for the Gaming Learning webapp.
permalink: /docs/design/
---

# Learning and game platform design

- **Status:** target architecture; initial schema/CLI vertical slice implemented
- **Research snapshot:** 2026-12-24
- **Companion documents:** [schema]({{ '/docs/schema/' | relative_url }}) · [implementation plan]({{ '/docs/implementation-plan/' | relative_url }})

## 1. Product contract

Build a mobile-first, offline-capable learning application whose first subjects are reading and mental arithmetic. Learning and games are separate activities with separate state and metrics; they share only identity, settings, content access, and the credit wallet.

The platform must support:

- Vocal answers and, for mathematics, a numeric keypad.
- Multiple languages, accents, scripts, and locale-specific accepted answers.
- Letter and diphthong recognition in upper and lower case, in multiple licensed fonts, at independent difficulty levels, with optional timers and hints.
- Three.js hint animations synchronized to language-specific audio.
- Teacher/parent-authored lessons containing questions, choices, correct answers, audio prompts, and reference audio answers.
- On-device ML through MediaPipe Tasks and LiteRT wherever a suitable task/model exists, with Gemma used only where its exact model artifact supports the required modality.
- A first smartphone game built with Three.js, credits earned through verified game play, persistent storage, synchronization, and opt-in rankings.
- Shared CLJC domain code, a development nREPL/browser REPL, and a safely restricted in-app REPL.

Non-goals for the first release:

- A general-purpose LMS, social network, or marketplace.
- Arbitrary executable code in uploaded lessons.
- Public profiles, public raw audio, or rankings based on wallet balance.
- Credits with cash value, transfers between users, or real-money purchases.
- A cloud inference fallback that silently uploads microphone audio.
- One universal pronunciation model or answer key for every language.

### Defaults to validate in Phase 0

| Decision | Design default |
| --- | --- |
| Client | Installable mobile browser PWA; native wrappers may follow without forking domain logic. |
| Accounts | Private by default; a local guest profile can learn offline before account linking. |
| Initial content | One reading language and one mathematics locale selected from learner research, not chosen implicitly by the engineering team. |
| Audio | Process on device and discard raw recordings unless the learner explicitly saves or shares them. |
| Rankings | Opt-in, pseudonymous, scope- and period-specific; mastery and game score are separate. |
| Credits | Integer, non-transferable, server-authoritative when online, with no cash value. |
| In-app REPL | Trusted developer console, disabled in production; uploaded lessons remain data-only. |
| Game | Original mobile-first Three.js falling-block game; existing projects are references pending code/asset review. |

## 2. Architecture

```text
Authoring UI -> upload validator -> immutable content-pack registry
                                          |
                                          v
Learning UI <-> session engine <-> exercise-type registry <-> pure CLJC graders
    |                  |                     |
    |                  |                     +-> choice/keypad/voice input adapters
    |                  |                     +-> hint policy and Three.js renderer
    |                  +-> attempt repository +-> local outbox
    |                                            |
    +-> re-frame UI state                         v
                                           sync service <-> backend/authoritative stores

Game UI <-> pure CLJC game rules <-> Three.js renderer/input adapter
    |
    +-> game-session service -> reward validator -> append-only credit ledger
                                      |
                                      +-> wallet projection and opt-in rankings

Microphone -> audio worklet -> MediaPipe/LiteRT adapter -> structured recognition
                                  |                         |
                                  +-> model registry        +-> deterministic grader
                                  +-> optional Gemma feedback (never the credit authority)
```

### Proposed module boundaries

| Module | Platform | Responsibility |
| --- | --- | --- |
| `learning.schema` | CLJC | Malli contracts, schema versions, normalization, and validation errors. |
| `learning.content` | CLJC | Content-pack, lesson, exercise, locale, and difficulty operations. |
| `learning.session` | CLJC | Pure session transitions, timer policy, hint policy, and attempt construction. |
| `learning.grading` | CLJC | Registry and pure deterministic grading; acoustic adapters supply structured candidates. |
| `learning.sync` | CLJC | Outbox commands, idempotency, conflict policy, and reconciliation. |
| `learning.credits` | CLJC | Reward-rule evaluation and ledger invariants; the server remains authoritative. |
| `game.rules` | CLJC | Deterministic game state transitions, seeded randomness, scoring, and replay events. |
| `app.ui` | CLJS | Reagent views and re-frame effects/subscriptions. |
| `app.audio` | CLJS | Authored HTMLAudio playback; target boundary for microphone permission, PCM capture, and audio-clock integration. |
| `app.voice-input` | CLJS | Provisional browser SpeechRecognition adapter with exact transcript/alias matching; no raw-audio storage. |
| `app.ml` | CLJS | MediaPipe Tasks, LiteRT/LiteRT-LM, model download/cache, and device fallback adapters. |
| `app.render3d` | CLJS | Three.js scenes for hints and games; no learning or reward rules. |
| `app.storage` | CLJS | Target: IndexedDB, Cache Storage, media blobs, and local outbox adapters. Draft: SQLite WASM (`JsStorageDb`, see [ADR 0001]({{ '/docs/adr/0001-local-storage-and-core-architecture/' | relative_url }})). |
| `server.*` | CLJ | Authentication, authorization, uploads, authoritative attempts, ledger, sync, and rankings. |

Keep I/O at adapters. Session, grading, reward, and game-rule functions accept values and return values so they run in JVM Clojure, ClojureScript, and property-based tests without a browser or database. The current draft implements authored playback and provisional browser recognition only; PCM capture and the production MediaPipe/LiteRT recognizer remain target work, not claims about the current adapter.

## 3. Topic-independent learning model

The core model contains only generic concepts:

- **Content pack**: an immutable, versioned collection with locales, assets, license metadata, and a schema version.
- **Lesson**: an ordered sequence of exercise references and completion rules.
- **Exercise**: a prompt, accepted input modes, an answer key, a grading contract, optional hints, and presentation options.
- **Difficulty profile**: independent constraints such as case mode, font variant, distractor count, response mode, timer policy, and hint policy.
- **Attempt**: an immutable record of one response, its structured grade, grader/model versions, and provenance.
- **Exercise type**: a namespaced keyword such as `:reading/grapheme-recognition` or `:math/mental-arithmetic`.

An exercise-type registry supplies four capabilities: prompt-model validation, input specification, answer-key/grading validation, and hint validation. UI renderers and input devices are separate adapters. The session engine, upload pipeline, attempt store, credit ledger, and rankings must not contain reading- or math-specific conditionals.

Adding a subject therefore requires a new content pack and exercise-type adapter, not a schema migration or changes to rewards. Unknown open-map fields may be retained for forward-compatible authoring metadata, but a new exercise type is rejected until its adapter and tests are registered.

## 4. Localization, presentation, and accessibility

### Language and text

- Use BCP-47 locale identifiers such as `fr-FR`, `en-GB`, and `pt-BR`; do not use a language-only flag as a complete locale.
- Resolution order is exact locale, base language, pack default locale, then application locale. Every fallback is visible in authoring preview.
- Store localized text, audio, accepted spoken forms, hints, and feedback independently. A translated prompt does not imply a translated answer key.
- Normalize Unicode deliberately, preserve the original response, and segment user-visible grapheme clusters rather than iterating bytes or UTF-16 code units.
- Case conversion and normalization are locale-aware. Upper/lowercase mappings are not assumed to be one-to-one in every script.
- Machine-translated or model-generated content is marked as draft until a qualified reviewer approves it.

### Reading presentation

Case, font, color, animation, and audio are presentation variants; none may silently change the canonical answer. Every font and animation asset needs a license, attribution, checksum, and fallback. Fonts must cover the required glyphs and remain legible at small sizes.

Timers are opt-in per difficulty profile. Timer start occurs after the prompt and its audio finish, and learners can pause, extend, or disable timed mode where the content owner permits it. Time limits never auto-submit a voice response while the microphone indicator is active.

### Hints

A hint links an animation asset, an audio asset, a locale, and optional timed cue tracks. The active audio playback clock is the synchronization master; the Three.js renderer seeks or scales to that clock rather than maintaining an unrelated timer. The current static player normalizes authored HTMLAudio `currentTime` by clip duration, while a future Web Audio adapter can expose the same position contract. Captions/transcripts, a static image, and reduced-motion behavior are mandatory. Hints are recorded as structured events, but using a hint does not change correctness unless the lesson explicitly declares a scoring policy.

Accessibility targets WCAG 2.2 AA: keyboard and switch access, screen-reader labels, visible focus, sufficient contrast, captions, reduced motion, adjustable timing, and touch targets of at least 44 by 44 CSS pixels. Color and sound never carry meaning alone.

## 5. First content packs

### 5.1 Reading: letters and diphthongs

The reading pack represents a language-specific mapping among grapheme clusters, phonemes, locale, case, and accepted spoken variants. “Two or three letters make one sound” is an authoring guideline, not a hard-coded schema limit; some languages require different cluster sizes and some sounds have several spellings.

An exercise may ask the learner to:

1. See a grapheme and choose or say its sound/name.
2. Hear a sound and select the matching grapheme.
3. Identify a grapheme in a declared case and font.
4. Distinguish a diphthong or multi-letter grapheme from distractors.
5. Repeat a sound for constrained pronunciation feedback.

Voice can grade a spoken sound or letter name, but it cannot establish whether a written letter was uppercase or lowercase. Case and font recognition therefore require visual choice, touch, or typed input. Pronunciation grading uses a constrained candidate set and accepted accents; a generic open-vocabulary transcript is insufficient. Homophones, regional variants, and uncertain recognitions offer a choice fallback or human review instead of being marked wrong automatically.

Difficulty dimensions are independent:

| Dimension | Examples |
| --- | --- |
| Grapheme set | Single letters, digraphs, trigraphs, custom language clusters. |
| Case | Upper, lower, mixed, case-not-applicable. |
| Font | Sans, serif, handwriting-style, dyslexia-friendly licensed font, custom approved font. |
| Distractors | Count, visual similarity, phonetic similarity. |
| Prompt | Visual, audio, or synchronized audio-visual. |
| Response | Voice, choice, touch, or typed input. |
| Timing | Untimed, generous, standard, or custom limit. |
| Hints | Available, limited, delayed, or disabled. |

### 5.2 Mental arithmetic

Mathematics uses text and/or audio prompts with a locale-aware numeric keypad always available. Answers are canonical decimal strings or integers, not binary floating-point values. Integer arithmetic is exact; any future decimal or fraction type declares its precision and rounding rule explicitly.

The keypad supports the declared number format, negative values where allowed, correction, and accessible labels. Voice-based mathematics is a later input adapter: locale-specific number parsing and recognition alternatives feed the same deterministic arithmetic grader. The keypad remains the fallback and is never removed because an ML model is available.

## 6. Audio recognition, Gemma, MediaPipe, and LiteRT

### Design rules

1. Deterministic logic stays deterministic. Arithmetic, exact choice matching, ledger rules, and game scoring are not delegated to an LLM.
2. MediaPipe Tasks is the default when a suitable task exists; LiteRT/LiteRT-LM is used directly when the required model or modality has no matching MediaPipe Task.
3. Audio capability is a property of the exact model artifact, not of the Gemma name. Phase 0 must verify modality, license, size, quantization, context limits, supported locales, and target-browser/hardware support.
4. Every recognition result includes model ID/version, audio preprocessing version, confidence, alternatives, and processing location.
5. Low confidence produces “not sure,” another attempt, or a non-voice fallback; it does not produce a confident false grade.
6. Model downloads are explicit, resumable, checksummed, size-bounded, and revocable. No model or raw audio is logged by default.

### Recognition and grading pipeline

1. Request microphone permission in context and show a persistent recording indicator.
2. Capture mono PCM with Web Audio/AudioWorklet; apply declared resampling, trimming, and voice-activity detection.
3. Run an on-device ASR model through LiteRT/LiteRT-LM, or a suitable MediaPipe pipeline, to produce transcript alternatives and confidence.
4. For reading, constrain matching to the exercise's accepted spoken forms/phoneme candidates; for mathematics, parse locale-specific numeric candidates.
5. Apply the pure CLJC grader and return a structured result: correct, incorrect, uncertain, or unsupported.
6. Optionally ask an audio-capable Gemma artifact for constrained natural-language feedback using the structured result. A text-only Gemma may receive only the transcript and grade, never imaginary access to the audio.
7. Discard raw audio after grading unless separate save/share consent was given.

### ML task matrix

| Need | Preferred implementation | Boundary |
| --- | --- | --- |
| General audio-event classification | MediaPipe Audio Classifier with a LiteRT model such as YAMNet | Useful for sound effects/environment classification; YAMNet's general categories are not a phoneme or pronunciation grader. |
| Speech transcription | On-device ASR artifact through LiteRT/LiteRT-LM or a verified MediaPipe-supported pipeline | Select per locale after accuracy/latency tests; retain alternatives and confidence. |
| Gemma audio understanding | LiteRT-LM/MediaPipe LLM Inference only with an explicitly audio-capable Gemma artifact | Optional recognition assistant and feedback; not the sole authority for correctness or credits. |
| Gemma text feedback | LiteRT-LM with a text artifact | Consumes structured grade/transcript; output must follow a constrained schema and is untrusted. |
| Pronunciation/phoneme scoring | Custom or selected LiteRT acoustic/phoneme model plus deterministic alignment | Requires a representative, consented evaluation set per language; general audio classification is insufficient. |
| Text classification/embeddings | MediaPipe Text tasks or LiteRT | Optional content tagging or difficulty assistance; review before publishing. |
| Future camera/gesture input | MediaPipe Vision tasks with LiteRT | Only if a future exercise declares camera input; not part of the MVP. |
| Text-to-speech | On-device LiteRT TTS where supported, otherwise recorded audio/platform TTS | Playback is not evidence of learner understanding. |
| Reward fraud detection | Server-side deterministic validation first | An optional ML anomaly model may flag review later; it never directly changes a wallet. |

Reference documentation: [MediaPipe Audio Classifier for Web](https://ai.google.dev/edge/mediapipe/solutions/audio/audio_classifier/web_js), [LiteRT](https://ai.google.dev/edge/litert), and [LiteRT-LM](https://ai.google.dev/edge/mediapipe/solutions/genai/llm_inference/web_js).

## 7. User-authored lessons and uploads

An upload is a versioned package containing a manifest, lessons/exercises, localized text, choices and answer keys, audio prompts/reference answers, images, fonts, animation descriptors, and license/consent declarations. Audio response capture belongs to an attempt; reference audio belongs to the exercise answer key.

The authoring flow is:

1. Create a private draft and validate every manifest/asset against Malli contracts.
2. Enforce file count, size, duration, MIME, image, font, and audio limits; quarantine uploads.
3. Transcode audio to a declared format, remove metadata where appropriate, generate a checksum, and verify decodability.
4. Reject scripts, executable lesson logic, unexpected archives, and user-supplied model executables.
5. Run link, locale, answer-key, accessibility, and duplicate checks; provide a complete preview and test mode.
6. Require uploader attestation of ownership/permission and recording consent.
7. Keep the pack private until published; public packs require moderation and license review.
8. Publish an immutable version. Corrections create a new version; existing attempts retain their original references.

For online ranked or high-stakes attempts, correct answers remain server-side and grading occurs after submission. Offline practice packs may contain obfuscated/local answer keys for immediate feedback, but their attempts and credits are provisional until synchronization. Obfuscation is not represented as tamper-proof protection.

## 8. Separate learning, gaming, and credits

Learning and gaming have distinct navigation, session state, timers, analytics, and mastery metrics. Finishing a lesson does not fabricate a game score; playing a game does not fabricate learning mastery.

The first game has a pure CLJC rules engine and a Three.js renderer. Touch gestures and on-screen controls feed the same commands as keyboard input. Seeded randomness and a compact command log make sessions reproducible and testable. Rendering, animation, and sound never decide the score.

Credits are awarded for eligible completed game sessions under a versioned reward rule. The exact amounts and caps are playtested rather than hard-coded in this design. Required invariants:

- The server creates a session nonce and validates duration, score transitions, command sequence, and rule version before posting a reward.
- The ledger is append-only; each reward has an idempotency key and at most one reward per game session.
- Wallet balances are transactional projections of the ledger and never accepted directly from the client.
- Idle, backgrounded, abandoned, impossible, or replayed sessions earn nothing. Daily/per-session caps limit farming.
- Offline rewards are pending until verified; pending credits cannot be spent or used for ranked status.
- Reversals are explicit linked ledger entries, never destructive edits.
- Credits have no cash value and are not transferable. Any future cosmetic sink requires a separate economy design.

## 9. Storage and synchronization

| Store | Contents | Authority/conflict rule |
| --- | --- | --- |
| IndexedDB | Downloaded packs, attempts, settings, outbox, session metadata | Local offline working copy; immutable attempts use UUID idempotency. |
| Cache Storage/media blobs | Audio, images, fonts, animations, model artifacts | Addressed by content checksum plus model/asset version. |
| PostgreSQL | Identity, pack metadata, attempts, game sessions, ledger, wallet projection, rankings | Server authoritative for accounts, published content, credits, and rankings. |
| Object storage | Quarantined and published media | Referenced by asset ID/checksum; short-lived authorized access only. |
| Server outbox/inbox | Sync commands and idempotency records | At-least-once delivery with idempotent application. |

Content versions and attempts are immutable, which removes most merge conflicts. Settings use a device ID, monotonically increasing revision, and last-writer-wins per field; deletions use tombstones. Ledger entries and published ranks are never last-writer-wins. Synchronization retries with backoff, reports conflicts without duplicating attempts, and supports export/deletion.

Raw attempt audio is not synchronized by default. If a learner opts in, it is encrypted in transit and at rest, access-controlled, retained for a documented purpose/period, and removed from derived rankings and caches after deletion.

## 10. Rankings

Rankings are derived, rebuildable projections, not the source of truth. Supported metrics are learning mastery and verified game score; wallet balance is explicitly excluded. Each leaderboard declares content pack, locale where relevant, metric, period, and visibility.

Mastery is calculated per skill by a versioned rule over verified attempts and is stored as a scaled integer. Unsupported attempts reveal coverage gaps rather than counting as success; uncertain attempts count as no evidence, not as correct. Public ranking requires minimum attempt and skill-coverage thresholds, and the formula, recency weighting, and thresholds must be published before Phase 6 enables a leaderboard.

Global/public leaderboards are opt-in and use a pseudonym. Private/family groups are the default. Rank only verified attempts/sessions, apply eligibility minimums and anti-abuse checks, and provide a way to leave a leaderboard and delete associated public data. Do not publish precise age, location, microphone recordings, or a child's real name.

## 11. CLJC and REPL requirements

The existing `deps.edn` already provides JVM nREPL and shadow-cljs provides a browser REPL workflow. Phase 1 documents and tests both, with shared CLJC namespaces loaded in JVM and browser test runs.

“REPL inside app” is implemented as a developer-only console using a sandboxed interpreter such as SCI, subject to a Phase 1 spike. It is disabled by default and omitted from production builds. Only an explicit allowlist of pure CLJC functions is exposed; filesystem, network, database, microphone, wallet, and arbitrary JavaScript interop capabilities are absent. Evaluation time/memory quotas and a visible developer-mode indicator are required. Lesson uploads never execute REPL code; authors use the data schema instead.

## 12. Open-source game review

Repository metadata, READMEs, and license files were inspected on 2026-12-24. This is an engineering shortlist, not legal advice; the exact commit, dependencies, fonts, sounds, images, and trademarks must be reviewed before reuse.

| Project | License found | Mobile/Three.js fit | Decision |
| --- | --- | --- | --- |
| [nbarkhina/TetrisJS](https://github.com/nbarkhina/TetrisJS) | Apache-2.0 | Responsive touch controls, but DOM/jQuery/TypeScript rather than Three.js | Reference for touch interaction only after dependency/asset audit. |
| [fridek/Threejs-Tetris](https://github.com/fridek/Threejs-Tetris) | MIT; bundled fonts separately OFL-1.1 | Three.js demo using r46 and keyboard controls | Useful mechanics/rendering reference; not a mobile-ready base. |
| [mkdirer/Tetris-3D](https://github.com/mkdirer/Tetris-3D) | Apache-2.0 | Three.js and vanilla JavaScript; documented arrow-key controls | Reference only; no demonstrated touch-first design. |
| [jakesgordon/javascript-tetris](https://github.com/jakesgordon/javascript-tetris) | MIT | HTML5 mechanics; README lists touch support as future work | Mechanics reference, not a smartphone implementation. |
| [gabrielecirulli/2048](https://github.com/gabrielecirulli/2048) | MIT | Established swipe input; no Three.js | Good candidate/reference for a later second game after asset review. |
| [phaserjs/phaser](https://github.com/phaserjs/phaser) | MIT | Maintained mobile WebGL/Canvas framework, not a game | Alternative framework only if the Three.js constraint changes; do not add both for MVP. |
| [mrdoob/three.js](https://github.com/mrdoob/three.js) | MIT | Required rendering dependency, not a game | Pin the selected version and retain its license; review any additional loaders/assets separately. |

**Recommendation:** implement an original falling-block game with a neutral working title, pure CLJC rules, mobile touch controls, and a new Three.js view. Do not copy candidate assets by default. If code is reused, preserve copyright/license notices, mark changes, include required attribution, and audit transitive dependencies and assets. Apache-2.0 and MIT code can generally be incorporated into this Apache-2.0 repository with their obligations intact, but license compatibility does not grant trademark or asset rights. Avoid using “Tetris,” distinctive trade dress, music, or logos without a separate legal review.

## 13. Cross-cutting quality requirements

| Area | Required design behavior |
| --- | --- |
| Security | Authorize every pack/attempt/session; keep secrets out of CLJS; sanitize uploads; prevent XSS/CSRF; rate-limit auth, uploads, sync, and reward completion. |
| Privacy | Data minimization, explicit microphone consent, on-device default, no advertising SDKs in the MVP, retention controls, export and deletion. |
| Reliability | Offline learning for downloaded packs, idempotent sync, bounded retries, recoverable uploads, deterministic game replays. |
| Performance | Responsive at small mobile viewports; interaction feedback within 100 ms; device-specific ML latency/memory budgets set in Phase 0; 60 fps target and 30 fps minimum game target on the reference low-tier device. |
| Observability | Privacy-preserving structured errors and versioned metrics; never log raw audio, answer keys, tokens, or full learner responses by default. |
| Testing | CLJ and CLJS tests for shared code, generative schema/grader/ledger/game tests, golden audio sets, device tests, accessibility audits, and adversarial reward/upload tests. |

## 14. Decisions to close before implementation

Phase 0 must record decision records for the pilot locales and accents, reference devices/browsers, account and age model, hosting/object storage, exact ASR/Gemma artifacts and licenses, reward parameters, ranking eligibility, and the in-app REPL interpreter. These choices can change adapters and acceptance thresholds, but should not require changing the topic-neutral core schema.
