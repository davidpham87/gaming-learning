---
layout: doc
title: Learning platform implementation plan
description: Phased delivery plan with acceptance criteria and requirements traceability.
permalink: /docs/implementation-plan/
---

# Learning platform implementation plan

- **Status:** portable foundation, mobile component shell, and playable French reading draft implemented
- **Companion documents:** [design]({{ '/docs/design/' | relative_url }}) · [schema]({{ '/docs/schema/' | relative_url }}) · [CLI]({{ '/docs/cli/' | relative_url }})

## 1. Delivery approach

The repository contains the first CLJC schema/CLI vertical slice. Continue the target as small vertical slices with versioned data and feature flags. Do not wait for the ML, game, and backend workstreams to finish before testing the topic-neutral learning core.

Each phase below has concrete deliverables and exit criteria. Calendar estimates require the pilot languages, target devices, account/age model, and team capacity; they are intentionally not invented here.

Current verification commands are:

```bash
clojure -X:test
clojure -M:cljs:shadow-cljs compile app
clojure -M:cljs:cljs-test:shadow-cljs compile node-test
node target/node/tests.js
```

Phase 1 CI now executes shared CLJC tests on both JVM Clojure and ClojureScript, compiles the webapp, and smoke-tests both CLI adapters.

## 2. Phase overview

| Phase | Outcome | Primary request areas |
| --- | --- | --- |
| 0. Discovery and feasibility | Locales, devices, models, licenses, and threat boundaries decided by evidence | Gemma/audio, LiteRT/MediaPipe, game reuse, privacy |
| 1. Portable foundation | Tested CLJC core, schemas, mobile shell, storage ports, REPL workflows | CLJC/REPL, topic independence, local storage |
| 2. Content authoring | Private validated lesson uploads with localized media and immutable versions | User lessons, questions, choices, answers, audio |
| 3. Learning player | Generic sessions plus reading and math vertical slices with Three.js hints | Reading, diphthongs, case/fonts, difficulty, timers, keypad |
| 4. On-device intelligence | Evaluated audio/ASR pipeline, constrained grading, optional Gemma feedback | Vocal input, audio recognition, Gemma, MediaPipe/LiteRT |
| 5. Game and credits | Mobile Three.js game with verified sessions and an append-only wallet | Gaming split, Tetris-style start, credits |
| 6. Sync and rankings | Offline reconciliation, account linking, opt-in leaderboards, privacy controls | Storage, rankings, cross-device use |
| 7. Hardening and pilot | Accessible, secure, measured release with support and content operations | All non-functional requirements |

## 3. Phase 0 — Discovery and feasibility

### Work

- Select pilot locales, scripts, accents, age range, and accessibility needs with intended learners/content reviewers.
- Select reference low-, mid-, and high-tier Android/iOS devices and browser versions; define offline and installability requirements.
- Benchmark exact ASR and Gemma artifacts for modality, locale quality, memory, download size, latency, battery, license, and browser/hardware support.
- Verify MediaPipe Audio Classifier separately; document that general audio categories do not solve letter/phoneme recognition.
- Build a small microphone-to-structured-candidate spike and a keypad/choice fallback spike.
- Inspect the exact commits, dependency trees, fonts, sounds, images, and trademarks of shortlisted open-source games.
- Threat-model microphone data, lesson uploads, the in-app REPL, account linking, reward tampering, and public rankings.
- Choose PostgreSQL/object-storage hosting and an authentication approach compatible with guest-to-account linking.

### Deliverables

- Architecture decision records for locales, devices, backend, identity, REPL, and reward/ranking policy.
- Model matrix with artifact digest, modality, license, size, measured latency/memory, supported locales, and fallback.
- Consented audio evaluation set plan and reviewer protocol for each pilot locale.
- Game reuse decision and attribution/asset inventory.
- Threat model with resolved or explicitly accepted risks.

### Exit criteria

- Every pilot locale has a viable non-voice path and a measured voice feasibility result.
- No design assumes that every Gemma artifact accepts audio or that YAMNet can grade pronunciation.
- Reference-device performance budgets are numeric and reproducible.
- No unresolved high-severity threat or unreviewed third-party asset is carried into implementation.

## 4. Phase 1 — Portable foundation

