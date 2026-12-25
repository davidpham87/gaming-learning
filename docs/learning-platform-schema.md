---
layout: doc
title: Learning platform schema
description: Versioned CLJC contracts for content, attempts, credits, rankings, and synchronization.
permalink: /docs/schema/
---

# Learning platform schema

- **Status:** version 1 contracts; initial CLJC implementation and PBT suite available
- **Companion documents:** [design]({{ '/docs/design/' | relative_url }}) · [implementation plan]({{ '/docs/implementation-plan/' | relative_url }}) · [CLI]({{ '/docs/cli/' | relative_url }})

## 1. Conventions

- EDN is the authoring and CLJC interchange format; JSON adapters preserve the same field names and semantics.
- Every persisted or transported envelope has `:schema/version`, initially `1`.
- IDs are UUID strings unless a namespace explicitly defines another stable format. IDs are never derived from mutable titles.
- Content-pack and exercise versions are positive integers. Published versions are immutable; corrections create a new version.
- Timestamps are UTC ISO-8601 instants. Durations and offsets are integer milliseconds.
- Credits, scores, leaderboard values, and exact numeric answers use integers, scaled integers, or canonical decimal strings, never binary floating-point.
- Locale identifiers are BCP-47 strings. Localized maps use the complete locale as their key.
- Keywords such as `:reading/grapheme-recognition` become namespaced strings at JSON boundaries.
- Malli maps remain open to optional metadata unless a security boundary explicitly closes them. Unknown exercise types are rejected until registered.
- Type-specific `prompt`, `response`, `answer-key`, `grading`, and `presentation` maps are refined by the exercise-type registry; the core schema does not enumerate every subject's fields.

## 2. Foundational Malli contracts

These are the initial contracts to implement and property-test. They intentionally leave subject-specific maps open for registered exercise-type schemas.

