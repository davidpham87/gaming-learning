(ns learning.reading
  (:require [clojure.string :as str]))

(def exercise-type :reading/grapheme-recognition)
(def audio-engines #{:browser-tts :small-model :author-supplied})

(defn localized-text [value locale]
  (cond
    (string? value)
    value

    (and (map? value) (string? (:text value)))
    (:text value)

    (map? value)
    (let [localized (or (get value locale)
                        (when (string? locale) (get value (keyword locale)))
                        (get value "fr-FR")
                        (get value :fr-FR))]
      (or (:text localized)
          (some (fn [[_ entry]] (:text entry)) value)))

    :else
    nil))

(defn choice-label [choice locale]
  (or (localized-text (:label/i18n choice) locale)
      (localized-text (:label choice) locale)
      (:choice/id choice)))

(defn correct-choice? [exercise choice-id]
  (contains? (set (get-in exercise [:answer-key :choice-ids])) choice-id))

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
                      answer-path [:exercises index :answer-key :reference-answer]]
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
                    (into (reference-answer-errors exercise index))))))
            (map-indexed vector (:exercises pack))))))
