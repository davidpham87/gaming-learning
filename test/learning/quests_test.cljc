(ns learning.quests-test
  (:require [clojure.test :refer [deftest is]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [learning.quests :as quests]
            [learning.reading :as reading]
            [learning.session :as session]))

(defn- make-lesson [n]
  {:lesson/id "l-test"
   :scoring {:correct-points 10 :mistake-points -3 :time-limit-ms 60000}
   :exercise-refs (mapv (fn [i]
                          {:exercise/id (str "ex-" i)
                           :exercise/version 1
                           :position i})
                        (range n))
   :completion-rule {:required-correct n}})

(defspec quests-partition-all-refs-in-order 100
  (prop/for-all [n (gen/choose 0 40)
                 size (gen/choose 1 12)]
    (let [lesson (make-lesson n)
          items (quests/lesson-quests lesson size)
          flattened (vec (mapcat :quest/exercise-refs items))]
      (and (= (:exercise-refs lesson) flattened)
           (every? #(<= (count (:quest/exercise-refs %)) size) items)))))

(deftest quest-pack-slices-refs-and-floors-timer
  (let [pack {:lessons [(make-lesson 26)]}
        sliced (quests/quest-pack pack 0 1 6)
        lesson (get-in sliced [:lessons 0])]
    (is (= 6 (count (:exercise-refs lesson))))
    (is (= "ex-6" (get-in lesson [:exercise-refs 0 :exercise/id])))
    (is (= 6 (get-in lesson [:completion-rule :required-correct])))
    (is (>= (get-in lesson [:scoring :time-limit-ms])
            quests/min-time-limit-ms))))

(deftest review-pack-contains-only-missed-exercises-untimed
  (let [pack {:lessons [(make-lesson 3)]
              :exercises (mapv (fn [i]
                                 {:exercise/id (str "ex-" i)
                                  :exercise/version 1
                                  :answer-key {:choice-ids ["ok"]}})
                               (range 3))}
        s0 (session/start)
        s1 (session/answer pack s0 "wrong")
        s2 (session/advance pack s1)
        s3 (session/answer pack s2 "ok")
        review (quests/review-pack pack s3)]
    (is (= ["ex-0"]
           (map :exercise/id (get-in review [:lessons 0 :exercise-refs]))))
    (is (true? (get-in review [:lessons 0 :retry-on-error?])))
    (is (nil? (get-in review [:lessons 0 :scoring])))
    (is (nil? (quests/review-pack pack (session/answer pack s0 "ok"))))))

(deftest discovery-labels-replace-raw-ipa
  (is (= "ch" (reading/display-choice-label {:label "/ʃ/"} "fr-FR" true)))
  (is (= "oi" (reading/display-choice-label {:label "/wa/"} "fr-FR" true)))
  (is (= "in · ain" (reading/display-choice-label {:label "/ɛ̃/"} "fr-FR" true)))
  (is (= "/ʃ/" (reading/display-choice-label {:label "/ʃ/"} "fr-FR" false)))
  (is (= "A · a" (reading/display-choice-label {:label "A · a"} "fr-FR" true))))