```clojure
(def non-empty-string [:string {:min 1}])
(def schema-version [:int {:min 1}])
(defn nonzero? [value] (and (number? value) (not (zero? value))))
(def nonzero-int [:and :int [:fn nonzero?]])
(def locale non-empty-string)
(def asset-id non-empty-string)

(def localized-text
  [:map-of locale
   [:map
    [:text non-empty-string]
    [:audio-asset/id {:optional true} asset-id]
    [:direction {:optional true} [:enum :ltr :rtl]]]])

(def license
  [:map
   [:license/id non-empty-string]
   [:license/name non-empty-string]
   [:license/url {:optional true} non-empty-string]
   [:attribution {:optional true} :string]
   [:source/url {:optional true} non-empty-string]
   [:usage/rights :map]])

(def vec3
  [:vector {:min 3 :max 3} [:fn number?]])

(def unit-interval
  [:and [:fn number?] [:fn #(<= 0.0 % 1.0)]])

(def animation-keyframe
  [:map
   [:at-ms [:int {:min 0}]]
   [:position vec3]
   [:rotation vec3]
   [:scale vec3]])

(def animation-scene
  [:schema
   {:registry
    {::animation-object
     [:map
      [:id non-empty-string]
      [:shape [:enum :group :box :sphere :cylinder :cone :torus :octahedron
               :plane :circle :star]]
      [:geometry {:optional true} :map]
      [:color {:optional true} non-empty-string]
      [:position vec3]
      [:rotation vec3]
      [:scale vec3]
      [:opacity {:optional true} unit-interval]
      [:metalness {:optional true} unit-interval]
      [:roughness {:optional true} unit-interval]
      [:keyframes {:optional true} [:vector {:min 2} animation-keyframe]]
      [:children {:optional true} [:vector [:ref ::animation-object]]]]
     ::animation-scene
     [:map
      [:version [:= 1]]
      [:duration-ms [:int {:min 1}]]
      [:background non-empty-string]
      [:camera-position vec3]
      [:camera-look-at vec3]
      [:objects [:vector [:ref ::animation-object]]]]}}
   ::animation-scene])

(def asset
  [:map
   [:schema/version schema-version]
   [:asset/id asset-id]
   [:asset/kind [:enum :audio :image :font :animation :model :other]]
   [:asset/role :keyword]
   [:media/mime non-empty-string]
   [:media/bytes {:optional true} [:int {:min 0}]]
   [:media/sha-256 {:optional true} non-empty-string]
   [:media/uri {:optional true} non-empty-string]
   [:locale {:optional true} locale]
   [:duration-ms {:optional true} [:int {:min 0}]]
   [:animation/scene {:optional true} animation-scene]
   [:license license]
   [:upload/status {:optional true}
    [:enum :draft :quarantined :validating :approved :rejected]]])

(def hint
  [:map
   [:hint/id non-empty-string]
   [:animation-asset/id asset-id]
   [:audio-asset/id {:optional true} asset-id]
   [:locale locale]
   [:caption/i18n {:optional true} localized-text]
   [:static-fallback-asset/id {:optional true} asset-id]
   [:sync {:optional true}
    [:map
     [:master-clock [:enum :audio :manual]]
     [:tracks {:optional true}
      [:vector
       [:map
        [:cue/id non-empty-string]
        [:start-ms [:int {:min 0}]]
        [:end-ms [:int {:min 0}]]
        [:animation/clip non-empty-string]]]]]]])

(def difficulty-profile
  [:map
   [:difficulty/id non-empty-string]
   [:difficulty/name localized-text]
   [:case-mode {:optional true} [:enum :upper :lower :mixed :not-applicable]]
   [:font/id {:optional true} asset-id]
   [:distractor-count {:optional true} [:int {:min 0}]]
   [:response/modes [:vector :keyword]]
   [:timer-policy [:enum :untimed :fixed :learner-adjustable]]
   [:time-limit-ms {:optional true} [:int {:min 1}]]
   [:hint-policy [:enum :available :limited :delayed :disabled]]])

(def exercise-authoring
  [:map
   [:schema/version schema-version]
   [:exercise/id non-empty-string]
   [:exercise/version [:int {:min 1}]]
   [:exercise/type :keyword]
   [:locale locale]
   [:prompt :map]
   [:response :map]
   [:answer-key :map]
   [:grading :map]
   [:hints {:optional true} [:vector hint]]
   [:presentation {:optional true} :map]
   [:difficulty {:optional true} :map]])

(def exercise-view
  [:map {:closed true}
   [:schema/version schema-version]
   [:exercise/id non-empty-string]
   [:exercise/version [:int {:min 1}]]
   [:exercise/type :keyword]
   [:locale locale]
   [:prompt :map]
   [:response :map]
   [:hints {:optional true} [:vector hint]]
   [:presentation {:optional true} :map]
   [:difficulty {:optional true} :map]])

(def lesson-playback
  [:map
   [:immersive? {:optional true} :boolean]
   [:layout {:optional true} [:enum :standard :minimal]]
   [:auto-prompt? {:optional true} :boolean]
   [:auto-reference? {:optional true} :boolean]
   [:requires-start? {:optional true} :boolean]
   [:auto-advance-ms {:optional true} [:int {:min 500 :max 60000}]]])

(def lesson-scoring
  [:map
   [:correct-points [:int {:min 1}]]
   [:mistake-points [:and :int [:fn neg?]]]
   [:completion-bonus [:int {:min 0}]]
   [:time-bonus-per-second [:int {:min 0}]]
   [:time-limit-ms {:optional true} [:int {:min 1000}]]])

(def learner-rules
  [:map
   [:scoring? :boolean]
   [:timer? :boolean]
   [:correct-points [:int {:min 0 :max 10000}]]
   [:mistake-points [:int {:min -10000 :max 0}]]
   [:completion-bonus [:int {:min 0 :max 100000}]]
   [:time-bonus-per-second [:int {:min 0 :max 1000}]]
   [:time-limit-ms [:int {:min 1000 :max 3600000}]]])

(def lesson
  [:map
   [:schema/version schema-version]
   [:lesson/id non-empty-string]
   [:title/i18n localized-text]
   [:description/i18n {:optional true} localized-text]
   [:playback {:optional true} lesson-playback]
   [:retry-on-error? {:optional true} :boolean]
   [:scoring {:optional true} lesson-scoring]
   [:exercise-refs
    [:vector
     [:map
      [:exercise/id non-empty-string]
      [:exercise/version [:int {:min 1}]]
      [:position [:int {:min 0}]]
      [:difficulty/id {:optional true} non-empty-string]]]]
   [:completion-rule :map]])

(def content-pack
  [:map
   [:schema/version schema-version]
   [:content-pack/id non-empty-string]
   [:content-pack/version [:int {:min 1}]]
   [:content-pack/slug non-empty-string]
   [:title/i18n localized-text]
   [:owner/id non-empty-string]
   [:default-locale locale]
   [:supported-locales [:vector locale]]
   [:visibility [:enum :private :unlisted :public]]
   [:status [:enum :draft :in-review :published :archived]]
   [:license license]
   [:lessons [:vector lesson]]
   [:exercises [:vector exercise-authoring]]
   [:assets [:vector asset]]
   [:difficulty-profiles {:optional true} [:vector difficulty-profile]]])

(def content-pack-view
  [:map {:closed true}
   [:schema/version schema-version]
   [:content-pack/id non-empty-string]
   [:content-pack/version [:int {:min 1}]]
   [:content-pack/slug non-empty-string]
   [:title/i18n localized-text]
   [:owner/id non-empty-string]
   [:default-locale locale]
   [:supported-locales [:vector locale]]
   [:visibility [:enum :private :unlisted :public]]
   [:status [:enum :draft :in-review :published :archived]]
   [:license license]
   [:lessons [:vector lesson]]
   [:exercises [:vector exercise-view]]
   [:assets [:vector asset]]
   [:difficulty-profiles {:optional true} [:vector difficulty-profile]]])
```

