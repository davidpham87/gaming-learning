# Gaming Learning

Mobile-first, multi-language reading and mental-arithmetic learning with optional vocal input, user-authored lessons, on-device ML, and separate Three.js games that award credits.

## Webapp and documentation

- [Playable webapp](https://davidpham87.github.io/gaming-learning/)
- [Documentation home](https://davidpham87.github.io/gaming-learning/docs/)
- [French lesson guide](https://davidpham87.github.io/gaming-learning/docs/french-lessons/)
- [CLJC and CLJS CLI guide](https://davidpham87.github.io/gaming-learning/docs/cli/)

The Pages root is the Reagent webapp using the pinned GitHub `cljs-components` dependency. Its skin is configured in `src/app/config.cljs`, and the header provides runtime color-theme switching. Documentation pages use vendored LaTeX.css 1.14.0 and are built with Jekyll. See the [component styling guide](docs/styling.md).

## Current implementation

The foundation includes shared Malli schemas, semantic content-pack validation, allowlisted learner views, matching JVM/Node CLIs, portable property-based tests, and a component-based webapp with switchable styling. A playable French draft now provides a 36-phoneme foundation, intermediate short-word lessons, deterministic choice grading, 73 bundled neural Kokoro MP3 assets generated locally with MediaPipe, and 37 original Three.js word scenes referenced by all 42 exercises with captions and static fallbacks. Local browser TTS is only an audio fallback. Letter-to-sound exercises also accept provisional vocal answers through the browser's speech-recognition provider, with exact alias matching and visible choices always available. The first lesson includes an opt-in minimal immersive fullscreen mode with automatic prompt/reference audio and advancement, plus switchable letter-to-sound and sound-to-grapheme exercises; later lessons remain manual. See the [French lesson guide](docs/french-lessons.md) for regeneration, draft, and privacy boundaries. The target architecture remains in these documents:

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

The Node CLI requires `npm run build` first. See the [CLI guide](docs/cli.md) for individual JVM/CLJS test commands, exit codes, and redaction behavior.
