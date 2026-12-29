(ns learning.french-pack-test
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [clojure.walk :as walk]
            [game.alphabet-objects :as alphabet-objects]
            [learning.animation :as animation]
            [learning.cli :as cli]
            [learning.content :as content]
            [learning.reading :as reading]
            [learning.schema :as schema])
  (:import (java.security MessageDigest)
           (java.text Normalizer Normalizer$Form)))

(def pack
  (edn/read-string (slurp "docs/packs/french-foundations.edn")))

(defn- sha-256 [bytes]
  (apply str (map #(format "%02x" (bit-and % 0xff))
                  (.digest (MessageDigest/getInstance "SHA-256") bytes))))

(defn- text-digest [text]
  (sha-256 (.getBytes (Normalizer/normalize text Normalizer$Form/NFC) "UTF-8")))

(defn- prosody-digest [text {:keys [rate emphasis]}]
  (text-digest
   (if (or rate emphasis)
     (str text "\u001f" (if (nil? rate) 1 rate) "\u001f"
          (when emphasis
            (str (:start-ratio emphasis) ","
                 (:end-ratio emphasis) ","
                 (:gain emphasis))))
     text)))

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
  (is (= 4 (count (:lessons pack))))
  (is (= 68 (count (:exercises pack))))
  (let [foundation (first (:lessons pack))
        intermediate (rest (butlast (:lessons pack)))
        alphabet (last (:lessons pack))
        taught (set (map (fn [reference]
                           (get-in (exercise-for reference) [:answer-key :expected :phoneme]))
                         (:exercise-refs foundation)))
        word-exercises (filter #(= :word-sound (get-in % [:prompt :mode]))
                               (:exercises pack))]
    (is (= [36 3 3 26] (mapv (comp count :exercise-refs) (:lessons pack))))
    (is (= 36 (count (:exercise-refs foundation))))
    (is (= 26 (count (:exercise-refs alphabet))))
    (is (= 6 (count word-exercises)))
    (is (every? #(<= (count (get-in % [:prompt :word])) 4) word-exercises))
    (doseq [lesson intermediate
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
        (is (= (:example prompt) (:speech-text prompt)))
        (is (not (str/includes? (:speech-text prompt) "Écoute")))
        (is (= 1 (:audio-rate prompt)))
        (let [{:keys [start-ratio end-ratio gain]} (:audio-emphasis prompt)]
          (is (<= 0.0 start-ratio))
          (is (< start-ratio end-ratio))
          (is (<= end-ratio 1.0))
          (is (= 1.35 gain)))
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
    (is (= "diamant" (get-in by-phoneme ["/d/" :prompt :example])))
    (is (= "camion" (get-in by-phoneme ["/k/" :prompt :example])))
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
                      by-phoneme))))
    (doseq [phoneme ["/k/" "/ɡ/"]]
      (let [choices (get-in by-phoneme [phoneme :response :choices])
            k-choice (first (filter #(= "/k/" (:label %)) choices))]
        (is (some #{"camion"} (:voice-aliases k-choice)))))))

(deftest every-answer-has-authored-audio-metadata
  (is (every? #(= "fr-FR" (:locale %)) (:exercises pack)))
  (is (every? #(= :author-supplied
                  (get-in % [:answer-key :reference-answer :audio-engine]))
              (:exercises pack)))
  (is (every? #(seq (reading/reference-speech-text %)) (:exercises pack)))
  (is (every? #(seq (get-in % [:prompt :audio-asset/id])) (:exercises pack)))
  (is (every? #(seq (get-in % [:answer-key :reference-answer :audio-asset/id]))
              (:exercises pack)))
  (is (every? #(= (get-in % [:prompt :audio-rate])
                  (get-in % [:answer-key :reference-answer :audio-rate]))
              (:exercises pack)))
  (is (every? #(nil? (get-in % [:answer-key :reference-answer :audio-emphasis]))
              (:exercises pack))))

(deftest playback-and-scoring-are-specialized-by-lesson
  (let [[foundation oi-words more-words alphabet] (:lessons pack)]
    (is (= {:immersive? true
            :layout :minimal
            :auto-prompt? true
            :auto-reference? true
            :auto-advance-ms 2500}
           (:playback foundation)))
    (is (nil? (:playback oi-words)))
    (is (nil? (:playback more-words)))
    (is (= {:layout :standard
            :requires-start? true
            :auto-prompt? true
            :auto-reference? false}
           (:playback alphabet)))
    (is (true? (:retry-on-error? alphabet)))
    (is (= {:correct-points 10
            :mistake-points -3
            :completion-bonus 50
            :time-bonus-per-second 1
            :time-limit-ms 60000}
           (:scoring alphabet)))
    (is (str/includes? (get-in pack [:title/i18n "fr-FR" :text]) "alphabet"))))

(deftest every-foundation-choice-has-voice-aliases
  (let [exercises (lesson-exercises (first (:lessons pack)))]
    (is (= 36 (count exercises)))
    (doseq [exercise exercises]
      (let [choices (get-in exercise [:response :choices])
            correct-id (first (get-in exercise [:answer-key :choice-ids]))]
        (is (= 3 (count choices)))
        (is (every? #(seq (:voice-aliases %)) choices))
        (is (seq (:voice-aliases (first (filter #(= correct-id (:choice/id %))
                                                choices)))))))))

(deftest authored-audio-files-match-their-metadata
  (let [assets (filter #(= :audio (:asset/kind %)) (:assets pack))
        assets-by-id (into {} (map (juxt :asset/id identity) assets))
        references (filter #(= :audio-asset/id (:key %))
                           (content/collect-asset-references (dissoc pack :assets)))]
    (is (= 129 (count assets)))
    (is (= 1406976 (reduce + (map :media/bytes assets))))
    (is (= {1 129} (frequencies (map :media/rate assets))))
    (is (= 66 (count (filter :media/emphasis assets))))
    (is (= (set (keys assets-by-id)) (set (map :asset/id references))))
    (is (not (str/includes? (pr-str assets) "eSpeak")))
    (doseq [asset assets]
      (let [file (io/file "docs" (:media/uri asset))]
        (is (.isFile file) (str "Missing " file))
        (when (.isFile file)
          (let [bytes (java.nio.file.Files/readAllBytes (.toPath file))]
            (is (= (:media/bytes asset) (count bytes)))
            (is (= (:media/sha-256 asset) (sha-256 bytes))))))
      (is (= (:asset/id asset)
             (str "audio-fr-kokoro-" (subs (:media/prosody-sha-256 asset) 0 12))))
      (is (= "audio/mpeg" (:media/mime asset)))
      (is (pos? (:duration-ms asset)))
      (is (= "MediaPipe TextToSpeech 1.5.0 / Kokoro-82M INT8 FP16 CPU"
             (:media/engine asset)))
      (is (= "ff_siwis" (:media/voice asset)))
      (is (= 1 (:media/rate asset)))
      (when-let [{:keys [start-ratio end-ratio gain]} (:media/emphasis asset)]
        (is (<= 0.0 start-ratio))
        (is (< start-ratio end-ratio))
        (is (<= end-ratio 1.0))
        (is (<= 1.0 gain 2.0)))
      (is (= 24000 (:media/sample-rate-hz asset)))
      (is (= "litert-community/Kokoro-82M" (:media/model-repository asset)))
      (is (= "8129e71b215716f408fc459ffc4b39cb98c9b8e0"
             (:media/model-revision asset)))
      (is (= "e7b931ee5d4b7104012a838c9eee240d19ea69cb3ca269041a3274f83dbb7fa1"
             (:media/model-sha-256 asset)))
      (is (= "64 kbps mono" (:media/encoding asset)))
      (is (str/includes? (:media/encoder asset) "LAME"))
      (is (= "Apache-2.0" (get-in asset [:license :usage/rights :license])))
      (is (= :draft (:upload/status asset))))
    (doseq [exercise (:exercises pack)]
      (let [prompt (:prompt exercise)
            reference (get-in exercise [:answer-key :reference-answer])
            reference-prosody (when (contains? reference :audio-rate)
                                {:rate (:audio-rate reference)})
            prompt-asset (get assets-by-id (get-in prompt [:audio-asset/id]))
            reference-asset (get assets-by-id (:audio-asset/id reference))
            items [[(get-in prompt [:audio-asset/id])
                    (:speech-text prompt)
                    {:rate (:audio-rate prompt)
                     :emphasis (:audio-emphasis prompt)}]
                   [(:audio-asset/id reference)
                    (reading/reference-speech-text exercise)
                    reference-prosody]]]
        (is (not= (:media/sha-256 prompt-asset) (:media/sha-256 reference-asset))
            (str "Prosody did not change the audio for " (:exercise/id exercise)))
        (is (= (:media/rate prompt-asset) (:media/rate reference-asset)))
        (is (= (:duration-ms prompt-asset) (:duration-ms reference-asset))
            (str "Prompt/reference duration mismatch for " (:exercise/id exercise)))
        (doseq [[asset-id text prosody] items]
          (let [asset (get assets-by-id asset-id)
                expected-digest (prosody-digest text prosody)]
            (is (= (text-digest text) (:media/text-sha-256 asset))
                (str "Audio text mismatch for " (:exercise/id exercise)))
            (is (= expected-digest (:media/prosody-sha-256 asset)))
            (is (= asset-id (str "audio-fr-kokoro-" (subs expected-digest 0 12))))
            (is (= (or (:rate prosody) 1) (:media/rate asset)))
            (is (= (:emphasis prosody) (:media/emphasis asset)))))))))

(deftest every-word-has-a-verified-animation-and-static-fallback
  (let [assets-by-id (into {} (map (juxt :asset/id identity) (:assets pack)))
        animations (filter #(= :animation (:asset/kind %)) (:assets pack))
        fallbacks (filter #(= :word-hint-fallback (:asset/role %)) (:assets pack))
        word-exercises (filter reading/prompt-word (:exercises pack))
        alphabet-exercises (remove reading/prompt-word (:exercises pack))
        words (map reading/prompt-word word-exercises)
        camion (first (filter #(= "ex-fr-sound-05-k" (:exercise/id %))
                              word-exercises))]
    (is (= 42 (count words)))
    (is (= 37 (count (distinct words))))
    (is (= 26 (count alphabet-exercises)))
    (is (= 37 (count animations)))
    (is (= 37 (count fallbacks)))
    (is (not (str/includes? (pr-str pack) "dune")))
    (is (str/starts-with? (get-in camion [:hints 0 :animation-asset/id])
                          "animation-fr-camion-"))
    (doseq [exercise alphabet-exercises]
      (is (empty? (:hints exercise))))
    (doseq [exercise word-exercises]
      (let [word (reading/prompt-word exercise)
            hint (first (:hints exercise))
            animation-asset (get assets-by-id (:animation-asset/id hint))
            fallback (get assets-by-id (:static-fallback-asset/id hint))
            scene (:animation/scene animation-asset)]
        (is (= 1 (count (:hints exercise))))
        (is (seq word))
        (is (= word (reading/localized-text (:caption/i18n hint) (:locale exercise))))
        (is (= (get-in exercise [:answer-key :reference-answer :audio-asset/id])
               (:audio-asset/id hint)))
        (is (= :audio (get-in hint [:sync :master-clock])))
        (is (= (:duration-ms animation-asset)
               (get-in hint [:sync :tracks 0 :end-ms])))
        (is (= :word-hint (:asset/role animation-asset)))
        (is (schema/valid? schema/animation-scene scene))
        (is (empty? (animation/scene-errors scene [])))
        (let [bytes (.getBytes (pr-str scene) "UTF-8")]
          (is (= (count bytes) (:media/bytes animation-asset)))
          (is (= (sha-256 bytes) (:media/sha-256 animation-asset))))
        (is (= :image (:asset/kind fallback)))
        (is (= "image/svg+xml" (:media/mime fallback)))
        (let [file (io/file "docs" (:media/uri fallback))]
          (is (.isFile file) (str "Missing " file))
          (when (.isFile file)
            (let [bytes (java.nio.file.Files/readAllBytes (.toPath file))]
              (is (= (count bytes) (:media/bytes fallback)))
              (is (= (sha-256 bytes) (:media/sha-256 fallback))))))))))

(deftest alphabet-lesson-has-slow-letter-names-and-four-unique-choices
  (let [lesson (last (:lessons pack))
        exercises (lesson-exercises lesson)
        letter-names ["a" "bé" "cé" "dé" "e" "effe" "gé" "ache" "i" "ji" "ka"
                      "elle" "emme" "enne" "o" "pé" "ku" "erre" "esse" "té" "u"
                      "vé" "double vé" "ixe" "i grec" "zède"]]
    (is (= 26 (count exercises)))
    (is (= letter-names (mapv #(get-in % [:prompt :speech-text]) exercises)))
    (is (= (set letter-names)
           (set (keys (alphabet-objects/letter-speech-phrases)))))
    (is (= (range 26) (map :position (:exercise-refs lesson))))
    (is (= 26 (get-in lesson [:completion-rule :required-correct])))
    (doseq [[index exercise] (map-indexed vector exercises)]
      (let [prompt (:prompt exercise)
            lower (:grapheme prompt)
            choices (get-in exercise [:response :choices])
            correct-ids (get-in exercise [:answer-key :choice-ids])
            correct-id (first correct-ids)
            correct-choice (first (filter #(= correct-id (:choice/id %)) choices))
            correct-position (first (keep-indexed
                                     (fn [position choice]
                                       (when (= correct-id (:choice/id choice)) position))
                                     choices))
            choice-indices (set (map (fn [choice]
                                       (- (int (first (:grapheme choice))) (int \a)))
                                     choices))]
        (is (= (format "ex-fr-alphabet-%02d-%s" (inc index) lower)
               (:exercise/id exercise)))
        (is (= :sound->grapheme (:mode prompt)))
        (is (= (str/upper-case lower) (:grapheme-upper prompt)))
        (is (= (nth letter-names index) (reading/reference-speech-text exercise)))
        (is (= 1 (:audio-rate prompt)))
        (is (= {:start-ratio 0 :end-ratio 1 :gain 1.1}
               (:audio-emphasis prompt)))
        (is (not= (get-in prompt [:audio-asset/id])
                  (get-in exercise [:answer-key :reference-answer :audio-asset/id])))
        (is (= 4 (count choices)))
        (is (= 4 (count (set (map :choice/id choices)))))
        (is (= 4 (count (set (map :grapheme choices)))))
        (is (= 1 (count correct-ids)))
        (is (= lower (:grapheme correct-choice)))
        (is (= (mod index 4) correct-position))
        (is (= #{(mod index 26) (mod (+ index 1) 26)
                 (mod (+ index 5) 26) (mod (+ index 9) 26)}
               choice-indices))
        (is (every? (comp nil? :voice-aliases) choices))
        (is (empty? (:hints exercise)))))))

(deftest alphabet-positions-and-difficulty-are-deterministic
  (let [exercises (lesson-exercises (last (:lessons pack)))
        positions (map (fn [exercise]
                         (let [correct-id (first (get-in exercise [:answer-key :choice-ids]))]
                           (first (keep-indexed
                                   (fn [index choice]
                                     (when (= correct-id (:choice/id choice)) index))
                                   (get-in exercise [:response :choices])))))
                       exercises)
        difficulty (first (filter #(= "alphabet" (:difficulty/id %))
                                  (:difficulty-profiles pack)))]
    (is (= {0 7 1 7 2 6 3 6} (frequencies positions)))
    (is (= 3 (:distractor-count difficulty)))
    (is (= :fixed (:timer-policy difficulty)))
    (is (= 60000 (:time-limit-ms difficulty)))
    (is (= :disabled (:hint-policy difficulty)))))

(deftest scene-numbers-are-portable-across-jvm-and-cljs
  (doseq [asset (filter #(= :animation (:asset/kind %)) (:assets pack))]
    (let [integral-doubles (atom [])]
      (walk/postwalk (fn [value]
                       (when (and (double? value)
                                  (Double/isFinite (double value))
                                  (== value (Math/rint (double value))))
                         (swap! integral-doubles conj value))
                       value)
                     (:animation/scene asset))
      (is (empty? @integral-doubles) (str "Integral doubles in " (:asset/id asset))))))

(deftest composed-animation-tracks-preserve-rotation-and-scale
  (let [asset (first (filter #(str/starts-with? (:asset/id %) "animation-fr-diamant")
                             (:assets pack)))
        frames (get-in asset [:animation/scene :objects 0 :keyframes])
        midpoint (second frames)]
    (is (= 3 (count frames)))
    (is (== Math/PI (nth (:rotation midpoint) 1)))
    (is (> (nth (:scale midpoint) 0) (nth (:scale (first frames)) 0)))
    (is (> (nth (:scale midpoint) 1) (nth (:scale (first frames)) 1)))))

(deftest learner-view-still-redacts-answer-keys
  (let [result (cli/execute {:command :pack/view :pack pack})
        exercises (get-in result [:value :exercises])]
    (is (:ok result))
    (is (every? #(not (contains? % :answer-key)) exercises))
    (is (not (str/includes? (pr-str result) ":choice-ids")))
    (is (not (str/includes? (pr-str result) ":sound-choice-ids")))
    (is (every? #(seq (get-in % [:presentation :sound-choices]))
                (take 36 exercises)))))