Optional lesson `:playback` metadata keeps presentation behavior topic-independent. `:immersive?` enables a fullscreen-capable view, `:layout` selects standard or minimal presentation, `:auto-prompt?` and `:auto-reference?` control local audio, and `:requires-start?` gates prompts and answers behind an explicit **Commencer** gesture. `:auto-advance-ms` is the optional delayed feedback path for incorrect answers after reference audio ends or fails; the current player advances correct answers immediately. Browsers still require an initial learner gesture before fullscreen or audio can start. Reading exercises may also provide `:presentation :sound-choices` and a redacted `:answer-key :sound-choice-ids` for deterministic sound-to-grapheme mode.

Optional `:retry-on-error?` requires another attempt after an incorrect answer without clearing attempt history or score penalties. Optional `:scoring` defines positive correct points, negative mistake points, a non-negative completion bonus, a non-negative time-bonus multiplier, and an optional fixed deadline. The shared session engine records every attempt, permits negative practice scores, applies completion/time bonuses once, rounds remaining seconds up, and awards neither bonus on expiry. Lessons without scoring retain their untimed behavior by default.

`learner-rules` is a per-session override, not new pack-authoring metadata. Its independent `:scoring?` and `:timer?` switches allow scored-untimed and timed-unscored lessons. Learner inputs permit zero correct/mistake points and use the documented integer bounds; pack defaults remain unchanged until the learner applies an override. Local diagnostic run/attempt entities record these provisional browser sessions, retries, points, timestamps, and outcomes. They do not replace the versioned production `attempt`, provenance, outbox, or synchronization contracts below.

When a prompt or reference answer has `:audio-asset/id`, the current player uses that authored asset first and local browser TTS only as a fallback for missing or failed playback. Authored audio therefore does not require a device voice. Correctness always comes from the deterministic answer key, never from audio playback or a generated transcript.

For provisional letter-to-sound voice input, every `:response :choices` entry may declare `:voice-aliases`. Validation requires either aliases on every choice or none, rejects empty/blank/non-string aliases, and rejects a normalized alias owned by multiple choices. Only final results are matched; interim results are ignored, and final/error callbacks clear the active recognizer without depending on a later `onend`. Matching preserves accents and accepts only one unambiguous choice across all recognition alternatives; uncertain or conflicting transcripts do not answer. This browser-adapter metadata does not replace the production structured recognizer and grading provenance below.

`content-pack-view` and `exercise-view` are closed. The exercise view deliberately contains neither `:answer-key` nor `:grading`. `learning.content/learner-view` constructs the pack view through top-level and exercise allowlists, dropping unknown authoring metadata as well as answer keys. Offline practice packages may use `exercise-authoring`, but their results are marked provisional.

`learning.content/validate-pack` adds semantic checks for duplicate identities, versioned lesson references, registered exercise types, supported locales, difficulty references, answer choices, asset references, unique lesson positions, hint-track timing, and embedded animation-scene geometry/keyframes. These checks are shared by the JVM and Node CLIs and are covered by portable property-based tests.

