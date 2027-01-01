(ns app.views.puzzle-stage
  "Thin Reagent stage wrapper for the WebGL 3D and SVG puzzle renderers."
  (:require [app.config :as config]
            [app.puzzle-render3d :as render3d]
            [app.puzzle-svg :as puzzle-svg]
            [cljs-components.ui.button :as button]
            [game.alphabet-puzzle :as puzzle]
            [reagent.core :as r]))

(defn- mount-webgl-handle! [host-el props]
  (try
    (render3d/mount!
     host-el
     {:manifest (:manifest props)
      :state (:state props)
      :on-pick (:on-pick props)
      :on-move (:on-move props)
      :on-drop (:on-drop props)
      :on-cancel (:on-cancel props)
      :on-slot-click (:on-slot-click props)
      :on-placed-click (:on-placed-click props)
      :on-context-lost (:on-context-lost props)})
    (catch :default _
      (when-let [f (:on-mount-error props)] (f))
      nil)))

(defn- dispose-handle! [handle-ref]
  (when-let [h @handle-ref]
    (reset! handle-ref nil)
    ((:dispose! h))))

(defn- mount-from-component! [host-ref handle-ref this]
  (when (and @host-ref (exists? js/window) (exists? js/document))
    (let [props (second (r/argv this))]
      (reset! handle-ref (mount-webgl-handle! @host-ref props)))))

(defn webgl-board
  "Reagent lifecycle wrapper around app.puzzle-render3d/mount!."
  [_]
  (let [host-ref (atom nil)
        handle-ref (atom nil)
        set-host! (fn [el] (reset! host-ref el) nil)]
    (r/create-class
     {:display-name "puzzle-webgl-board"
      :component-did-mount #(mount-from-component! host-ref handle-ref %)
      :component-did-update
      (fn [this _]
        (when-let [h @handle-ref]
          ((:sync! h) (:state (second (r/argv this))))))
      :component-will-unmount (fn [_] (dispose-handle! handle-ref))
      :reagent-render (fn [_] [:div.puzzle-webgl-host {:ref set-host!}])})))

(defn- stage-class [gs]
  (str "puzzle-stage"
       (when (= :split (:puzzle/renderer gs)) " is-split")
       (when (:won? (puzzle/progress-summary gs)) " is-won")
       (when (:puzzle/fullscreen? gs) " is-fullscreen")))

(defn puzzle-stage
  "Render WebGL, SVG, or split puzzle stage pane(s)."
  [manifest gs handlers]
  (let [renderer (:puzzle/renderer gs)
        board-props (assoc handlers :manifest manifest :state gs)]
    [:div {:class (stage-class gs)}
     (when (#{:webgl :split} renderer)
       ^{:key "puzzle-webgl"}
       [:div.puzzle-stage-pane.puzzle-webgl-pane
        [webgl-board board-props]])
     (when (#{:svg :split} renderer)
       ^{:key "puzzle-svg"}
       [:div.puzzle-stage-pane.puzzle-svg-pane
        [:div.puzzle-svg-host
         [puzzle-svg/svg-board board-props]]])]))

(defn puzzle-status-body
  "Loading / error status card body before the puzzle manifest is ready."
  [ms on-retry]
  (if (= :error (:status ms))
    [:div.puzzle-status-box {:role "alert"}
     [:p "Impossible de charger le puzzle Alphabet."]
     (when (:error ms) [:p.puzzle-error-detail (:error ms)])
     [button/button {:skin config/component-skin :variant :primary :size :sm
                     :class "puzzle-ctrl-btn"
                     :on-click on-retry}
      "Réessayer"]]
    [:div.puzzle-status-box {:role "status"}
     [:p "Chargement du puzzle Alphabet…"]]))
