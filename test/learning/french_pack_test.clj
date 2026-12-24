(ns learning.french-pack-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is]]
            [learning.cli :as cli]
            [learning.content :as content]
            [learning.reading :as reading]))

(def pack
  (edn/read-string (slurp "docs/packs/french-foundations.edn")))

(defn- exercise-for [reference]
  (some (fn [exercise]
          (when (and (= (:exercise/id reference) (:exercise/id exercise))
                     (= (:exercise/version reference) (:exercise/version exercise)))
            exercise))
        (:exercises pack)))

(deftest french-pack-passes-all-validation
  (is (empty? (content/validate-pack pack cli/default-exercise-types)))
  (is (empty? (reading/pack-errors pack true)))
  (is (:ok (cli/execute {:command :pack/validate :pack pack}))))

(deftest curriculum-teaches-graphemes-before-short-words
  (is (= 3 (count (:lessons pack))))
  (is (= 12 (count (:exercises pack))))
  (let [foundation (first (:lessons pack))
        taught (set (map (fn [reference]
                           (get-in (exercise-for reference) [:prompt :grapheme]))
                         (:exercise-refs foundation)))
        word-exercises (filter #(= :word-sound (get-in % [:prompt :mode]))
                               (:exercises pack))]
    (is (= 6 (count word-exercises)))
    (is (every? #(<= (count (get-in % [:prompt :word])) 4) word-exercises))
    (doseq [lesson (rest (:lessons pack))
            reference (:exercise-refs lesson)]
      (is (contains? taught (get-in (exercise-for reference) [:prompt :grapheme]))))))

(deftest every-answer-has-local-browser-tts-metadata
  (is (every? #(= "fr-FR" (:locale %)) (:exercises pack)))
  (is (every? #(= :browser-tts
                  (get-in % [:answer-key :reference-answer :audio-engine]))
              (:exercises pack)))
  (is (every? #(seq (reading/reference-speech-text %)) (:exercises pack))))

(deftest only-the-first-lesson-uses-immersive-automatic-playback
  (let [[foundation & remaining] (:lessons pack)]
    (is (= {:immersive? true
            :auto-prompt? true
            :auto-reference? true
            :auto-advance-ms 2500}
           (:playback foundation)))
    (is (every? (comp nil? :playback) remaining))))

(deftest learner-view-still-redacts-answer-keys
  (let [result (cli/execute {:command :pack/view :pack pack})]
    (is (:ok result))
    (is (every? #(not (contains? % :answer-key))
                (get-in result [:value :exercises])))))
