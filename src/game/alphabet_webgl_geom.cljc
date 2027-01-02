(ns game.alphabet-webgl-geom
  "Pure .cljc 3D geometry, UV, tray, camera, and split-tree ribbon math.")

(def pi #?(:clj Math/PI :cljs js/Math.PI))

(def default-config
  "Default world-space dimensions, elevations, and split-tree colors."
  {:board/world-size 10.0
   :piece/depth 0.14
   :piece/bevel-thickness 0.020
   :piece/bevel-size 0.012
   :piece/bevel-segments 2
   :piece/tray-scale 1.0
   :elevation/table 0.0
   :elevation/ghost 0.014
   :elevation/placed 0.020
   :elevation/tray 0.020
   :elevation/selected 0.13
   :elevation/free 0.21
   :elevation/free-selected 0.28
   :elevation/dragging 0.54
   :elevation/split-ribbon 0.232
   :split/ribbon-half-width 0.042
   :split/depth-colors ["#e11d48" "#f59e0b" "#10b981"
                        "#2563eb" "#9333ea" "#ec4899"]})

(defn merge-config
  "Merge optional overrides into default-config."
  [cfg]
  (if (map? cfg) (merge default-config cfg) default-config))

(defn- finite-double? [x]
  (and (number? x)
       (let [d (double x)]
         #?(:clj (and (not (Double/isNaN d)) (not (Double/isInfinite d)))
            :cljs (js/Number.isFinite d)))))

(defn- safe-board-dim [v]
  (if (and (finite-double? v) (pos? (double v)))
    (double v)
    2048.0))

(defn board-scale
  "World units per board pixel."
  ([board] (board-scale board default-config))
  ([board cfg]
   (let [c (merge-config cfg)
         w (safe-board-dim (:board/width board))]
     (/ (double (:board/world-size c)) w))))

(defn piece-height
  "Total extruded piece thickness including top and bottom bevels."
  ([] (piece-height default-config))
  ([cfg]
   (let [c (merge-config cfg)]
     (+ (double (:piece/depth c))
        (* 2.0 (double (:piece/bevel-thickness c)))))))

(defn clamp01
  "Clamp numeric value v into [0.0, 1.0]."
  [v]
  (max 0.0 (min 1.0 (double v))))

(defn board-px->world
  "Map Y-down board pixels [x y] to XZ tabletop world [wx wy wz]."
  ([board pt] (board-px->world board pt 0.0 default-config))
  ([board pt elevation] (board-px->world board pt elevation default-config))
  ([board [x y] elevation cfg]
   (let [s (board-scale board cfg)
         half-w (* 0.5 (safe-board-dim (:board/width board)))
         half-h (* 0.5 (safe-board-dim (:board/height board)))]
     [(* (- (double x) half-w) s)
      (double elevation)
      (* (- (double y) half-h) s)])))

(defn world->board-px
  "Exact inverse of board-px->world: XZ world [wx wy wz] to board [x y]."
  ([board pt] (world->board-px board pt default-config))
  ([board [wx _ wz] cfg]
   (let [s (board-scale board cfg)
         half-w (* 0.5 (safe-board-dim (:board/width board)))
         half-h (* 0.5 (safe-board-dim (:board/height board)))]
     [(+ (/ (double wx) s) half-w)
      (+ (/ (double wz) s) half-h)])))

(defn board-px->uv
  "Map Y-down board pixels [x y] to Three.js flipY=true UVs [u v]."
  [board [x y]]
  (let [w (safe-board-dim (:board/width board))
        h (safe-board-dim (:board/height board))]
    [(clamp01 (/ (double x) w))
     (clamp01 (- 1.0 (/ (double y) h)))]))

(defn local-xz->uv
  "Map post-rotateX(-PI/2) local [lx lz] around piece centroid to [u v]."
  ([board centroid local-xz]
   (local-xz->uv board centroid local-xz default-config))
  ([board [pcx pcy] [lx lz] cfg]
   (let [s (board-scale board cfg)
         bx (+ (double pcx) (/ (double lx) s))
         by (+ (double pcy) (/ (double lz) s))]
     (board-px->uv board [bx by]))))

(defn board-px->shape-local
  "Map board [x y] to centered Y-up three/Shape local [sx sy]."
  ([board centroid pt]
   (board-px->shape-local board centroid pt default-config))
  ([board [pcx pcy] [x y] cfg]
   (let [s (board-scale board cfg)]
     [(* (- (double x) (double pcx)) s)
      (* (- (double pcy) (double y)) s)])))

