(ns app.playback
  (:require [app.audio :as audio]
            [app.sfx :as sfx]
            [app.state :as st]
            [app.tts :as tts]
            [app.voice-input :as voice-input]
            [clojure.string :as str]
            [learning.reading :as reading]
            [learning.session :as session]))

(defonce tts-cleanup (atom nil))
(defonce fullscreen-cleanup (atom nil))
(defonce auto-advance-timer (atom nil))
(defonce countdown-timer (atom nil))
(defonce celebration-timer (atom nil))
(defonce playback-generation (atom 0))

(declare advance!)

(defn celebration-delay-ms []
  (if (exists? js/window) 500 0))

(defn cancel-celebration! []
  (when-let [t @celebration-timer] (js/clearTimeout t))
  (reset! celebration-timer nil)
  (when (:celebrating? @st/practice-state)
    (swap! st/practice-state assoc :celebrating? false)))

(defn cancel-auto-advance! []
  (swap! playback-generation inc)
  (when-let [timer @auto-advance-timer] (js/clearTimeout timer))
  (reset! auto-advance-timer nil))

(defn cancel-countdown! []
  (when-let [timer @countdown-timer] (js/clearInterval timer))
  (reset! countdown-timer nil))

(defn- cancel-timers! []
  (cancel-auto-advance!)
  (cancel-celebration!)
  (cancel-countdown!))

(defn- set-body-immersive! [enabled?]
  (when (and (exists? js/document) (.-body js/document))
    (.toggle (.-classList (.-body js/document)) "immersive-active" enabled?)))

(defn- exit-browser-fullscreen! []
  (when (and (exists? js/document)
             (.-fullscreenElement js/document)
             (fn? (.-exitFullscreen js/document)))
    (when-let [res (.exitFullscreen js/document)]
      (.catch res (fn [_] nil)))))

(defn- mark-fullscreen-error! []
  (swap! st/practice-state assoc :fullscreen? false :fullscreen-error? true))

(defn- request-browser-fullscreen! []
  (when (exists? js/document)
    (let [el (.getElementById js/document "lesson-player")]
      (if (and el (fn? (.-requestFullscreen el)))
        (try
          (when-let [req (.requestFullscreen el)]
            (-> req
                (.then #(swap! st/practice-state
                               (fn [s]
                                 (if (:immersive? s)
                                   (assoc s :fullscreen? true
                                          :fullscreen-error? false)
                                   s))))
                (.catch (fn [_] (mark-fullscreen-error!)))))
          (catch :default _ (mark-fullscreen-error!)))
        (mark-fullscreen-error!)))))

(defn stop-speech! []
  (audio/stop!)
  (voice-input/stop!)
  (tts/stop!)
  (swap! st/practice-state assoc :tts-status :idle :voice-input-status :idle))

(defn- speak-browser! [text {:keys [locale on-end on-error]}]
  (if (str/blank? text)
    (do (swap! st/practice-state assoc :tts-status :voice-unavailable)
        (when on-error (on-error :voice-unavailable))
        :voice-unavailable)
    (let [res (tts/speak!
               text
               {:locale (or locale tts/default-locale)
                :on-end #(do (swap! st/practice-state assoc :tts-status :idle)
                             (when on-end (on-end)))
                :on-error #(do (swap! st/practice-state assoc
                                      :tts-status (st/status-keyword %))
                               (when on-error (on-error %)))})]
      (when-not (= :speaking res)
        (swap! st/practice-state assoc :tts-status res))
      res)))

(defn speak-text!
  ([text] (speak-text! text {}))
  ([text {:keys [asset-id on-end on-error]}]
   (stop-speech!)
   (let [state @st/practice-state
         asset (st/asset-by-id state asset-id)
         src (:media/uri asset)
         locale (st/current-locale state)
         on-done #(do (swap! st/practice-state assoc :tts-status :idle)
                      (when on-end (on-end)))]
     (swap! st/practice-state assoc :tts-status :speaking)
     (if (seq src)
       (let [res (audio/play!
                  src
                  {:on-end on-done
                   :duration-ms (:duration-ms asset)
                   :on-error (fn [_]
                               (speak-browser! text {:locale locale
                                                     :on-end on-end
                                                     :on-error on-error}))})]
         (if (= :unsupported res)
           (speak-browser! text {:locale locale :on-end on-end
                                 :on-error on-error})
           res))
       (speak-browser! text {:locale locale :on-end on-end
                             :on-error on-error})))))

(defn play-prompt! []
  (let [state @st/practice-state]
    (when-not (:lesson-complete? state)
      (when-let [ex (session/current-exercise (:pack state) state)]
        (speak-text! (reading/prompt-speech-text ex)
                     {:asset-id (get-in ex [:prompt :audio-asset/id])})))))