### Work

- Create the proposed `learning.*` and `game.rules` CLJC modules and keep browser/server adapters outside them.
- Implement schema version 1 from [the schema]({{ '/docs/schema/' | relative_url }}), including registered exercise-type refinement and localized fallback.
- Add JVM and ClojureScript test runners, old-version fixtures, and generative tests for schemas, normalization, session transitions, and sync commands.
- Establish the mobile Reagent/re-frame shell, safe-area layouts, accessible controls, and separate Learning/Games navigation.
- Define content, attempt, asset, and outbox storage ports; implement an in-memory test adapter and a browser-local SQLite WASM adapter with a disclosed memory fallback.
- Document the existing JVM nREPL and shadow-cljs browser REPL workflows.
- Spike the in-app REPL with a sandboxed interpreter and an explicit pure-function allowlist; keep it disabled and out of production builds.
- Add a local guest profile with no public ranking or reward eligibility.

### Deliverables

- Portable domain library and schema registry.
- Mobile application shell and local storage foundation.
- REPL guide and restricted developer-console spike.
- CI matrix for CLJ tests, CLJS tests, compilation, and documentation checks.

### Exit criteria

- The same schema, grading, session, and game-rule tests pass on JVM and browser JavaScript.
- A downloaded sample pack can be read offline through the storage port.
- The production build contains no in-app evaluator or development credentials.
- Adding a fake exercise type requires only a new adapter and tests, not edits to session, wallet, or ranking modules.

## 5. Phase 2 — Content authoring and uploads

### Work

- Build manifest-based draft creation for questions, choices, correct answers, localized text, audio questions, and reference audio answers.
- Implement individual-file upload, quarantine, MIME/size/duration validation, checksums, audio transcoding, and decodability checks.
- Add ownership/recording-consent attestation and per-asset license metadata.
- Build authoring preview for every locale, case, font, difficulty, input mode, timer, hint, and fallback.
- Validate exercise-type contracts, answer references, asset links, captions, and static/reduced-motion alternatives.
- Implement private draft, review, publish, archive, and immutable new-version workflows.
- Keep answer keys server-side for online ranked delivery; label offline practice grades provisional.

### Deliverables

- Authoring UI and upload service.
- PostgreSQL content tables and protected media storage.
- Validation report and preview/test mode for authors.
- Moderation queue for any public or unlisted shared pack.

### Exit criteria

- A reviewer can upload, preview, correct, and publish a small reading lesson and a math lesson without engineering support.
- Scripts, path traversal, oversized media, broken references, missing licenses, and undeclared locales are rejected with actionable errors.
- Learners cannot query another author's draft or answer key.
- Republishing corrections creates a new version while old attempts remain valid.

## 6. Phase 3 — Topic-neutral learning player

### Work

- Implement the generic session engine, exercise-type registry, attempt creation, hint events, and timer policy.
- Add choice and numeric-keypad input adapters; use a fake structured voice adapter until Phase 4.
- Build the reading adapter for letters and language-defined multi-letter graphemes, upper/lower/mixed case, licensed fonts, distractors, and audio/visual prompts.
- Build the math adapter with exact integer/decimal-string grading and locale-aware keypad formatting.
- Implement independent difficulty profiles and optional, adjustable timers.
- Implement Three.js hint rendering synchronized to the Web Audio clock, with captions, static fallback, and reduced motion.
- Record attempts with app/grader/schema versions and offline-provisional provenance.

### Deliverables

- One complete pilot reading pack and one mental-arithmetic pack.
- Generic player and two exercise-type adapters.
- Three.js hint player and asset manifest.
- CLJC grader/session tests plus browser interaction tests.

### Exit criteria

- Reading covers single letters and at least one language-approved digraph and trigraph where applicable, in both cases and at least two legible fonts.
- Case/font tasks are not graded from voice alone.
- Math works entirely by keypad with exact answers and no floating-point rounding defects.
- Every timer can be disabled where required; hint audio/animation remains synchronized after pause and seek.
- All flows meet keyboard, screen-reader, contrast, captions, reduced-motion, and 44-pixel touch-target checks.
- A third fake subject can run through the same player without core schema changes.

### French foundations vertical slice — playable draft

