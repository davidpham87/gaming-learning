(ns app.quests
  (:require [app.playback :as playback]
            [app.state :as st]
            [learning.quests :as quests]
            [learning.session :as session]))

(defn- prepare-start-audio! []
  (let [state @st/practice-state
        ex (session/current-exercise (:pack state) state)]
    (when (and (st/discovery-mode? state)
               (st/sound-mode-supported? ex)
               (st/audio-enabled? state))
      (swap! st/practice-state assoc :response-mode :sound->grapheme))
    (when (and (not (st/requires-start? @st/practice-state))
               (st/audio-enabled? @st/practice-state))
      (playback/play-prompt!))))

(defn select-full-lesson! [lesson-index]
  (when-let [base (st/active-base-pack @st/practice-state)]
    (swap! st/practice-state assoc
           :pack base :quest-index nil :review-mode? false))
  (playback/select-and-start-lesson! lesson-index))

(defn select-quest! [lesson-index quest-index]
  (when-let [base (st/active-base-pack @st/practice-state)]
    (let [sliced (quests/quest-pack base lesson-index quest-index)]
      (swap! st/practice-state assoc
             :pack sliced :quest-index quest-index :review-mode? false)
      (playback/select-lesson! lesson-index)
      (swap! st/practice-state assoc
             :pack sliced :quest-index quest-index :review-mode? false)
      (prepare-start-audio!))))

(defn start-mistake-review! []
  (let [state @st/practice-state
        review (quests/review-pack (:pack state) state)]
    (when review
      (playback/cancel-celebration!)
      (playback/cancel-auto-advance!)
      (playback/cancel-countdown!)
      (playback/stop-speech!)
      (swap! st/practice-state
             #(st/reset-exercise-ux
               (merge % (session/start)
                      {:pack review
                       :review-mode? true
                       :quest-index nil
                       :lesson-index 0
                       :rules nil
                       :draft-rules session/default-learner-rules
                       :response-mode :grapheme->sound
                       :timer-paused? false})))
      (prepare-start-audio!)
      true)))
