(ns game.alphabet-svg
  "Pure cross-platform (.cljc) SVG Hiccup and path generator for the
   Alphabet Jigsaw Puzzle. Zero DOM, Reagent, or Re-frame dependencies."
  (:require [clojure.string :as str]))

(def tray-scale
  "Uniform scale applied to jigsaw pieces resting in the side trays."
  1.0)

(def ^:private board-pad 96.0)
(def ^:private tray-pad 56.0)
(def ^:private tray-gap 64.0)
(def ^:private tray-width 1968.0)
(def ^:private tray-height 3264.0)
(def ^:private tray-y0 -608.0)
(def ^:private side-y5 [-272.0 376.0 1024.0 1672.0 2320.0])
(def ^:private side-y4 [-272.0 592.0 1456.0 2320.0])

(def ^:private depth-styles
  [{:color "#e63946" :width 11.0}
   {:color "#f97316" :width 8.5}
   {:color "#eab308" :width 6.5}
   {:color "#10b981" :width 5.0}
   {:color "#3b82f6" :width 4.0}
   {:color "#8b5cf6" :width 3.5}])

(defn- finite-num
  [n]
  (let [v (if (number? n) (double n) 0.0)]
    (if #?(:clj (or (Double/isNaN v) (Double/isInfinite v))
           :cljs (or (js/isNaN v) (not (js/isFinite v))))
      0.0
      v)))

