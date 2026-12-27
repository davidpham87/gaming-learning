# Alphabet Jigsaw Puzzle — Resumable Progress Ledger

- **Branch**: `feat/alphabet-puzzle` (branched from `main` @ `786d926`)
- **Repository**: `https://github.com/davidpham87/gaming-learning`
- **Last Updated**: `2026-12-27T08:52Z`
- **Purpose**: Self-contained resumable handoff ledger so any fresh clone of
  `feat/alphabet-puzzle` can resume or verify every milestone and worker stream
  with **zero** dependency on local `/tmp` or `.agents/` metadata.

---

## 1. Project Overview & Verbatim User Directives

Build an authentic 5x5 French alphabet cardboard jigsaw puzzle (25 interlocking
physical pieces covering all 26 letters A–Z, with `V` & `W` sharing piece
`(4,1)`) for `gaming-learning`, extracted via a genuine divide-and-conquer
algorithm and rendered faithfully in both **SVG** and **WebGL (Three.js 3D)**.

### Verbatim User Directives

1. **Initial Request (`2026-12-26T15:20:31Z`)**:
   > `https://drive.google.com/file/d/1us4ckQvrg9LZQJ2kFH0po7zK2JMveogh/view?usp=drivesdk`
   >
   > This is a puzzle of alphabet. Split the letters and render them in WebGL
   > and SVG as faithful as the picture and make a puzzle game for the app.
   >
   > make a divide an conquer algorithm to ensure the split of all letter

2. **Visual Review & Game Design Feedback (`2026-12-27T08:44:58Z`)**:
   - **Fix G & H cuts (M1 Iteration 3 high priority)**: User noted *"Seems
     okay, but G and H cuts seems off."* Specifically fix `H(0,1)` (top of G,
     right-lobe chord), `V(1,1)` (vertical seam between G and H deviating from
     the specular bevel on the lower tab lobe across the helicopter rotor), and
     verify all 7 seams around G `(1,1)` & H `(1,2)` (`H(0,1)`, `H(0,2)`,
     `V(1,0)`, `V(1,1)`, `V(1,2)`, `H(1,1)`, `H(1,2)`) plus `V(2,1)` (Lion).
   - **Keep V & W shared**: Keep `V` and `W` sharing physical piece `(4,1)`
     (25 physical pieces, 26 logical letters with a V/W sub-split on `:p-4-1`).
   - **Inpaint torn Q/R cardboard region (exported WebP only)**: Keep seam
     extraction tracing strictly on the original raw photo (`IMG_2934.HEIC`) so
     die-cut geometry stays 100% authentic, and apply clean texture restoration
     / inpainting of the torn cardboard around Q/R `(3,1)`/`(3,2)` on the
     exported `docs/assets/puzzles/alphabet-board.webp` only (with before/after
     zoomed proof crop).
   - **Make 3 progressive difficulty levels** (*"Make the three levels"*):
     Expand the puzzle game from 2 levels to 3 progressive levels
     (`:discovery`, `:intermediate`, `:challenge`) while preserving backward
     compatibility with existing `e2e/` `:discovery` and `:challenge` contracts
     and extending E2E in M6 to cover all 3 levels.

3. **Asynchronous Parallel Execution (`2026-12-27T08:47:31Z`)**:
   > *"Work asynchronously on the other milestones (svg and threeJS rendering
   > of pieces that are already finished)"*
   - Run M2 (`.cljc` engine), M3 (SVG renderer), and M4 (Three.js WebGL 3D
     renderer) asynchronously in parallel with M1 Iteration 3 against the
     frozen manifest schema and baseline artifacts on disk; M3/M4/M5
     automatically consume the updated `alphabet-puzzle.edn` and
     `alphabet-board.webp` once M1 Iteration 3 completes.

4. **Tracked Resumable Progress Commits & Pushes (`2026-12-27T08:49:32Z`)**:
   > *"Also ensure to commit and push progress of each workers in a file so
   > that it can be picked up later by another system."*
   - Explicitly authorizes `git commit` and `git push` to `origin` on
     `feat/alphabet-puzzle`, serialized cleanly so parallel workers never
     collide or stage half-written files.

---

## 2. Source Asset & Reproducibility

