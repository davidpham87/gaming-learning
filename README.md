# Gaming Learning

Mobile-first, multi-language reading and mental-arithmetic learning with optional vocal input, user-authored lessons, on-device ML, and separate Three.js games that award credits.

## Webapp and documentation

- [Playable webapp](https://davidpham87.github.io/gaming-learning/)
- [Documentation home](https://davidpham87.github.io/gaming-learning/docs/)
- [French lesson guide](https://davidpham87.github.io/gaming-learning/docs/french-lessons/)
- [CLJC and CLJS CLI guide](https://davidpham87.github.io/gaming-learning/docs/cli/)

The Pages root is the Reagent webapp using the pinned GitHub `cljs-components` dependency. Its skin is configured in `src/app/config.cljs`, and the header provides runtime color-theme switching. Documentation pages use vendored LaTeX.css 1.14.0 and are built with Jekyll. See the [component styling guide](docs/styling.md).

## Current implementation

The foundation includes shared Malli schemas, semantic content-pack validation, allowlisted learner views, matching JVM/Node CLIs, portable property-based tests, and a component-based webapp with switchable styling. The playable French draft has four directly selectable lessons and 68 exercises: a 36-phoneme foundation, six intermediate short-word exercises, and a 26-letter spoken-alphabet lesson with four choices, retries, and default 60-second/+10/−3/+50/+1 rules. Every lesson has independent timer and scoring controls. It includes 129 bundled neural Kokoro MP3 assets generated locally with MediaPipe using prosody-aware IDs, plus 37 original Three.js word scenes referenced by the 42 word-based exercises with captions and static fallbacks. Correct answers advance immediately. DataScript Datalog queries power per-lesson progress, score evolution, and answer/mistake/retry history, synchronized with browser-local SQLite WASM storage and a disclosed in-memory fallback. The first lesson retains opt-in minimal immersive playback and delayed feedback for incorrect answers; the alphabet starts its timer only after **Commencer**. Local browser TTS is only an audio fallback, and letter-to-sound exercises accept provisional vocal answers through the browser's speech-recognition provider with exact alias matching and visible choices always available. See the [French lesson guide](docs/french-lessons.md) for regeneration, scoring, draft, and privacy boundaries. The target architecture remains in these documents:

- [Learning and game platform design](docs/learning-platform-design.md)
- [Learning platform schema](docs/learning-platform-schema.md)
- [Implementation plan and requirements traceability](docs/learning-platform-plan.md)

## Development

```bash
npm install
npm test
npm run build
clojure -M:nrepl
```

Run the CLIs against the example pack:

```bash
clojure -M:cli validate test/fixtures/pack.edn
clojure -M:cli validate docs/packs/french-foundations.edn
clojure -M:cli view test/fixtures/pack.edn
node target/node/cli.js validate test/fixtures/pack.edn
node target/node/cli.js view test/fixtures/pack.edn
```

The Node CLI requires `npm run build` first. Webapp builds also copy the pinned SQLite WASM module, binary, and license into generated `docs/assets/js/sqlite/`; do not hand-edit those generated assets. See the [CLI guide](docs/cli.md) for individual JVM/CLJS test commands, exit codes, and redaction behavior.
