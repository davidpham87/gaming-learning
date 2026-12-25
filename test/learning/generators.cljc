(ns learning.generators
  (:require [clojure.test.check.generators :as gen]))

(def registered-types
  #{:reading/grapheme-recognition :math/mental-arithmetic :topic/custom})

(def non-empty-string
  (gen/fmap #(str "text-" %) gen/string-alphanumeric))

(def id
  (gen/fmap #(str "id-" %) gen/string-alphanumeric))

(def locale
  (gen/elements ["en-GB" "fr-FR"]))

(def exercise-type
  (gen/elements registered-types))

(def exercise
  (gen/let [exercise-id id
            exercise-version (gen/choose 1 20)
            type exercise-type
            exercise-locale locale]
    (gen/return
     {:schema/version 1
      :exercise/id exercise-id
      :exercise/version exercise-version
      :exercise/type type
      :locale exercise-locale
      :prompt {}
      :response {}
      :answer-key {}
      :grading {}
      :hints []})))

(def license-value
  {:license/id "license-test"
   :license/name "Test license"
   :usage/rights {:private-use true}})

(defn make-pack [exercises]
  (let [exercises (mapv (fn [index item]
                          (assoc item :exercise/id (str "exercise-" index)))
                        (range)
                        exercises)]
    {:schema/version 1
     :content-pack/id "pack-generated"
     :content-pack/version 1
     :content-pack/slug "generated-pack"
     :title/i18n {"en-GB" {:text "Generated pack"}}
     :owner/id "owner-generated"
     :default-locale "en-GB"
     :supported-locales ["en-GB" "fr-FR"]
     :visibility :private
     :status :draft
     :license license-value
     :lessons (if (seq exercises)
                [{:schema/version 1
                  :lesson/id "lesson-generated"
                  :title/i18n {"en-GB" {:text "Generated lesson"}}
                  :exercise-refs (mapv (fn [index item]
                                         {:exercise/id (:exercise/id item)
                                          :exercise/version (:exercise/version item)
                                          :position index})
                                       (range)
                                       exercises)
                  :completion-rule {}}]
                [])
     :exercises exercises
     :assets []
     :difficulty-profiles []}))

(def pack
  (gen/let [exercises (gen/vector exercise 0 5)]
    (gen/return (make-pack exercises))))

(def non-empty-pack
  (gen/let [exercises (gen/vector exercise 1 5)]
    (gen/return (make-pack exercises))))

(def localized-text-value
  (gen/let [text non-empty-string]
    (gen/return {:text text})))

(def localized-text
  (gen/fmap (fn [entries] (into {} entries))
            (gen/vector (gen/tuple locale localized-text-value) 1 4)))

(def ledger-entry
  (gen/let [kind (gen/elements [:reward :reversal :manual-adjustment])
            delta (case kind
                    :reward (gen/choose 1 1000)
                    :reversal (gen/choose -1000 -1)
                    :manual-adjustment (gen/such-that #(not (zero? %))
                                                      (gen/choose -1000 1000)
                                                      100))]
    (gen/return
     (cond-> {:schema/version 1
              :ledger-entry/id "ledger-generated"
              :user/id "user-generated"
              :entry/kind kind
              :entry/delta delta
              :entry/reason "Generated test entry"
              :idempotency/key "idempotency-generated"
              :created-at "2026-12-24T10:00:00Z"}
       (= kind :reward) (assoc :game-session/id "session-generated"
                               :rule/version "reward-1")
       (= kind :reversal) (assoc :reverses/entry-id "ledger-original"
                                 :rule/version "reward-1")
       (= kind :manual-adjustment) (assoc :audit/actor-id "admin-generated")))))
