(ns generate-lesson-content
  (:require [audio-metadata :as audio]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [learning.reading :as reading]
            [pack-edit :as pack]))

(def prompt-rate 0.75)
(def alphabet-rate 0.65)

(defn emphasis [start-ratio end-ratio]
  {:start-ratio start-ratio :end-ratio end-ratio :gain 1.35})

(def emphasis-overrides
  {"ex-fr-sound-21-i" (emphasis 0 0.4)
   "ex-fr-sound-22-u" (emphasis 0.2 0.65)
   "ex-fr-sound-23-ou" (emphasis 0.25 0.85)
   "ex-fr-sound-24-e-acute" (emphasis 0 0.4)
   "ex-fr-sound-25-eu-close" (emphasis 0.25 0.85)
   "ex-fr-sound-26-eau" (emphasis 0.2 0.75)
   "ex-fr-sound-27-e-schwa" (emphasis 0 0.55)
   "ex-fr-sound-28-e-grave" (emphasis 0.2 0.6)
   "ex-fr-sound-29-eu-open" (emphasis 0.2 0.65)
   "ex-fr-sound-30-o-open" (emphasis 0 0.4)
   "ex-fr-sound-31-a" (emphasis 0.2 0.55)
   "ex-fr-sound-32-a-back" (emphasis 0.2 0.55)
   "ex-fr-sound-33-ain" (emphasis 0.2 0.85)
   "ex-fr-sound-34-an" (emphasis 0.2 0.7)
   "ex-fr-sound-35-on" (emphasis 0.25 0.9)
   "ex-fr-sound-36-un" (emphasis 0.45 0.95)
   "ex-fr-moi" (emphasis 0.25 0.9)
   "ex-fr-toi" (emphasis 0.25 0.9)
   "ex-fr-roi" (emphasis 0.25 0.9)
   "ex-fr-jour" (emphasis 0.2 0.7)
   "ex-fr-pain" (emphasis 0.2 0.85)
   "ex-fr-beau" (emphasis 0.2 0.75)})

(defn prompt-emphasis [exercise]
  (get emphasis-overrides (:exercise/id exercise) (emphasis 0 0.45)))

(defn update-word-prosody [exercise]
  (if-let [word (reading/prompt-word exercise)]
    (let [emphasis (prompt-emphasis exercise)
          prompt-prosody {:rate prompt-rate :emphasis emphasis}
          reference-prosody {:rate prompt-rate}
          reference (get-in exercise [:answer-key :reference-answer])
          reference-text (reading/reference-speech-text exercise)]
      (-> exercise
          (assoc :prompt
                 (assoc (:prompt exercise)
                        :speech-text word
                        :audio-rate prompt-rate
                        :audio-emphasis emphasis
                        :audio-asset/id (audio/audio-id word prompt-prosody)))
          (assoc-in [:answer-key :reference-answer]
                    (assoc (dissoc reference :audio-emphasis)
                           :audio-rate prompt-rate
                           :audio-asset/id (audio/audio-id reference-text reference-prosody)))))
    exercise))

(def letter-names
  ["a" "bé" "cé" "dé" "e" "effe" "gé" "ache" "i" "ji" "ka"
   "elle" "emme" "enne" "o" "pé" "ku" "erre" "esse" "té" "u"
   "vé" "double vé" "ixe" "i grec" "zède"])

(defn alphabet-letter [index]
  {:index index
   :upper (str (char (+ (int \A) index)))
   :lower (str (char (+ (int \a) index)))
   :name (nth letter-names index)})

