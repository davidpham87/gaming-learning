(ns learning.reading-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [learning.generators :as generators]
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

(def voice-choices
  [{:choice/id "close" :label "/y/" :voice-aliases ["u" "lu" "lune"]}
   {:choice/id "open" :label "/ɥ/" :voice-aliases ["ui" "huit" "lui"]}
   {:choice/id "acute" :label "/e/" :voice-aliases ["é" "été"]}])

(deftest voice-matching-normalizes-case-punctuation-and-whitespace-only
  (is (= "é tè lu" (reading/normalize-voice-text "  É, tè... LU! ")))
  (is (= "close" (:choice/id (reading/matching-voice-choice
                              voice-choices [" LUNE! "]))))
  (is (= "acute" (:choice/id (reading/matching-voice-choice
                              voice-choices ["inconnu" " Été. "]))))
  (is (nil? (reading/matching-voice-choice voice-choices ["lus"])))
  (is (nil? (reading/matching-voice-choice voice-choices [""])))
  (is (nil? (reading/matching-voice-choice voice-choices [nil 42]))))

(deftest ambiguous-voice-alternatives-never-choose-an-answer
  (is (nil? (reading/matching-voice-choice voice-choices ["lune" "huit"])))
  (is (nil? (reading/matching-voice-choice
             [{:choice/id "one" :voice-aliases ["même"]}
              {:choice/id "two" :voice-aliases ["MÊME!]"]}]
             ["même"])))
  (is (nil? (reading/matching-voice-choice
             [{:choice/id "duplicate" :voice-aliases ["même"]}
              {:choice/id "duplicate" :voice-aliases ["même"]}]
             ["même"]))))

(deftest incomplete-blank-and-ambiguous-voice-aliases-are-rejected
  (let [with-aliases (assoc-in pack [:exercises 0 :response :choices]
                               voice-choices)
        incomplete (assoc-in with-aliases [:exercises 0 :response :choices 2]
                             {:choice/id "acute" :label "/e/"})
        blank (assoc-in with-aliases [:exercises 0 :response :choices 0 :voice-aliases]
                        ["u" " !!! "])
        non-string (assoc-in with-aliases
                             [:exercises 0 :response :choices 0 :voice-aliases]
                             ["u" 42])
        empty-aliases (assoc-in with-aliases
                                [:exercises 0 :response :choices 0 :voice-aliases]
                                [])
        nil-aliases (assoc-in with-aliases
                              [:exercises 0 :response :choices 0 :voice-aliases]
                              nil)
        scalar-aliases (assoc-in with-aliases
                                 [:exercises 0 :response :choices 0 :voice-aliases]
                                 "u")
        ambiguous (assoc-in with-aliases
                            [:exercises 0 :response :choices 1 :voice-aliases]
                            ["ui" " LUNE! "])]
    (is (empty? (reading/pack-errors with-aliases true)))
    (is (contains? (error-codes incomplete true)
                   :reading/incomplete-voice-aliases))
    (is (contains? (error-codes blank true) :reading/invalid-voice-alias))
    (is (contains? (error-codes non-string true) :reading/invalid-voice-alias))
    (is (contains? (error-codes empty-aliases true) :reading/invalid-voice-alias))
    (is (contains? (error-codes nil-aliases true) :reading/invalid-voice-alias))
    (is (contains? (error-codes scalar-aliases true) :reading/invalid-voice-alias))
    (is (contains? (error-codes ambiguous true)
                   :reading/ambiguous-voice-alias))))


;; ---------------------------------------------------------------------------
;; Normalization invariants: these hold for ANY input string.
;; ---------------------------------------------------------------------------

(defspec normalize-voice-text-is-idempotent 200
  (prop/for-all [s generators/arbitrary-string]
    (= (reading/normalize-voice-text s)
       (reading/normalize-voice-text (reading/normalize-voice-text s)))))

(defspec normalize-voice-text-handles-non-strings 100
  (prop/for-all [v (gen/one-of [(gen/return nil)
                                (gen/choose 0 1000)
                                (gen/return :keyword)
                                (gen/return true)])]
    (= "" (reading/normalize-voice-text v))))

(defspec normalize-voice-text-output-is-lowercase 200
  (prop/for-all [s generators/arbitrary-string]
    (let [normalized (reading/normalize-voice-text s)]
      (= normalized (str/lower-case normalized)))))

(defspec normalize-voice-text-has-no-leading-or-trailing-whitespace 200
  (prop/for-all [s generators/arbitrary-string]
    (let [normalized (reading/normalize-voice-text s)]
      (= normalized (str/trim normalized)))))

(defspec normalize-voice-text-has-no-consecutive-whitespace 200
  (prop/for-all [s generators/arbitrary-string]
    (let [normalized (reading/normalize-voice-text s)]
      (not (str/includes? normalized "  ")))))

(defspec normalize-voice-text-removes-targeted-punctuation 200
  (prop/for-all [s generators/arbitrary-string]
    (let [normalized (reading/normalize-voice-text s)]
      (not (re-find #"[.,!?;:«»\"'’()\[\]{}/\\|_+-]" normalized)))))

(defspec matching-voice-choice-shared-alias-is-ambiguous 100
  (prop/for-all [alias (gen/elements ["a" "b" "hello" "world" "moi" "toi"])]
    (let [choices [{:choice/id "x" :voice-aliases [alias]}
                   {:choice/id "y" :voice-aliases [alias]}]
          result (reading/matching-voice-choice choices [alias])]
      (nil? result))))

(defspec matching-voice-choice-unique-alias-returns-the-owner 100
  (prop/for-all [alias (gen/elements ["a" "b" "hello" "world" "moi" "toi"])
                 decoy (gen/elements ["x" "y" "z" "zzz"])]
    (let [choices [{:choice/id "target" :voice-aliases [alias]}
                   {:choice/id "decoy" :voice-aliases [decoy]}]
          result (reading/matching-voice-choice choices [alias])]
      (and (some? result)
           (= "target" (:choice/id result))))))