Open asset metadata can record the engine, voice, rate, emphasis region, sample rate, model repository/revision/SHA-256, encoder, source-text SHA-256, prosody SHA-256, and review status in addition to the required license and optional file checksum/byte/duration fields. The French generator uses local MediaPipe TextToSpeech with Kokoro-82M and stable `audio-fr-kokoro-<digest>` IDs, not mutable titles. Prompt IDs hash NFC-normalized text plus rate/emphasis; reference IDs hash text plus their declared rate. Each reference uses the same rate as its corresponding prompt, while emphasis remains prompt-only. Engine- and prosody-specific IDs prevent stale caches when speed or emphasis changes. Pack tests independently recompute both digest forms and verify every MP3's file checksum, length, and model provenance.

An `:asset/kind :animation` may embed an `:animation/scene` instead of referencing an external model. The versioned descriptor contains a duration, background, camera, and recursive geometric objects with local position/rotation/scale and optional keyframes. Semantic validation requires unique object IDs, positive geometry dimensions, RGB hex colors, and strictly increasing keyframes bounded by zero and the scene duration. This keeps rendering independent of the learning topic while allowing each asset to carry its own checksum, license, caption reference, and static fallback. The current player samples keyframes from normalized authored-audio `currentTime`; reduced motion, missing audio clocks, and WebGL failure retain static presentation. The generator converts mathematically integral doubles to EDN integers so JVM and ClojureScript validation/learner-view outputs remain identical; fractional transforms are preserved.

## 3. Exercise examples

### 3.1 Localized reading exercise

```clojure
{:schema/version 1
 :exercise/id "7d4ee6f2-33f0-4f5f-94f0-52f6f2f20101"
 :exercise/version 1
 :exercise/type :reading/grapheme-recognition
 :locale "fr-FR"
 :prompt {:mode :audio-visual
          :grapheme "oi"
          :audio-asset/id "9dd37b52-0f6f-4f6f-94f0-52f6f2f20102"}
 :response {:modes [:voice :choice]
            :choices [{:choice/id "choice-oi"
                       :label/i18n {"fr-FR" {:text "oi"}}
                       :voice-aliases ["oi" "moi"]}
                      {:choice/id "choice-on"
                       :label/i18n {"fr-FR" {:text "on"}}
                       :voice-aliases ["on" "nom"]}]
            :voice {:max-duration-ms 5000
                    :accepted-locales ["fr-FR"]}}
 :answer-key {:choice-ids ["choice-oi"]
              :normalized-forms ["oi"]
              :phoneme-sequences [["w" "a"]]
              :reference-audio-asset/ids ["9dd37b52-0f6f-4f6f-94f0-52f6f2f20103"]}
 :grading {:method :constrained-phoneme-match
           :grader/version "reading-fr-1"
           :uncertain-threshold 0.65
           :case-sensitive? false}
 :presentation {:case :lower
                :font/id "font-fr-sans-regular"}
 :hints [{:hint/id "hint-oi-mouth"
          :animation-asset/id "animation-oi-mouth"
          :audio-asset/id "9dd37b52-0f6f-4f6f-94f0-52f6f2f20104"
          :locale "fr-FR"
          :caption/i18n {"fr-FR" {:text "Écoute et regarde la bouche."}}
          :sync {:master-clock :audio
                 :tracks [{:cue/id "mouth-close"
                           :start-ms 0
                           :end-ms 600
                           :animation/clip "close"}
                          {:cue/id "mouth-open"
                           :start-ms 600
                           :end-ms 1400
                           :animation/clip "open"}]}}]
 :difficulty {:distractor-count 1
              :timer-policy :untimed
              :hint-policy :available}}
```

The phoneme sequence is illustrative authoring data, not a universal French transcription. Each language pack declares its notation and reviewer. Thresholds belong to a validated grader/model version and must not be copied across languages without evaluation. `:voice-aliases` are exact provisional browser-transcript aliases, whereas `:normalized-forms` and `:phoneme-sequences` belong to the versioned production grading contract; one must not silently substitute for the other.

### 3.2 Mental-arithmetic exercise

```clojure
{:schema/version 1
 :exercise/id "7d4ee6f2-33f0-4f5f-94f0-52f6f2f20201"
 :exercise/version 1
 :exercise/type :math/mental-arithmetic
 :locale "en-GB"
 :prompt {:text/i18n {"en-GB" {:text "7 + 8"}}
          :audio-asset/id "9dd37b52-0f6f-4f6f-94f0-52f6f2f20202"}
 :response {:modes [:keypad]
            :keypad {:number-format :integer
                     :minimum -999
                     :maximum 999}}
 :answer-key {:numeric "15"}
 :grading {:method :exact-numeric
           :grader/version "math-integer-1"}
 :difficulty {:timer-policy :learner-adjustable
              :time-limit-ms 30000
              :hint-policy :available}}
```

