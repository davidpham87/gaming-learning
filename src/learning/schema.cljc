(ns learning.schema
  (:require [clojure.string :as str]
            [malli.core :as m]
            [malli.error :as me]))

(def version 1)

(def non-empty-string [:string {:min 1}])
(def schema-version [:int {:min 1}])
(def locale non-empty-string)
(def asset-id non-empty-string)

(defn nonzero? [value]
  (and (number? value) (not (zero? value))))

(def nonzero-int [:and :int [:fn nonzero?]])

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
   [:exercise/version schema-version]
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
   [:exercise/version schema-version]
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
      [:exercise/version schema-version]
      [:position [:int {:min 0}]]
      [:difficulty/id {:optional true} non-empty-string]]]]
   [:completion-rule :map]])

(def content-pack
  [:map
   [:schema/version schema-version]
   [:content-pack/id non-empty-string]
   [:content-pack/version schema-version]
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
   [:content-pack/version schema-version]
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
   [:content-pack/version schema-version]
   [:lesson/id {:optional true} non-empty-string]
   [:exercise/id non-empty-string]
   [:exercise/version schema-version]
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
  (and (string? value) (not (str/blank? value))))

(defn ledger-entry-valid? [entry]
  (if-not (map? entry)
    false
    (let [delta (:entry/delta entry)
          kind (:entry/kind entry)]
      (if-not (number? delta)
        false
        (and (nonzero? delta)
             (case kind
               :reward
               (and (pos? delta) (present-string? (:game-session/id entry)))

               :reversal
               (and (neg? delta) (present-string? (:reverses/entry-id entry)))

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

(def sync-command
  [:map
   [:schema/version schema-version]
   [:command/id non-empty-string]
   [:command/type :keyword]
   [:device/id non-empty-string]
   [:user/id non-empty-string]
   [:idempotency/key non-empty-string]
   [:payload :any]
   [:created-at non-empty-string]])

(defn valid? [schema value]
  (m/validate schema value))

(defn explain [schema value]
  (some-> (m/explain schema value) me/humanize))

(defn valid-exercise-authoring? [value]
  (valid? exercise-authoring value))

(defn valid-exercise-view? [value]
  (valid? exercise-view value))

(defn valid-content-pack? [value]
  (valid? content-pack value))

(defn valid-content-pack-view? [value]
  (valid? content-pack-view value))

(defn valid-learner-rules? [value]
  (valid? learner-rules value))

(defn valid-attempt? [value]
  (valid? attempt value))

(defn valid-game-session? [value]
  (valid? game-session value))

(defn valid-credit-ledger-entry? [value]
  (valid? credit-ledger-entry value))

(defn valid-leaderboard-entry? [value]
  (valid? leaderboard-entry value))

(defn valid-sync-command? [value]
  (valid? sync-command value))
