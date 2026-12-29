# Alphabet Jigsaw Puzzle — Resumable Progress Ledger

- **Branch**: `feat/alphabet-puzzle` (branched from `main` @ `786d926`)
- **Repository**: `https://github.com/davidpham87/gaming-learning`
- **Last Updated**: `2026-12-29T02:08Z`
- **Project Status**: **ALL MILESTONES DONE** (Survey, E2E, M1, M2, M3, M4, M5, M6 Phase 1, M6 Phase 2) — Ready for Sentinel Victory Audit
- **Purpose**: Self-contained final project completion and resumable handoff
  ledger so any fresh clone of `feat/alphabet-puzzle` can verify or extend
  every milestone and worker stream with **zero** dependency on local `/tmp`
  or `.agents/` metadata.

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
    (Display P3 ICC converted to sRGB, with torn Q/R cardboard restored via
    `scripts/inpaint_board.py`).
  - `docs/assets/puzzles/alphabet-puzzle.edn` — Extracted EDN manifest (25
    pieces, 26 letters, 40 seams, recursive `:puzzle/split-tree`, traced
    strictly on raw `IMG_2934.HEIC`; all 40/40 seams approved).
  - `scripts/extract_alphabet_puzzle.py`, `scripts/inpaint_board.py`, &
    `scripts/test_extract_alphabet_puzzle.py` — Offline recursive Grid-BSP
    divide-and-conquer seam extractor, deterministic Q/R board restorer, and
    16-test pytest/Hypothesis suite.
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
| **E2E Track** | Opaque-box 4-tier Playwright + Pillow + Babashka EDN suite (F10) | `sub_orch_e2e` | **DONE** (`dadffef`) | **5/5 PASS** (65 tests collected, AST 0 err/0 warn, Simplicity 87 & 93, Auditor CLEAN) |
| **M1** | Env setup, P3->sRGB WebP, D&C seam extractor, Q/R inpaint (F1–F4) | `sub_orch_m1_iter3` | **DONE** (`a959e79`) | `m1_final_rev` APPROVE (87/100) + `m1_final_audit` CLEAN; 40/40 seams locked; Q/R polish verified seamless; `16/16` pytest PASS; AST `3/3` PASS |
| **M2** | Pure `.cljc` schemas, D&C engine & 3-level game state machine (F5–F6) | `sub_orch_m2` | **DONE** (`5b65351`) | **5/5 UNANIMOUS PASS** (Auditor CLEAN, Rev1/Rev2/Chal1/Chal2 APPROVE); `26` tests / `146` assertions PASS; AST 5/5 PASS (0 warn) |
| **M3** | Faithful SVG renderer + PNG previews (F7) | `sub_orch_m3` | **DONE** (`39e60c0`) | **5/5 UNANIMOUS PASS** (incl. `m3_iter2_chal1` APPROVE); `12` tests / `118` assertions PASS; AST `3/3` PASS (0 warn); LSP `0/0`; RGB similarity `0.9618` |
| **M4** | Faithful Three.js WebGL 3D renderer + PNG previews (F8) | `sub_orch_m4_iter2` | **DONE** (`781607f`) | **5/5 UNANIMOUS PASS** (`iter2_audit` CLEAN, `iter2_rev1` 95/100, `iter2_rev2` 94/100, `iter2_chal1`/`iter2_chal2` APPROVE); `13` tests / `1066` assertions PASS; full JVM `161/7212` PASS; AST `4/4` PASS (0 warn); LSP `0/0`; upright Pearson `r=0.9790`; isolated `:advanced` `0` warn/err |
| **M5** | App integration, French UI, 3-level controls, audio, build (F9) | `sub_orch_m5` | **DONE** (`3dee850`) | **5/5 UNANIMOUS PASS** (Iter 2: `iter2_audit` CLEAN, `iter2_rev1` 93/100, `iter2_rev2` 94/100, `iter2_chal1`/`iter2_chal2` APPROVE); AST `8/8` PASS; LSP `0/0`; JVM `161/7212` + Node `237/1884` (22 nses) PASS; `:advanced` `0` warn; WCAG AA `6.25:1`/`6.09:1`; mobile `0px` overflow & `>= 44x44px`; SW `gaming-learning-v4`; Tier 3 E2E `10/10` PASS |
| **M6 Phase 1** | Sequential E2E Tiers 1–4 pass + 3-level `:intermediate` E2E coverage + whole-project audit (F11) | `sub_orch_m6_phase1` | **DONE** (`b06b200`) | **5/5 UNANIMOUS PASS** (Iter 2: Whole-Project Auditor `iter2_p1_audit` CLEAN, `iter2_p1_rev1` 94/100, `iter2_p1_rev2` 95/100, `iter2_p1_chal1`/`iter2_p1_chal2` APPROVE); **80/80 E2E PASS** (`32/28/13/7`) incl. +15 `:intermediate` tests & 1px SVG micro-jitter fix; JVM `161/7212` + Node `237/1884` PASS; M1 pytest `16/16` PASS (7 runs/seeds); `:advanced` `0` warn; AST `36/36` PASS; LSP `0/0` |
| **M6 Phase 2** | Tier 5 white-box adversarial hardening & whole-project audit (F11) | `sub_orch_m6_phase2` | **DONE** (`e168212`) | **5/5 UNANIMOUS PASS** (Final Whole-Project Auditor `r2_audit` CLEAN, `r2_rev1` APPROVE 94/100, `r2_rev2` APPROVE 94/100, Fresh Round-3 Challengers `r3_chal1` & `r3_chal2` APPROVE with `REMAINING_GAPS: 0`; fixed 6 real bugs B1–B6; added `src/game/alphabet_split_geom.cljc` + 16 Tier 5 E2E tests + Clojure/CLJS adversarial tests; **96/96 E2E PASS** Tiers 1–5 `32/28/13/7/16`; JVM `165 tests / 7,272 assertions PASS`; Node CLJS `245 tests / 1,964 assertions PASS`; M1 pytest `16/16 PASS`; `:advanced` build `0` warnings; whole-project AST `39/39 PASS`; `clojure-lsp` `0/0` across 21 files) |

