(ns app.keyboard
  (:require [app.playback :as playback]
            [app.state :as st]
            [learning.session :as session]))

(defonce cleanup-fn (atom nil))

(defn- ignored-target? [event]
  (when-let [target (.-target event)]
    (contains? #{"INPUT" "TEXTAREA" "SELECT"} (.-tagName target))))

(defn- trigger-choice! [state index]
  (when-let [ex (session/current-exercise (:pack state) state)]
    (let [choices (vec (st/response-choices ex state))
          choice (get choices index)
          cid (:choice/id choice)
          tried? (contains? (:wrong-choice-ids state) cid)
          can-retry? (st/can-retry-directly? state)
          ex-key [(:exercise/id ex) (:exercise/version ex)]]
      (when (and choice (not tried?) (not (:celebrating? state))
                 (or (not (:answered? state)) can-retry?))
        (if can-retry?
          (playback/retry-and-answer! cid :choice ex-key)
          (playback/answer! cid :choice ex-key))))))

(defn- learning-key-ready? [state ^js event]
  (and (= :ready (:status state))
       (= :learning (:active-section state))
       (not (:parent-modal-open? state))
       (not (ignored-target? event))
       (not (or (.-metaKey event) (.-ctrlKey event) (.-altKey event)))))

(defn- handle-keydown! [^js event]
  (let [state @st/practice-state
        key (.-key event)]
    (when (learning-key-ready? state event)
      (cond
        (and (= "Escape" key) (:immersive? state))
        (playback/exit-immersive!)

        (and (= " " key) (not (:lesson-complete? state))
             (or (not (st/requires-start? state)) (:lesson-started? state)))
        (do (.preventDefault event)
            (playback/play-prompt!))

        (and (contains? #{"1" "2" "3" "4"} key)
             (not (:lesson-complete? state))
             (or (not (st/requires-start? state)) (:lesson-started? state)))
        (trigger-choice! state (dec (js/parseInt key 10)))))))

(defn init! []
  (when-let [cleanup @cleanup-fn] (cleanup))
  (when (and (exists? js/window) (fn? (.-addEventListener js/window)))
    (.addEventListener js/window "keydown" handle-keydown!)
    (reset! cleanup-fn
            #(.removeEventListener js/window "keydown" handle-keydown!))))
