(ns app.audio-test
  (:require [app.audio :as audio]
            [cljs.test :refer [async deftest is use-fixtures]]))

(def original-audio (atom nil))

(use-fixtures :each
  {:before #(reset! original-audio (.-Audio js/globalThis))
   :after #(do
             (audio/stop!)
             (set! (.-Audio js/globalThis) @original-audio))})

(defn install-audio! [instances play-fn]
  (set! (.-Audio js/globalThis)
        (fn [src]
          (let [instance (js-obj "src" src "currentTime" 0 "pauseCount" 0)]
            (set! (.-pause instance)
                  (fn []
                    (set! (.-pauseCount instance) (inc (.-pauseCount instance)))))
            (set! (.-play instance) (fn [] (play-fn instance)))
            (swap! instances conj instance)
            instance))))

(deftest unsupported-audio-does-not-report-a-file-error
  (let [errors (atom [])]
    (with-redefs [audio/supported? (constantly false)]
      (is (= :unsupported (audio/play! "assets/audio/fr/test.mp3"
                                      {:on-error #(swap! errors conj %)}))))
    (is (empty? @errors))
    (is (nil? @audio/active-audio))))

(deftest audio-ends-exactly-once
  (let [instances (atom [])
        endings (atom 0)
        errors (atom [])]
    (install-audio! instances (fn [_] nil))
    (with-redefs [audio/supported? (constantly true)]
      (is (= :speaking (audio/play! "assets/audio/fr/test.mp3"
                                   {:on-end #(swap! endings inc)
                                    :on-error #(swap! errors conj %)}))))
    (let [instance (first @instances)]
      (is (= "assets/audio/fr/test.mp3" (.-src instance)))
      ((.-onended instance) nil)
      ((.-onended instance) nil))
    (is (= 1 @endings))
    (is (empty? @errors))
    (is (nil? @audio/active-audio))))

(deftest stale-audio-callbacks-are-ignored
  (let [instances (atom [])
        endings (atom 0)
        errors (atom [])]
    (install-audio! instances (fn [_] nil))
    (with-redefs [audio/supported? (constantly true)]
      (audio/play! "first.mp3" {:on-end #(swap! endings inc)
                                :on-error #(swap! errors conj %)})
      (audio/play! "second.mp3" {:on-end #(swap! endings inc)
                                 :on-error #(swap! errors conj %)}))
    (let [^js first-instance (nth @instances 0)
          ^js second-instance (nth @instances 1)]
      (is (= 1 (.-pauseCount first-instance)))
      ((.-onerror first-instance) nil)
      ((.-onended first-instance) nil)
      (is (empty? @errors))
      (is (zero? @endings))
      ((.-onerror second-instance) nil)
      ((.-onended second-instance) nil))
    (is (= [:audio-error] @errors))
    (is (zero? @endings))
    (is (nil? @audio/active-audio))))

(deftest playback-position-uses-media-time-and-metadata-fallback
  (let [instances (atom [])]
    (install-audio! instances (fn [_] nil))
    (with-redefs [audio/supported? (constantly true)]
      (audio/play! "test.mp3" {:duration-ms 2000}))
    (let [instance (first @instances)]
      (set! (.-currentTime instance) 0.25)
      (is (= {:current-ms 250 :duration-ms 2000} (audio/playback-position)))
      (set! (.-duration instance) 4)
      (is (= {:current-ms 250 :duration-ms 4000} (audio/playback-position)))
      ((.-onended instance) nil)
      (is (nil? (audio/playback-position))))))

(deftest synchronous-play-failure-is-reported
  (let [instances (atom [])
        errors (atom [])]
    (install-audio! instances (fn [_] (throw (js/Error. "denied"))))
    (with-redefs [audio/supported? (constantly true)]
      (is (= :audio-error (audio/play! "test.mp3"
                                      {:on-error #(swap! errors conj %)}))))
    (is (= ["Error"] @errors))
    (is (nil? @audio/active-audio))))

(deftest rejected-play-promise-is-reported
  (async done
    (let [instances (atom [])]
      (install-audio! instances
                      (fn [_]
                        (let [error (js/Error. "denied")]
                          (set! (.-name error) "NotAllowedError")
                          (js/Promise.reject error))))
      (with-redefs [audio/supported? (constantly true)]
        (is (= :speaking
               (audio/play! "test.mp3"
                            {:on-error (fn [error]
                                         (is (= "NotAllowedError" error))
                                         (is (nil? @audio/active-audio))
                                         (done))})))))))

(deftest audio-listeners-receive-start-and-stop-events
  (let [instances (atom [])
        events (atom [])
        unsub (audio/add-listener! #(swap! events conj %))]
    (try
      (install-audio! instances (fn [_] nil))
      (with-redefs [audio/supported? (constantly true)]
        (audio/play! "test.mp3" {})
        (audio/stop!))
      (is (= [:start :stop] @events))
      (finally (unsub)))))