> **Final Status**: ALL milestones (**Survey**, **E2E**, **M1**, **M2**,
> **M3**, **M4**, **M5**, **M6 Phase 1**, **M6 Phase 2**) are **DONE** and
> ready for the independent **Sentinel Victory Audit**.

### 4.2 Per-Worker Progress Entries

#### Survey Track (`explorer_survey_1`, `explorer_survey_2`, `explorer_survey_3`) — DONE
- **Completed**: Documented `IMG_2934.HEIC` (`3984x3967`, Display P3, crop
  `[4,0,3972,3964]`), mapped all 40 interlocking tab directions, sampled all 26
  cursive hexes & French words, mapped `gaming-learning` 4-layer conventions,
  and confirmed Three.js `0.180.0` + SwiftShader WebGL2 + Pillow 13 + Babashka.
- **Remaining**: None.

#### E2E Track (`sub_orch_e2e`) — DONE (`dadffef`)
- **Owned Files** (11 files, 3,075 lines total):
  - `e2e/serve_docs.py` (434L), `e2e/expected_data.py` (235L),
    `e2e/manifest_utils.py` (337L), `e2e/visual_utils.py` (167L),
    `e2e/helpers.py` (335L), `e2e/conftest.py` (127L), `e2e/run_e2e.py` (100L),
    `e2e/test_tier1_features.py` (478L, 27 tests),
    `e2e/test_tier2_boundaries.py` (428L, 22 tests),
    `e2e/test_tier3_combinations.py` (212L, 10 tests),
    `e2e/test_tier4_scenarios.py` (222L, 6 tests).
- **Verification Results**:
  - `python3 e2e/serve_docs.py --self-test`: exit `0`.
  - `python3 e2e/run_e2e.py --tier all --collect-only`: exit `0`, **65 tests**
    (`27 / 22 / 10 / 6`).
  - `check_code_limits.py --check e2e/`: exit `0` (**0 errors, 0 warnings**).
  - 5-Agent Verification Gate: **UNANIMOUS PASS** (Simplicity 87 & 93, Auditor
    CLEAN).
- **Remaining**: Add `:intermediate` level E2E assertions during M6.

#### Milestone M1 (`sub_orch_m1` -> `sub_orch_m1_resume` -> `sub_orch_m1_iter3`) — DONE (`a959e79`)
- **Owned Files**:
  - `scripts/extract_alphabet_puzzle.py` (493L, AST PASS)
  - `scripts/inpaint_board.py` (318L, AST PASS, 0 warn)
  - `scripts/test_extract_alphabet_puzzle.py` (494L, AST PASS, 0 warn)
  - `docs/assets/puzzles/alphabet-board.webp` (`2048x2048` sRGB, Q/R restored)
  - `docs/assets/puzzles/alphabet-puzzle.edn` (locked SHA `de0d60b6...`, 25
    pieces, 26 letters, 40 seams, `:puzzle/split-tree`)
