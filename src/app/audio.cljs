(ns app.audio)

(defonce active-audio (atom nil))
(defonce active-duration-ms (atom nil))
(defonce listeners (atom #{}))

(defn add-listener! [listener]
  (swap! listeners conj listener)
  (fn [] (swap! listeners disj listener)))

(defn- notify! [event]
  (doseq [listener @listeners]
    (try
      (listener event)
      (catch :default _ nil))))

(defn supported? []
  (and (exists? js/window)
       (exists? js/Audio)))

(defn stop! []
  (reset! active-duration-ms nil)
  (when-let [audio @active-audio]
    (reset! active-audio nil)
    (try
      (.pause audio)
      (set! (.-currentTime audio) 0)
      (catch :default _ nil))
    (notify! :stop)))

(defn- finish! [audio]
  (when (identical? audio @active-audio)
    (reset! active-audio nil)
    (reset! active-duration-ms nil)
    (notify! :stop)
    true))

(defn playback-position []
  (when-let [audio @active-audio]
    (let [media-duration (.-duration audio)
          duration-ms (if (and (number? media-duration)
                               (js/isFinite media-duration)
                               (pos? media-duration))
                        (* 1000 media-duration)
                        @active-duration-ms)]
      {:current-ms (* 1000 (or (.-currentTime audio) 0))
       :duration-ms duration-ms})))

(defn- handle-play-error! [audio error result on-error]
  (when (finish! audio)
    (reset! result :audio-error)
    (when on-error
      (on-error (or (and error (.-name error)) :audio-error)))))

(defn- wire-events! [audio result on-end on-error]
  (set! (.-onended audio)
        (fn [_]
          (when (and (finish! audio) on-end)
            (on-end))))
  (set! (.-onerror audio)
        (fn [_]
          (when (finish! audio)
            (reset! result :audio-error)
            (when on-error (on-error :audio-error))))))

(defn play! [src {:keys [on-end on-error duration-ms]}]
  (stop!)
  (if-not (and (seq src) (supported?))
    :unsupported
    (let [audio (js/Audio. src)
          result (atom :speaking)]
      (reset! active-audio audio)
      (reset! active-duration-ms duration-ms)
      (wire-events! audio result on-end on-error)
      (notify! :start)
      (try
        (let [play-result (.play audio)]
          (when (and play-result (fn? (.-catch play-result)))
            (.catch play-result
                    #(handle-play-error! audio % result on-error))))
        (catch :default error
          (handle-play-error! audio error result on-error)))
      @result)))
