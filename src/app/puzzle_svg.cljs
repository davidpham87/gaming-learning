(ns app.puzzle-svg
  "Thin Reagent interactive adapter for the pure Alphabet Jigsaw SVG."
  (:require [game.alphabet-svg :as svg]
            [reagent.core :as r]))

(def ^:private drag-threshold 4.0)

(def ^:private svg-root-style
  {:touch-action "none"
   :-webkit-user-select "none"
   :user-select "none"
   :width "100%"
   :max-width "100%"
   :height "auto"
   :display "block"})

(defn- client->board
  [svg-el client-x client-y]
  (when (and svg-el (fn? (.-getScreenCTM svg-el)))
    (when-let [ctm (.getScreenCTM svg-el)]
      (when-let [inv (try (.inverse ctm) (catch :default _ nil))]
        (if (exists? js/DOMPoint)
          (let [pt (.matrixTransform
                    (js/DOMPoint. client-x client-y) inv)]
            [(.-x pt) (.-y pt)])
          (when (fn? (.-createSVGPoint svg-el))
            (let [pt (.createSVGPoint svg-el)]
              (set! (.-x pt) client-x)
              (set! (.-y pt) client-y)
              (let [res (.matrixTransform pt inv)]
                [(.-x res) (.-y res)]))))))))

(defn- moved-beyond?
  [[x0 y0] [x1 y1]]
  (let [dx (- x1 x0)
        dy (- y1 y0)]
    (> (+ (* dx dx) (* dy dy)) (* drag-threshold drag-threshold))))

(defn- safe-capture!
  [svg-el pointer-id]
  (when (and svg-el (some? pointer-id) (fn? (.-setPointerCapture svg-el)))
    (try
      (.setPointerCapture svg-el pointer-id)
      (catch :default _ nil))))

(defn- safe-release!
  [svg-el pointer-id]
  (when (and svg-el (some? pointer-id)
             (fn? (.-hasPointerCapture svg-el))
             (.hasPointerCapture svg-el pointer-id))
    (try
      (.releasePointerCapture svg-el pointer-id)
      (catch :default _ nil))))

(defn- detach-window-listeners!
  [win-ref]
  (when (exists? js/window)
    (when-let [{:keys [move up cancel blur]} @win-ref]
      (.removeEventListener js/window "pointermove" move)
      (.removeEventListener js/window "pointerup" up)
      (.removeEventListener js/window "pointercancel" cancel)
      (.removeEventListener js/window "blur" blur)
      (reset! win-ref nil))))

(defn- same-pointer?
  [drag e]
  (let [pid (:pointer-id drag)
        eid (.-pointerId e)]
    (or (nil? pid) (nil? eid) (= pid eid))))

(defn- clamp-num
  [v lo hi]
  (max lo (min hi v)))

(defn- clamp-display-pos
  [manifest [rcx rcy]]
  (let [b (:puzzle/board manifest)
        w (double (or (:board/width b) 2048.0))
        h (double (or (:board/height b) 2048.0))
        lo-x -1380.0
        hi-x (+ w 1380.0)
        lo-y (min 140.0 (* 0.5 h))
        hi-y (max lo-y (- h 140.0))]
    [(clamp-num (double rcx) lo-x hi-x)
     (clamp-num (double rcy) lo-y hi-y)]))

(defn- effective-render-state
  [state drag]
  (let [pid (:piece-id drag)
        pos (:display-pos drag)]
    (if (and drag
             (= :tray (:origin-status drag))
             (not (:dragged? drag))
             pos
             (= :dragging (get-in state [:puzzle/pieces pid :piece/status])))
      (assoc-in state [:puzzle/pieces pid :piece/pos] pos)
      state)))

(defn- cancel-drag!
  ([refs] (cancel-drag! refs nil))
  ([refs e]
   (when-let [drag @(:drag refs)]
     (when (or (nil? e) (same-pointer? drag e))
       (reset! (:drag refs) nil)
       (detach-window-listeners! (:win refs))
       (safe-release! @(:svg refs) (:pointer-id drag))
       (let [cbs @(:cbs refs)]
         (when-let [cb (or (:on-cancel cbs) (:on-drop cbs))]
           (cb)))))))