- **Completed**:
  - Fixed `V(2,1)` (Lion) via arc-length-normalized barrier scoring
    (`d / arc_len`) and fixed all G & H seams (`H(0,1)`, `V(1,1)`, plus all 7
    G/H seams verified at 3x/5x zoom).
  - **40/40 seams locked** and byte-exact verified against raw `IMG_2934.HEIC`
    (`de0d60b6...`).
  - Built deterministic `scripts/inpaint_board.py` (`318L`) restoring torn Q/R
    cardboard on `alphabet-board.webp` only (`0` px outside `p-3-1`, `0` px
    on upper `v-3-1` groove, `0` cursive `q` ink touched, pixel-exact WebP).
  - Final closure gate passed: **`m1_final_rev` APPROVE (Simplicity 87/100)**
    + **`m1_final_audit` CLEAN**; `16/16` pytest/Hypothesis PASS; AST `3/3`
    PASS.
- **Remaining**: None (locked; consumed by M2–M6).

#### Milestone M2 (`sub_orch_m2`) — DONE (`5b65351`)
- **Owned Files** (all 5 PASS AST with 0 errors / 0 warnings):
  - `src/game/alphabet_schema.cljc` (231L)
  - `src/game/alphabet_split.cljc` (493L)
  - `src/game/alphabet_puzzle.cljc` (426L)
  - `test/game/alphabet_split_test.cljc` (239L)
  - `test/game/alphabet_puzzle_test.cljc` (342L)
- **Completed**:
  - Malli open-map schemas, pure `.cljc` recursive Grid-BSP D&C splitter with
    polygon area / CCW winding / partition conservation & complementarity
    checks, and full 3-level (`:discovery`, `:intermediate`, `:challenge`)
    state machine with `clojure.test.check` + `malli.generator` PBT.
  - **5/5 UNANIMOUS PASS** (`iter2_audit` CLEAN, `iter2_rev1` APPROVE,
    `iter2_rev2` APPROVE, `iter2_chal1` APPROVE, `iter2_chal2` APPROVE).
  - Live JVM test verification (`2026-12-28`): `26` tests / `146` assertions
    passing (`0` failures, `0` errors).
- **Remaining**: Register test namespaces in `shadow-cljs.edn` during M5.

#### Milestone M3 — SVG Renderer (`sub_orch_m3`) — DONE (`39e60c0`)
- **Owned Files** (all 3 PASS AST with 0 errors / 0 warnings; LSP `0/0`):
  - `src/game/alphabet_svg.cljc` (495L)
  - `src/app/puzzle_svg.cljs` (258L)
  - `test/game/alphabet_svg_test.cljc` (290L)
- **Completed**:
  - Pure `.cljc` SVG Hiccup `<clipPath>` / die-cut rim / glossy bevel / ghost
    hint / 24-cut D&C split-tree overlay renderer + Reagent 2 `r/with-let`
    pointer-capture interactive board adapter (with Frame-0 tray drag fix and
    4-decimal precision).
  - Rendered and verified 4 real Playwright Chromium PNG previews (RGB
    histogram similarity vs `alphabet-board.webp`: `0.9618`).
  - **5/5 UNANIMOUS PASS**: `iter2_audit` CLEAN, `iter2_rev1` APPROVE,
    `iter2_rev2` APPROVE, `m3_iter2_chal1` APPROVE (0/2,500 Frame-0 OOB,
    0/20,000 malformed crashes, max transform err `0.000187 px`, 3-mode full
    playthroughs PASS), and `iter2_chal2` APPROVE.
  - Live JVM test verification (`2026-12-28`): `12` tests / `118` assertions
    passing (`0` failures, `0` errors); AST `3/3` PASS; LSP `0/0`.
- **Remaining**: Wire into M5 (`views/puzzle.cljs` + `shadow-cljs.edn`).

#### Milestone M4 — WebGL 3D Renderer (`sub_orch_m4` -> `sub_orch_m4_iter2`) — DONE (`781607f`)
- **Owned Files** (all 4 PASS AST with 0 errors / 0 warnings; LSP `0/0`):
  - `src/game/alphabet_webgl_geom.cljc` (366L)
  - `src/app/puzzle_render3d_mesh.cljs` (278L)
  - `src/app/puzzle_render3d.cljs` (397L)
  - `test/game/alphabet_webgl_geom_test.cljc` (301L)
