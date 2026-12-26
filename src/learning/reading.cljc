(ns learning.reading
  (:require [clojure.string :as str]))

(def exercise-type :reading/grapheme-recognition)
(def audio-engines #{:browser-tts :small-model :author-supplied})

(defn- locale-str [loc]
  (cond
    (string? loc) loc
    (keyword? loc) (name loc)
    :else nil))

(defn- base-language [locale]
  (when-let [s (locale-str locale)]
    (str/lower-case (first (str/split s #"-")))))

(defn- lookup-locale [m loc]
  (when-let [s (locale-str loc)]
    (or (get m s)
        (get m (keyword s))
        (let [target (str/lower-case s)]
          (some (fn [[k v]]
                  (when (some-> (locale-str k) str/lower-case (= target))
                    v))
                (sort-by (comp str key) m))))))

(defn- lookup-base-language [m loc]
  (when-let [lang (base-language loc)]
    (or (lookup-locale m lang)
        (some (fn [[k v]]
                (when (= lang (base-language k)) v))
              (sort-by (comp str key) m)))))

(defn localized-text
  ([value locale]
   (localized-text value locale nil nil))
  ([value locale default-locale]
   (localized-text value locale default-locale nil))
  ([value locale default-locale app-locale]
   (cond
     (string? value) value
     (and (map? value) (string? (:text value))) (:text value)
     (map? value)
     (let [entry (or (lookup-locale value locale)
                     (lookup-base-language value locale)
                     (lookup-locale value default-locale)
                     (lookup-locale value app-locale)
                     (when (nil? default-locale)
                       (lookup-locale value "fr-FR")))]
       (or (:text entry)
           (some (fn [[_ v]] (:text v)) (sort-by (comp str key) value))))
     :else nil)))

(defn choice-label [choice locale]
  (or (localized-text (:label/i18n choice) locale)
      (localized-text (:label choice) locale)
      (:choice/id choice)))

(def ipa->kid-label
  {"/p/" "p", "/b/" "b", "/t/" "t", "/d/" "d", "/k/" "c · k", "/ɡ/" "g",
   "/f/" "f", "/v/" "v", "/s/" "s", "/z/" "z", "/ʃ/" "ch", "/ʒ/" "j",
   "/m/" "m", "/n/" "n", "/ɲ/" "gn", "/l/" "l", "/ʁ/" "r", "/j/" "y",
   "/w/" "w · oi", "/ɥ/" "ui", "/i/" "i", "/y/" "u", "/u/" "ou",
   "/e/" "é", "/ø/" "eu", "/o/" "o · eau", "/ə/" "e", "/ɛ/" "è · ê",
   "/œ/" "eu · œ", "/ɔ/" "o", "/a/" "a", "/ɑ/" "â", "/ɛ̃/" "in · ain",
   "/ɑ̃/" "an · en", "/ɔ̃/" "on", "/œ̃/" "un", "/wa/" "oi"})

(defn display-choice-label [choice locale discovery?]
  (let [raw (choice-label choice locale)]
    (if discovery? (get ipa->kid-label raw raw) raw)))

(defn correct-choice-ids [exercise mode]
  (if (and (= :sound->grapheme mode)
           (seq (get-in exercise [:presentation :sound-choices]))
           (seq (get-in exercise [:answer-key :sound-choice-ids])))
    (get-in exercise [:answer-key :sound-choice-ids])
    (get-in exercise [:answer-key :choice-ids])))

(defn correct-choice?
  ([exercise choice-id]
   (correct-choice? exercise choice-id :grapheme->sound))
  ([exercise choice-id mode]
   (contains? (set (correct-choice-ids exercise mode)) choice-id)))

(defn normalize-voice-text [value]
  (-> (if (string? value) value "")
      str/lower-case
      str/trim
      (str/replace #"[.,!?;:«»\"'’()\[\]{}/\\|_+-]+" " ")
      (str/replace #"\s+" " ")
      str/trim))

(defn matching-voice-choice [choices transcripts]
  (let [normalized-transcripts (set (remove str/blank?
                                            (map normalize-voice-text transcripts)))
        matches (filter (fn [choice]
                          (let [aliases (set (map normalize-voice-text
                                                  (:voice-aliases choice)))]
                            (some normalized-transcripts aliases)))
                        choices)]
    (when (= 1 (count matches))
      (first matches))))

(defn prompt-word [exercise]
  (let [prompt (:prompt exercise)]
    (or (:word prompt) (:example prompt))))

(defn prompt-speech-text [exercise]
  (let [prompt (:prompt exercise)
        locale (:locale exercise)]
    (or (:speech-text prompt)
        (:word prompt)
        (:grapheme prompt)
        (localized-text (:instruction/i18n prompt) locale)
        (localized-text (:text/i18n prompt) locale))))

(defn reference-speech-text [exercise]
  (let [answer (get-in exercise [:answer-key :reference-answer])]
    (or (:speech-text answer) (:text answer))))

(defn- issue [code path message]
  {:code code :path path :message message})

(defn- reference-answer-errors [exercise index]
  (let [answer (get-in exercise [:answer-key :reference-answer])
        path [:exercises index :answer-key :reference-answer]
        speech-text (reference-speech-text exercise)]
    (cond-> []
      (str/blank? speech-text)
      (conj (issue :reading/missing-speech-text
                   (conj path :speech-text)
                   "Reference answer needs non-empty speech text"))

      (not= (:locale exercise) (:locale answer))
      (conj (issue :reading/locale-mismatch
                   (conj path :locale)
                   "Reference answer locale must match the exercise locale"))

      (not (contains? audio-engines (:audio-engine answer)))
      (conj (issue :reading/unsupported-audio-engine
                   (conj path :audio-engine)
                   "Reference answer declares an unsupported audio engine")))))

(defn- sound-choice-errors [exercise index]
  (let [choices (get-in exercise [:presentation :sound-choices])
        correct-ids (get-in exercise [:answer-key :sound-choice-ids])
        choice-ids (map :choice/id choices)
        path [:exercises index :presentation :sound-choices]
        correct-choices (filter #(contains? (set correct-ids) (:choice/id %)) choices)
        expected-grapheme (get-in exercise [:answer-key :expected :grapheme])]
    (cond-> []
      (and (empty? choices) (seq correct-ids))
      (conj (issue :reading/missing-sound-choices path
                   "Sound answer keys need sound choices"))

      (and (seq choices) (< (count choices) 2))
      (conj (issue :reading/invalid-sound-choices path
                   "Sound mode needs at least two choices"))

      (and (seq choices) (not= (count choice-ids) (count (set choice-ids))))
      (conj (issue :reading/duplicate-sound-choice path
                   "Sound choice identifiers must be unique"))

      (and (seq choices) (some #(str/blank? (choice-label % (:locale exercise))) choices))
      (conj (issue :reading/invalid-sound-choice-label path
                   "Sound choices need non-empty labels"))

      (and (seq choices) (some #(str/blank? (:grapheme %)) choices))
      (conj (issue :reading/invalid-sound-choice-grapheme path
                   "Sound choices need non-empty graphemes"))

      (and (seq choices) (not= 1 (count correct-ids)))
      (conj (issue :reading/invalid-sound-answer path
                   "Sound mode needs exactly one correct choice"))

      (and (seq correct-ids) (not (every? (set choice-ids) correct-ids)))
      (conj (issue :reading/missing-sound-answer path
                   "Sound answer key references an unknown choice"))

      (and (seq correct-choices)
           (some #(not= expected-grapheme (:grapheme %)) correct-choices))
      (conj (issue :reading/sound-answer-mismatch path
                   "Sound answer grapheme must match the expected grapheme")))))

(defn- voice-alias-errors [exercise index]
  (let [choices (get-in exercise [:response :choices])
        with-aliases (filter #(contains? % :voice-aliases) choices)
        path [:exercises index :response :choices]
        alias-owners (reduce (fn [acc [alias owner]]
                               (update acc alias (fnil conj []) owner))
                             {}
                             (for [choice choices
                                   alias (:voice-aliases choice)
                                   :let [normalized (normalize-voice-text alias)]
                                   :when (seq normalized)]
                               [normalized (:choice/id choice)]))
        ambiguous? (some (fn [[_ owners]] (> (count (set owners)) 1))
                         alias-owners)]
    (cond-> []
      (and (seq with-aliases) (not= (count with-aliases) (count choices)))
      (conj (issue :reading/incomplete-voice-aliases path
                   "Voice input needs aliases for every choice or none"))

      (some (fn [choice]
              (when (contains? choice :voice-aliases)
                (let [aliases (:voice-aliases choice)]
                  (or (not (sequential? aliases))
                      (empty? aliases)
                      (some #(str/blank? (normalize-voice-text %)) aliases)))))
            choices)
      (conj (issue :reading/invalid-voice-alias path
                   "Voice aliases must be a non-empty sequence of non-blank strings"))

      ambiguous?
      (conj (issue :reading/ambiguous-voice-alias path
                   "A normalized voice alias maps to multiple choices")))))

(defn pack-errors
  ([pack]
   (pack-errors pack false))
  ([pack required?]
   (vec
    (mapcat (fn [[index exercise]]
              (if-not (= exercise-type (:exercise/type exercise))
                []
                (let [answer (get-in exercise [:answer-key :reference-answer])
                      prompt-path [:exercises index :prompt :speech-text]
                      answer-path [:exercises index :answer-key :reference-answer]
                      sound-errors (sound-choice-errors exercise index)
                      voice-errors (voice-alias-errors exercise index)]
                  (cond-> []
                    (and required? (nil? answer))
                    (conj (issue :reading/missing-reference-answer
                                 answer-path
                                 "Reading exercise needs a reference answer"))

                    (and required? (str/blank? (prompt-speech-text exercise)))
                    (conj (issue :reading/missing-prompt-speech-text
                                 prompt-path
                                 "Reading exercise needs prompt speech text"))

                    (some? answer)
                    (into (reference-answer-errors exercise index))

                    (seq sound-errors)
                    (into sound-errors)

                    (seq voice-errors)
                    (into voice-errors)))))
            (map-indexed vector (:exercises pack))))))