**Implementation status:** the four-lesson/68-exercise versioned pack, deterministic choice grading, immediate correct-answer advancement, session progression, mobile player, 129-file prosody-aware local MediaPipe/Kokoro audio generator/player, 37 original Three.js word scenes with 42 captioned hints and static fallbacks, local browser TTS fallback, and provisional browser voice-answer adapter are implemented. The 26-letter alphabet lesson adds an explicit start gesture, four choices, a 60-second countdown, retry penalties, and one-time completion/time bonuses. All four lessons are directly selectable with independent configurable timer/scoring rules. DataScript Datalog diagnostics are synchronized with browser-local SQLite WASM runs, attempts, and settings, including reload recovery, interrupted-run reconciliation, and a disclosed memory fallback. French listening review, runtime on-device TTS playback, production on-device recognition, generic upload caching, and authorized/ranked delivery remain open. Offline neural generation is not represented as a completed runtime TTS or Phase 4 recognition integration.

#### Learning sequence

- Use `fr-FR` as the first pilot locale. Each lesson (lecture) maps visible letters or graphemes to their French sounds; distinguish letter names from letter sounds explicitly.
- Start with single letters, then introduce French-reviewer-approved digraphs and trigraphs such as `oi`, `au`, and `eau`. Show upper- and lowercase forms, but never grade case or font recognition from voice alone.
- Add intermediate lessons with short, familiar words rather than long reading passages. Draft examples include `moi`, `toi`, `roi`, `beau`, `jour`, and `pain`; every target grapheme must have been taught before the word appears, and the final word list requires French-reviewer approval.
- Teach the 26 French letter names separately from letter sounds. The alphabet lesson speaks each name at 1x, hides the written target, and asks for the letter among four unique choices without a word-animation hint.
- Ask the learner to identify the sound for a shown grapheme, select the grapheme for a heard sound, and find the taught sound inside a short word. Keep textual and choice-based paths equivalent to audio paths.

#### Authored, browser, and on-device answer audio

- Keep the expected answer as versioned text, grapheme, and phoneme data graded deterministically in CLJC. Audio renders prompts and reference answers; it never decides correctness or awards credits.
- Play authored prompt/reference assets first. The reproducible French generator runs MediaPipe TextToSpeech locally with Kokoro-82M `ff_siwis`, then creates versioned 24 kHz MP3 assets with locale, source-text and prosody digests, file checksum, byte length, duration, engine, voice, rate, emphasis, model revision/SHA-256, encoder, license, and draft review status. Word and alphabet prompts use rate 1, with draft gain envelopes applied only to prompts. Every reference also uses rate 1, with emphasis remaining prompt-only. Prompt and reference IDs include rate, and prompt IDs also include emphasis, so different prosody cannot collide. The pinned model is downloaded and verified locally rather than committed to Git.
- Start the alphabet's 60-second deadline only on **Commencer**. Award +10 per correct attempt, −3 per mistake, +50 once on completion, and +1 per remaining second rounded up. Preserve penalties across **Réessayer**, advance correct answers immediately, and award no completion/time bonus on expiry.
- Use the browser/OS `SpeechSynthesis` voice for `fr-FR` only when authored playback is missing or fails and a suitable local voice is available. Handle asynchronous voice loading, a user gesture before playback, rate controls, replay, rejected promises, and unsupported voices.
- When pregenerated Kokoro audio and browser voices are insufficient or rejected by the French reviewer, evaluate runtime on-device French TTS playback through the approved LiteRT/MediaPipe pipeline. Offline Kokoro generation is implemented; runtime model loading and playback remain separate work. Do not silently fall back to a cloud service.
- Provide visible text, replay controls, and a choice-based fallback when audio is unavailable. Do not autoplay before explicit learner opt-in or require sound to understand feedback.

#### Provisional vocal answers

- Offer microphone input only for letter-to-sound choices with complete authored aliases; keep visible choices equivalent and available after denial, failure, or uncertainty.
- Disclose that browser SpeechRecognition may use an on-device or remote provider. The static draft stores no microphone audio or transcript and must not claim on-device processing.
- Normalize case, punctuation, and whitespace without removing accents. Accept only one unambiguous choice across all alternatives, retain the authoritative choice ID, and record `:input/method :voice` in the provisional session.
- Replace or gate this adapter with the evaluated Phase 4 on-device recognizer, structured confidence/provenance, privacy consent, and locale/accent/device uncertainty tests before production vocal grading.