(defn schedule-auto-advance! []
  (when-let [delay-ms (st/auto-advance-ms @st/practice-state)]
    (cancel-auto-advance!)
    (let [gen @playback-generation
          l-idx (:lesson-index @st/practice-state)
          e-idx (:exercise-index @st/practice-state)]
      (reset! auto-advance-timer
              (js/setTimeout
               (fn []
                 (reset! auto-advance-timer nil)
                 (let [s @st/practice-state]
                   (when (and (= gen @playback-generation)
                              (st/auto-mode? s)
                              (:answered? s)
                              (= l-idx (:lesson-index s))
                              (= e-idx (:exercise-index s)))
                     (advance!))))
               delay-ms)))))

(defn play-reference! []
  (let [state @st/practice-state]
    (when-let [ex (session/current-exercise (:pack state) state)]
      (cancel-auto-advance!)
      (let [text (reading/reference-speech-text ex)
            aid (get-in ex [:answer-key :reference-answer :audio-asset/id])]
        (if (st/auto-reference? state)
          (speak-text! text {:asset-id aid
                             :on-end #(schedule-auto-advance!)
                             :on-error (fn [_] (schedule-auto-advance!))})
          (speak-text! text {:asset-id aid}))))))

(defn- tick-countdown! []
  (let [previous @st/practice-state]
    (when-not (or (:timer-paused? previous)
                  (= :listening (:voice-input-status previous)))
      (let [next-state (session/tick (:pack previous) previous (st/now-ms))]
        (when-not (identical? previous next-state)
          (reset! st/practice-state next-state))
        (when (and (not (:lesson-complete? previous))
                   (:lesson-complete? next-state))
          (st/persist-transition! previous next-state)
          (cancel-timers!)
          (stop-speech!))))))

(defn start-countdown! []
  (cancel-countdown!)
  (let [state @st/practice-state]
    (when (and (session/timer-running? state)
               (some? (:deadline-ms state))
               (not (:timer-paused? state)))
      (reset! countdown-timer (js/setInterval tick-countdown! 200)))))

(defn pause-timer! []
  (let [now (st/now-ms)]
    (cancel-countdown!)
    (swap! st/practice-state
           (fn [state]
             (if (and (session/timer-running? state)
                      (not (:timer-paused? state)))
               (let [left (max 0 (- (or (:deadline-ms state) now) now))]
                 (assoc state
                        :timer-paused? true
                        :remaining-ms left
                        :deadline-ms nil))
               state)))))

(defn resume-timer! []
  (let [now (st/now-ms)]
    (swap! st/practice-state
           (fn [state]
             (if (and (session/timer-running? state) (:timer-paused? state))
               (assoc state
                      :timer-paused? false
                      :deadline-ms (+ now (or (:remaining-ms state) 0)))
               state)))
    (start-countdown!)))

(defn extend-timer! [extra-ms]
  (swap! st/practice-state
         (fn [state]
           (if (session/timer-running? state)
             (cond-> (update state :remaining-ms (fnil + 0) extra-ms)
               (and (not (:timer-paused? state)) (some? (:deadline-ms state)))
               (update :deadline-ms + extra-ms))
             state))))

(defn start-lesson! []
  (cancel-timers!)
  (stop-speech!)
  (let [ts (st/now-ms)
        prev @st/practice-state
        next-state (swap! st/practice-state
                          (fn [s]
                            (st/reset-exercise-ux
                             (assoc (session/start-lesson
                                     (:pack s) (st/ensure-run s ts) ts)
                                    :timer-paused? false
                                    :immersive? true
                                    :fullscreen-error? false))))]
    (set-body-immersive! true)
    (request-browser-fullscreen!)
    (st/persist-transition! prev next-state ts)
    (start-countdown!)
    (when (st/auto-prompt? next-state)
      (play-prompt!))))

