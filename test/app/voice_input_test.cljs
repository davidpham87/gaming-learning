(ns app.voice-input-test
  (:require [app.voice-input :as voice-input]
            [cljs.test :refer [deftest is use-fixtures]]))

(def original-recognition (atom nil))

(use-fixtures :each
  {:before #(reset! original-recognition
                    [(.-SpeechRecognition js/globalThis)
                     (.-webkitSpeechRecognition js/globalThis)])
   :after #(do
             (voice-input/stop!)
             (set! (.-SpeechRecognition js/globalThis)
                   (nth @original-recognition 0))
             (set! (.-webkitSpeechRecognition js/globalThis)
                   (nth @original-recognition 1)))})

(defn install-recognition! [instances start-fn]
  (set! (.-SpeechRecognition js/globalThis)
        (fn []
          (let [recognition (js-obj "abortCount" 0)]
            (set! (.-start recognition) (fn [] (start-fn recognition)))
            (set! (.-abort recognition)
                  (fn []
                    (set! (.-abortCount recognition)
                          (inc (.-abortCount recognition)))))
            (set! (.-stop recognition) (fn [] nil))
            (swap! instances conj recognition)
            recognition))))

(defn result-event [final? & transcripts]
  (let [result (to-array (map #(js-obj "transcript" %) transcripts))]
    (set! (.-isFinal result) final?)
    (js-obj "results" (array result))))

(deftest unsupported-recognition-returns-an-explicit-error
  (set! (.-SpeechRecognition js/globalThis) js/undefined)
  (set! (.-webkitSpeechRecognition js/globalThis) js/undefined)
  (let [errors (atom [])]
    (is (false? (voice-input/supported?)))
    (is (= :unsupported (voice-input/start! {:on-error #(swap! errors conj %)})))
    (is (= [:unsupported] @errors))))

(deftest recognition-configures-french-and-returns-all-alternatives
  (let [instances (atom [])
        results (atom [])
        endings (atom 0)]
    (install-recognition! instances (fn [_] nil))
    (is (voice-input/supported?))
    (is (= :listening
           (voice-input/start! {:locale "fr-FR"
                                :on-result #(swap! results conj %)
                                :on-end #(swap! endings inc)})))
    (let [recognition (first @instances)]
      (is (= "fr-FR" (.-lang recognition)))
      (is (false? (.-interimResults recognition)))
      (is (false? (.-continuous recognition)))
      (is (= 5 (.-maxAlternatives recognition)))
      ((.-onresult recognition) (result-event true " Pé " "pée"))
      (is (= [[" Pé " "pée"]] @results))
      ((.-onend recognition) nil)
      ((.-onend recognition) nil))
    (is (= 1 @endings))
    (is (nil? @voice-input/active-recognition))))

(deftest stale-recognition-callbacks-are-ignored
  (let [instances (atom [])
        results (atom [])
        errors (atom [])]
    (install-recognition! instances (fn [_] nil))
    (voice-input/start! {:on-result #(swap! results conj %)
                         :on-error #(swap! errors conj %)})
    (voice-input/start! {:on-result #(swap! results conj %)
                         :on-error #(swap! errors conj %)})
    (let [^js first-recognition (nth @instances 0)
          ^js second-recognition (nth @instances 1)]
      (is (= 1 (.-abortCount first-recognition)))
      ((.-onresult first-recognition) (result-event true "ancien"))
      ((.-onerror first-recognition) (js-obj "error" "stale"))
      ((.-onend first-recognition) nil)
      (is (empty? @results))
      (is (empty? @errors))
      ((.-onresult second-recognition) (result-event true "nouveau")))
    (is (= [["nouveau"]] @results))
    (is (empty? @errors))))

(deftest interim-results-are-ignored-and-final-results-finish-immediately
  (let [instances (atom [])
        results (atom [])
        endings (atom 0)]
    (install-recognition! instances (fn [_] nil))
    (voice-input/start! {:on-result #(swap! results conj %)
                         :on-end #(swap! endings inc)})
    (let [recognition (first @instances)]
      ((.-onresult recognition) (result-event false "interim"))
      (is (empty? @results))
      (is (zero? @endings))
      (is (identical? recognition @voice-input/active-recognition))
      ((.-onresult recognition) (result-event true "final")))
    (is (= [["final"]] @results))
    (is (= 1 @endings))
    (is (nil? @voice-input/active-recognition))))

(deftest recognition-error-clears-active-state-without-onend
  (let [instances (atom [])
        errors (atom [])
        endings (atom 0)]
    (install-recognition! instances (fn [_] nil))
    (voice-input/start! {:on-error #(swap! errors conj %)
                         :on-end #(swap! endings inc)})
    (let [recognition (first @instances)]
      ((.-onerror recognition) (js-obj "error" "network"))
      (is (nil? @voice-input/active-recognition))
      ((.-onend recognition) nil))
    (is (= ["network"] @errors))
    (is (zero? @endings))))

(deftest recognition-start-failure-is-reported-once
  (let [instances (atom [])
        errors (atom [])
        endings (atom 0)]
    (install-recognition! instances
                          (fn [_]
                            (let [error (js/Error. "denied")]
                              (set! (.-name error) "NotAllowedError")
                              (throw error))))
    (is (= :error (voice-input/start! {:on-error #(swap! errors conj %)
                                      :on-end #(swap! endings inc)})))
    (let [recognition (first @instances)]
      ((.-onend recognition) nil))
    (is (= ["NotAllowedError"] @errors))
    (is (zero? @endings))
    (is (nil? @voice-input/active-recognition))))
