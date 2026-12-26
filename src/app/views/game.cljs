(ns app.views.game
  (:require [app.chiptune :as chiptune]
            [app.config :as config]
            [app.game-render3d :as render3d]
            [app.state :as st]
            [cljs-components.ui.button :as button]
            [cljs-components.ui.card :as card]
            [game.blocks :as blocks]
            [reagent.core :as r]))

(defonce game-state (r/atom (blocks/new-game {:seed 1337 :kid-mode :discovery})))
(defonce music-enabled? (r/atom true))
(defonce tick-timer (atom nil))
(defonce renderer-ref (atom nil))
(defonce touch-start (atom nil))

(defn- random-seed []
  (let [t (if (exists? js/Date) (js/Date.now) 1337)]
    (mod (long t) 2147483647)))

(defn- stop-tick! []
  (when-let [t @tick-timer]
    (js/clearInterval t)
    (reset! tick-timer nil)))

(defn- sync-3d! [state]
  (when-let [r @renderer-ref]
    ((:sync! r) state)))

(defn- apply-cmd! [cmd]
  (let [next-s (swap! game-state blocks/step cmd)
        evt (:last-event next-s)]
    (sync-3d! next-s)
    (when (and evt @music-enabled?)
      (chiptune/play-sfx! evt))
    (when (= :game-over (:status next-s))
      (stop-tick!)
      (chiptune/stop-music!))))

(defn- start-tick! []
  (stop-tick!)
  (let [s @game-state
        ms (blocks/drop-interval-ms (:level s) (:kid-mode s))]
    (reset! tick-timer
            (js/setInterval
             #(when (= :playing (:status @game-state))
                (let [prev-lvl (:level @game-state)]
                  (apply-cmd! :tick)
                  (when (not= prev-lvl (:level @game-state))
                    (start-tick!))))
             ms))))

