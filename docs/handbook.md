---
layout: doc
title: Documentation overview
description: Design, schema, implementation plan, and CLI guides for Gaming Learning.
permalink: /docs/
---

# Gaming Learning documentation

The root page is the ClojureScript webapp with a playable French reading draft. These documents use LaTeX.css and describe the implementation behind it.

## Guides

- [Platform design](design/): topic-independent learning, audio/ML, games, credits, storage, and rankings.
- [Schema](schema/): versioned authoring, learner-view, attempt, ledger, and synchronization contracts.
- [Implementation plan](implementation-plan/): eight phases with exit criteria and requirements traceability.
- [CLJC and CLJS CLI](cli/): shared validation/redaction commands and property-based test workflows on JVM and Node.
- [Component styling](styling/): switchable cljs-components skins, color themes, and stylesheet boundaries.
- [French lessons](french-lessons/): playable letter-sound curriculum, bundled audio, Three.js word animations, grading, and draft boundaries.

## Current implementation

The foundation provides Malli schemas, semantic content-pack validation, allowlisted learner views, and matching JVM/Node CLIs. The same portable property-based suite runs with `clojure.test.check` on JVM Clojure and Node ClojureScript. The webapp uses the pinned GitHub `cljs-components` dependency with switchable skins and runtime color themes, plus a playable French letter-sound draft with local MediaPipe/Kokoro authored audio, 37 original Three.js word scenes with captions and static fallbacks, local browser TTS fallback, provisional vocal answers, and text-based fallbacks.

## Pages build

```bash
npm run build:pages
jekyll build --source docs --destination /tmp/gaming-learning-site
```

The production command cleans stale development bundles, copies the pinned component styles, and compiles the webapp with advanced optimizations. GitHub Actions builds the site on pull requests and deploys it only from `main`.