- **Completed**:
  - Implemented Three.js `0.180.0` `ExtrudeGeometry` 3D cardboard piece meshes
    (glossy sRGB top + `#8d7b60` matte sides + `96x96` `#9e6f41` oak tabletop
    + `PCFSoftShadowMap` + 6-depth D&C split-tree 3D ribbons + `:angled`/`:top`
    cameras framing desktop & mobile portrait `375x812`/`390x844` in NDC).
  - Completed Iteration 2 fixes: full `^js` Closure type hints across both
    `.cljs` files, Closure-safe `(aget ud "pieceId")` raycast picking,
    `@(:disposed? ctx)` guards on async callbacks/handlers, separate
    `:on-texture-ready` vs `:on-texture-error` guards (`data-webgl-ready` stays
    `"false"` on load failure), and pure `.cljc` `project-ndc` + 7-viewport NDC
    framing + real-manifest tests.
  - **5/5 UNANIMOUS PASS**: `iter2_audit` CLEAN, `iter2_rev1` APPROVE (95/100),
    `iter2_rev2` APPROVE (94/100), `iter2_chal1` APPROVE (0/528,000 tray
    overlaps, 0 OOB across 9 viewports & 559 aspects), `iter2_chal2` APPROVE
    (upright Pearson `r=0.9790`, isolated `:advanced` release `0` warnings /
    `0` errors, live SwiftShader raycast/error/dispose/remount checks PASS).
  - Live JVM test verification (`2026-12-28`): M4 `13` tests / `1066`
    assertions PASS; full `clojure -X:test` **`161` tests / `7212` assertions
    PASS** (`0` failures, `0` errors); AST `4/4` PASS (`0` warn); LSP `0/0`.
- **Remaining**: Wire into M5 (`views/puzzle.cljs` + `shadow-cljs.edn`).

#### Milestone M5 — App Integration, 3-Level French UI, Audio & Build (`sub_orch_m5`) — DONE (`3dee850`)
- **Owned Files** (11 files: 3 new + 8 modified; 8/8 `.cljs` PASS AST with `0`
  errors; `clojure-lsp` `0` errors / `0` warnings):
  - New (3):
    - `src/app/views/puzzle.cljs` (`425L`, AST PASS `0` err / `0` warn)
    - `src/app/views/puzzle_controls.cljs` (`216L`, AST PASS `0` err / `0` warn)
    - `test/app/puzzle_view_test.cljs` (`241L`, AST PASS `0` err / `0` warn;
      new dedicated Reagent SSR & integration suite leaving legacy `939L`
      `test/app/core_test.cljs` untouched and green under `<= 500L/file`)
  - Modified (8):
    - `src/app/state.cljs` (`476L`), `src/app/core.cljs` (`153L`),
      `src/app/views/home.cljs` (`171L`), `src/app/views/parent.cljs` (`157L`),
      `src/app/keyboard.cljs` (`56L`), `docs/assets/app.css`, `docs/sw.js`
      (`gaming-learning-v4`), `shadow-cljs.edn` (22 `:node-test` namespaces).
- **Completed**:
  - Wired `:puzzle` route, 3-level French UI controls (`:discovery`
    *Découverte*, `:intermediate` *Intermédiaire*, `:challenge` *Défi*),
    WebGL / SVG / Side-by-Side switcher with `webglcontextlost` & mount-error
    auto-fallback to `:svg`, 26/26 2-hop French alphabet MP3s + `V -> W`
    chaining + `app.sfx`, scoped keyboard handling (`Space`/`1`–`4` gated to
    `:learning`; `r`/`Escape` on `:puzzle`), `gaming-learning-v4` SW precache,
    and `shadow-cljs.edn` registration of all M2/M3/M4/M5 test namespaces.
  - **5/5 UNANIMOUS PASS (Iteration 2)**: `iter2_audit` CLEAN, `iter2_rev1`
    APPROVE (`93/100`), `iter2_rev2` APPROVE (`94/100`), `iter2_chal1` APPROVE,
    `iter2_chal2` APPROVE.
  - **Tests & Build**: AST `8/8` PASS; `clojure-lsp` `0/0`; JVM `clojure -X:test`
    `161` tests / `7212` assertions PASS; Shadow-CLJS Node `npm run test:cljs`
    `237` tests / `1884` assertions across all 22 namespaces PASS;
    `npm run build:pages` `:advanced` release `0` warnings.
  - **UI, A11y, Mobile & Live Browser Checks**: WCAG AA button contrast
    `6.25:1` (light) / `6.09:1` (dark), mobile `375x812` & `390x844` `0px`
    overflow & `>= 44x44px` touch targets, SW `gaming-learning-v4` activated &
    precaching verified, and Tier 3 E2E already **`10/10` PASS**.