#### Local rules and diagnostics

- Keep pack scoring metadata as the default, but let learners select any lesson and independently enable scoring and/or a timer. Validate integer bounds in shared CLJC and preserve the alphabet's existing 60-second/+10/−3/+50/+1 defaults.
- Record every attempt and retry with exercise version, choice, correctness, input method, response mode, points, and timestamp. Record run score, correct/total answers, bonuses, remaining time, and completed/expired/interrupted outcomes; correct-answer advancement must not erase history.
- Use DataScript Datalog for runtime overall, per-lesson, evolution, run, and answer-history queries. Synchronize identical entities to official SQLite WASM `JsStorageDb` tables with stable IDs and transactional, idempotent writes; restore SQLite into DataScript at startup.
- Mark runs interrupted on restart, lesson changes, and reload recovery rather than dropping them. If SQLite WASM is unavailable or a write fails, keep DataScript usable in memory and disclose that new results will not survive reload.
- Load SQLite through pinned native browser assets rather than Closure-transpiled `import.meta`, and apply DataScript externs per build so advanced compilation preserves datoms and query values.

#### Mobile-first deliverables and exit criteria

- Deliver a versioned French pack with letter-sound foundations, intermediate short-word lessons, and the timed 26-letter alphabet challenge, plus pregenerated Kokoro audio, browser fallback, and optional runtime small-model TTS adapters with explicit capability/provenance reporting.
- At 320 pixels and above, keep one-handed single-column flows, at least 44 by 44 pixel audio/answer targets, safe-area support, readable graphemes, and no horizontal root overflow. Wide diagnostic tables scroll inside their own containers. Support touch, keyboard, screen readers, reduced motion, and light/dark themes, including readable selected/hover states.
- A French reviewer approves every mapping, word, and generated reference answer before publication. Audio is used only for playback; deterministic `choice-ids` determine correctness, and every lesson remains usable when audio is denied, unavailable, offline, or muted.

## 7. Phase 4 — Audio, Gemma, MediaPipe, and LiteRT

### Work

- Implement permission-aware PCM capture, recording indicator, preprocessing, and explicit audio retention consent.
- Add a model registry/download/cache adapter with checksum, version, size, license, locale, and hardware metadata.
- Integrate the selected on-device ASR artifact through LiteRT/LiteRT-LM or a verified MediaPipe-supported pipeline.
- Convert recognition alternatives into constrained reading/phoneme or locale-specific numeric candidates; keep final deterministic grading in CLJC.
- Integrate MediaPipe Audio Classifier only for a demonstrated valid audio-classification use case.
- Add optional Gemma feedback behind a modality capability check and constrained output schema; never delegate correctness or credits to generated text.
- Implement uncertain/unsupported outcomes, choice/keypad fallback, model deletion, and no-model offline behavior.
- Evaluate accuracy and uncertainty by locale, accent, age band where appropriate, device, noise condition, and model version.

### Deliverables

- Audio/ML adapter and model registry.
- Versioned golden audio sets and evaluation reports.
- Structured recognition/grade provenance in attempts.
- Privacy-preserving fallback and support diagnostics.

### Exit criteria

- Voice input meets the Phase 0 locale/device thresholds or remains clearly marked unsupported with a usable fallback.
- Low-confidence and out-of-domain samples do not produce confident incorrect grades.
- Gemma is never described as audio-capable unless the selected artifact passes an audio test.
- No raw audio leaves the device without explicit consent; logs contain no raw audio or answer keys.
- Model failure, denial of microphone permission, and offline mode all preserve the non-voice learning path.

## 8. Phase 5 — Mobile Three.js game and credits

### Work

- Implement an original falling-block game with neutral branding, pure CLJC rules, seeded randomness, scoring, and command-log replay.
- Build a new Three.js renderer and touch gestures/on-screen controls; share commands with keyboard input.
- Use shortlisted open-source code only if Phase 0 approved the exact code and assets; otherwise retain reference links and attribution decisions only.
- Add server-started game sessions, expiry, duration/score/command validation, replay detection, and versioned reward rules.
- Implement the append-only credit ledger, transactional wallet projection, idempotency keys, caps, and explicit reversals.
- Mark offline game rewards pending and exclude them from spendable balance and rankings until verified.
- Keep game scores, learning mastery, timers, and analytics separate.