- **Google Drive Source Photo**:
  - File ID: `1us4ckQvrg9LZQJ2kFH0po7zK2JMveogh`
  - URL: `https://drive.google.com/file/d/1us4ckQvrg9LZQJ2kFH0po7zK2JMveogh/view?usp=drivesdk`
  - Filename & Specs: `IMG_2934.HEIC`, `3984x3967`, Apple Display P3 ICC
    profile, 5x5 French interlocking cardboard jigsaw puzzle (25 pieces, 26
    letters A–Z, V & W shared on `(4,1)`).
  - Source trim crop before 2048x2048 resize: `[4, 0, 3972, 3964]`.
- **Committed Generated Artifacts** (no Google Drive download required to build
  or run M2–M6):
  - `docs/assets/puzzles/alphabet-board.webp` — `2048x2048` sRGB WebP board
    (Display P3 ICC converted to sRGB; Q/R cardboard inpainting queued in M1
    Iteration 3).
  - `docs/assets/puzzles/alphabet-puzzle.edn` — Extracted EDN manifest (25
    pieces, 26 letters, 40 seams, recursive `:puzzle/split-tree`).
  - `scripts/extract_alphabet_puzzle.py` &
    `scripts/test_extract_alphabet_puzzle.py` — Offline recursive Grid-BSP
    divide-and-conquer seam extractor and test suite.
- **Maven Central HTTP 429 Mirror Note**:
  - If `clojure` / `shadow-cljs` hits HTTP `429 Too Many Requests` from
    `repo1.maven.org`, configure `~/.m2/settings.xml` with the Aliyun Central
    mirror:
    ```xml
    <settings xmlns="http://maven.apache.org/SETTINGS/1.2.0"
              xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
              xsi:schemaLocation="http://maven.apache.org/SETTINGS/1.2.0 https://maven.apache.org/xsd/settings-1.2.0.xsd">
      <mirrors>
        <mirror>
          <id>aliyunmaven</id>
          <mirrorOf>central</mirrorOf>
          <name>Aliyun Maven Central Mirror</name>
          <url>https://maven.aliyun.com/repository/central</url>
        </mirror>
      </mirrors>
    </settings>
    ```

---

## 3. Architecture & Frozen Interface Contracts

Unidirectional 4-layer functional architecture aligned with `gaming-learning`:

```text
  IMG_2934.HEIC (Display P3, 3984x3967)
         |
         v  [scripts/extract_alphabet_puzzle.py — Recursive Grid-BSP D&C]
  docs/assets/puzzles/alphabet-board.webp (sRGB, 2048x2048)
  docs/assets/puzzles/alphabet-puzzle.edn (25 pieces, 26 letters, 40 seams)
         |
         +-------------------------+-------------------------+
         v                         v                         v
  src/game/alphabet_split.cljc  src/game/alphabet_puzzle.cljc  (Pure .cljc)
  Recursive Grid-BSP engine     3-level puzzle state machine
         |                         |
         +------------+------------+
                      |
         +------------+------------+
         v                         v
  [SVG Renderer — M3]       [WebGL 3D Renderer — M4]
  alphabet_svg.cljc         alphabet_webgl_geom.cljc
  puzzle_svg.cljs           puzzle_render3d_mesh.cljs
                            puzzle_render3d.cljs (Three.js 0.180.0)
         |                         |
         +------------+------------+
                      v
         [src/app/views/puzzle.cljs — M5]
         French kid-first UI, WebGL/SVG/Split switcher,
         3 difficulty levels, D&C overlay, French audio + SFX
```

### 3.1 Extracted Manifest Contract (`docs/assets/puzzles/alphabet-puzzle.edn`)

Normalized board space `[0..2048] x [0..2048]` (Y-down, matching WebP):

- Top-level keys: `:puzzle/version` (`1`), `:puzzle/id`
  (`:french-alphabet-5x5`), `:puzzle/rows` (`5`), `:puzzle/cols` (`5`),
  `:puzzle/board`, `:puzzle/split-tree`, `:puzzle/edges` (40), `:puzzle/pieces`
  (25), `:puzzle/letters` (26).
- `:puzzle/board`: `:board/width` (`2048`), `:board/height` (`2048`),
  `:board/image-url` (`"./assets/puzzles/alphabet-board.webp"`),
  `:board/source-crop` (`[4 0 3972 3964]`), `:board/paper-hex` (`"#d6cdc1"`),
  `:board/cardboard-hex` (`"#8d7b60"`), `:board/table-hex` (`"#9e6f41"`),
  `:board/print-hex` (`"#225786"`).
