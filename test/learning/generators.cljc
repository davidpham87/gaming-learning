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
                                 :rule/version "reward-1")))))

(def scoring-rule
  (gen/let [correct-points (gen/choose 1 100)
            mistake-points (gen/choose -100 -1)
            completion-bonus (gen/choose 0 100)
            time-bonus-per-second (gen/choose 0 10)
            timed? gen/boolean
            time-limit-ms (gen/choose 1000 120000)]
    (gen/return
     (cond-> {:correct-points correct-points
              :mistake-points mistake-points
              :completion-bonus completion-bonus
              :time-bonus-per-second time-bonus-per-second}
       timed? (assoc :time-limit-ms time-limit-ms)))))

(defn- scored-exercise [index]
  {:exercise/id (str "ex-" index)
   :exercise/version 1
   :answer-key {:choice-ids [(str "correct-" index)]}})

(def scored-pack
  (gen/let [rule scoring-rule
            retry? gen/boolean
            requires-start? gen/boolean
            num-exercises (gen/choose 1 4)]
    (gen/return
     (let [exercises (mapv scored-exercise (range num-exercises))
           refs (mapv (fn [i]
                        {:exercise/id (str "ex-" i)
                         :exercise/version 1
                         :position i})
                      (range num-exercises))
           lesson (cond-> {:lesson/id "lesson-scored"
                           :scoring rule
                           :exercise-refs refs
                           :completion-rule {:required-correct num-exercises}}
                    retry? (assoc :retry-on-error? true)
                    requires-start? (assoc :playback {:requires-start? true}))]
       {:lessons [lesson]
        :exercises exercises}))))

(def session-command
  (gen/one-of
   [(gen/tuple (gen/return :start-lesson) (gen/choose 0 200000))
    (gen/tuple (gen/return :answer) gen/boolean (gen/choose 0 200000))
    (gen/tuple (gen/return :advance) (gen/choose 0 200000))
    (gen/return [:retry])
    (gen/tuple (gen/return :tick) (gen/choose 0 200000))]))

(def arbitrary-string
  (gen/one-of
   [gen/string
    gen/string-alphanumeric
    (gen/fmap (fn [parts] (apply str parts))
              (gen/vector (gen/elements [" " "  " "\t" "\n" "..." "!!!" "«»"
                                          "É" "è" "À" "ç" "'" "\"" "(" ")"
                                          "[" "]" "{" "}" "/" "\\" "|" "_"
                                          "+" "-" "a" "B" "c" "D" "1" "2"])
                          0 30))]))
