(ns learning.reading-test
  (:require [clojure.test :refer [deftest is]]
            [learning.reading :as reading]))

(def exercise
  {:exercise/type reading/exercise-type
   :locale "fr-FR"
   :prompt {:grapheme "oi"
            :instruction/i18n {"fr-FR" {:text "Quel son ?"}}
            :speech-text "o i"}
   :response {:choices [{:choice/id "wa"
                         :label/i18n {"fr-FR" {:text "/wa/"}}}]}
   :answer-key {:choice-ids ["wa"]
                :reference-answer {:text "oi"
                                   :speech-text "moi"
                                   :locale "fr-FR"
                                   :audio-engine :browser-tts}}})

(def pack {:exercises [exercise]})

(def sound-exercise
  (-> exercise
      (assoc :presentation
             {:sound-choices [{:choice/id "oi-sound" :label "oi · OI" :grapheme "oi"}
                              {:choice/id "ou-sound" :label "ou · OU" :grapheme "ou"}]})
      (assoc-in [:answer-key :sound-choice-ids] ["oi-sound"])
      (assoc-in [:answer-key :expected :grapheme] "oi")))

(def sound-pack {:exercises [sound-exercise]})

(defn- error-codes [value required?]
  (set (map :code (reading/pack-errors value required?))))

(deftest reading-text-and-grading-helpers
  (is (= "Quel son ?" (reading/localized-text
                       {"fr-FR" {:text "Quel son ?"}} "fr-FR")))
  (is (= "/wa/" (reading/choice-label
                 (first (get-in exercise [:response :choices])) "fr-FR")))
  (is (reading/correct-choice? exercise "wa"))
  (is (false? (reading/correct-choice? exercise "o")))
  (is (= "o i" (reading/prompt-speech-text exercise)))
  (is (= "moi" (reading/reference-speech-text exercise)))
  (is (= "oi" (reading/reference-speech-text
               (assoc-in exercise [:answer-key :reference-answer :speech-text] nil)))))

(deftest valid-reference-answer-passes-required-validation
  (is (empty? (reading/pack-errors pack true))))

(deftest reference-answer-is-optional-for-legacy-packs
  (let [legacy (assoc-in pack [:exercises 0 :answer-key] {})]
    (is (empty? (reading/pack-errors legacy false)))
    (is (contains? (error-codes legacy true)
                   :reading/missing-reference-answer))))

(deftest invalid-reference-metadata-is-rejected
  (let [wrong-locale (assoc-in pack
                               [:exercises 0 :answer-key :reference-answer :locale]
                               "en-GB")
        wrong-engine (assoc-in pack
                               [:exercises 0 :answer-key :reference-answer :audio-engine]
                               :cloud-tts)]
    (is (contains? (error-codes wrong-locale true) :reading/locale-mismatch))
    (is (contains? (error-codes wrong-engine true)
                   :reading/unsupported-audio-engine))))

(deftest required-prompt-speech-text-is-checked
  (let [missing-prompt (assoc-in pack [:exercises 0 :prompt] {})]
    (is (contains? (error-codes missing-prompt true)
                   :reading/missing-prompt-speech-text))))

(deftest sound-mode-uses-its-own-deterministic-answer-key
  (is (= ["wa"] (reading/correct-choice-ids exercise :sound->grapheme)))
  (is (= ["oi-sound"] (reading/correct-choice-ids sound-exercise :sound->grapheme)))
  (is (reading/correct-choice? sound-exercise "oi-sound" :sound->grapheme))
  (is (false? (reading/correct-choice? sound-exercise "wa" :sound->grapheme)))
  (is (empty? (reading/pack-errors sound-pack true))))

(deftest invalid-sound-choice-metadata-is-rejected
  (let [missing-answer (assoc-in sound-pack
                                 [:exercises 0 :answer-key :sound-choice-ids]
                                 ["missing"])
        wrong-grapheme (assoc-in sound-pack
                                 [:exercises 0 :presentation :sound-choices 0 :grapheme]
                                 "ou")
        duplicate-ids (assoc-in sound-pack
                                [:exercises 0 :presentation :sound-choices 1 :choice/id]
                                "oi-sound")]
    (is (contains? (error-codes missing-answer true)
                   :reading/missing-sound-answer))
    (is (contains? (error-codes wrong-grapheme true)
                   :reading/sound-answer-mismatch))
    (is (contains? (error-codes duplicate-ids true)
                   :reading/duplicate-sound-choice))))
