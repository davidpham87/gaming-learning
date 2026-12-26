(ns app.chiptune)

(defonce audio-ctx (atom nil))
(defonce music-timer (atom nil))
(defonce step-index (atom 0))

;; Original upbeat 32-step C-major / G / Am / F arcade melody (Hz, nil = rest)
(def lead-melody
  [523.25 659.25 783.99 659.25 523.25 nil 659.25 783.99
   783.99 698.46 587.33 493.88 392.00 nil 587.33 659.25
   440.00 523.25 659.25 523.25 440.00 nil 523.25 659.25
   349.23 440.00 523.25 659.25 587.33 523.25 493.88 nil])

(def bass-line
  [130.81 nil 196.00 nil 130.81 nil 196.00 nil
   196.00 nil 146.83 nil 196.00 nil 146.83 nil
   110.00 nil 164.81 nil 110.00 nil 164.81 nil
   174.61 nil 130.81 nil 196.00 nil 196.00 nil])

(defn supported? []
  (boolean
   (and (exists? js/window)
        (or (.-AudioContext js/window)
            (.-webkitAudioContext js/window)))))

(defn- ensure-ctx! []
  (when (supported?)
    (try
      (let [Ctor (or (.-AudioContext js/window)
                     (.-webkitAudioContext js/window))
            ctx (or @audio-ctx (reset! audio-ctx (new Ctor)))]
        (when (= "suspended" (.-state ctx))
          (some-> (.resume ctx) (.catch (fn [_] nil))))
        ctx)
      (catch :default _ nil))))

(defn- note! [ctx freq start-s dur-s gain type]
  (when freq
    (let [osc (.createOscillator ctx)
          amp (.createGain ctx)
          t0 (+ (.-currentTime ctx) start-s)
          t1 (+ t0 dur-s)]
      (set! (.-type osc) type)
      (.setValueAtTime (.-frequency osc) freq t0)
      (.setValueAtTime (.-gain amp) gain t0)
      (.exponentialRampToValueAtTime (.-gain amp) 0.0001 t1)
      (.connect osc amp)
      (.connect amp (.-destination ctx))
      (.start osc t0)
      (.stop osc (+ t1 0.01)))))

(defn- hat! [ctx start-s]
  (let [frames 1024
        buf (.createBuffer ctx 1 frames (.-sampleRate ctx))
        data (.getChannelData buf 0)
        src (.createBufferSource ctx)
        amp (.createGain ctx)
        t0 (+ (.-currentTime ctx) start-s)]
    (dotimes [i frames]
      (aset data i (* (- (* 2.0 (js/Math.random)) 1.0) (- 1.0 (/ i frames)))))
    (set! (.-buffer src) buf)
    (.setValueAtTime (.-gain amp) 0.025 t0)
    (.exponentialRampToValueAtTime (.-gain amp) 0.0001 (+ t0 0.035))
    (.connect src amp)
    (.connect amp (.-destination ctx))
    (.start src t0)))

(defn- play-step! []
  (when-let [ctx (ensure-ctx!)]
    (try
      (let [i (mod @step-index (count lead-melody))]
        (swap! step-index inc)
        (note! ctx (nth lead-melody i) 0 0.13 0.032 "square")
        (note! ctx (nth bass-line i) 0 0.16 0.045 "triangle")
        (when (zero? (mod i 2))
          (hat! ctx 0)))
      (catch :default _ nil))))

(defn stop-music! []
  (when-let [t @music-timer]
    (js/clearInterval t)
    (reset! music-timer nil)))

(defn start-music!
  ([] (start-music! (constantly 1)))
  ([level-fn]
   (stop-music!)
   (when (supported?)
     (let [lvl (max 1 (or (when level-fn (level-fn)) 1))
           step-ms (max 125 (- 180 (* 6 (dec lvl))))]
       (reset! music-timer (js/setInterval play-step! step-ms))))))

(def sfx-specs
  {:move [[320 0 0.035 0.03 "square"]]
   :rotate [[440 0 0.04 0.035 "square"] [660 0.03 0.05 0.035 "square"]]
   :lock [[180 0 0.06 0.05 "triangle"]]
   :clear [[523.25 0 0.08 0.06 "square"]
           [659.25 0.06 0.09 0.06 "square"]
           [783.99 0.12 0.12 0.06 "square"]]
   :tetris [[523.25 0 0.08 0.07 "square"]
            [659.25 0.07 0.08 0.07 "square"]
            [783.99 0.14 0.08 0.07 "square"]
            [1046.5 0.21 0.24 0.08 "square"]]
   :game-over [[330 0 0.14 0.06 "triangle"]
               [261.63 0.14 0.14 0.06 "triangle"]
               [196.0 0.28 0.28 0.07 "triangle"]]})

(defn play-sfx! [event-key]
  (when-let [tones (get sfx-specs event-key)]
    (when-let [ctx (ensure-ctx!)]
      (try
        (doseq [[freq start-s dur-s gain type] tones]
          (note! ctx freq start-s dur-s gain type))
        true
        (catch :default _ false)))))
