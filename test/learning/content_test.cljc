(ns learning.content-test
  (:require [clojure.test :refer [deftest is]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [learning.content :as content]
            [learning.generators :as generators]
            [learning.schema :as schema]))

(defn- error-codes [pack]
  (set (map :code (content/validate-pack pack generators/registered-types))))

(defn- missing-asset-error [pack]
  (first (filter #(= :missing-asset (:code %))
                 (content/validate-pack pack generators/registered-types))))

(defspec valid-packs-have-no-semantic-errors 100
  (prop/for-all [pack generators/pack]
    (empty? (content/validate-pack pack generators/registered-types))))

(defspec broken-lesson-reference-is-detected 100
  (prop/for-all [pack generators/non-empty-pack]
    (let [broken (assoc-in pack [:lessons 0 :exercise-refs 0 :exercise/id] "missing")]
      (contains? (error-codes broken) :missing-exercise))))

(defspec unregistered-type-is-detected 100
  (prop/for-all [pack generators/non-empty-pack]
    (let [broken (assoc-in pack [:exercises 0 :exercise/type] :topic/unregistered)]
      (contains? (error-codes broken) :unregistered-exercise-type))))

(defspec missing-asset-reference-is-detected 100
  (prop/for-all [pack generators/non-empty-pack]
    (let [broken (assoc-in pack [:exercises 0 :prompt :audio-asset/id] "missing-asset")
          error (missing-asset-error broken)]
      (= [:exercises 0 :prompt :audio-asset/id] (:path error)))))

(defspec pack-level-asset-reference-is-detected 100
  (prop/for-all [pack generators/pack]
    (let [broken (assoc-in pack [:title/i18n "en-GB" :audio-asset/id] "missing-title-audio")
          error (missing-asset-error broken)]
      (= [:title/i18n "en-GB" :audio-asset/id] (:path error)))))

(defspec vector-asset-reference-path-is-detected 100
  (prop/for-all [pack generators/non-empty-pack]
    (let [broken (assoc-in pack
                           [:exercises 0 :answer-key :reference-audio-asset/ids]
                           ["missing-reference-audio"])
          error (missing-asset-error broken)]
      (= [:exercises 0 :answer-key :reference-audio-asset/ids 0]
         (:path error)))))

(defspec invalid-hint-timing-is-detected 100
  (prop/for-all [pack generators/non-empty-pack]
    (let [broken (assoc-in pack [:exercises 0 :hints]
                           [{:hint/id "hint-1"
                             :animation-asset/id "animation-1"
                             :locale "en-GB"
                             :sync {:master-clock :audio
                                    :tracks [{:cue/id "cue-1"
                                              :start-ms 10
                                              :end-ms 5
                                              :animation/clip "clip"}]}}])]
      (contains? (error-codes broken) :invalid-hint-timing))))

(defspec playback-delay-bounds-are-enforced 100
  (prop/for-all [pack generators/non-empty-pack
                 delay (gen/choose -100 60100)]
    (let [candidate (assoc-in pack [:lessons 0 :playback]
                              {:immersive? true
                               :auto-prompt? true
                               :auto-reference? true
                               :auto-advance-ms delay})]
      (if (<= 500 delay 60000)
        (empty? (content/validate-pack candidate generators/registered-types))
        (contains? (error-codes candidate) :schema/invalid)))))

(defspec learner-view-is-valid-and-redacted 100
  (prop/for-all [pack generators/pack]
    (let [view (content/learner-view pack)]
      (and (schema/valid-content-pack-view? view)
           (empty? (content/validate-view view))
           (every? #(not (contains? % :answer-key)) (:exercises view))
           (every? #(contains? % :answer-key) (:exercises pack))))))

(defspec learner-view-drops-unknown-metadata 100
  (prop/for-all [pack generators/non-empty-pack]
    (let [pack (assoc pack :authoring/metadata {:internal true})
          pack (assoc-in pack [:exercises 0 :authoring/metadata] {:internal true})
          view (content/learner-view pack)]
      (and (not (contains? view :authoring/metadata))
           (every? #(not (contains? % :authoring/metadata)) (:exercises view))))))

(deftest animation-assets-require-an-embedded-scene
  (let [pack (assoc-in (generators/make-pack []) [:assets]
                       [{:schema/version 1
                         :asset/id "animation-missing-scene"
                         :asset/kind :animation
                         :asset/role :word-hint
                         :media/mime "application/vnd.gaming-learning.scene+edn"
                         :license generators/license-value}])]
    (is (contains? (error-codes pack) :animation/missing-scene))))

(defspec learner-view-schema-rejects-unknown-top-level-fields 100
  (prop/for-all [pack generators/pack]
    (let [view (content/learner-view pack)]
      (and (schema/valid-content-pack-view? view)
           (not (schema/valid-content-pack-view?
                 (assoc view :authoring/metadata {})))))))


;; ---------------------------------------------------------------------------
;; Genuine cross-cutting invariants.
;; ---------------------------------------------------------------------------

(defspec validation-is-deterministic 100
  (prop/for-all [pack generators/pack]
    (= (content/validate-pack pack generators/registered-types)
       (content/validate-pack pack generators/registered-types))))

(defspec schema-invalid-packs-report-schema-error 100
  (prop/for-all [pack generators/pack
                 key (gen/elements [:schema/version
                                    :content-pack/id
                                    :content-pack/version
                                    :exercises
                                    :lessons
                                    :assets])]
    (let [broken (dissoc pack key)]
      (if (schema/valid-content-pack? broken)
        true
        (contains? (error-codes broken) :schema/invalid)))))

(defspec learner-view-never-leaks-answer-keys-even-for-invalid-packs 100
  (prop/for-all [pack generators/pack
                 key (gen/elements [:schema/version :content-pack/id :exercises])]
    (let [broken (dissoc pack key)
          view (content/learner-view broken)]
      (every? #(not (contains? % :answer-key)) (:exercises view)))))