A future voice adapter adds `:voice` to `:response/modes` and supplies numeric candidates to the same `:exact-numeric` grader. It does not replace the keypad or change the answer key.

## 4. Upload manifest

```clojure
{:schema/version 1
 :upload/id "f0f28f62-88f2-4f6f-94f0-52f6f2f20301"
 :owner/id "user-uuid"
 :content-pack {:content-pack/id "pack-uuid"
                :content-pack/version 1
                :content-pack/slug "fr-reading-basics"
                :default-locale "fr-FR"
                :supported-locales ["fr-FR"]}
 :manifest/sha-256 "hex-encoded-content-digest"
 :assets [{:asset/id "asset-uuid"
           :path "audio/oi-question.ogg"
           :media/mime "audio/ogg"
           :media/sha-256 "hex-encoded-asset-digest"
           :recording/consent {:given true :subjects ["author"]}
           :license {:license/id "license-uuid"
                     :license/name "All rights reserved; private use only"
                     :usage/rights {:private-use true :public-redistribution false}}}]
 :attestation {:owns-or-permitted true
               :recording-consent-confirmed true
               :accepted-at "2026-12-24T10:00:00Z"}
 :validation/status :quarantined}
```

The manifest may reference lessons and exercises inline or in versioned EDN/JSON files. Archive support, if added, requires explicit entry-count, compression-ratio, path-traversal, and nested-archive limits. The safest initial uploader accepts individual files plus a manifest rather than arbitrary archives.

## 5. Attempt and grade contracts

```clojure
(def grade
  [:map
   [:schema/version schema-version]
   [:grade/outcome [:enum :correct :incorrect :uncertain :unsupported]]
   [:grade/method non-empty-string]
   [:grade/grader-version non-empty-string]
   [:grade/confidence {:optional true} unit-interval]
   [:grade/candidates {:optional true}
    [:vector [:map [:value :any] [:confidence unit-interval]]]]
   [:grade/feedback {:optional true} localized-text]
   [:grade/model-versions {:optional true} [:map-of :keyword non-empty-string]]])

(def attempt
  [:map
   [:schema/version schema-version]
   [:attempt/id non-empty-string]
   [:user/id non-empty-string]
   [:content-pack/id non-empty-string]
   [:content-pack/version [:int {:min 1}]]
   [:lesson/id {:optional true} non-empty-string]
   [:exercise/id non-empty-string]
   [:exercise/version [:int {:min 1}]]
   [:attempt/started-at non-empty-string]
   [:attempt/completed-at {:optional true} non-empty-string]
   [:response :map]
   [:grade {:optional true} grade]
   [:hint-events {:optional true} [:vector :map]]
   [:timer {:optional true} :map]
   [:provenance [:map
                 [:processing-location [:enum :on-device :server :manual]]
                 [:offline-provisional? :boolean]
                 [:app/version non-empty-string]
                 [:schema/version schema-version]]]
   [:sync/status [:enum :local :pending :accepted :rejected :conflict]]])
```

A voice response contains structured recognition output and, only with explicit consent, an `:audio-asset/id`. It does not require permanent raw-audio storage. A keypad response contains the original canonical input string. Manual reviews record reviewer, reason, and prior grade as a new attempt revision/event rather than overwriting history.

The current static draft records local practice runs, attempts (selected choice, correctness, input method, response mode, points delta, retry flag, and timestamp), and per-lesson rules in DataScript synchronized to browser-local SQLite WASM (`JsStorageDb`, with a disclosed in-memory fallback); it stores no microphone audio or raw transcripts. See [ADR 0001]({{ '/docs/adr/0001-local-storage-and-core-architecture/' | relative_url }}) for the 5 MB / single-tab limits and migration path to IndexedDB/OPFS. Browser SpeechRecognition is provisional and provider-dependent: processing may be on-device or remote. Production attempts must declare the actual processing location, recognizer/model versions, alternatives, confidence, and retention consent rather than inferring them from the presence of a microphone button.

## 6. Game, credit, and ranking contracts