### Deliverables

- Playable smartphone game and deterministic rules tests.
- Game-session/reward service and wallet UI.
- License/NOTICE/attribution bundle for any reused material.
- Reward abuse test suite and economy rule document.

### Exit criteria

- Touch-only play works at small mobile viewports and meets the Phase 0 frame-rate budget on the reference low-tier device.
- Replaying, accelerating, backgrounding, or forging a session cannot mint credits.
- Retries and concurrent completion produce exactly one reward; reversals preserve history and never create a negative wallet.
- Learning attempts never change game rank and game sessions never change mastery.

## 9. Phase 6 — Synchronization, storage, and rankings

### Work

- Implement the versioned outbox, server receipts, retry/backoff, per-command results, settings revisions, and deletion tombstones.
- Add account linking without losing guest attempts; authorize every pack, attempt, session, and export operation.
- Back up server state and define restore, retention, export, and deletion procedures for relational data and media.
- Build rebuildable mastery and verified-game-score leaderboards with pack/locale/period scopes.
- Make public ranking opt-in with pseudonyms, eligibility minimums, abuse review, and removal controls.
- Exclude wallet balance, pending attempts, and unverified game sessions from rankings.
- Complete moderation and reporting workflows for shared user content.

### Deliverables

- Offline/online synchronization service and conflict UI.
- Backup/restore/export/deletion runbooks.
- Private and opt-in public leaderboard projections.
- End-to-end account-linking and multi-device tests.

### Exit criteria

- Repeated sync retries create no duplicate attempts, rewards, or ledger entries.
- Offline conflicts preserve immutable history and present settings conflicts without silent data loss.
- Rankings can be rebuilt from source records and contain only verified, eligible, opted-in entries.
- Account deletion removes public ranks, media, derived data, and backups according to the documented schedule.

## 10. Phase 7 — Hardening and pilot

### Work

- Complete independent accessibility, security, privacy, and license reviews.
- Run device/browser, low-memory, poor-network, interruption, battery, and offline soak tests.
- Add privacy-preserving error reporting and versioned product/ML/reward metrics with opt-out where required.
- Prepare author moderation, model rollback, content rollback, reward reversal, and incident-response runbooks.
- Pilot with reviewers and learners; measure completion, uncertainty, fallback use, accessibility barriers, and game/reward abuse.
- Update documentation with actual model/device support and any accepted limitations.

### Exit criteria

- No open critical/high security or privacy findings; lower-risk findings have owners and deadlines.
- Accessibility audit meets the agreed WCAG 2.2 AA scope or blocks release for affected flows.
- Performance and ML thresholds pass on every supported reference device or that device/model combination is explicitly unsupported.
- Backup restore, content/model rollback, reward reversal, export, and deletion are rehearsed successfully.
- Pilot content and audio have documented reviewer approval, consent, and licenses.

## 11. Requirements traceability