- **M6 Handoff Notes**:
  - Reconcile `e2e/expected_data.py` `:A` cursive hex (`#a32c15`) against
    live-sampled `docs/assets/puzzles/alphabet-puzzle.edn` (`#b21b00`).
  - Extend E2E coverage to exercise `:intermediate` level alongside
    `:discovery` and `:challenge`.
  - Optional polish: 1px micro-jitter on SVG tray click (`puzzle_svg.cljs`
    tray-position vs SVG viewBox coordinate space).

#### Milestone M6 Phase 1 — Sequential E2E Tiers 1–4, 3-Level `:intermediate` Coverage & Whole-Project Audit (`sub_orch_m6_phase1`) — DONE (`b06b200`)
- **Owned Files** (12 files: 2 new + 10 modified; 16/16 M6 files AST PASS `0`
  err / `0` warn; whole-project AST `36/36` PASS; `clojure-lsp` `0/0`):
  - New (2):
    - `e2e/test_tier1_levels.py` (`128L`, 5 `:intermediate` Tier 1 tests)
    - `e2e/test_tier2_levels.py` (`176L`, 5 `:intermediate`/3-level boundary
      tests + 1 SVG tray 1px micro-jitter regression test)
  - Modified (10):
    - `src/app/puzzle_svg.cljs` (`242L`, fixed 1px SVG tray micro-jitter and
      cross-space grab offset)
    - `scripts/inpaint_board.py` (`318L`, added uniform-ROI luminance variance
      guard in `seed_cardboard_core`; bit-identical on `IMG_2934.HEIC`)
    - `scripts/test_extract_alphabet_puzzle.py` (`495L`, pinned deterministic
      regression `@example` for flat `rgb=(147, 163, 150)`)
    - `e2e/expected_data.py` (`250L`, reconciled 26/26 cursive ink hex codes
      to empirically verified true sRGB matching locked `alphabet-puzzle.edn`;
      added 3-level mode constants & selectors)
    - `e2e/helpers.py` (`360L`, 3-mode helpers `is_pressed`,
      `ghost_guide_visible`, `unplaced_rotations`)
    - `e2e/run_e2e.py` (`100L`, registered `test_tier1_levels.py` &
      `test_tier2_levels.py`)
    - `e2e/test_tier1_features.py` (`478L`, 3-mode selector check)
    - `e2e/test_tier2_boundaries.py` (`428L`, 3-mode mobile `>= 44px` check)
    - `e2e/test_tier3_combinations.py` (`326L`, +3 pairwise `:intermediate` /
      3-level tests -> 13 total)
    - `e2e/test_tier4_scenarios.py` (`279L`, +1 full 25-piece / 26-letter
      `:intermediate` victory scenario -> 7 total; `AUDIT_PALETTE` aligned to
      true sRGB)
- **Completed**:
  - **5/5 UNANIMOUS PASS (Iteration 2)**: Whole-Project Forensic Auditor
    `iter2_p1_audit` **CLEAN** (no sub-scope paths; locked
    `alphabet-puzzle.edn` SHA-256 `de0d60b6...`, `docs/clojure.md` 0 diff),
    `iter2_p1_rev1` **APPROVE (`94/100`)**, `iter2_p1_rev2` **APPROVE
    (`95/100`)**, `iter2_p1_chal1` **APPROVE**, `iter2_p1_chal2` **APPROVE**.
  - **Sequential E2E Tiers 1–4**: **80 / 80 PASS** (`32 / 28 / 13 / 7`) incl.
    +15 `:intermediate` 3rd-level tests & 1px SVG micro-jitter fix.
  - **Full Regression & Build Gates**: JVM `clojure -X:test` `161` tests /
    `7212` assertions PASS; Shadow-CLJS Node `npm run test:cljs` `237` tests /
    `1884` assertions (22 nses) PASS; M1 pytest `16/16` PASS across 7
    independent runs/seeds; `npm run build:pages` `:advanced` `0` warnings;
    whole-project AST `36/36` PASS; `clojure-lsp` `0/0`; desktop (`1280x800`)
    & mobile (`375x812`/`390x844`) live SwiftShader WebGL2 playthroughs `0`
    errors & `0px` overflow.
- **Remaining**: None (M6 Phase 2 completed in `e168212`).

