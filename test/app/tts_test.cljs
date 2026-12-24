(ns app.tts-test
  (:require [app.tts :as tts]
            [cljs.test :refer [deftest is]]))

(deftest selects-only-local-french-voices
  (let [remote #js {:lang "fr-FR" :name "Remote" :localService false}
        canada #js {:lang "fr-CA" :name "French Canada" :localService true}
        france #js {:lang "fr-FR" :name "French France" :localService true}]
    (is (= france (tts/select-voice [remote canada france] "fr-FR")))
    (is (= canada (tts/select-voice [remote canada] "fr-FR")))
    (is (nil? (tts/select-voice [remote] "fr-FR")))
    (is (= "French France" (tts/voice-label france)))))

(deftest unsupported-speech-returns-explicit-fallback
  (let [error (atom nil)
        result (with-redefs [tts/supported? (constantly false)]
                 (tts/speak! "moi" {:on-error #(reset! error %)}))]
    (is (= :unsupported result))
    (is (= :unsupported @error))))
