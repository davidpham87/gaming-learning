(ns app.sfx)

(defonce audio-ctx (atom nil))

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

(defn- play-tone! [ctx {:keys [freq end-freq start-ms duration-ms gain type]
                        :or {gain 0.14 type "sine"}}]
  (let [osc (.createOscillator ctx)
        amp (.createGain ctx)
        t0 (+ (.-currentTime ctx) (/ (or start-ms 0) 1000))
        t1 (+ t0 (/ duration-ms 1000))]
    (set! (.-type osc) type)
    (.setValueAtTime (.-frequency osc) freq t0)
    (when end-freq
      (.exponentialRampToValueAtTime (.-frequency osc) end-freq t1))
    (.setValueAtTime (.-gain amp) 0.0001 t0)
    (.linearRampToValueAtTime (.-gain amp) gain (+ t0 0.015))
    (.exponentialRampToValueAtTime (.-gain amp) 0.0001 t1)
    (.connect osc amp)
    (.connect amp (.-destination ctx))
    (.start osc t0)
    (.stop osc (+ t1 0.02))))

(def sound-specs
  {:correct [{:freq 523.25 :start-ms 0 :duration-ms 120 :gain 0.14}
             {:freq 659.25 :start-ms 90 :duration-ms 180 :gain 0.14}]
   :fanfare [{:freq 523.25 :start-ms 0 :duration-ms 130 :gain 0.14}
             {:freq 659.25 :start-ms 100 :duration-ms 130 :gain 0.14}
             {:freq 783.99 :start-ms 200 :duration-ms 150 :gain 0.14}
             {:freq 1046.5 :start-ms 300 :duration-ms 260 :gain 0.15}]
   :wrong [{:freq 220 :end-freq 185 :start-ms 0 :duration-ms 160
            :gain 0.08 :type "triangle"}]
   :tap [{:freq 420 :start-ms 0 :duration-ms 45 :gain 0.07}]})

(defn play! [sound-key]
  (when-let [tones (get sound-specs sound-key)]
    (when-let [ctx (ensure-ctx!)]
      (try
        (doseq [tone tones]
          (play-tone! ctx tone))
        true
        (catch :default _ false)))))