#### Milestone M6 Phase 2 — Tier 5 White-Box Adversarial Hardening (`sub_orch_m6_phase2`) — DONE (`e168212`)
- **Owned Files** (12 files: 3 new + 9 modified; 12/12 Phase 2 files AST PASS
  `0` err / `0` warn; whole-project AST `39/39` PASS; `clojure-lsp` `0/0`
  across 21 files):
  - New (3):
    - `src/game/alphabet_split_geom.cljc` (`134L`, pure zero-Malli `.cljc` leaf
      for 2D polygon/tab geometry & cross-platform `finite-number?` /
      `positive-finite?`)
    - `e2e/test_tier5_adversarial.py` (`354L`, 7 Tier 5 adversarial E2E tests:
      manifest HTTP 500/404 retry & stale-race guard, corrupt/empty/truncated
      EDN recovery, WebP/MP3 404 degradation, keyboard/a11y/V-W pill strip &
      post-victory controls)
    - `e2e/test_tier5_lifecycle.py` (`351L`, 9 Tier 5 adversarial lifecycle E2E
      tests: SVG/WebGL mid-drag `pointercancel`/`blur`/`Escape`/`lostpointercapture`
      /renderer-switch/Back cancellation, right-click rejection, null
      `getContext` fallback, `webglcontextlost` recovery, rapid Home<->Puzzle &
      reload, dynamic viewport resize)
  - Modified (9):
    - `src/game/alphabet_puzzle.cljc` (`432L`, public `cancel-drag`,
      `set-renderer` drag cancel, `positive-dim` guard)
    - `src/game/alphabet_split.cljc` (`463L`, delegates geometry to
      `alphabet_split_geom`; validates `rows`/`cols`, finite `width`/`height`
      & `tab-amplitude`, `< 2`-point edges, and malformed `validate-partition`
      inputs identically on JVM & CLJS)
    - `src/app/views/puzzle.cljs` (`449L`, `manifest-gen` stale-fetch race
      token, nil-safe `commit-manifest-error!`, `:error` auto-retry,
      `audio/stop!` + `tts/stop!` cross-channel stop, `handle-cancel-drag!`)
    - `src/app/puzzle_svg.cljs` (`272L`, single-pointer guard, `cancel-drag!`,
      `window` `blur`/`pointercancel`, external & unmount cancel)
    - `src/app/puzzle_render3d.cljs` (`441L`, primary-button + single-pointer
      guards, `cancel-drag!`, `lostpointercapture`, `window`
      `pointerup`/`pointercancel`/`blur` cleanup, `handle-context-lost!` &
      `dispose-ctx!` cleanup)
    - `test/game/alphabet_split_test.cljc` (`288L`, degenerate grid, dims,
      `tab-amplitude`, & malformed partition guards)
    - `test/game/alphabet_puzzle_test.cljc` (`386L`, `:cancel-drag` PBT command
      + malformed board dims, pointer, rotate, & renderer-switch guards)
    - `test/app/puzzle_view_test.cljs` (`402L`, keyboard, audio/TTS fallback &
      cross-stop, and async `load-manifest!` error/recovery/stale-race tests)
    - `e2e/run_e2e.py` (`103L`, registered Tier 5 under `--tier 5` & `--tier all`)
- **Completed**:
  - **5/5 UNANIMOUS PASS (Round 2)**: Final Whole-Project Forensic Auditor
    `r2_audit` **CLEAN** (locked `alphabet-puzzle.edn` SHA-256 `de0d60b6...`,
    `docs/clojure.md` 0 diff), `r2_rev1` **APPROVE (`94/100`)**, `r2_rev2`
    **APPROVE (`94/100`)**, and Fresh Round-3 Challengers `r3_chal1` &
    `r3_chal2` both **APPROVE** with **`REMAINING_GAPS: 0`**.
  - **Fixed 6 Real Bugs (B1–B6)**: mid-drag stuck state across lifecycle &
    renderer transitions (B1), WebGL right-click / multi-pointer / capture-loss
    stranding (B2), `alphabet-split` StackOverflow/NPE on degenerate inputs
    (B3), `load-manifest!` stale-fetch race & stuck `:error` (B4), audio/TTS
    cross-channel overlap (B5), and JVM/CLJS `width`/`height`/`tab-amplitude`
    validation parity + nil rejection `TypeError` (B6).
  - **Full Verification Matrix**: **96 / 96 E2E PASS** across Tiers 1–5
    (`32 / 28 / 13 / 7 / 16`); JVM `clojure -X:test` **`165` tests / `7,272`
    assertions PASS**; Shadow-CLJS Node `npm test` **`245` tests / `1,964`
    assertions PASS** (22 nses); M1 pytest **`16/16` PASS**;
    `npm run build:pages` `:advanced` **`0` warnings**; whole-project AST
    **`39/39` PASS**; `clojure-lsp` **`0/0`** across 21 files.
