(ns app.voice-input)

(defonce active-recognition (atom nil))

(defn- recognition-constructor []
  (cond
    (exists? js/SpeechRecognition) js/SpeechRecognition
    (exists? js/webkitSpeechRecognition) js/webkitSpeechRecognition
    :else nil))

(defn supported? []
  (some? (recognition-constructor)))

(defn stop! []
  (when-let [recognition @active-recognition]
    (reset! active-recognition nil)
    (try
      (.abort recognition)
      (catch :default _
        (try
          (.stop recognition)
          (catch :default _ nil))))))

(defn- finish! [recognition]
  (when (identical? recognition @active-recognition)
    (reset! active-recognition nil)
    true))

(defn- result-transcripts [event]
  (let [result (aget (.-results event) 0)]
    (loop [index 0
           transcripts []]
      (if (< index (.-length result))
        (recur (inc index)
               (conj transcripts (.-transcript (aget result index))))
        transcripts))))

(defn start! [{:keys [locale on-result on-error on-end]
               :or {locale "fr-FR"}}]
  (stop!)
  (if-let [Recognition (recognition-constructor)]
    (let [recognition (new Recognition)
          result (atom :listening)]
      (set! (.-lang recognition) locale)
      (set! (.-interimResults recognition) false)
      (set! (.-continuous recognition) false)
      (set! (.-maxAlternatives recognition) 5)
      (reset! active-recognition recognition)
      (set! (.-onresult recognition)
            (fn [event]
              (when (identical? recognition @active-recognition)
                (let [result (aget (.-results event) 0)]
                  (when (and result (true? (.-isFinal result)))
                    (when (finish! recognition)
                      (try
                        (when on-result
                          (on-result (result-transcripts event)))
                        (finally
                          (when on-end (on-end))))))))))
      (set! (.-onerror recognition)
            (fn [event]
              (when (finish! recognition)
                (reset! result :error)
                (when on-error
                  (on-error (or (.-error event) :error))))))
      (set! (.-onend recognition)
            (fn []
              (when (finish! recognition)
                (when on-end (on-end)))))
      (try
        (.start recognition)
        (catch :default error
          (when (finish! recognition)
            (reset! result :error)
            (when on-error
              (on-error (or (.-error error) (.-name error) :error))))))
      @result)
    (do
      (when on-error (on-error :unsupported))
      :unsupported)))
