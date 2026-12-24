(ns app.audio)

(defonce active-audio (atom nil))

(defn supported? []
  (and (exists? js/window)
       (exists? js/Audio)))

(defn stop! []
  (when-let [audio @active-audio]
    (reset! active-audio nil)
    (try
      (.pause audio)
      (set! (.-currentTime audio) 0)
      (catch :default _ nil))))

(defn- finish! [audio]
  (when (identical? audio @active-audio)
    (reset! active-audio nil)
    true))

(defn play! [src {:keys [on-end on-error]}]
  (stop!)
  (if-not (and (seq src) (supported?))
    :unsupported
    (let [audio (js/Audio. src)
          result (atom :speaking)]
      (reset! active-audio audio)
      (set! (.-onended audio)
            (fn [_]
              (when (finish! audio)
                (when on-end (on-end)))))
      (set! (.-onerror audio)
            (fn [_]
              (when (finish! audio)
                (reset! result :audio-error)
                (when on-error (on-error :audio-error)))))
      (try
        (let [play-result (.play audio)]
          (when (and play-result (fn? (.-catch play-result)))
            (.catch play-result
                    (fn [error]
                      (when (finish! audio)
                        (reset! result :audio-error)
                        (when on-error
                          (on-error (or (.-name error) :audio-error))))))))
        (catch :default error
          (when (finish! audio)
            (reset! result :audio-error)
            (when on-error
              (on-error (or (.-name error) :audio-error))))))
      @result)))