- **Remaining**: None — ALL milestones (Survey, E2E, M1, M2, M3, M4, M5, M6
  Phase 1, M6 Phase 2) are **DONE** and ready for Sentinel Victory Audit.

### 4.3 Commit Checkpoint Log

| Checkpoint | Branch | Commit SHA | Included Work | Notes |
|---|---|---|---|---|
| Base | `main` | `786d926` | Upstream `gaming-learning` baseline | Pre-alphabet-puzzle trunk |
| #1 | `feat/alphabet-puzzle` | `dadffef` | `docs/ALPHABET_PUZZLE_PROGRESS.md`, E2E Track (`e2e/` 11 files, 65 tests, 5/5 PASS), and M1 baseline snapshot | Initial resumable checkpoint |
| #2 (M1) | `feat/alphabet-puzzle` | `a959e79` | `scripts/extract_alphabet_puzzle.py`, `scripts/inpaint_board.py`, `scripts/test_extract_alphabet_puzzle.py`, `docs/assets/puzzles/alphabet-board.webp` | **M1 DONE** — 40/40 seams locked; Q/R polish verified (`m1_final_rev` 87/100 + `m1_final_audit` CLEAN); `16/16` pytest PASS |
| #3 (M2) | `feat/alphabet-puzzle` | `5b65351` | `src/game/alphabet_{schema,split,puzzle}.cljc`, `test/game/alphabet_{split,puzzle}_test.cljc` | **M2 DONE — 5/5 PASS** (`26` tests / `146` assertions) |
| #4 (M3) | `feat/alphabet-puzzle` | `39e60c0` | `src/game/alphabet_svg.cljc`, `src/app/puzzle_svg.cljs`, `test/game/alphabet_svg_test.cljc` | **M3 DONE — 5/5 PASS** (`12` tests / `118` assertions; SVG similarity `0.9618`) |
| #5 (M4 WIP) | `feat/alphabet-puzzle` | `ddc3c1e` | `src/game/alphabet_webgl_geom.cljc`, `src/app/puzzle_render3d{_mesh,}.cljs`, `test/game/alphabet_webgl_geom_test.cljc` | M4 Iter 2 WIP snapshot |
| #6 (Ledger) | `feat/alphabet-puzzle` | `1002802` | `docs/ALPHABET_PUZZLE_PROGRESS.md` | Resumable checkpoint ledger through M1–M4 WIP |
| #7 (M4) | `feat/alphabet-puzzle` | `781607f` | `src/game/alphabet_webgl_geom.cljc`, `src/app/puzzle_render3d{_mesh,}.cljs`, `test/game/alphabet_webgl_geom_test.cljc` | **M4 DONE — 5/5 PASS** (`13` tests / `1066` assertions; full JVM `161/7212` PASS; Pearson `r=0.9790`; `:advanced` 0 warn/err) |
| #8 (Ledger) | `feat/alphabet-puzzle` | `56c089a` | `docs/ALPHABET_PUZZLE_PROGRESS.md` | Records M1, M3, and M4 DONE closures; M5 READY |
| #9 (M5) | `feat/alphabet-puzzle` | `3dee850` | `src/app/views/puzzle{_controls,}.cljs`, `test/app/puzzle_view_test.cljs`, `src/app/{state,core,keyboard}.cljs`, `src/app/views/{home,parent}.cljs`, `docs/assets/app.css`, `docs/sw.js`, `shadow-cljs.edn` | **M5 DONE — 5/5 PASS** (Iter 2: Rev1 93, Rev2 94; JVM `161/7212`, Node `237/1884` / 22 nses; `:advanced` 0 warn; WCAG AA `6.25:1`/`6.09:1`; Tier 3 E2E `10/10` PASS) |
| #10 (Ledger) | `feat/alphabet-puzzle` | `92db6ce` | `docs/ALPHABET_PUZZLE_PROGRESS.md` | Records M5 DONE closure (`3dee850`) and M6 READY status |
| #11 (M6 Phase 1) | `feat/alphabet-puzzle` | `b06b200` | `e2e/test_tier{1,2}_levels.py`, `e2e/{expected_data,helpers,run_e2e,test_tier1_features,test_tier2_boundaries,test_tier3_combinations,test_tier4_scenarios}.py`, `src/app/puzzle_svg.cljs`, `scripts/{inpaint_board,test_extract_alphabet_puzzle}.py` | **M6 Phase 1 DONE — 5/5 PASS** (Whole-Project Auditor CLEAN, Rev1 94, Rev2 95, Chal1/Chal2 APPROVE; **80/80 E2E PASS** `32/28/13/7` incl. +15 `:intermediate` tests & 1px SVG fix; JVM `161/7212`, Node `237/1884`, M1 pytest `16/16`, `:advanced` 0 warn, AST `36/36`, LSP `0/0`) |
| #12 (Ledger) | `feat/alphabet-puzzle` | `c9ca772` | `docs/ALPHABET_PUZZLE_PROGRESS.md` | Records M6 Phase 1 DONE closure (`b06b200`) and M6 Phase 2 READY status |
| #13 (M6 Phase 2) | `feat/alphabet-puzzle` | `e168212` | `src/game/alphabet_split_geom.cljc`, `e2e/test_tier5_{adversarial,lifecycle}.py`, `src/game/alphabet_{puzzle,split}.cljc`, `src/app/{views/puzzle,puzzle_svg,puzzle_render3d}.cljs`, `test/game/alphabet_{split,puzzle}_test.cljc`, `test/app/puzzle_view_test.cljs`, `e2e/run_e2e.py` | **M6 Phase 2 DONE — 5/5 PASS** (`r2_audit` CLEAN, `r2_rev1` 94, `r2_rev2` 94, `r3_chal1`/`r3_chal2` APPROVE `REMAINING_GAPS: 0`; fixed B1–B6; **96/96 E2E PASS** Tiers 1–5 `32/28/13/7/16`; JVM `165/7,272`, Node `245/1,964`, M1 pytest `16/16`, `:advanced` 0 warn, AST `39/39`, LSP `0/0`) |
| #14 (Final Ledger) | `feat/alphabet-puzzle` | *(this commit — see `git log -n 1`)* | `docs/ALPHABET_PUZZLE_PROGRESS.md` | Final project completion ledger: ALL milestones DONE (`e168212`), ready for Sentinel Victory Audit |