(defn signed-area-2d
  "Shoelace signed area for 2D polygon pts. Positive = CCW in Y-up."
  [pts]
  (let [v (vec pts)
        n (count v)]
    (if (< n 3)
      0.0
      (* 0.5
         (loop [i 0 acc 0.0]
           (if (= i n)
             acc
             (let [[x0 y0] (nth v i)
                   [x1 y1] (nth v (mod (inc i) n))
                   cross (- (* (double x0) (double y1))
                            (* (double x1) (double y0)))]
               (recur (inc i) (+ acc cross)))))))))

(defn- same-pt-2d?
  [[ax ay] [bx by]]
  (let [abs-fn #?(:clj Math/abs :cljs js/Math.abs)]
    (and (< (abs-fn (- (double ax) (double bx))) 1e-12)
         (< (abs-fn (- (double ay) (double by))) 1e-12))))

(defn- strip-closing-point
  [pts]
  (loop [v (vec pts)]
    (if (and (> (count v) 1) (same-pt-2d? (first v) (peek v)))
      (recur (pop v))
      v)))

(defn ensure-ccw-2d
  "Strip duplicate closing point and ensure positive Y-up signed area."
  [pts]
  (let [clean (strip-closing-point pts)]
    (if (neg? (signed-area-2d clean))
      (vec (reverse clean))
      clean)))

(defn piece-shape-points
  "Build centered, CCW-normalized three/Shape contour for a manifest piece."
  ([board piece] (piece-shape-points board piece default-config))
  ([board piece cfg]
   (let [centroid (:piece/centroid piece)
         mapped (mapv #(board-px->shape-local board centroid % cfg)
                      (:piece/contour piece))]
     (ensure-ccw-2d mapped))))

(defn quarter-turn->rad-y
  "Convert clockwise quarter-turns (0..3) to Three.js rotation.y radians."
  [rot]
  (let [q (mod (long (or rot 0)) 4)]
    (if (zero? q)
      0.0
      (- (* (double q) 0.5 pi)))))

(def ^:private tray-z5 [-6.52 -3.26 0.0 3.26 6.52])
(def ^:private tray-z4 [-6.42 -2.14 2.14 6.42])

(defn tray-slot-world-pos
  "Deterministic non-overlapping side tabletop [wx wy wz] for slot 0..24."
  ([tray-index] (tray-slot-world-pos tray-index default-config))
  ([tray-index cfg]
   (let [c (merge-config cfg)
         y (double (:elevation/tray c))
         idx (mod (long (or tray-index 0)) 25)]
     (cond
       (< idx 5) [-7.01 y (nth tray-z5 idx)]
       (< idx 9) [-10.27 y (nth tray-z4 (- idx 5))]
       (< idx 13) [-13.53 y (nth tray-z4 (- idx 9))]
       (< idx 17) [7.01 y (nth tray-z4 (- idx 13))]
       (< idx 21) [10.27 y (nth tray-z4 (- idx 17))]
       :else [13.53 y (nth tray-z4 (- idx 21))]))))

(defn- highlighted-piece?
  [piece-id status game-state]
  (boolean
   (and (not= status :placed)
        (or (= piece-id (:puzzle/selected-id game-state))
            (= piece-id (:puzzle/hint-piece-id game-state))))))

(defn- tray-piece-transform
  [piece-id state-piece highlighted? cfg]
  (let [[tx _ tz] (tray-slot-world-pos (:piece/tray-index state-piece) cfg)
        ty (double (if highlighted?
                     (:elevation/selected cfg)
                     (:elevation/tray cfg)))]
    {:piece/id piece-id
     :position [tx ty tz]
     :rotation-y (quarter-turn->rad-y (:piece/rotation state-piece))
     :scale (double (:piece/tray-scale cfg))
     :highlighted? highlighted?
     :status :tray}))

(defn- placed-piece-transform
  [board piece-id manifest-piece cfg]
  {:piece/id piece-id
   :position (board-px->world board (:piece/centroid manifest-piece)
                              (:elevation/placed cfg) cfg)
   :rotation-y 0.0
   :scale 1.0
   :highlighted? false
   :status :placed})

(defn- dragging-piece-transform
  [board piece-id manifest-piece state-piece cfg]
  (let [bpos (or (:piece/pos state-piece) (:piece/centroid manifest-piece))]
    {:piece/id piece-id
     :position (board-px->world board bpos (:elevation/dragging cfg) cfg)
     :rotation-y (quarter-turn->rad-y (:piece/rotation state-piece))
     :scale 1.0
     :highlighted? true
     :status :dragging}))

(defn- free-piece-transform
  [board piece-id manifest-piece state-piece highlighted? cfg]
  (let [bpos (or (:piece/pos state-piece) (:piece/centroid manifest-piece))
        base (double (if highlighted?
                       (:elevation/free-selected cfg)
                       (:elevation/free cfg)))
        z-step (* 0.002 (min 60 (long (or (:piece/z-order state-piece) 0))))]
    {:piece/id piece-id
     :position (board-px->world board bpos (+ base z-step) cfg)
     :rotation-y (quarter-turn->rad-y (:piece/rotation state-piece))
     :scale 1.0
     :highlighted? highlighted?
     :status :free}))

(defn piece-world-transform
  "Compute pure 3D transform map for a piece from manifest & game state."
  ([board manifest-piece state-piece game-state]
   (piece-world-transform board manifest-piece state-piece
                          game-state default-config))
  ([board manifest-piece state-piece game-state cfg]
   (let [c (merge-config cfg)
         pid (:piece/id manifest-piece)
         status (or (:piece/status state-piece) :tray)
         hi? (highlighted-piece? pid status game-state)]
     (case status
       :placed (placed-piece-transform board pid manifest-piece c)
       :dragging (dragging-piece-transform board pid manifest-piece
                                           state-piece c)
       :free (free-piece-transform board pid manifest-piece
                                   state-piece hi? c)
       (tray-piece-transform pid state-piece hi? c)))))

(defn- safe-aspect [aspect]
  (if (and (finite-double? aspect) (pos? (double aspect)))
    (max 0.25 (min 3.0 (double aspect)))
    1.3333))

(defn- won-camera-params [preset a]
  (if (= preset :top)
    (let [y (max 13.7 (/ 13.7 a))]
      {:preset :top :position [0.0 y 0.0] :target [0.0 0.0 0.0]
       :up [0.0 0.0 -1.0] :fov 42.0 :near 0.1 :far 260.0})
    (let [pull (max 0.95 (/ 0.95 a))]
      {:preset :angled :position [0.0 (* 11.4 pull) (* 6.8 pull)]
       :target [0.0 0.0 0.0] :up [0.0 1.0 0.0]
       :fov 42.0 :near 0.1 :far 260.0})))

(defn camera-params
  "Return gimbal-lock-free camera parameters for :angled or :top preset."
  ([preset] (camera-params preset 1.3333 false))
  ([preset aspect] (camera-params preset aspect false))
  ([preset aspect won?]
   (let [a (safe-aspect aspect)]
     (cond
       won? (won-camera-params preset a)
       (= preset :top)
       (let [y (max 21.8 (/ 40.5 a))]
         {:preset :top :position [0.0 y 0.0] :target [0.0 0.0 0.0]
          :up [0.0 0.0 -1.0] :fov 42.0 :near 0.1 :far 260.0})
       :else
       (let [pull (max 1.56 (+ (/ 2.78 a) 0.28))]
         {:preset :angled :position [0.0 (* 12.6 pull) (* 7.4 pull)]
          :target [0.0 0.0 0.0] :up [0.0 1.0 0.0]
          :fov 42.0 :near 0.1 :far 260.0})))))

(defn depth-color
  "Map split-tree depth integer to a distinct high-contrast hex color."
  ([depth] (depth-color depth default-config))
  ([depth cfg]
   (let [colors (:split/depth-colors (merge-config cfg))]
     (nth colors (mod (long (or depth 0)) (count colors))))))

(defn- collect-cut-nodes
  [node]
  (if (or (nil? node) (= :leaf (:node/axis node)))
    []
    (let [here (if (seq (:node/seam-points node)) [node] [])
          kids (mapcat collect-cut-nodes (:node/children node))]
      (into here kids))))

(defn split-tree->world-lines
  "Convert :puzzle/split-tree internal cuts into elevated 3D world polylines."
  ([board split-tree]
   (split-tree->world-lines board split-tree default-config))
  ([board split-tree cfg]
   (let [c (merge-config cfg)
         y (double (:elevation/split-ribbon c))]
     (mapv (fn [node]
             {:depth (long (or (:node/depth node) 0))
              :axis (:node/axis node)
              :color (depth-color (:node/depth node) c)
              :points (mapv #(board-px->world board % y c)
                            (:node/seam-points node))})
           (collect-cut-nodes split-tree)))))

(defn- segment-quad-vertices
  [[x0 y0 z0] [x1 y1 z1] half-w]
  (let [dx (- (double x1) (double x0))
        dz (- (double z1) (double z0))
        len (#?(:clj Math/sqrt :cljs js/Math.sqrt) (+ (* dx dx) (* dz dz)))
        hw (double half-w)
        px (if (> len 1e-9) (* (- (/ dz len)) hw) hw)
        pz (if (> len 1e-9) (* (/ dx len) hw) 0.0)
        a [(- x0 px) y0 (- z0 pz)]
        b [(+ x0 px) y0 (+ z0 pz)]
        c [(+ x1 px) y1 (+ z1 pz)]
        d [(- x1 px) y1 (- z1 pz)]]
    [a b c a c d]))

(defn polyline->ribbon-positions
  "Triangulate horizontal 3D polyline into 6*(n-1) ribbon quad vertices."
  [pts half-width]
  (let [v (vec pts)
        n (count v)]
    (if (< n 2)
      []
      (loop [i 0 acc (transient [])]
        (if (= i (dec n))
          (persistent! acc)
          (let [quad (segment-quad-vertices (nth v i) (nth v (inc i))
                                            half-width)]
            (recur (inc i) (reduce conj! acc quad))))))))

(defn split-tree->ribbons
  "Build depth-tagged 3D horizontal ribbon quad meshes from :puzzle/split-tree."
  ([board split-tree]
   (split-tree->ribbons board split-tree default-config))
  ([board split-tree cfg]
   (let [c (merge-config cfg)
         hw (double (:split/ribbon-half-width c))]
     (mapv (fn [line]
             {:depth (:depth line)
              :axis (:axis line)
              :color (:color line)
              :vertices (polyline->ribbon-positions (:points line) hw)})
           (split-tree->world-lines board split-tree c)))))

(defn ribbons-by-depth
  "Group ribbon vertices by :depth into flat float vectors for WebGL buffers."
  [ribbons]
  (->> ribbons
       (group-by :depth)
       (sort-by key)
       (mapv (fn [[depth items]]
               {:depth depth
                :color (:color (first items))
                :floats (into []
                              (comp (mapcat :vertices) cat)
                              items)}))))

(defn- dist-sq-2d
  [[x0 y0] [x1 y1]]
  (let [dx (- (double x0) (double x1))
        dy (- (double y0) (double y1))]
    (+ (* dx dx) (* dy dy))))

(defn nearest-slot-id
  "Find nearest piece slot :piece/id within max-dist-px of board [bx by]."
  ([manifest board-pt] (nearest-slot-id manifest board-pt 320.0))
  ([manifest board-pt max-dist-px]
   (when (and (some? board-pt)
              (finite-double? max-dist-px)
              (not (neg? (double max-dist-px))))
     (let [limit (* (double max-dist-px) (double max-dist-px))]
       (->> (:puzzle/pieces manifest)
            (map (fn [p]
                   [(:piece/id p) (dist-sq-2d board-pt (:piece/centroid p))]))
            (filter #(<= (second %) limit))
            (sort-by second)
            ffirst)))))

(defn nearest-tray-piece-id
  "Find nearest unplaced tray :piece/id within max-dist world units of [wx wz]."
  ([game-state world-xz]
   (nearest-tray-piece-id game-state world-xz default-config 1.45))
  ([game-state world-xz cfg max-dist]
   (when (and (some? world-xz) (finite-double? max-dist)
              (not (neg? (double max-dist))))
     (let [c (merge-config cfg)
           lim (* (double max-dist) (double max-dist))]
       (->> (vals (:puzzle/pieces game-state))
            (filter #(= :tray (:piece/status %)))
            (map (fn [sp]
                   (let [[tx _ tz] (tray-slot-world-pos
                                    (:piece/tray-index sp) c)]
                     [(:piece/id sp) (dist-sq-2d world-xz [tx tz])])))
            (filter #(<= (second %) lim))
            (sort-by second)
            ffirst)))))

(defn clamp-drag-offset
  "Clamp a 2D drag grab offset [ox oy] within [-max-px, max-px] per axis."
  [[ox oy] max-px]
  (let [lim (max 0.0 (double max-px))
        dx (if (finite-double? ox) (double ox) 0.0)
        dy (if (finite-double? oy) (double oy) 0.0)]
    [(max (- lim) (min lim dx))
     (max (- lim) (min lim dy))]))
