(ns learning.french-pack-test
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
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

(defn- lesson-exercises [lesson]
  (mapv exercise-for (:exercise-refs lesson)))

(def expected-phonemes
  ["/p/" "/b/" "/t/" "/d/" "/k/" "/ɡ/" "/f/" "/v/" "/s/" "/z/"
   "/ʃ/" "/ʒ/" "/m/" "/n/" "/ɲ/" "/l/" "/ʁ/" "/j/" "/w/" "/ɥ/"
   "/i/" "/y/" "/u/" "/e/" "/ø/" "/o/" "/ə/" "/ɛ/" "/œ/" "/ɔ/"
   "/a/" "/ɑ/" "/ɛ̃/" "/ɑ̃/" "/ɔ̃/" "/œ̃/"])

(deftest french-pack-passes-all-validation
  (is (empty? (content/validate-pack pack cli/default-exercise-types)))
  (is (empty? (reading/pack-errors pack true)))
  (is (:ok (cli/execute {:command :pack/validate :pack pack}))))

(deftest curriculum-teaches-sounds-before-short-words
  (is (= 3 (count (:lessons pack))))
  (is (= 42 (count (:exercises pack))))
  (let [foundation (first (:lessons pack))
        taught (set (map (fn [reference]
                           (get-in (exercise-for reference) [:answer-key :expected :phoneme]))
                         (:exercise-refs foundation)))
        word-exercises (filter #(= :word-sound (get-in % [:prompt :mode]))
                               (:exercises pack))]
    (is (= 36 (count (:exercise-refs foundation))))
    (is (= 6 (count word-exercises)))
    (is (every? #(<= (count (get-in % [:prompt :word])) 4) word-exercises))
    (doseq [lesson (rest (:lessons pack))
            reference (:exercise-refs lesson)]
      (let [phoneme (get-in (exercise-for reference) [:answer-key :expected :phoneme])]
        (if (= "/wa/" phoneme)
          (is (every? taught ["/w/" "/a/"]))
          (is (contains? taught phoneme)))))))

(deftest foundation-covers-the-classroom-inventory-exactly-once
  (let [foundation (first (:lessons pack))
        exercises (lesson-exercises foundation)
        phonemes (mapv #(get-in % [:answer-key :expected :phoneme]) exercises)]
    (is (= 36 (count (:exercise-refs foundation))))
    (is (= (range 36) (map :position (:exercise-refs foundation))))
    (is (= 36 (get-in foundation [:completion-rule :required-correct])))
    (is (= expected-phonemes phonemes))
    (is (= 36 (count (set phonemes))))
    (is (= {:consonant 20 :oral-vowel 12 :nasal-vowel 4}
           (frequencies (map #(get-in % [:answer-key :expected :category]) exercises))))
    (doseq [exercise exercises]
      (let [prompt (:prompt exercise)
            choices (get-in exercise [:response :choices])
            correct-ids (get-in exercise [:answer-key :choice-ids])
            correct-id (first correct-ids)
            correct-choice (first (filter #(= correct-id (:choice/id %)) choices))
            sound-choices (get-in exercise [:presentation :sound-choices])
            sound-correct-ids (get-in exercise [:answer-key :sound-choice-ids])
            sound-correct-id (first sound-correct-ids)
            sound-correct-choice (first (filter #(= sound-correct-id (:choice/id %))
                                                sound-choices))]
        (is (str/starts-with? (:exercise/id exercise) "ex-fr-sound-"))
        (is (seq (:example prompt)))
        (is (= (:example prompt) (reading/reference-speech-text exercise)))
        (is (str/includes? (:speech-text prompt) (:example prompt)))
        (if (= :consonant (get-in exercise [:answer-key :expected :category]))
          (is (str/starts-with? (:speech-text prompt) "Écoute le premier son de "))
          (is (or (str/starts-with? (:speech-text prompt) "Écoute la voyelle de ")
                  (str/starts-with? (:speech-text prompt) "Écoute la voyelle d’"))))
        (is (= (str/upper-case (:grapheme prompt)) (:grapheme-upper prompt)))
        (is (= 3 (count choices)))
        (is (= 3 (count (set (map :choice/id choices)))))
        (is (= 1 (count correct-ids)))
        (is (some? correct-choice))
        (is (= (get-in exercise [:answer-key :expected :phoneme])
               (:label correct-choice)))
        (is (= 3 (count sound-choices)))
        (is (= 3 (count (set (map :choice/id sound-choices)))))
        (is (= 3 (count (set (map :label sound-choices)))))
        (is (= 1 (count sound-correct-ids)))
        (is (some? sound-correct-choice))
        (is (= (:grapheme prompt) (:grapheme sound-correct-choice)))
        (is (= (str (:grapheme prompt) " · " (:grapheme-upper prompt))
               (:label sound-correct-choice)))))))

(deftest foundation-balances-correct-answer-positions
  (let [exercises (lesson-exercises (first (:lessons pack)))
        position-for (fn [exercise choices-path answer-path]
                       (let [correct-id (first (get-in exercise answer-path))]
                         (first (keep-indexed
                                 (fn [index choice]
                                   (when (= correct-id (:choice/id choice)) index))
                                 (get-in exercise choices-path)))))
        positions (map #(position-for % [:response :choices] [:answer-key :choice-ids])
                       exercises)
        sound-positions (map #(position-for %
                                            [:presentation :sound-choices]
                                            [:answer-key :sound-choice-ids])
                             exercises)]
    (is (= {0 12 1 12 2 12} (frequencies positions)))
    (is (= {0 12 1 12 2 12} (frequencies sound-positions)))))

(deftest foundation-preserves-sequence-and-accent-boundaries
  (let [exercises (lesson-exercises (first (:lessons pack)))
        by-phoneme (into {}
                         (map (fn [exercise]
                                [(get-in exercise [:answer-key :expected :phoneme]) exercise]))
                         exercises)]
    (is (= "week-end" (get-in by-phoneme ["/w/" :prompt :example])))
    (is (nil? (get-in by-phoneme ["/w/" :answer-key :expected :sequence])))
    (is (= "/ɥi/" (get-in by-phoneme ["/ɥ/" :answer-key :expected :sequence])))
    (is (not (contains? by-phoneme "/wa/")))
    (is (= :elidable (get-in by-phoneme ["/ə/" :answer-key :expected :variation])))
    (is (= #{"/ɑ/" "/œ̃/"}
           (set (keep (fn [[phoneme exercise]]
                        (when (= :accent-dependent
                                 (get-in exercise [:answer-key :expected :variation]))
                          phoneme))
                      by-phoneme))))))

(deftest every-answer-has-local-browser-tts-metadata
  (is (every? #(= "fr-FR" (:locale %)) (:exercises pack)))
  (is (every? #(= :browser-tts
                  (get-in % [:answer-key :reference-answer :audio-engine]))
              (:exercises pack)))
  (is (every? #(seq (reading/reference-speech-text %)) (:exercises pack))))

(deftest only-the-first-lesson-uses-immersive-automatic-playback
  (let [[foundation & remaining] (:lessons pack)]
    (is (= {:immersive? true
            :layout :minimal
            :auto-prompt? true
            :auto-reference? true
            :auto-advance-ms 2500}
           (:playback foundation)))
    (is (every? (comp nil? :playback) remaining))))

(deftest learner-view-still-redacts-answer-keys
  (let [result (cli/execute {:command :pack/view :pack pack})
        exercises (get-in result [:value :exercises])]
    (is (:ok result))
    (is (every? #(not (contains? % :answer-key)) exercises))
    (is (not (str/includes? (pr-str result) ":sound-choice-ids")))
    (is (every? #(seq (get-in % [:presentation :sound-choices]))
                (take 36 exercises)))))