---

## 5. Exact Verification Commands (Fresh Clone)

Run from the repository root (`gaming-learning/`):

```bash
# 1. Install JS dependencies and build production pages (see Section 2 if Maven returns 429)
npm install
npm run build:pages

# 2. Run targeted Clojure (JVM) unit & PBT tests (M2 + M3 + M4 + M6 all 100% green)
clojure -X:test :nses '[game.alphabet-split-test game.alphabet-puzzle-test game.alphabet-svg-test game.alphabet-webgl-geom-test]'

# 3. Full JVM (165 tests / 7,272 assertions PASS) + Shadow-CLJS Node suite (245 tests / 1,964 assertions / 22 nses PASS)
clojure -X:test
npm run test:cljs

# 4. Verify M1 extraction & Q/R inpainting artifacts + 16-test pytest suite
uv run --with pytest --with hypothesis --with pillow-heif --with pillow \
  --with numpy --with opencv-python-headless --with scipy --with shapely \
  --with cytoolz pytest -q scripts/test_extract_alphabet_puzzle.py
bb -e '(let [m (clojure.edn/read-string (slurp "docs/assets/puzzles/alphabet-puzzle.edn"))] (assert (= 25 (count (:puzzle/pieces m)))) (assert (= 26 (count (:puzzle/letters m)))) (assert (= 40 (count (:puzzle/edges m)))) (println "EDN OK"))'
python3 -c 'from PIL import Image; im = Image.open("docs/assets/puzzles/alphabet-board.webp"); assert im.size == (2048, 2048); print("WEBP OK:", im.size, im.mode)'

# 5. Verify E2E harness, collection (96 tests across Tiers 1-5: 32/28/13/7/16), and 5-tier E2E execution
python3 e2e/serve_docs.py --self-test
python3 e2e/run_e2e.py --tier all --collect-only
python3 e2e/run_e2e.py --tier all

# 6. Enforce AST & readability code limits across all 39 files (<=20L/fn, <=500L/file; one path per invocation)
for f in scripts/extract_alphabet_puzzle.py scripts/inpaint_board.py scripts/test_extract_alphabet_puzzle.py \
         e2e/*.py \
         src/game/alphabet_schema.cljc src/game/alphabet_split_geom.cljc src/game/alphabet_split.cljc \
         src/game/alphabet_puzzle.cljc src/game/alphabet_svg.cljc src/game/alphabet_webgl_geom.cljc \
         src/app/puzzle_*.cljs src/app/views/puzzle*.cljs \
         src/app/state.cljs src/app/core.cljs src/app/views/home.cljs src/app/views/parent.cljs src/app/keyboard.cljs \
         test/game/alphabet_*_test.cljc test/app/puzzle_view_test.cljs; do
  python3 /home/antigravity/davidpham87/ai-agents-plugins/hooks/check_code_limits.py --check "$f"
done
```