```clojure
(def game-session
  [:map
   [:schema/version schema-version]
   [:game-session/id non-empty-string]
   [:user/id non-empty-string]
   [:game/id non-empty-string]
   [:game/version non-empty-string]
   [:game/seed non-empty-string]
   [:reward-rule/version non-empty-string]
   [:session/status [:enum :started :completed :abandoned :rejected :verified]]
   [:session/started-at non-empty-string]
   [:session/ended-at {:optional true} non-empty-string]
   [:session/score {:optional true} [:int {:min 0}]]
   [:session/command-digest {:optional true} non-empty-string]
   [:validation/status [:enum :pending :verified :rejected]]])

(defn- present-string? [value]
  (and (string? value) (seq value)))

(defn ledger-entry-valid? [entry]
  (if-not (map? entry)
    false
    (let [delta (:entry/delta entry)
          kind (:entry/kind entry)]
      (if-not (number? delta)
        false
        (and (nonzero? delta)
             (case kind
               :reward (and (pos? delta) (present-string? (:game-session/id entry)))
               :reversal (and (neg? delta) (present-string? (:reverses/entry-id entry)))
               :manual-adjustment
               (present-string? (:audit/actor-id entry))
               false))))))

(def credit-ledger-entry
  [:and
   [:map
    [:schema/version schema-version]
    [:ledger-entry/id non-empty-string]
    [:user/id non-empty-string]
    [:entry/kind [:enum :reward :reversal :manual-adjustment]]
    [:entry/delta nonzero-int]
    [:entry/reason non-empty-string]
    [:rule/version {:optional true} non-empty-string]
    [:game-session/id {:optional true} non-empty-string]
    [:idempotency/key non-empty-string]
    [:reverses/entry-id {:optional true} non-empty-string]
    [:audit/actor-id {:optional true} non-empty-string]
    [:created-at non-empty-string]]
   [:fn ledger-entry-valid?]])

(def leaderboard-entry
  [:map
   [:schema/version schema-version]
   [:leaderboard/scope non-empty-string]
   [:leaderboard/period non-empty-string]
   [:leaderboard/metric [:enum :learning-mastery :game-score]]
   [:user/id non-empty-string]
   [:display/pseudonym non-empty-string]
   [:entry/value :int]
   [:entry/verified? :boolean]
   [:entry/updated-at non-empty-string]])
```

A reward has a positive delta and a game-session reference; a reversal has a negative delta and references the original entry. Zero-delta entries are invalid. Manual adjustment requires a privileged, audited server workflow and is not available through the client API. The CLJC schema enforces these rules with `ledger-entry-valid?`, and the PBT suite tests valid entries and mutated invalid entries.

## 7. Server storage

PostgreSQL stores relational integrity and authoritative state. Open, versioned subject-specific documents use JSONB only after Malli validation; they are not an escape hatch around required relational references.

| Table | Important columns/constraints |
| --- | --- |
| `content_packs` | `(id, version)` primary key; owner, slug, visibility, status, default locale, manifest digest, license, timestamps. |
| `lessons` | `(pack_id, pack_version, id)` primary key; position, localized metadata JSONB, completion rule JSONB. |
| `exercises` | `(pack_id, pack_version, id, version)` primary key; type, locale, prompt/response JSONB, server-only answer key JSONB, grading JSONB. |
| `lesson_exercises` | Lesson/exercise foreign keys including exercise version, position, optional difficulty profile; unique lesson position. |
| `assets` | ID, pack reference where applicable, kind, MIME, byte count, digest, storage key, locale, license JSONB, moderation status; unique digest within pack. |
| `difficulty_profiles` | Pack reference, ID, case/font/distractor/response/timer/hint fields and open metadata JSONB. |
| `upload_batches` | ID, owner, status, manifest digest, attestation, rejection reason, created/updated timestamps. |
| `attempts` | UUID primary key; user, immutable pack/exercise references, response JSONB, grade JSONB, provenance, sync status, timestamps. |
| `attempt_events` | Append-only hint/timer/review events; attempt foreign key, sequence number, event JSONB; unique `(attempt_id, sequence)`. |
| `game_sessions` | UUID primary key; user, game/rule versions, seed, status, score, command digest, validation state, timestamps. |
| `credit_ledger` | UUID primary key; user, kind, delta, reason, rule/session references, idempotency key, reversal reference, timestamp. |
| `wallet_balances` | User primary key, non-negative balance, projection version; updated in the same transaction as ledger insertion. |
| `leaderboard_entries` | `(scope, period, metric, user_id)` primary key; pseudonym, integer value, verified flag, updated timestamp. |
| `model_artifacts` | Model ID/version, task, modality, locales, artifact digest, byte count, license, hardware support, status. |
| `sync_receipts` | User/device/command/idempotency identity, result, received timestamp; unique idempotency scope. |

