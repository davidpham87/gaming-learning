(ns scripts.audio-metadata-test
  (:require [audio-metadata :as audio]
            [clojure.test :refer [deftest is]]))

(deftest reference-ids-include-a-declared-rate
  (let [text "camion"
        unrated (audio/reference-prosody {})
        declared (audio/reference-prosody {:audio-rate 1})]
    (is (nil? unrated))
    (is (= {:rate 1} declared))
    (is (= (audio/audio-id text)
           (audio/audio-id text unrated)))
    (is (= (audio/text-digest text)
           (audio/prosody-digest text unrated)))
    (is (not= (audio/audio-id text unrated)
              (audio/audio-id text declared)))
    (is (not= (audio/audio-id text {:rate 1})
              (audio/audio-id text {:rate 2})))
    (is (= (audio/audio-id text {:rate 1})
           (audio/audio-id text declared)))))

(deftest prompt-ids-include-rate-and-emphasis
  (let [text "camion"
        emphasized {:rate 1
                    :emphasis {:start-ratio 0 :end-ratio 0.45 :gain 1.35}}
        other-emphasis {:rate 1
                        :emphasis {:start-ratio 0.1 :end-ratio 0.45 :gain 1.35}}
        reference {:rate 1}]
    (is (not= (audio/audio-id text reference)
              (audio/audio-id text emphasized)))
    (is (not= (audio/audio-id text emphasized)
              (audio/audio-id text other-emphasis)))
    (is (= (audio/audio-id text emphasized)
           (audio/audio-id text (audio/prompt-prosody
                                 {:speech-text text
                                  :audio-rate 1
                                  :audio-emphasis (:emphasis emphasized)}))))
    (is (re-matches #"audio-fr-kokoro-[a-f0-9]{12}"
                    (audio/audio-id text emphasized)))))