- `:puzzle/split-tree`: recursive Grid-BSP nodes with `:node/id`,
  `:node/bounds` (`[r0 r1 c0 c1]`), `:node/axis` (`:horizontal` | `:vertical` |
  `:leaf`), `:node/cut-index`, `:node/depth`, `:node/seam-points`,
  `:node/children` (2 children or `nil` with `:node/piece-id` on `:leaf`).
- `:puzzle/edges` (40): `:edge/id` (`"h-r-c"` or `"v-r-c"`),
  `:edge/orientation` (`:horizontal` | `:vertical`), `:edge/row`, `:edge/col`,
  `:edge/tab-dir` (`:up` | `:down` | `:left` | `:right`), `:edge/points`.
- `:puzzle/pieces` (25): `:piece/id` (`:p-r-c`), `:piece/row`, `:piece/col`,
  `:piece/letters` (`[:A]` .. `[:Z]`; `[:V :W]` on `:p-4-1`), `:piece/label`
  (`"V / W"` on `:p-4-1`), `:piece/bbox` (`[x0 y0 x1 y1]`), `:piece/centroid`
  (`[cx cy]`), `:piece/area`, `:piece/contour` (closed CCW polygon),
  `:piece/edges` (`{:top :right :bottom :left}`), `:piece/sub-splits` (`nil`
  except `:p-4-1` V top / W bottom).
- `:puzzle/letters` (26): `:letter/id` (`:A`..`:Z`), `:letter/upper`,
  `:letter/lower` (`nil` on `:V` and `:W`), `:letter/cursive`,
  `:letter/cursive-hex`, `:letter/words`, `:letter/piece-id`,
  `:letter/sub-region`, `:letter/audio-id` (e.g. `"ex-fr-alphabet-01-a"`).

### 3.2 Shared `game-state` Open-Map Contract & 3 Difficulty Levels (M2)

Produced by `src/game/alphabet_puzzle.cljc`; consumed read-only by M3 & M4:

```clojure
{:puzzle/mode :discovery          ;; :discovery | :intermediate | :challenge
 :puzzle/renderer :webgl          ;; :webgl | :svg | :split
 :puzzle/seed 42
 :puzzle/show-hints? true         ;; true in :discovery; false in :intermediate & :challenge
 :puzzle/show-split-tree? false
 :puzzle/camera-preset :angled    ;; :angled | :top
 :puzzle/selected-id nil          ;; :p-r-c or nil
 :puzzle/dragging nil             ;; nil or {:piece/id :p-r-c :pointer [x y] :offset [dx dy]}
 :puzzle/hint-piece-id nil        ;; :p-r-c or nil
 :puzzle/pieces
 {:p-0-0 {:piece/id :p-0-0
          :piece/status :tray     ;; :tray | :dragging | :placed
          :piece/pos [x y]
          :piece/target-pos [cx cy]
          :piece/rotation 0       ;; 0|1|2|3 quarter-turns CW (always 0 in :discovery & :intermediate)
          :piece/tray-index 0
          :piece/letters [:A]}}}
```

- **3 Progressive Difficulty Levels**:
  1. `:discovery` (*Découverte*, 3–5 ans): `0°` upright pieces, ghost image /
     outline guide ON by default, generous magnetic snap radius.
  2. `:intermediate` (*Intermédiaire*, 5–6 ans): `0°` upright pieces, blank
     wood board (ghost guide OFF by default, toggleable), moderate snap radius.
  3. `:challenge` (*Défi*, 6–8 ans): `90°` quarter-turn rotations (`mod 4`),
     blank wood board (ghost guide OFF by default), tight snap radius.
- **M2 Public Functions**:
  - `game.alphabet-split`: `divide-and-conquer-split`, `validate-partition`,
    `split-tree->cut-lines`, `polygon-area`, `signed-area`, `ensure-ccw`.
  - `game.alphabet-puzzle`: `init-game`, `pick-piece`, `move-piece`,
    `drop-piece`, `place-selected-at-slot`, `select-piece`, `rotate-piece`,
    `set-mode`, `set-renderer`, `toggle-hints`, `toggle-split-tree`,
    `apply-hint`, `reset-game`, `progress-summary`.