(defn- finish-drag!
  [refs e]
  (when-let [drag @(:drag refs)]
    (when (same-pointer? drag e)
      (reset! (:drag refs) nil)
      (detach-window-listeners! (:win refs))
      (safe-release! @(:svg refs) (:pointer-id drag))
      (when (:dragged? drag)
        (reset! (:suppress-click refs) true)
        (when (exists? js/setTimeout)
          (js/setTimeout #(reset! (:suppress-click refs) false) 0)))
      (when-let [on-drop (:on-drop @(:cbs refs))]
        (on-drop)))))

(defn- handle-move!
  [refs e]
  (when-let [drag @(:drag refs)]
    (when (same-pointer? drag e)
      (when-let [pt (client->board @(:svg refs)
                                   (.-clientX e) (.-clientY e))]
        (let [dragged? (or (:dragged? drag)
                           (moved-beyond? (:start drag) pt))]
          (when dragged?
            (when-not (:dragged? drag)
              (swap! (:drag refs) assoc :dragged? true))
            (when-let [on-move (:on-move @(:cbs refs))]
              (on-move pt))))))))

(defn- attach-window-listeners!
  [refs]
  (detach-window-listeners! (:win refs))
  (when (exists? js/window)
    (let [move #(handle-move! refs %)
          up #(finish-drag! refs %)
          cancel #(cancel-drag! refs %)
          blur (fn [_] (cancel-drag! refs))]
      (reset! (:win refs) {:move move :up up :cancel cancel :blur blur})
      (.addEventListener js/window "pointermove" move)
      (.addEventListener js/window "pointerup" up)
      (.addEventListener js/window "pointercancel" cancel)
      (.addEventListener js/window "blur" blur))))

(defn- make-drag-record
  [manifest piece pstate layout ptr-id board-pt]
  {:piece-id (:piece/id piece)
   :pointer-id ptr-id
   :start board-pt
   :origin-status (or (:piece/status pstate) :tray)
   :display-pos (clamp-display-pos manifest (:center layout))
   :dragged? false})

(defn- start-drag!
  [refs manifest piece pstate e]
  (when (and (nil? @(:drag refs))
             (or (nil? (.-button e)) (zero? (.-button e))))
    (.preventDefault e)
    (.stopPropagation e)
    (let [svg-el @(:svg refs)
          ptr-id (.-pointerId e)
          layout (svg/piece-render-layout piece pstate)
          board-pt (or (client->board svg-el (.-clientX e) (.-clientY e))
                       (:center layout))]
      (safe-capture! svg-el ptr-id)
      (reset! (:drag refs)
              (make-drag-record manifest piece pstate layout ptr-id board-pt))
      (attach-window-listeners! refs)
      (when-let [on-pick (:on-pick @(:cbs refs))]
        (on-pick (:piece/id piece) board-pt)))))

(defn- decorate-slot
  [refs pieces-by-id node]
  (let [attrs (second node)
        filled? (= "true" (:data-slot-filled attrs))
        pid (some-> (:data-slot-id attrs) pieces-by-id :piece/id)]
    (if (or filled? (nil? pid))
      node
      (with-meta
        (assoc node 1
               (assoc attrs
                      :style {:cursor "pointer"}
                      :on-click (fn [e]
                                  (when-not @(:suppress-click refs)
                                    (.stopPropagation e)
                                    (when-let [f (:on-slot-click @(:cbs refs))]
                                      (f pid))))))
        (meta node)))))

(defn- decorate-piece
  [refs manifest pieces-by-id state node]
  (let [attrs (second node)
        status (:data-state attrs)
        piece (get pieces-by-id (:data-piece-id attrs))
        pstate (when piece (get-in state [:puzzle/pieces (:piece/id piece)]))]
    (if (or (= "placed" status) (nil? piece))
      node
      (let [cursor (if (= "dragging" status) "grabbing" "grab")]
        (with-meta
          (assoc node 1
                 (assoc attrs
                        :style {:cursor cursor}
                        :on-pointer-down
                        #(start-drag! refs manifest piece pstate %)))
          (meta node))))))

(defn- decorate-layer
  [refs manifest pieces-by-id state child]
  (if-not (and (vector? child) (map? (second child)))
    child
    (case (:data-layer (second child))
      "slots" (into (subvec child 0 2)
                    (map #(decorate-slot refs pieces-by-id %))
                    (subvec child 2))
      "pieces" (into (subvec child 0 2)
                     (map #(decorate-piece refs manifest pieces-by-id state %))
                     (subvec child 2))
      child)))

(defn- decorate-svg-hiccup
  [refs {:keys [manifest state class]} hiccup]
  (let [pieces-by-id (into {}
                           (map (fn [p] [(name (:piece/id p)) p]))
                           (:puzzle/pieces manifest))
        root-attrs (cond-> (assoc (second hiccup)
                                  :ref (fn [el] (reset! (:svg refs) el) nil)
                                  :style svg-root-style)
                     class (assoc :class class))]
    (into [:svg root-attrs]
          (map #(decorate-layer refs manifest pieces-by-id state %))
          (subvec hiccup 2))))

(defn- reconcile-external-cancel!
  [refs state]
  (when-let [drag @(:drag refs)]
    (when (not= (:piece-id drag) (get-in state [:puzzle/dragging :piece/id]))
      (reset! (:drag refs) nil)
      (detach-window-listeners! (:win refs))
      (safe-release! @(:svg refs) (:pointer-id drag)))))

(defn- unmount-svg-board! [refs]
  (if @(:drag refs)
    (cancel-drag! refs)
    (detach-window-listeners! (:win refs))))

(defn svg-board
  "Reagent interactive SVG puzzle board wrapping game.alphabet-svg."
  [{:keys [manifest state id-prefix view-box] :as props}]
  (r/with-let [refs {:svg (atom nil)
                     :drag (atom nil)
                     :win (atom nil)
                     :cbs (atom {})
                     :suppress-click (atom false)}]
    (reset! (:cbs refs) (select-keys props [:on-pick :on-move :on-drop
                                            :on-cancel :on-slot-click]))
    (reconcile-external-cancel! refs state)
    (let [render-state (effective-render-state state @(:drag refs))
          opts (cond-> {}
                 id-prefix (assoc :id-prefix id-prefix)
                 view-box (assoc :view-box view-box))
          hiccup (svg/render-board-svg manifest render-state opts)]
      (decorate-svg-hiccup refs props hiccup))
    (finally
      (unmount-svg-board! refs))))
