---
layout: doc
title: "ADR 0001: Local storage and core architecture"
description: Reconciles SQLite WASM persistence, OPFS/IndexedDB, and app.core.
permalink: /docs/adr/0001-local-storage-and-core-architecture/
---

# ADR 0001: Local storage and core architecture

- **Status:** Accepted (2026-12-25)
- **Context:** `learning-platform-design.md` and `learning-platform-schema.md`
  specified IndexedDB + Cache Storage and re-frame state. The French vertical
  slice shipped with DataScript + SQLite WASM `JsStorageDb("local")` and
  module-level atoms in `src/app/core.cljs`.

## 1. Local storage decision

`JsStorageDb("local")` stores the full SQLite database in `window.localStorage`:

- **Pros:** works on static GitHub Pages without COOP/COEP headers; zero
  backend required.
- **Cons:** synchronous main-thread serialization, ~5 MB origin quota, and **no
  cross-tab write locking** (two tabs can overwrite each other's DB blob).

**Decision:**

1. Keep `JsStorageDb("local")` strictly as the zero-COOP/COEP fallback for small
   practice history (`gl_runs`, `gl_attempts`, `gl_settings`), never for content
   packs or media blobs.
2. Add SQLite `PRAGMA user_version` schema migrations, foreign keys, indexes on
   `gl_attempts(run_id, lesson_id)` and `gl_runs(lesson_id, started_at_ms)`,
   bounded startup loading, and explicit user **export JSON** and **clear local
   data** controls.
3. Use `BroadcastChannel` / `storage` event awareness or IndexedDB/OPFS VFS
   before storing offline packs or multi-tab sync outbox state. Media blobs and
   downloaded packs belong in Cache Storage / IndexedDB, not `localStorage`.
4. Track migrating `diagnostics` entities to versioned `schema/attempt` records
   before Phase 6 server synchronization.

## 2. Webapp state decomposition

**Decision:** Decompose the 1,500-line `src/app/core.cljs` monolith into focused
modules respecting the 500-line file / 20-line function readability limits:

- `app.state` — centralized app state, derived selectors, and persistence hooks
  (plus re-frame theme wiring).
- `app.playback` — audio, TTS fallback, voice input, countdown, and auto-advance
  lifecycle controllers.
- `app.views.lesson` — lesson picker, start screen, standard/minimal exercise
  views, and completion breakdown.
- `app.views.diagnostics` — rules editor, DataScript progress summary, history
  tables, and export/clear controls.
- `app.views.math` — mental-arithmetic keypad adapter (Phase 3 proof of topic
  independence).
- `app.core` — thin composition root mounting views and initializing services.

## 3. Consequences

- Docs and code agree on exact persistence limits and upgrade paths.
- Adding a new subject requires a validator + renderer adapter rather than
  editing a monolithic `core.cljs`.