(defn- fmt-num
  [n]
  (let [v (finite-num n)
        c (if (< (Math/abs v) 5e-5) 0.0 v)
        s #?(:clj (String/format java.util.Locale/ROOT
                                 "%.4f" (object-array [(double c)]))
             :cljs (.toFixed c 4))
        trimmed (-> s
                    (str/replace #"(\.\d*?[1-9])0+$" "$1")
                    (str/replace #"\.0+$" ""))]
    (if (= trimmed "-0") "0" trimmed)))

(defn- safe-prefix
  [opts]
  (let [raw (or (:id-prefix opts) "ap")
        cleaned (str/replace (str raw) #"[^A-Za-z0-9_-]" "")]
    (if (seq cleaned) cleaned "ap")))

(defn- id-str
  [k]
  (if (keyword? k) (name k) (str k)))

(defn points->polyline-d
  "Formats an ordered sequence of [x y] points as an open SVG path string."
  [pts]
  (if (empty? pts)
    ""
    (let [[[x0 y0] & more] pts
          head (str "M " (fmt-num x0) " " (fmt-num y0))
          segs (map (fn [[x y]]
                      (str "L " (fmt-num x) " " (fmt-num y)))
                    more)]
      (str/join " " (cons head segs)))))

(defn contour->path-d
  "Formats a polygon contour of [x y] points as a closed SVG path string."
  [pts]
  (if (empty? pts)
    ""
    (str (points->polyline-d pts) " Z")))

(defn- depth-style
  [depth]
  (let [idx (min (max 0 (int (or depth 0))) (dec (count depth-styles)))]
    (nth depth-styles idx)))

(defn- overlay-line-entry
  [node]
  (let [pts (:node/seam-points node)]
    (when (and (not= :leaf (:node/axis node)) (seq pts))
      (let [depth (int (or (:node/depth node) 0))
            {:keys [color width]} (depth-style depth)]
        {:node/id (:node/id node)
         :node/depth depth
         :node/axis (:node/axis node)
         :cut/d (points->polyline-d pts)
         :cut/color color
         :cut/width width}))))

(defn split-tree->overlay-lines
  "Iteratively walks a BSP split-tree and returns cut overlay descriptors."
  [split-tree]
  (loop [stack (if split-tree [split-tree] [])
         acc []]
    (if (empty? stack)
      acc
      (let [node (peek stack)
            next-stack (into (pop stack) (reverse (:node/children node)))
            entry (overlay-line-entry node)]
        (recur next-stack (if entry (conj acc entry) acc))))))

(defn tray-slot-center
  "Returns deterministic non-overlapping [cx cy] in the left/right side trays."
  [tray-index]
  (let [idx (mod (max 0 (int (or tray-index 0))) 25)]
    (cond
      (< idx 5) [-400.0 (nth side-y5 idx)]
      (< idx 9) [-1048.0 (nth side-y4 (- idx 5))]
      (< idx 13) [-1696.0 (nth side-y4 (- idx 9))]
      (< idx 17) [2448.0 (nth side-y4 (- idx 13))]
      (< idx 21) [3096.0 (nth side-y4 (- idx 17))]
      :else [3744.0 (nth side-y4 (- idx 21))])))

(defn piece-render-layout
  "Returns {:center [rcx rcy] :scale s :rotation deg :target [tx ty]}
   describing where a piece renders in SVG board coordinates."
  [piece piece-state]
  (let [status (or (:piece/status piece-state) :tray)
        target (or (:piece/target-pos piece-state)
                   (:piece/centroid piece)
                   [0.0 0.0])
        deg (* 90 (mod (int (or (:piece/rotation piece-state) 0)) 4))]
    (if (= status :tray)
      {:center (tray-slot-center (:piece/tray-index piece-state))
       :scale tray-scale
       :rotation deg
       :target target}
      {:center (or (:piece/pos piece-state) target)
       :scale 1.0
       :rotation deg
       :target target})))

(defn- board-piece-transform
  [[cx cy] [tx ty] deg]
  (let [dx (- (finite-num cx) (finite-num tx))
        dy (- (finite-num cy) (finite-num ty))]
    (cond
      (and (< (Math/abs dx) 5e-5)
           (< (Math/abs dy) 5e-5)
           (zero? deg))
      "translate(0 0)"
      (zero? deg)
      (str "translate(" (fmt-num dx) " " (fmt-num dy) ")")
      :else
      (str "translate(" (fmt-num dx) " " (fmt-num dy) ") "
           "rotate(" deg " " (fmt-num tx) " " (fmt-num ty) ")"))))

(defn piece-transform
  "Computes the exact SVG transform string for a puzzle piece."
  [piece piece-state]
  (let [status (or (:piece/status piece-state) :tray)
        {:keys [center scale rotation target]}
        (piece-render-layout piece piece-state)
        [cx cy] center
        [tx ty] target]
    (if (= status :tray)
      (str "translate(" (fmt-num cx) " " (fmt-num cy) ") "
           "scale(" (fmt-num scale) ") "
           "rotate(" rotation ") "
           "translate(" (fmt-num (- (finite-num tx))) " "
           (fmt-num (- (finite-num ty))) ")")
      (board-piece-transform center target rotation))))

(defn- board-dims
  [manifest]
  (let [b (:puzzle/board manifest)]
    [(finite-num (or (:board/width b) 2048))
     (finite-num (or (:board/height b) 2048))]))

(defn- all-placed?
  [manifest state]
  (let [pieces (:puzzle/pieces manifest)
        pstates (:puzzle/pieces state)]
    (and (seq pieces)
         (nil? (:puzzle/dragging state))
         (every? (fn [p]
                   (= :placed (:piece/status (get pstates (:piece/id p)))))
                 pieces))))

(defn board-view-box
  "Computes the SVG viewBox string, collapsing side trays when all placed."
  ([manifest state]
   (board-view-box manifest state nil))
  ([manifest state opts]
   (if-let [custom (:view-box opts)]
     (str custom)
     (let [[w h] (board-dims manifest)
           side (+ tray-gap tray-width tray-pad)
           placed? (all-placed? manifest state)
           x0 (if placed? (- board-pad) (- side))
           y0 (if placed? (- board-pad) (- tray-y0 tray-pad))
           vw (if placed? (+ w (* 2.0 board-pad)) (+ w (* 2.0 side)))
           vh (if placed? (+ h (* 2.0 board-pad)) (+ tray-height (* 2.0 tray-pad)))]
       (str (fmt-num x0) " " (fmt-num y0) " "
            (fmt-num vw) " " (fmt-num vh))))))

(defn- parse-view-box
  [vb]
  (let [nums (mapv (fn [s]
                     #?(:clj (Double/parseDouble s)
                        :cljs (js/parseFloat s)))
                   (re-seq #"-?\d+(?:\.\d+)?" (str vb)))]
    (if (= 4 (count nums)) nums [-96.0 -96.0 2240.0 2240.0])))

(defn- board-pattern-def
  [prefix image-url w h]
  (with-meta
    [:pattern {:id (str prefix "-board-pat")
               :patternUnits "userSpaceOnUse"
               :x "0" :y "0" :width (fmt-num w) :height (fmt-num h)}
     [:image {:href image-url
              :x "0" :y "0" :width (fmt-num w) :height (fmt-num h)
              :preserveAspectRatio "none"}]]
    {:key "board-pat"}))

(defn- linear-grad-def
  [prefix suffix x2 y2 stops]
  (with-meta
    (into [:linearGradient {:id (str prefix "-" suffix)
                            :x1 "0%" :y1 "0%" :x2 x2 :y2 y2}]
          (map (fn [[off col]] [:stop {:offset off :stop-color col}]) stops))
    {:key suffix}))

(defn- wood-grain-def
  [prefix]
  (with-meta
    [:pattern {:id (str prefix "-wood-grain")
               :patternUnits "userSpaceOnUse" :width "240" :height "48"}
     [:path {:d "M 0 12 Q 60 8 120 13 T 240 12"
             :fill "none" :stroke "rgba(64,38,14,0.09)" :stroke-width "2"}]
     [:path {:d "M 0 34 Q 80 39 160 32 T 240 35"
             :fill "none" :stroke "rgba(255,238,214,0.07)"
             :stroke-width "1.5"}]]
    {:key "wood-grain"}))

(defn- shadow-def
  [prefix suffix box drop]
  (with-meta
    [:filter (assoc box :id (str prefix "-" suffix))
     [:feDropShadow drop]]
    {:key suffix}))

(defn- static-defs
  [prefix]
  [(linear-grad-def prefix "wood-grad" "100%" "100%"
                    [["0%" "#b08050"] ["52%" "#9e6f41"] ["100%" "#855930"]])
   (wood-grain-def prefix)
   (linear-grad-def prefix "bed-grad" "0%" "100%"
                    [["0%" "#74502e"] ["50%" "#825b37"] ["100%" "#795431"]])
   (linear-grad-def prefix "tray-grad" "0%" "100%"
                    [["0%" "#6d4a2a"] ["100%" "#7c5734"]])
   (shadow-def prefix "shadow-tray"
               {:x "-20%" :y "-20%" :width "145%" :height "145%"}
               {:dx "4" :dy "7" :stdDeviation "5"
                :flood-color "#2b1a0c" :flood-opacity "0.36"})
   (shadow-def prefix "shadow-lift"
               {:x "-25%" :y "-25%" :width "160%" :height "160%"}
               {:dx "10" :dy "16" :stdDeviation "10"
                :flood-color "#1f1207" :flood-opacity "0.48"})])

(defn- clip-path-def
  [prefix piece]
  (let [pid (id-str (:piece/id piece))
        d (contour->path-d (:piece/contour piece))]
    (with-meta
      [:clipPath {:id (str prefix "-clip-" pid)}
       [:path {:d d}]]
      {:key (str "clip-" pid)})))

(defn- board-defs
  [prefix manifest]
  (let [[w h] (board-dims manifest)
        image-url (or (get-in manifest [:puzzle/board :board/image-url])
                      "./assets/puzzles/alphabet-board.webp")
        clips (mapv #(clip-path-def prefix %) (:puzzle/pieces manifest))]
    (into [:defs (board-pattern-def prefix image-url w h)]
          (concat (static-defs prefix) clips))))

(defn- tabletop-layer
  [prefix vb]
  (let [[vx vy vw vh] (parse-view-box vb)
        rect-attrs {:x (fmt-num vx) :y (fmt-num vy)
                    :width (fmt-num vw) :height (fmt-num vh)}]
    [:g {:data-layer "tabletop" :pointer-events "none"}
     [:rect (assoc rect-attrs :fill (str "url(#" prefix "-wood-grad)"))]
     [:rect (assoc rect-attrs :fill (str "url(#" prefix "-wood-grain)"))]]))

(defn- side-tray-well
  [prefix x _h]
  [[:rect {:x (fmt-num (- x 8.0)) :y (fmt-num (- tray-y0 8.0))
           :width (fmt-num (+ tray-width 16.0))
           :height (fmt-num (+ tray-height 16.0))
           :rx "22" :fill (str "url(#" prefix "-tray-grad)")
           :stroke "#593b20" :stroke-width "5"}]
   [:rect {:x (fmt-num (- x 2.0)) :y (fmt-num (- tray-y0 2.0))
           :width (fmt-num (+ tray-width 4.0))
           :height (fmt-num (+ tray-height 4.0))
           :rx "18" :fill "none"
           :stroke "rgba(255,232,202,0.18)" :stroke-width "2.5"}]])

(defn- frame-and-tray-layer
  [prefix w h show-tray?]
  (let [base [:g {:data-layer "frame" :pointer-events "none"}
              [:rect {:x "-16" :y "-16"
                      :width (fmt-num (+ w 32)) :height (fmt-num (+ h 32))
                      :rx "18" :fill "#6a4828"
                      :stroke "#c29462" :stroke-width "4"}]
              [:rect {:x "0" :y "0"
                      :width (fmt-num w) :height (fmt-num h)
                      :rx "6" :fill (str "url(#" prefix "-bed-grad)")
                      :stroke "#51351b" :stroke-width "4"}]]]
    (if show-tray?
      (-> base
          (into (side-tray-well prefix (- (+ tray-gap tray-width)) h))
          (into (side-tray-well prefix (+ w tray-gap) h)))
      base)))

(defn- slot-path-attrs
  [d filled? hinted? show-hints?]
  (cond
    filled? {:d d :fill "transparent" :stroke "none"}
    hinted? {:d d :fill "rgba(251,191,36,0.24)"
             :stroke "#f59e0b" :stroke-width "10"
             :stroke-linejoin "round"}
    show-hints? {:d d :fill "transparent"
                 :stroke "rgba(214,205,193,0.62)" :stroke-width "3.2"
                 :stroke-dasharray "14 10" :stroke-linejoin "round"}
    :else {:d d :fill "transparent"
           :stroke "rgba(52,32,14,0.28)" :stroke-width "2.2"
           :stroke-linejoin "round"}))

(defn- slot-group
  [piece state]
  (let [pid (:piece/id piece)
        pid-str (id-str pid)
        pstate (get-in state [:puzzle/pieces pid])
        filled? (= :placed (:piece/status pstate))
        hinted? (and (not filled?) (= pid (:puzzle/hint-piece-id state)))
        d (contour->path-d (:piece/contour piece))
        attrs (cond-> {:data-slot-id pid-str
                       :data-slot-filled (if filled? "true" "false")}
                hinted? (assoc :data-hinted "true"))]
    (with-meta
      [:g attrs
       [:path (slot-path-attrs d filled? hinted? (:puzzle/show-hints? state))]]
      {:key (str "slot-" pid-str)})))

(defn- slots-layer
  [manifest state]
  (let [hint-id (:puzzle/hint-piece-id state)
        ordered (sort-by #(if (= hint-id (:piece/id %)) 1 0)
                         (:puzzle/pieces manifest))]
    (into [:g {:data-layer "slots"}]
          (map #(slot-group % state) ordered))))

(defn- piece-z-key
  [piece state]
  (let [pid (:piece/id piece)
        pstate (get-in state [:puzzle/pieces pid])
        status (or (:piece/status pstate) :tray)
        selected? (= pid (:puzzle/selected-id state))
        z (int (or (:piece/z-order pstate) 0))
        tidx (int (or (:piece/tray-index pstate) 0))]
    [(case status
       :placed 0
       :dragging 4
       :free (if selected? 3 2)
       (if selected? 3 1))
     z tidx (id-str pid)]))

(defn- piece-ring-path
  [d placed? selected? hinted?]
  (cond
    (or placed? (not (or selected? hinted?))) nil
    hinted? [:path {:d d :fill "none" :stroke "#f59e0b"
                    :stroke-width "11" :stroke-linejoin "round"}]
    selected? [:path {:d d :fill "none" :stroke "#38bdf8"
                      :stroke-width "9" :stroke-linejoin "round"}]))

(defn- piece-group-attrs
  [prefix piece pstate state]
  (let [pid (:piece/id piece)
        status (or (:piece/status pstate) :tray)
        placed? (= status :placed)
        dragging? (= status :dragging)
        selected? (and (not placed?) (= pid (:puzzle/selected-id state)))
        hinted? (and (not placed?) (= pid (:puzzle/hint-piece-id state)))
        letters (str/join "," (map name (:piece/letters piece)))]
    (cond-> {:data-piece-id (id-str pid)
             :data-letters letters
             :data-state (name status)
             :transform (piece-transform piece pstate)}
      placed? (assoc :pointer-events "none")
      (or dragging? selected?)
      (assoc :filter (str "url(#" prefix "-shadow-lift)"))
      (and (or (= status :tray) (= status :free)) (not selected?))
      (assoc :filter (str "url(#" prefix "-shadow-tray)"))
      selected? (assoc :data-selected "true")
      hinted? (assoc :data-hinted "true"))))

(defn- piece-body-paths
  [prefix pid-str d placed?]
  (let [clip-url (str "url(#" prefix "-clip-" pid-str ")")]
    [[:path {:d d :fill (str "url(#" prefix "-board-pat)")
             :clip-path clip-url :stroke "#8d7b60"
             :stroke-width "1.4" :stroke-linejoin "round"}]
     [:path {:d d :fill "none" :stroke "rgba(255,255,255,0.58)"
             :stroke-width "4.5" :stroke-linejoin "round"
             :transform "translate(2.5 2.5)" :clip-path clip-url}]
     [:path {:d d :fill "none" :stroke "rgba(42,28,14,0.28)"
             :stroke-width "3.5" :stroke-linejoin "round"
             :transform "translate(-2 -2)" :clip-path clip-url}]
     [:path {:d d :fill "none" :stroke "rgba(42,30,18,0.68)"
             :stroke-width (if placed? "2.2" "3.4")
             :stroke-linejoin "round"}]]))

(defn- piece-group
  [prefix piece state]
  (let [pid (:piece/id piece)
        pid-str (id-str pid)
        pstate (get-in state [:puzzle/pieces pid])
        placed? (= :placed (:piece/status pstate))
        d (contour->path-d (:piece/contour piece))
        ring (piece-ring-path d placed?
                              (= pid (:puzzle/selected-id state))
                              (= pid (:puzzle/hint-piece-id state)))
        attrs (piece-group-attrs prefix piece pstate state)]
    (with-meta
      (cond-> (into [:g attrs] (piece-body-paths prefix pid-str d placed?))
        ring (conj ring))
      {:key (str "piece-" pid-str)})))

(defn- pieces-layer
  [prefix manifest state]
  (let [ordered (sort-by #(piece-z-key % state) (:puzzle/pieces manifest))]
    (into [:g {:data-layer "pieces"}]
          (map #(piece-group prefix % state) ordered))))

(defn- split-cut-paths
  [{:node/keys [id depth axis] :cut/keys [d color width]}]
  (let [k (str (or id "cut") "-" depth)]
    [(with-meta
       [:path {:d d :fill "none" :stroke "rgba(18,14,10,0.82)"
               :stroke-width (fmt-num (+ width 5.0))
               :stroke-linecap "round" :stroke-linejoin "round"}]
       {:key (str k "-halo")})
     (with-meta
       [:path {:d d :fill "none" :stroke color
               :stroke-width (fmt-num width)
               :stroke-linecap "round" :stroke-linejoin "round"
               :data-split-depth (str depth)
               :data-split-axis (id-str axis)}]
       {:key (str k "-line")})]))

(defn- split-tree-layer
  [manifest]
  (let [lines (->> (:puzzle/split-tree manifest)
                   split-tree->overlay-lines
                   (sort-by (comp - :node/depth)))]
    (into [:g {:data-split-tree-overlay "true" :pointer-events "none"}]
          (mapcat split-cut-paths lines))))

(defn- ghost-image-el
  [manifest w h]
  (let [url (or (get-in manifest [:puzzle/board :board/image-url])
                "./assets/puzzles/alphabet-board.webp")]
    [:image {:href url :x "0" :y "0"
             :width (fmt-num w) :height (fmt-num h)
             :opacity "0.25" :preserveAspectRatio "none"
             :pointer-events "none" :data-ghost-guide "true"}]))

(defn- svg-root-attrs
  [vb label]
  {:xmlns "http://www.w3.org/2000/svg" :viewBox vb
   :preserveAspectRatio "xMidYMid meet" :data-puzzle-svg "true"
   :role "img" :aria-label label})

(defn render-board-svg
  "Renders any conforming jigsaw puzzle manifest as pure SVG Hiccup."
  ([manifest state]
   (render-board-svg manifest state nil))
  ([manifest state opts]
   (let [prefix (safe-prefix opts)
         [w h] (board-dims manifest)
         vb (board-view-box manifest state opts)
         label (or (:aria-label opts) (:puzzle/title manifest) "Puzzle Alphabet")
         show-tray? (not (all-placed? manifest state))]
     (cond-> [:svg (svg-root-attrs vb label)
              (board-defs prefix manifest)
              (tabletop-layer prefix vb)
              (frame-and-tray-layer prefix w h show-tray?)]
       (:puzzle/show-hints? state) (conj (ghost-image-el manifest w h))
       true (conj (slots-layer manifest state)
                  (pieces-layer prefix manifest state))
       (:puzzle/show-split-tree? state) (conj (split-tree-layer manifest))))))