### 3.3 Renderer Contracts (M3 SVG & M4 WebGL)

- **SVG (`src/game/alphabet_svg.cljc`, `src/app/puzzle_svg.cljs`)**:
  - `game.alphabet-svg/render-board-svg` returns pure Hiccup `[:svg ...]`.
  - `[puzzle-svg/svg-board {:manifest m :state s :on-pick fn :on-move fn :on-drop fn :on-slot-click fn}]`
    renders exact `<clipPath>` photo pieces, dark die-cut rims, specular bevel
    strokes, `#9e6f41` wood table, ghost hints, and D&C split-tree overlay.
- **WebGL (`src/game/alphabet_webgl_geom.cljc`, `src/app/puzzle_render3d_mesh.cljs`, `src/app/puzzle_render3d.cljs`)**:
  - `(mount! host-el {:manifest m :state s :on-pick fn :on-move fn :on-drop fn :on-slot-click fn :on-context-lost fn})`
    returns `{:sync! fn :set-camera-preset! fn :dispose! fn}`.
  - Uses Three.js `0.180.0` `ExtrudeGeometry` beveled 3D cardboard pieces
    (glossy laminated sRGB top + `#8d7b60` matte cardboard sides + `#9e6f41`
    wood table + `PCFSoftShadowMap`), `preserveDrawingBuffer: true`, camera
    presets `:angled` / `:top`, `webglcontextlost` fallback, and `.dispose()`.

### 3.4 UI & DOM `data-*` Selector Contract (M5 <-> E2E)

- Home entry: `[data-open-puzzle="true"]`
- Root view: `[data-puzzle-view="true"]`
- Renderer toggles: `[data-puzzle-renderer="webgl"]`,
  `[data-puzzle-renderer="svg"]`, `[data-puzzle-renderer="split"]`
- Difficulty toggles: `[data-puzzle-mode="discovery"]`,
  `[data-puzzle-mode="intermediate"]`, `[data-puzzle-mode="challenge"]`
- Actions: `[data-puzzle-action="shuffle"]`, `"hint"`, `"toggle-hints"`,
  `"toggle-split-tree"`, `"toggle-camera"`, `"rotate"`, `"back"`
- Progress: `[data-puzzle-progress]` with `data-placed-pieces="N"`,
  `data-total-pieces="25"`, `data-placed-letters="M"`,
  `data-total-letters="26"`, `data-status="playing|won"`
- SVG: `svg[data-puzzle-svg="true"]`,
  `g[data-piece-id="p-r-c"][data-letters="..."][data-state="tray|dragging|placed"]`,
  `g[data-slot-id="p-r-c"][data-slot-filled="true|false"]`,
  `g[data-split-tree-overlay="true"]`
- WebGL: `canvas[data-puzzle-webgl="true"][data-webgl-ready="true|false"][data-camera-preset="angled|top"]`
- Accessible controls: `[data-tray-piece="p-r-c"]`, `[data-board-slot="p-r-c"]`
- Victory: `[data-puzzle-victory="true"]`

### 3.5 Engineering Constraints (All Milestones)

- AST Code Limits (`check_code_limits.py`): `<= 20` lines/function, `<= 500`
  lines/file, anti-golfing, `<= 80` chars/line soft limit.
- Rich Hickey Simplicity Score target: `>= 80/100`.
- Property-Based Testing (`clojure.test.check` + Malli / `hypothesis` in Python).
- Never modify `docs/clojure.md`; never commit `.agents/`, `node_modules/`,
  `.shadow-cljs/`, `target/`, `__pycache__/`, or temp files.

---

## 4. Milestone & Per-Worker Progress Ledger

### 4.1 Milestone Status Summary