| Requested subquestion | Design/schema location | Implementation and verification |
| --- | --- | --- |
| Gemma and audio recognition | Design §6; schema §5 | Phases 0 and 4; exact-artifact modality tests, golden audio, confidence/fallback tests |
| Split learning and gaming | Design §2 and §8 | Phases 1, 3, and 5; separate navigation/state/metrics tests |
| Credits for playing games | Design §8; schema §6–§7 | Phase 5; idempotency, caps, replay, concurrency, reversal tests |
| Storage | Design §9; schema §7–§8 | Phases 1, 2, and 6; offline, retry, backup/restore, deletion tests |
| Rankings | Design §10; schema §6–§7 | Phase 6; eligibility, opt-in, rebuild, abuse, and privacy tests |
| Teach reading and mental math | Design §5; schema §3 | Phase 3; complete pilot packs and exact grader tests |
| French letter-sound lessons and audio answers | Phase 3 French foundations specification | Four-lesson/68-exercise playable draft; deterministic grading and immediate correct advancement, 129 prosody-aware local MediaPipe/Kokoro assets with pinned provenance, local-voice fallback, short words, and a timed 26-letter alphabet lesson; listening review, runtime on-device TTS, generic caching, and authorized delivery remain |
| Vocal input | Design §5–§6; schema §5 | Provisional browser adapter with exact/ambiguous alias, metadata, denial, and fallback tests; production on-device recognition and privacy/accent evaluation remain Phase 4 gates |
| Math number pad | Design §5.2; schema §3.2 | Phase 3; touch/keyboard/accessibility and exact arithmetic tests |
| Multiple languages | Design §4; schema §1–§4 | Phases 0, 2, 3, and 4; locale fallback, Unicode, reviewer, and accent evaluations |
| Letters and diphthongs | Design §5.1; schema §3.1 | Phase 3; language-approved grapheme clusters and constrained matching tests |
| Upper/lower case and different fonts | Design §4–§5; schema §2–§3 | Phase 3; visual input tests, glyph coverage, and license checks |
| Difficulty levels | Design §5.1; schema §2 | Phase 3; independent dimension and progression tests |
| Optional timers | Design §4; schema §2 and §5 | Fixed 60-second alphabet countdown implemented with explicit start, expiry, retry, and bonus tests; start/pause/extend/disable policies for other lessons and accessibility evaluation remain |
| Three.js hints linked to sound | Design §4; schema §2–§3 | Playable French draft: 37 original scenes referenced by the 42 word-based exercises, authored-audio clock normalization, captions, checksums, SVG/reduced-motion/WebGL fallbacks, and cleanup tests; alphabet exercises intentionally have no pictured hint; device battery and French metaphor review remain |
| Topic-independent design | Design §3; schema §1–§2 | Phases 1 and 3; fake third-subject adapter without core changes |
| CLJC and REPL inside app | Design §2 and §11 | Phase 1; dual-platform tests, nREPL/browser REPL, production evaluator exclusion |
| Upload lessons, questions, choices, answers, audio | Design §7; schema §4 | Phase 2; validation, consent, licensing, preview, moderation, and authorization tests |
| Open-source game review | Design §12 | Phase 0; exact-commit code/dependency/asset/trademark review |
| Smartphone Tetris-style start with Three.js | Design §8 and §12 | Phase 5; original touch-first game, deterministic replay, device performance tests |
| LiteRT and MediaPipe for applicable ML | Design §6 | Phases 0 and 4; task/model matrix, on-device benchmarks, fallback and provenance tests |

## 12. Test strategy

| Suite | Scope |
| --- | --- |
| CLJC unit/property tests | Schemas, Unicode/locale handling, grading, session/timer transitions, ledger invariants, sync idempotency, seeded game rules. |
| Contract tests | EDN/JSON round trips, old-version fixtures, exercise-type registry, local/remote storage ports, API authorization. |
| Browser integration | Re-frame flows, IndexedDB, microphone permission, keypad/touch input, Three.js hint clock, offline transitions. |
| Audio evaluation | Consented golden clips, alternatives/confidence, accents/noise/age bands where relevant, regression by model version. |
| Game replay/adversarial | Deterministic command logs, impossible transitions, altered duration/score, replayed completion, concurrent reward requests. |
| Upload/security | Malicious files, XSS, path traversal, broken answer/asset references, draft/answer-key access, REPL capability escape. |
| Accessibility | Screen readers, keyboard/switch input, focus, contrast, captions, reduced motion, timing, touch-target size. |
| Device/reliability | Low memory, poor networks, interruptions, backgrounding, battery, offline soak, backup/restore. |
| Privacy | Network inspection for unconsented audio, log redaction, retention, export/deletion, ranking opt-out. |

## 13. Definition of done

A feature is done only when:

- Its schema and exercise/reward/model versions are updated where needed.
- Shared logic has CLJ and CLJS tests; adapters have contract/integration tests.
- Offline, fallback, permission-denied, and error behavior are demonstrated.
- Accessibility, privacy, security, and asset-license checks are complete for the changed surface.
- Telemetry excludes raw audio, secrets, answer keys, and unnecessary learner data.
- Author/learner documentation and support/rollback steps are updated.
- CI passes and the relevant phase exit criteria are recorded in the pull request.
