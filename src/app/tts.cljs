(ns app.tts
  (:require [clojure.string :as str]))

(def default-locale "fr-FR")
(defonce active-utterance (atom nil))

(defn supported? []
  (and (exists? js/window)
       (exists? js/speechSynthesis)
       (exists? js/SpeechSynthesisUtterance)))

(defn voices []
  (if (supported?)
    (or (array-seq (.getVoices js/speechSynthesis)) [])
    []))

(defn- local-voice? [voice]
  (true? (.-localService voice)))

(defn- voice-language [voice]
  (or (.-lang voice) ""))

(defn select-voice [available-voices locale]
  (let [local-voices (filter local-voice? available-voices)
        language (first (str/split (or locale default-locale) #"-"))]
    (or (first (filter #(= locale (voice-language %)) local-voices))
        (first (filter #(str/starts-with? (voice-language %) language)
                       local-voices)))))

(defn voice-label [voice]
  (or (.-name voice) (voice-language voice) "Voix française"))

(defn watch-voices! [callback]
  (if-not (supported?)
    (do
      (callback [])
      (fn [] nil))
    (let [handler (fn [_] (callback (voices)))
          cleanup (if (fn? (.-addEventListener js/speechSynthesis))
                    (do
                      (.addEventListener js/speechSynthesis "voiceschanged" handler)
                      (fn [] (.removeEventListener js/speechSynthesis "voiceschanged" handler)))
                    (do
                      (set! (.-onvoiceschanged js/speechSynthesis) handler)
                      (fn [] (set! (.-onvoiceschanged js/speechSynthesis) nil))))]
      (callback (voices))
      cleanup)))

(defn stop! []
  (reset! active-utterance nil)
  (when (supported?)
    (.cancel js/speechSynthesis)))

(defn- finish-utterance! [utterance]
  (when (identical? utterance @active-utterance)
    (reset! active-utterance nil)
    true))

(defn speak! [text {:keys [locale rate on-end on-error]
                    :or {locale default-locale rate 0.85}}]
  (stop!)
  (if-not (supported?)
    (do
      (when on-error (on-error :unsupported))
      :unsupported)
    (if-let [voice (select-voice (voices) locale)]
      (let [utterance (js/SpeechSynthesisUtterance. text)]
        (set! (.-lang utterance) locale)
        (set! (.-rate utterance) rate)
        (set! (.-voice utterance) voice)
        (set! (.-onend utterance)
              (fn [_]
                (when (finish-utterance! utterance)
                  (when on-end (on-end)))))
        (set! (.-onerror utterance)
              (fn [event]
                (when (finish-utterance! utterance)
                  (when on-error
                    (on-error (or (.-error event) :error))))))
        (reset! active-utterance utterance)
        (.speak js/speechSynthesis utterance)
        :speaking)
      (do
        (when on-error (on-error :voice-unavailable))
        :voice-unavailable))))