| Milestone | Scope | Owner / Track | Status | Latest Gate / Tests |
|---|---|---|---|---|
| **Survey** | Photo 40-edge truth table, repo architecture, WebGL/CV tooling | `explorer_survey_{1,2,3}` | **DONE** | Specs frozen in contracts above |
| **E2E Track** | Opaque-box 4-tier Playwright + Pillow + Babashka EDN suite (F10) | `sub_orch_e2e` | **DONE** | **5/5 PASS** (65 tests collected, AST 0 err/0 warn, Simplicity 87 & 93, Auditor CLEAN) |
| **M1** | Env setup, P3->sRGB WebP, D&C seam extractor, Q/R inpaint (F1–F4) | `sub_orch_m1_iter3` | **IN_PROGRESS** (Baseline committed; Iter 3 active) | Iter 2: Auditor CLEAN, Rev1 APPROVE (89/100), 39/40 seams clean; Iter 3 fixing `V(2,1)`, G/H 7 seams (`H(0,1)`, `V(1,1)`), Q/R WebP inpainting |
| **M2** | Pure `.cljc` schemas, D&C engine & 3-level game state machine (F5–F6) | `sub_orch_m2` | **IN_PROGRESS** | Iter 1 Explorers running in parallel |
| **M3** | Faithful SVG renderer + PNG previews (F7) | `sub_orch_m3` | **IN_PROGRESS** | Iter 1 Explorers running in parallel |
| **M4** | Faithful Three.js WebGL 3D renderer + PNG previews (F8) | `sub_orch_m4` | **IN_PROGRESS** | Iter 1 Explorers running in parallel |
| **M5** | App integration, French UI, 3-level controls, audio, build (F9) | `sub_orch_m5` (TBD) | **PLANNED** | Waiting on M1–M4 completion |
| **M6** | E2E Tiers 1–4 pass + 3-level E2E coverage + Tier 5 hardening (F11) | `sub_orch_m6` (TBD) | **PLANNED** | Waiting on M5 + E2E |

### 4.2 Per-Worker Progress Entries

#### Survey Track (`explorer_survey_1`, `explorer_survey_2`, `explorer_survey_3`) — DONE
- **Completed**: Documented `IMG_2934.HEIC` (`3984x3967`, Display P3, crop
  `[4,0,3972,3964]`), mapped all 40 interlocking tab directions, sampled all 26
  cursive hexes & French words, mapped `gaming-learning` 4-layer conventions,
  and confirmed Three.js `0.180.0` + SwiftShader WebGL2 + Pillow 13 + Babashka.
- **Remaining**: None.

#### E2E Track (`sub_orch_e2e`) — DONE (Committed in Checkpoint #1)
- **Owned Files** (11 files, 3,075 lines total):
  - `e2e/serve_docs.py` (434L), `e2e/expected_data.py` (235L),
    `e2e/manifest_utils.py` (337L), `e2e/visual_utils.py` (167L),
    `e2e/helpers.py` (335L), `e2e/conftest.py` (127L), `e2e/run_e2e.py` (100L),
    `e2e/test_tier1_features.py` (478L, 27 tests),
    `e2e/test_tier2_boundaries.py` (428L, 22 tests),
    `e2e/test_tier3_combinations.py` (212L, 10 tests),
    `e2e/test_tier4_scenarios.py` (222L, 6 tests).
- **Completed**: Full 4-tier opaque-box E2E suite (65 tests total) with
  Jekyll-free static `docs/` server, Babashka EDN parser, Pillow 13 pixel &
  ICC verification, SwiftShader WebGL2 capture, and W3C audio/SFX spy.
- **Verification Results**:
  - `python3 e2e/serve_docs.py --self-test`: exit `0` (traversal/symlink/layout
    blocking + MIME + `Cache-Control: no-store` verified).
  - `python3 e2e/run_e2e.py --tier all --collect-only`: exit `0`, **65 tests**
    (`27 / 22 / 10 / 6`).
  - `check_code_limits.py --check e2e/`: exit `0` (**0 errors, 0 warnings**).
  - 5-Agent Verification Gate: **UNANIMOUS PASS** (Reviewer 1 APPROVE 87/100,
    Reviewer 2 APPROVE 93/100, Challenger 1 APPROVE, Challenger 2 APPROVE,
    Forensic Auditor CLEAN; 16/16 EDN mutations and 6/6 broken WebP boards
    verified to fail hard).
- **Remaining**: Add `:intermediate` level E2E assertions during M6.

#### Milestone M1 (`sub_orch_m1` -> `sub_orch_m1_resume` -> `sub_orch_m1_iter3`) — IN_PROGRESS
- **Owned Files**:
  - `scripts/extract_alphabet_puzzle.py`
  - `scripts/inpaint_board.py` (optional modular helper for Q/R inpainting)
  - `scripts/test_extract_alphabet_puzzle.py`
  - `docs/assets/puzzles/alphabet-board.webp`
  - `docs/assets/puzzles/alphabet-puzzle.edn`
  - Host env (not tracked in repo): `~/.m2/settings.xml`