(defn retry! []
  (cancel-auto-advance!)
  (stop-speech!)
  (let [next-state (swap! st/practice-state
                          #(session/retry (:pack %) %))]
    (when (st/auto-prompt? next-state)
      (play-prompt!))))

(defn exit-immersive! []
  (cancel-auto-advance!)
  (cancel-celebration!)
  (when-not (session/timer-running? @st/practice-state)
    (cancel-countdown!))
  (stop-speech!)
  (set-body-immersive! false)
  (swap! st/practice-state assoc
         :immersive? false :fullscreen? false :fullscreen-error? false
         :response-mode :grapheme->sound)
  (st/announce! "Mode plein écran quitté.")
  (exit-browser-fullscreen!))

(defn start-immersive! []
  (cancel-auto-advance!)
  (stop-speech!)
  (swap! st/practice-state assoc :immersive? true :fullscreen-error? false)
  (st/announce! "Mode plein écran activé.")
  (set-body-immersive! true)
  (request-browser-fullscreen!)
  (start-countdown!)
  (when (st/auto-prompt? @st/practice-state)
    (play-prompt!)))

(defn sync-fullscreen! []
  (when (exists? js/document)
    (let [was? (true? (:fullscreen? @st/practice-state))
          active? (some? (.-fullscreenElement js/document))]
      (swap! st/practice-state assoc :fullscreen? active?)
      (when (and was? (not active?) (:immersive? @st/practice-state))
        (exit-immersive!)))))

(defn init-fullscreen! []
  (when-let [cleanup @fullscreen-cleanup] (cleanup))
  (when (exists? js/document)
    (let [handler (fn [_] (sync-fullscreen!))]
      (.addEventListener js/document "fullscreenchange" handler)
      (reset! fullscreen-cleanup
              #(.removeEventListener js/document "fullscreenchange" handler)))))

(defn init-tts! []
  (when-let [cleanup @tts-cleanup] (cleanup))
  (swap! st/practice-state assoc
         :tts-supported (tts/supported?)
         :tts-voices (tts/voices))
  (reset! tts-cleanup
          (tts/watch-voices!
           #(swap! st/practice-state assoc :tts-voices %))))

(defn- schedule-celebration! []
  (let [delay-ms (celebration-delay-ms)]
    (if (pos? delay-ms)
      (do (cancel-celebration!)
          (swap! st/practice-state assoc :celebrating? true)
          (reset! celebration-timer
                  (js/setTimeout #(do (reset! celebration-timer nil)
                                      (advance!))
                                 delay-ms)))
      (advance!))))

(defn- handle-correct! [next-state]
  (let [lesson (session/current-lesson (:pack next-state) next-state)
        last? (= (:exercise-index next-state)
                 (dec (count (:exercise-refs lesson))))]
    (when (:sfx-enabled? next-state)
      (sfx/play! (if last? :fanfare :correct)))
    (schedule-celebration!)))

(defn- handle-incorrect! [next-state]
  (when (:sfx-enabled? next-state)
    (sfx/play! :wrong))
  (swap! st/practice-state
         #(-> %
              (update :wrong-choice-ids (fnil conj #{})
                      (:selected-choice next-state))
              (update :wrong-attempts-count (fnil inc 0))))
  (cond
    (and (st/retry-lesson? next-state) (st/auto-prompt? next-state))
    (play-prompt!)
    (st/auto-reference? next-state)
    (play-reference!)
    (some? (st/auto-advance-ms next-state))
    (schedule-auto-advance!)))

(defn- after-answer! [prev next-state]
  (cond
    (and (:lesson-complete? next-state) (not (:lesson-complete? prev)))
    (cancel-timers!)
    (session/current-correct? (:pack next-state) next-state)
    (handle-correct! next-state)
    :else
    (handle-incorrect! next-state)))

(defn answer!
  ([choice-id] (answer! choice-id nil nil))
  ([choice-id input-method] (answer! choice-id input-method nil))
  ([choice-id input-method expected-key]
   (let [state @st/practice-state
         ex (session/current-exercise (:pack state) state)
         cur-key (when ex [(:exercise/id ex) (:exercise/version ex)])
         correct-ids (reading/correct-choice-ids ex (:response-mode state))]
     (when (or (nil? expected-key) (= expected-key cur-key))
       (cancel-auto-advance!)
       (stop-speech!)
       (let [ts (st/now-ms)
             prev @st/practice-state
             next-state (swap! st/practice-state
                               #(session/answer (:pack %) (st/ensure-run % ts)
                                                choice-id correct-ids
                                                input-method ts))]
         (st/persist-transition! prev next-state ts)
         (after-answer! state next-state))))))

(defn retry-and-answer! [choice-id input-method expected-key]
  (when (st/can-retry-directly? @st/practice-state)
    (swap! st/practice-state #(session/retry (:pack %) %)))
  (answer! choice-id input-method expected-key))

(defn advance! []
  (cancel-auto-advance!)
  (cancel-celebration!)
  (stop-speech!)
  (let [ts (st/now-ms)
        prev @st/practice-state
        next-state (swap! st/practice-state
                          #(st/reset-exercise-ux
                            (session/advance (:pack %) % ts)))]
    (st/persist-transition! prev next-state ts)
    (if (:lesson-complete? next-state)
      (cancel-countdown!)
      (when (and (session/timer-running? next-state) (nil? @countdown-timer))
        (start-countdown!)))
    (when (st/auto-prompt? next-state)
      (play-prompt!))))

(defn select-lesson! [lesson-index]
  (cancel-timers!)
  (stop-speech!)
  (set-body-immersive! false)
  (exit-browser-fullscreen!)
  (let [prev @st/practice-state
        next-state (swap! st/practice-state
                          st/selected-lesson-state lesson-index)]
    (st/persist-transition! prev next-state)))

(defn select-and-start-lesson! [lesson-index]
  (select-lesson! lesson-index)
  (let [state @st/practice-state
        ex (session/current-exercise (:pack state) state)]
    (when (and (st/discovery-mode? state)
               (st/sound-mode-supported? ex)
               (st/audio-enabled? state))
      (swap! st/practice-state assoc :response-mode :sound->grapheme))
    (when (and (not (st/requires-start? @st/practice-state))
               (st/audio-enabled? @st/practice-state))
      (play-prompt!))))

(defn restart! []
  (cancel-timers!)
  (stop-speech!)
  (let [prev @st/practice-state
        next-state (swap! st/practice-state
                          #(st/reset-exercise-ux
                            (merge % (session/restart-lesson %)
                                   {:timer-paused? false})))]
    (st/persist-transition! prev next-state)
    (when (st/auto-prompt? next-state)
      (play-prompt!))))

(defn next-lesson! []
  (when (session/next-lesson-available?
         (:pack @st/practice-state) @st/practice-state)
    (select-lesson! (inc (:lesson-index @st/practice-state)))))

(defn apply-rules! [event]
  (.preventDefault event)
  (let [state @st/practice-state
        rules (session/normalize-rules (:draft-rules state))]
    (if-not (session/valid-learner-rules? rules)
      (swap! st/practice-state assoc :rules-error
             "Utilise des nombres entiers dans les limites indiquées.")
      (let [ts (st/now-ms)
            lid (get-in state [:pack :lessons (:lesson-index state) :lesson/id])]
        (cancel-timers!)
        (stop-speech!)
        (let [prev @st/practice-state
              next-state (swap! st/practice-state
                                (fn [cur]
                                  (st/reset-exercise-ux
                                   (merge cur
                                          (session/restart-lesson cur)
                                          {:rules rules :draft-rules rules
                                           :rules-error nil :timer-paused? false
                                           :rules-by-lesson
                                           (assoc (:rules-by-lesson cur)
                                                  lid rules)}))))]
          (st/persist-transition! prev next-state ts)
          (st/persist-settings! lid rules ts))))))

(defn set-response-mode! [mode]
  (let [state @st/practice-state
        ex (session/current-exercise (:pack state) state)]
    (when (and (contains? #{:grapheme->sound :sound->grapheme} mode)
               (not (:answered? state))
               (or (not= :sound->grapheme mode)
                   (and (st/sound-mode-supported? ex)
                        (st/audio-enabled? state))))
      (cancel-auto-advance!)
      (stop-speech!)
      (swap! st/practice-state assoc :response-mode mode)
      (when (st/auto-prompt? @st/practice-state)
        (play-prompt!)))))

(defn- handle-voice-result! [expected-key transcripts]
  (let [cur @st/practice-state
        cur-ex (session/current-exercise (:pack cur) cur)
        cur-key (when cur-ex [(:exercise/id cur-ex) (:exercise/version cur-ex)])]
    (when (and (= expected-key cur-key)
               (not (:answered? cur))
               (not (:lesson-complete? cur)))
      (if-let [choice (reading/matching-voice-choice
                       (st/response-choices cur-ex cur) transcripts)]
        (answer! (:choice/id choice) :voice expected-key)
        (swap! st/practice-state assoc :voice-input-status :uncertain)))))

(defn start-voice-input! []
  (let [state @st/practice-state
        ex (session/current-exercise (:pack state) state)]
    (if-not (st/voice-input-available? ex state)
      (do (swap! st/practice-state assoc :voice-input-status :unsupported)
          :unsupported)
      (let [expected-key (when ex [(:exercise/id ex) (:exercise/version ex)])]
        (cancel-auto-advance!)
        (stop-speech!)
        (swap! st/practice-state assoc :voice-input-status :listening)
        (let [res (voice-input/start!
                   {:locale (st/current-locale state)
                    :on-result #(handle-voice-result! expected-key %)
                    :on-error #(swap! st/practice-state assoc
                                      :voice-input-status
                                      (st/status-keyword %))
                    :on-end #(swap! st/practice-state
                                    (fn [cur]
                                      (if (= :listening
                                             (:voice-input-status cur))
                                        (assoc cur :voice-input-status :idle)
                                        cur)))})]
          (when-not (= :listening res)
            (swap! st/practice-state assoc :voice-input-status res))
          res)))))

(defn toggle-voice-input! []
  (if (= :listening (:voice-input-status @st/practice-state))
    (stop-speech!)
    (start-voice-input!)))