(defn alphabet-choices [index]
  (let [correct-position (mod index 4)
        distractors (map #(mod (+ index %) 26) [1 5 9])]
    (loop [position 0
           remaining distractors
           choices []]
      (if (= position 4)
        choices
        (let [correct? (= position correct-position)
              candidate-index (if correct? index (first remaining))
              letter (alphabet-letter candidate-index)
              exercise-number (inc index)]
          (recur (inc position)
                 (if correct? remaining (rest remaining))
                 (conj choices
                       {:choice/id (format "ex-fr-alphabet-%02d-choice-%d"
                                           exercise-number position)
                        :label (str (:upper letter) " · " (:lower letter))
                        :grapheme (:lower letter)
                        :correct? correct?})))))))

(defn alphabet-exercise [index]
  (let [{:keys [upper lower name]} (alphabet-letter index)
        exercise-number (inc index)
        exercise-id (format "ex-fr-alphabet-%02d-%s" exercise-number lower)
        choices (alphabet-choices index)
        correct-choice (first (filter :correct? choices))
        emphasis {:start-ratio 0 :end-ratio 1 :gain 1.1}
        prompt-prosody {:rate alphabet-rate :emphasis emphasis}
        reference-prosody {:rate alphabet-rate}]
    {:schema/version 1
     :exercise/id exercise-id
     :exercise/version 1
     :exercise/type :reading/grapheme-recognition
     :locale "fr-FR"
     :prompt {:mode :sound->grapheme
              :grapheme lower
              :grapheme-upper upper
              :instruction/i18n {"fr-FR" {:text "Écoute le nom de la lettre, puis choisis la lettre correspondante."}}
              :speech-text name
              :audio-rate alphabet-rate
              :audio-emphasis emphasis
              :audio-asset/id (audio/audio-id name prompt-prosody)}
     :response {:modes [:choice]
                :choices (mapv #(dissoc % :correct?) choices)}
     :answer-key {:choice-ids [(:choice/id correct-choice)]
                  :expected {:grapheme lower :phoneme name :category :letter-name}
                  :reference-answer {:text (str upper " — " name)
                                     :speech-text name
                                     :audio-rate alphabet-rate
                                     :audio-asset/id (audio/audio-id name reference-prosody)
                                     :locale "fr-FR"
                                     :audio-engine :author-supplied
                                     :review-status :draft}}
     :grading {:method :exact-choice :grader/version "alphabet-fr-1"}
     :presentation {:case :mixed :font-family "system-ui"}
     :hints []}))

(def alphabet-exercises
  (mapv alphabet-exercise (range 26)))

(def alphabet-lesson
  {:schema/version 1
   :lesson/id "lesson-fr-alphabet"
   :title/i18n {"fr-FR" {:text "4. Les 26 lettres — écoute et choisis"}}
   :description/i18n {"fr-FR" {:text "Reconnais les noms des lettres parmi quatre choix. Score : +10 par bonne réponse, −3 par erreur, +50 à la fin, et +1 par seconde restante."}}
   :playback {:layout :standard
              :requires-start? true
              :auto-prompt? true
              :auto-reference? false}
   :retry-on-error? true
   :scoring {:correct-points 10
             :mistake-points -3
             :completion-bonus 50
             :time-bonus-per-second 1
             :time-limit-ms 60000}
   :exercise-refs (mapv (fn [index exercise]
                          {:exercise/id (:exercise/id exercise)
                           :exercise/version 1
                           :position index
                           :difficulty/id "alphabet"})
                        (range)
                        alphabet-exercises)
   :completion-rule {:required-correct 26}})

(def alphabet-difficulty
  {:difficulty/id "alphabet"
   :difficulty/name {"fr-FR" {:text "Alphabet chronométré"}}
   :case-mode :mixed
   :distractor-count 3
   :response/modes [:choice]
   :timer-policy :fixed
   :time-limit-ms 60000
   :hint-policy :disabled})

(defn alphabet-exercise? [exercise]
  (str/starts-with? (:exercise/id exercise) "ex-fr-alphabet-"))

(defn -main [& [pack-path]]
  (let [pack-file (io/file (or pack-path "docs/packs/french-foundations.edn"))
        original (slurp pack-file)
        current (edn/read-string original)
        titles (cons {"fr-FR" {:text "Français — sons, mots courts et alphabet"}}
                     (map :title/i18n (:lessons current)))
        with-titles (pack/replace-key-values original :title/i18n titles)
        updated-exercises (mapv (fn [exercise]
                                  (if (alphabet-exercise? exercise)
                                    exercise
                                    (update-word-prosody exercise)))
                                (:exercises current))
        prompts (mapv :prompt updated-exercises)
        references (mapv #(get-in % [:answer-key :reference-answer]) updated-exercises)
        with-prompts (pack/replace-key-values with-titles :prompt prompts)
        with-references (pack/replace-key-values with-prompts :reference-answer references)
        with-exercises (pack/replace-vector-forms
                        with-references :exercises
                        (complement alphabet-exercise?)
                        alphabet-exercises)
        with-lessons (pack/replace-vector-forms
                      with-exercises :lessons
                      #(not= "lesson-fr-alphabet" (:lesson/id %))
                      [alphabet-lesson])
        updated (pack/replace-vector-forms
                 with-lessons :difficulty-profiles
                 #(not= "alphabet" (:difficulty/id %))
                 [alphabet-difficulty])]
    (spit pack-file updated)
    (println {:lessons 4
              :exercises 68
              :alphabet-exercises (count alphabet-exercises)
              :pack (str pack-file)})))