Required database rules include:

- Unique `(user_id, idempotency_key)` on `credit_ledger` and a unique rewarded `game_session_id` for reward entries.
- A transaction inserts the ledger entry and updates the wallet while holding the appropriate user wallet lock; concurrent completions cannot double-spend or double-reward.
- Attempt and published-content foreign keys include the content and exercise versions.
- Answer-key columns are accessible only through authorized authoring/grading services, never through learner content-view queries.
- Leaderboard rows reference verified source state and can be rebuilt without mutating attempts or the ledger.
- Deletion requests propagate to media, derived projections, caches, and backups according to a documented retention schedule.

## 8. Local storage and synchronization

IndexedDB databases are versioned and contain:

- `content-packs`: downloaded immutable packs and their local revision.
- `assets`: media blobs or Cache Storage keys keyed by asset ID and digest.
- `attempts`: local attempts and sync status.
- `outbox`: commands awaiting acknowledgement, ordered by creation but retried independently.
- `settings`: per-field revision, device ID, and updated timestamp.
- `tombstones`: deleted local IDs that must propagate.
- `game-sessions`: local deterministic command logs and pending reward state.
- `model-artifacts`: model metadata, checksum, download state, and cache key.

```clojure
{:schema/version 1
 :command/id "command-uuid"
 :command/type :attempt/create
 :device/id "device-uuid"
 :user/id "user-uuid"
 :idempotency/key "attempt-uuid"
 :payload {:attempt/id "attempt-uuid"}
 :created-at "2026-12-24T10:00:00Z"}
```

The server stores a receipt before applying side effects wherever possible and returns the same receipt on retries. Content versions and attempts are immutable. Settings merge per field using `(revision, device-id)` ordering; deletions win through tombstones. Ledger entries, verified game sessions, and published leaderboard entries never use last-writer-wins. A rejected sync retains the local record, exposes a non-sensitive error, and never silently marks it accepted.

## 9. Service commands and queries

| Operation | Minimum contract |
| --- | --- |
| `upload/create` | Owner, manifest, asset descriptors, attestation; returns quarantined upload ID. |
| `upload/complete` | Validates all assets and creates an immutable draft pack version. |
| `pack/publish` | Authorized review/publish transition; never mutates an already published version. |
| `attempt/submit` | Idempotency key, exercise version, response, provenance; returns authoritative grade for online mode. |
| `sync/submit` | Versioned command envelope; returns per-command receipts without duplicate side effects. |
| `game-session/start` | Game/rule version and server nonce; returns expiry and session ID. |
| `game-session/complete` | Command log/digest, duration, final state; validates then posts at most one reward. |
| `leaderboard/query` | Scope, period, metric, eligibility and visibility filters; returns only approved public fields. |
| `privacy/export` | Authenticated export of learner data and media references. |
| `privacy/delete` | Authenticated deletion workflow with tombstones and derived-data cleanup. |

## 10. Invariants and evolution

1. A published pack version and a completed attempt are immutable.
2. Every versioned exercise reference resolves to exactly one exercise, registered type, and compatible grader.
3. Every correct choice ID and asset reference resolves within the same pack version or an explicitly versioned shared library.
4. Every locale fallback and every required caption/static alternative resolves.
5. A graded attempt records grader version and processing location; an ML-assisted grade also records model versions.
6. A learner client cannot set a wallet balance, verify its own game session, or publish a public pack.
7. A reward is idempotent, capped by its rule, and linked to one verified game session.
8. Pending offline rewards do not affect spendable balance or public rankings.
9. Raw audio is absent unless separate consent and retention metadata are present.
10. Adding optional fields is backward-compatible; changing meaning, ID semantics, grading, or reward rules requires a new schema/rule version and migration plan.

Schema changes ship with migration tests, old-version fixtures, CLJ/CLJS round-trip tests, and generative tests. Reward and grader changes are versioned independently from transport schema changes so historical attempts remain interpretable.