- **Completed (Iterations 1–2 Baseline — Snapshot Included in Checkpoint #1)**:
  - Configured Maven Central Aliyun mirror, `npm install`, `cljs-components`
    styles, SQLite WASM copy, and verified baseline `npm test` (`110` CLJ +
    `176` CLJS assertions passing).
  - Built genuine recursive Grid-BSP D&C seam extractor in
    `scripts/extract_alphabet_puzzle.py` and generated valid `2048x2048` sRGB
    `alphabet-board.webp` and `alphabet-puzzle.edn` (25 pieces, 26 letters, 40
    seams, `:puzzle/split-tree`, V/W shared on `:p-4-1`).
  - Iteration 2 Gate Results: Forensic Auditor **CLEAN** (zero hardcoding,
    40/40 flip/rot equivariance, synthetic 2x2 PASS), Reviewer 1 **APPROVE**
    (89/100; 11/11 pytest, `check_code_limits.py` PASS), both Iter 1 blockers
    (`H(0,2)`, `H(1,0)`) fixed to ~1–2px (39/40 seams clean).
- **Remaining (Active in `sub_orch_m1_iter3` — Will Be Committed Next)**:
  - Fix `V(2,1)` (Lion) arc-length normalization regression (`d / arc_len`).
  - Fix G & H cuts (`H(0,1)` right-lobe chord, `V(1,1)` lower tab lobe bevel)
    and visually verify all 7 G/H seams (`H(0,1)`, `H(0,2)`, `V(1,0)`,
    `V(1,1)`, `V(1,2)`, `H(1,1)`, `H(1,2)`) plus `V(2,1)`.
  - Inpaint the torn cardboard around Q/R `(3,1)`/`(3,2)` on exported
    `docs/assets/puzzles/alphabet-board.webp` only (tracing remains strictly on
    raw `IMG_2934.HEIC`) and produce zoomed before/after proof crops.
  - Keep `scripts/extract_alphabet_puzzle.py` comfortably under 500 lines and
    pass full 5-agent M1 Iteration 3 Verification Gate.

#### Milestone M2 (`sub_orch_m2`) — IN_PROGRESS
- **Owned Files**:
  - `src/game/alphabet_schema.cljc`
  - `src/game/alphabet_split.cljc`
  - `src/game/alphabet_puzzle.cljc`
  - `test/game/alphabet_split_test.cljc`
  - `test/game/alphabet_puzzle_test.cljc`
- **Completed**: Initialized Iteration 1; 3 parallel Explorers inspecting
  manifest schema, `.cljc` conventions, and 3-level game rules.
- **Remaining**: Implement Malli schemas, pure recursive Grid-BSP D&C splitter,
  3-level (`:discovery`/`:intermediate`/`:challenge`) puzzle state machine,
  `clojure.test.check` PBT tests, and pass 5-agent Verification Gate.

#### Milestone M3 — SVG Renderer (`sub_orch_m3`) — IN_PROGRESS
- **Owned Files**:
  - `src/game/alphabet_svg.cljc`
  - `src/app/puzzle_svg.cljs`
  - `test/game/alphabet_svg_test.cljc`
- **Completed**: Initialized Iteration 1; 3 parallel Explorers inspecting
  manifest contours, Reagent SVG patterns, and visual fidelity requirements.
- **Remaining**: Implement pure SVG Hiccup `<clipPath>`/bevel/overlay builder,
  Reagent pointer-capture board component, unit/PBT tests, PNG render previews,
  and pass 5-agent Verification Gate.

#### Milestone M4 — WebGL 3D Renderer (`sub_orch_m4`) — IN_PROGRESS
- **Owned Files**:
  - `src/game/alphabet_webgl_geom.cljc`
  - `src/app/puzzle_render3d_mesh.cljs`
  - `src/app/puzzle_render3d.cljs`
  - `test/game/alphabet_webgl_geom_test.cljc`
- **Completed**: Initialized Iteration 1; 3 parallel Explorers inspecting
  manifest contours, existing `game_render3d.cljs` Three.js `0.180.0` patterns,
  and geometry/UV/extrusion requirements.
- **Remaining**: Implement `.cljc` WebGL coordinate/UV math, Three.js
  `ExtrudeGeometry` glossy-top/cardboard-side meshes, raycast drag/lift +
  `:angled`/`:top` cameras + `preserveDrawingBuffer: true` + `webglcontextlost`
  fallback, unit/PBT tests, PNG render previews, and pass 5-agent Gate.

#### Milestone M5 — App Integration, UI & Audio — PLANNED
- **Owned Files**: `src/app/views/puzzle.cljs`,
  `src/app/views/puzzle_controls.cljs`, `src/app/state.cljs`,
  `src/app/core.cljs`, `src/app/views/home.cljs`, `src/app/views/parent.cljs`,
  `src/app/keyboard.cljs`, `docs/assets/app.css`, `docs/sw.js`,
  `shadow-cljs.edn`, `test/app/core_test.cljs`.
- **Remaining**: Wire `:puzzle` route, 3-level French UI controls, WebGL/SVG/
  Side-by-Side sync, French alphabet MP3s + SFX, keyboard scoping, register
  M2/M3/M4/M5 test namespaces in `shadow-cljs.edn`, full app build & SSR tests.

#### Milestone M6 — Final E2E Pass & Tier 5 Hardening — PLANNED
- **Owned Files**: E2E 3-level coverage extension + Tier 5 adversarial tests +
  final defect fixes across repo as needed.
- **Remaining**: Execute sequential E2E Tiers 1 -> 2 -> 3 -> 4 (100% pass),
  extend E2E for `:intermediate` level, full unit/PBT/build/AST gate, whole-repo
  Forensic Audit, and Tier 5 white-box adversarial hardening.

### 4.3 Commit Checkpoint Log

| Checkpoint | Branch | Commit SHA | Included Work | Notes |
|---|---|---|---|---|
| Base | `main` | `786d926` | Upstream `gaming-learning` baseline | Pre-alphabet-puzzle trunk |
| #1 (Initial) | `feat/alphabet-puzzle` | *(this commit — see `git log -n 1`)* | `docs/ALPHABET_PUZZLE_PROGRESS.md`, E2E Track (`e2e/` 11 files, 65 tests, 5/5 PASS), and M1 Iter 2 baseline snapshot (`scripts/extract_alphabet_puzzle.py`, `scripts/test_extract_alphabet_puzzle.py`, `docs/assets/puzzles/alphabet-board.webp`, `docs/assets/puzzles/alphabet-puzzle.edn`) | M1 Iter 3 (G/H + `V(2,1)` + Q/R inpainting) & M2/M3/M4 in progress; next checkpoints will append exact SHAs |

---

## 5. Exact Verification Commands (Fresh Clone)

Run from the repository root (`gaming-learning/`):

```bash
# 1. Install JS dependencies and build assets (see Section 2 if Maven returns 429)
npm install
npm run build:app

# 2. Run Clojure (JVM) and ClojureScript (Node) unit & property-based tests
clojure -X:test
npm test

# 3. Verify M1 extraction artifacts & Python extractor tests
python3 -m py_compile scripts/extract_alphabet_puzzle.py scripts/test_extract_alphabet_puzzle.py
bb -e '(let [m (clojure.edn/read-string (slurp "docs/assets/puzzles/alphabet-puzzle.edn"))] (assert (= 25 (count (:puzzle/pieces m)))) (assert (= 26 (count (:puzzle/letters m)))) (assert (= 40 (count (:puzzle/edges m)))) (println "EDN OK"))'
python3 -c 'from PIL import Image; im = Image.open("docs/assets/puzzles/alphabet-board.webp"); assert im.size == (2048, 2048); print("WEBP OK:", im.size, im.mode)'

# 4. Verify E2E harness, collection (65 tests), and full 4-tier E2E execution (once M5 is integrated)
python3 e2e/serve_docs.py --self-test
python3 e2e/run_e2e.py --tier all --collect-only
python3 e2e/run_e2e.py --tier all

# 5. Enforce AST & readability code limits (<=20L/fn, <=500L/file, anti-golfing)
python3 /home/antigravity/davidpham87/ai-agents-plugins/hooks/check_code_limits.py --check e2e/
python3 /home/antigravity/davidpham87/ai-agents-plugins/hooks/check_code_limits.py --check scripts/extract_alphabet_puzzle.py
python3 /home/antigravity/davidpham87/ai-agents-plugins/hooks/check_code_limits.py --check scripts/test_extract_alphabet_puzzle.py
```
