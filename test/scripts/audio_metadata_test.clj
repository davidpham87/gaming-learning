(ns scripts.audio-metadata-test
  (:require [audio-metadata :as audio]
            [clojure.test :refer [deftest is]]))

(deftest reference-ids-depend-only-on-normalized-text
  (let [text "camion"]
    (is (= (audio/audio-id text)
           (audio/audio-id text nil)
           (audio/audio-id text (audio/reference-prosody {:audio-rate 1}))))
    (is (= (audio/text-digest text)
           (audio/prosody-digest text nil)))
    (is (nil? (audio/reference-prosody {:audio-rate 0.65})))))

(deftest prompt-ids-include-rate-and-emphasis
  (let [text "camion"
        slow {:rate 0.75
              :emphasis {:start-ratio 0 :end-ratio 0.45 :gain 1.35}}
        slow-other-region {:rate 0.75
                           :emphasis {:start-ratio 0.1 :end-ratio 0.45 :gain 1.35}}
        normal {:rate 1}]
    (is (not= (audio/audio-id text normal)
              (audio/audio-id text slow)))
    (is (not= (audio/audio-id text slow)
              (audio/audio-id text slow-other-region)))
    (is (= (audio/audio-id text slow)
           (audio/audio-id text (audio/prompt-prosody
                                 {:speech-text text
                                  :audio-rate 0.75
                                  :audio-emphasis (:emphasis slow)}))))
    (is (re-matches #"audio-fr-kokoro-[a-f0-9]{12}"
                    (audio/audio-id text slow)))))