(defn restart-game! [kid-mode]
  (stop-tick!)
  (let [fresh (reset! game-state
                      (blocks/new-game {:seed (random-seed)
                                        :kid-mode kid-mode}))]
    (sync-3d! fresh)
    (start-tick!)
    (when @music-enabled?
      (chiptune/start-music! #(:level @game-state)))))

(defn toggle-music! []
  (let [on? (swap! music-enabled? not)]
    (if (and on? (= :playing (:status @game-state)))
      (chiptune/start-music! #(:level @game-state))
      (chiptune/stop-music!))))

(defn- handle-key! [e]
  (when (and (not (.-metaKey e)) (not (.-ctrlKey e)) (not (.-altKey e)))
    (case (.-key e)
      "ArrowLeft" (do (.preventDefault e) (apply-cmd! :left))
      "ArrowRight" (do (.preventDefault e) (apply-cmd! :right))
      "ArrowUp" (do (.preventDefault e) (apply-cmd! :rotate))
      ("x" "X") (apply-cmd! :rotate)
      "ArrowDown" (do (.preventDefault e) (apply-cmd! :soft-drop))
      " " (do (.preventDefault e) (apply-cmd! :hard-drop))
      ("p" "P") (apply-cmd! :toggle-pause)
      ("m" "M") (toggle-music!)
      nil)))

(defn- on-touch-start! [e]
  (when-let [t (aget (.-touches e) 0)]
    (reset! touch-start [(.-clientX t) (.-clientY t)])))

(defn- on-touch-end! [e]
  (when-let [[sx sy] @touch-start]
    (reset! touch-start nil)
    (when-let [t (aget (.-changedTouches e) 0)]
      (let [dx (- (.-clientX t) sx)
            dy (- (.-clientY t) sy)]
        (cond
          (and (> (js/Math.abs dx) 28) (> (js/Math.abs dx) (js/Math.abs dy)))
          (apply-cmd! (if (pos? dx) :right :left))
          (and (> dy 36) (> dy (js/Math.abs dx)))
          (apply-cmd! :hard-drop)
          (and (< (js/Math.abs dx) 12) (< (js/Math.abs dy) 12))
          (apply-cmd! :rotate))))))

(defn- next-preview [kind]
  (let [cells (set (get blocks/shapes kind))
        color (get blocks/piece-colors kind "#94a3b8")]
    [:div.game-next-grid {:aria-label (str "Pièce suivante : " (name kind))}
     (for [y (range 2) x (range 4)]
       ^{:key [x y]}
       [:span.game-next-cell
        {:style (when (contains? cells [(- x 1) y])
                  {:background color})}])]))

(defn- fallback-grid [state]
  (let [active (set (when-let [c (:current state)] (blocks/piece-cells c)))
        cur-color (get blocks/piece-colors (get-in state [:current :kind]))]
    [:div.game-fallback-grid {:role "img" :aria-label "Grille de jeu Blocs"}
     (for [y (range blocks/board-height) x (range blocks/board-width)]
       (let [locked (get (:board state) [x y])
             color (cond (contains? active [x y]) cur-color
                         locked (get blocks/piece-colors locked))]
         ^{:key [x y]}
         [:span.game-fallback-cell {:style (when color {:background color})}]))]))

(defn- hud-bar [state kid-mode]
  [:div.game-hud
   [:div.game-stats
    [:span.game-stat [:small "Score"] [:strong (:score state)]]
    [:span.game-stat [:small "Lignes"] [:strong (:lines state)]]
    [:span.game-stat [:small "Niveau"] [:strong (:level state)]]]
   [next-preview (:next state)]
   [:div.game-hud-actions
    [button/button {:skin config/component-skin :variant :tonal :size :sm
                    :aria-pressed @music-enabled?
                    :on-click toggle-music!}
     (if @music-enabled? "Musique : on" "Musique : off")]
    [button/button {:skin config/component-skin :variant :tonal :size :sm
                    :on-click #(apply-cmd! :toggle-pause)}
     (if (= :paused (:status state)) "Reprendre" "Pause")]
    [button/button {:skin config/component-skin :variant :tonal :size :sm
                    :on-click #(restart-game! kid-mode)}
     "Rejouer"]]])

(defn- arcade-controls []
  [:div.game-controls {:role "group" :aria-label "Commandes du jeu"}
   [button/button {:skin config/component-skin :variant :tonal :size :lg
                   :class "game-ctrl-btn" :aria-label "Gauche"
                   :on-click #(apply-cmd! :left)} "◀"]
   [button/button {:skin config/component-skin :variant :tonal :size :lg
                   :class "game-ctrl-btn" :aria-label "Tourner"
                   :on-click #(apply-cmd! :rotate)} "⟳"]
   [button/button {:skin config/component-skin :variant :tonal :size :lg
                   :class "game-ctrl-btn" :aria-label "Droite"
                   :on-click #(apply-cmd! :right)} "▶"]
   [button/button {:skin config/component-skin :variant :tonal :size :lg
                   :class "game-ctrl-btn" :aria-label "Descendre"
                   :on-click #(apply-cmd! :soft-drop)} "▼"]
   [button/button {:skin config/component-skin :variant :primary :size :lg
                   :class "game-ctrl-btn game-drop-btn" :aria-label "Poser"
                   :on-click #(apply-cmd! :hard-drop)} "⤓"]])

(defn- status-overlay [state kid-mode]
  (when (#{:paused :game-over} (:status state))
    [:div.game-overlay {:role "status"}
     [:p (if (= :paused (:status state)) "Pause" "Partie terminée !")]
     [button/button {:skin config/component-skin :variant :primary :size :lg
                     :class "app-button"
                     :on-click (if (= :paused (:status state))
                                 #(apply-cmd! :toggle-pause)
                                 #(restart-game! kid-mode))}
      (if (= :paused (:status state)) "Reprendre" "Rejouer")]]))

(defn game-view [app-state]
  (r/with-let [webgl-failed? (r/atom false)
               kid-mode (:kid-mode app-state)
               mount-3d! (fn [el]
                           (if el
                             (try
                               (let [r (render3d/create-renderer!
                                        el #(reset! webgl-failed? true))]
                                 (reset! renderer-ref r)
                                 ((:sync! r) @game-state))
                               (catch :default _
                                 (reset! webgl-failed? true)))
                             (when-let [r @renderer-ref]
                               ((:dispose! r))
                               (reset! renderer-ref nil))))
               _ (do (restart-game! kid-mode)
                     (when (and (exists? js/window)
                                (fn? (.-addEventListener js/window)))
                       (.addEventListener js/window "keydown" handle-key!)))]
    (let [gs @game-state]
      [card/card {:skin config/component-skin
                  :class "app-status game-blocks-card"
                  :data-game-blocks "true"
                  :aria-labelledby "game-blocks-title"}
       [:div.toybox-header
        [:h2 {:id "game-blocks-title"} "Blocs 3D"]
        [button/button {:skin config/component-skin :variant :tonal :size :sm
                        :on-click #(st/set-section! :learning)}
         "← Retour aux jeux"]]
       [hud-bar gs (:kid-mode app-state)]
       [:div.game-stage-wrap {:on-touch-start on-touch-start!
                              :on-touch-end on-touch-end!}
        (if @webgl-failed?
          [fallback-grid gs]
          [:div.game-canvas-host {:ref mount-3d!}])
        [status-overlay gs (:kid-mode app-state)]]
       [arcade-controls]])
    (finally
      (stop-tick!)
      (chiptune/stop-music!)
      (when (and (exists? js/window) (fn? (.-removeEventListener js/window)))
        (.removeEventListener js/window "keydown" handle-key!))
      (when-let [r @renderer-ref]
        ((:dispose! r))
        (reset! renderer-ref nil)))))
