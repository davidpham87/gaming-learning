(ns game.alphabet-split
  "Pure .cljc recursive Grid-BSP divide-and-conquer puzzle splitter."
  (:require [clojure.math :as math]
            [clojure.string :as str]))

(def ^:private eps 1e-6)
(def ^:private coord-tol 1e-3)
(def ^:private hash-mod 2147483647)

(def ^:private tab-profile
  [[0.0 0.0] [0.35 0.0] [0.40 0.4] [0.45 1.0]
   [0.55 1.0] [0.60 0.4] [0.65 0.0] [1.0 0.0]])

(defn- pt-close? [[x1 y1] [x2 y2] tol]
  (and (<= (abs (- (double x1) (double x2))) tol)
       (<= (abs (- (double y1) (double y2))) tol)))

(defn- round2 [x]
  (/ (double (math/round (* 100.0 (double x)))) 100.0))

(defn normalize-ring
  "Returns open polygon ring with consecutive and closing duplicates removed."
  [pts]
  (let [deduped (reduce (fn [acc p]
                          (if (and (seq acc) (pt-close? (peek acc) p eps))
                            acc (conj acc p)))
                        [] pts)]
    (if (and (> (count deduped) 1)
             (pt-close? (first deduped) (peek deduped) eps))
      (pop deduped) deduped)))

(defn- shoelace-sums [ring]
  (let [n (count ring)]
    (loop [i 0 a2 0.0 cx 0.0 cy 0.0]
      (if (= i n)
        [a2 cx cy]
        (let [[x1 y1] (mapv double (nth ring i))
              [x2 y2] (mapv double (nth ring (if (= (inc i) n) 0 (inc i))))
              cross (- (* x1 y2) (* x2 y1))]
          (recur (inc i) (+ a2 cross)
                 (+ cx (* (+ x1 x2) cross)) (+ cy (* (+ y1 y2) cross))))))))

(defn signed-area
  "Computes shoelace signed area of polygon pts. Returns 0.0 if < 3 vertices."
  [pts]
  (let [ring (normalize-ring pts)]
    (if (< (count ring) 3) 0.0 (* 0.5 (first (shoelace-sums ring))))))

(defn polygon-area
  "Returns unsigned area of polygon pts."
  [pts]
  (abs (signed-area pts)))

(defn ensure-ccw
  "Returns normalized open ring oriented so signed-area >= 0.0."
  [pts]
  (let [ring (normalize-ring pts)]
    (if (neg? (signed-area ring)) (vec (rseq ring)) ring)))

(defn bbox
  "Returns tight [min-x min-y max-x max-y] for pts, or [0.0 0.0 0.0 0.0]."
  [pts]
  (if (empty? pts)
    [0.0 0.0 0.0 0.0]
    (let [xs (map first pts) ys (map second pts)]
      [(apply min xs) (apply min ys) (apply max xs) (apply max ys)])))

(defn- mean-point [ring]
  (let [n (double (count ring))]
    [(/ (reduce (fn [a [x _]] (+ a (double x))) 0.0 ring) n)
     (/ (reduce (fn [a [_ y]] (+ a (double y))) 0.0 ring) n)]))

(defn centroid
  "Computes area-weighted shoelace centroid of pts with vertex-mean fallback."
  [pts]
  (let [ring (normalize-ring pts) n (count ring)]
    (cond
      (zero? n) [0.0 0.0]
      (< n 3) (mean-point ring)
      :else (let [[a2 cx cy] (shoelace-sums ring)]
              (if (< (abs a2) 1e-12)
                (mean-point ring)
                [(/ cx (* 3.0 a2)) (/ cy (* 3.0 a2))])))))

(defn infer-tab-dir
  "Infers :up/:down/:left/:right tab direction from edge polyline pts."
  [pts orientation]
  (let [[[x0 y0] [x1 y1]] [(first pts) (peek (vec pts))]
        dx (- (double x1) (double x0)) dy (- (double y1) (double y0))
        score (fn [[x y]] (+ (* (- (double x) (double x0)) (- dy))
                             (* (- (double y) (double y0)) dx)))
        best (reduce (fn [cur s] (if (> (abs s) (abs cur)) s cur))
                     0.0 (map score pts))]
    (if (= orientation :horizontal)
      (if (>= best 0.0) :down :up)
      (if (>= best 0.0) :left :right))))

(defn- tab-sign [orientation tab-dir]
  (if (= orientation :horizontal)
    (if (= tab-dir :down) 1.0 -1.0)
    (if (= tab-dir :left) 1.0 -1.0)))

(defn synth-tab-points
  "Synthesizes a non-self-intersecting tab polyline from p0 to p1."
  [p0 p1 orientation tab-dir amp]
  (let [a (double (or amp 0.0))]
    (if (<= a 0.0)
      [p0 p1]
      (let [[x0 y0] (mapv double p0) [x1 y1] (mapv double p1)
            dx (- x1 x0) dy (- y1 y0) sgn (tab-sign orientation tab-dir)]
        (mapv (fn [[t v]]
                (cond
                  (zero? t) p0
                  (= t 1.0) p1
                  :else [(+ x0 (* t dx) (* sgn a v (- dy)))
                         (+ y0 (* t dy) (* sgn a v dx))]))
              tab-profile)))))

(defn- default-tab-dir [seed orientation r c]
  (let [s (mod (if (integer? seed) seed 42) hash-mod)
        o (if (= orientation :horizontal) 1 2)
        h (mod (+ (* 31337 (+ s 17)) (* 7919 o) (* 997 r) (* 131 c))
               hash-mod)]
    (if (= orientation :horizontal)
      (if (even? h) :up :down)
      (if (even? h) :left :right))))

(defn- edge-id [orientation r c]
  (str (if (= orientation :horizontal) "h-" "v-") r "-" c))

(defn- piece-id [r c]
  (keyword (str "p-" r "-" c)))

(defn- normalize-edge-entry [id val-or-map]
  (if (map? val-or-map)
    val-or-map
    (let [[kind rs cs] (str/split id #"-")
          orient (if (= kind "h") :horizontal :vertical)
          pts (vec val-or-map)]
      {:edge/id id :edge/orientation orient :edge/row (parse-long rs)
       :edge/col (parse-long cs) :edge/tab-dir (infer-tab-dir pts orient)
       :edge/points pts})))

(defn- normalize-provided-edges [raw]
  (cond
    (nil? raw) {}
    (map? raw) (into {} (map (fn [[k v]] [(name k)
                                          (normalize-edge-entry (name k) v)]))
                     raw)
    :else (into {} (map (juxt :edge/id identity)) raw)))

(defn- build-junctions [rows cols w h provided explicit]
  (let [dx (/ (double w) cols) dy (/ (double h) rows)
        base (into {} (for [r (range (inc rows)) c (range (inc cols))]
                        [[r c] [(* c dx) (* r dy)]]))
        from-e (into {} (mapcat
                         (fn [{:edge/keys [orientation row col points]}]
                           (let [k0 (if (= orientation :horizontal)
                                      [(inc row) col] [row (inc col)])]
                             [[k0 (first points)]
                              [[(inc row) (inc col)] (peek (vec points))]]))
                         (vals provided)))]
    (merge base from-e explicit)))

(defn- extract-piece-prop-map [spec k1 k2 piece-k]
  (or (spec k1) (spec k2)
      (into {} (for [p (:puzzle/pieces spec)
                     :let [v (p piece-k)] :when v]
                 [[(:piece/row p) (:piece/col p)] v]))))

(defn- parse-grid-spec [spec]
  (let [rows (long (or (:grid/rows spec) (:puzzle/rows spec) (:rows spec) 5))
        cols (long (or (:grid/cols spec) (:puzzle/cols spec) (:cols spec) 5))
        w (or (:grid/width spec) (get-in spec [:puzzle/board :board/width])
              (:width spec) 2048.0)
        h (or (:grid/height spec) (get-in spec [:puzzle/board :board/height])
              (:height spec) 2048.0)
        provided (normalize-provided-edges
                  (or (:grid/edges spec) (:puzzle/edges spec) (:edges spec)))]
    {:rows rows :cols cols :width w :height h
     :seed (or (:grid/seed spec) (:seed spec) 42)
     :tab-amp (or (:grid/tab-amplitude spec) (:tab-amplitude spec) 0.14)
     :tab-dirs (or (:grid/tab-dirs spec) (:tab-dirs spec) {})
     :provided-edges provided
     :junctions (build-junctions rows cols w h provided
                                 (or (:grid/junctions spec) (:junctions spec)))
     :piece-letters (extract-piece-prop-map spec :grid/piece-letters
                                            :piece-letters :piece/letters)
     :sub-splits (extract-piece-prop-map spec :grid/sub-splits
                                         :sub-splits :piece/sub-splits)}))

(defn- synth-edge [eid orient r c {:keys [junctions tab-dirs seed tab-amp
                                          rows cols width height]}]
  (let [p0 (junctions (if (= orient :horizontal) [(inc r) c] [r (inc c)]))
        p1 (junctions [(inc r) (inc c)])
        len (math/hypot (- (double (p1 0)) (double (p0 0)))
                        (- (double (p1 1)) (double (p0 1))))
        min-c (min (/ (double width) cols) (/ (double height) rows))
        amp (if (pos? len) (/ (* (min (double tab-amp) 0.35) min-c) len) 0.0)
        td (or (tab-dirs eid) (default-tab-dir seed orient r c))]
    {:edge/id eid :edge/orientation orient :edge/row r :edge/col c
     :edge/tab-dir td :edge/points (synth-tab-points p0 p1 orient td amp)}))

(defn- ensure-edge [edges-map orientation r c ctx]
  (let [eid (edge-id orientation r c)]
    (if-let [existing (edges-map eid)]
      [existing edges-map]
      (let [edge (or ((:provided-edges ctx) eid)
                     (synth-edge eid orientation r c ctx))]
        [edge (assoc edges-map eid edge)]))))

(defn- join-seam [edges]
  (into (vec (:edge/points (first edges)))
        (mapcat (comp rest :edge/points)) (rest edges)))

(defn- build-sub-splits [r c letters [x0 y0 x1 y1] ctx]
  (let [cfg (get (:sub-splits ctx) [r c]) k (count letters)]
    (cond
      (vector? cfg) cfg
      (< k 2) nil
      :else
      (let [j (:junctions ctx)
            yt (* 0.5 (+ (double (second (j [r c])))
                         (double (second (j [r (inc c)])))))
            span (- (double y1) yt)
            cuts (if (= k 2)
                   [(round2 (+ yt (* (double (or (:ratio cfg) 0.5)) span)))]
                   (mapv #(round2 (+ yt (* % (/ span k)))) (range 1 k)))
            ys (into [y0] (conj cuts y1))]
        (vec (map-indexed
              (fn [i ltr]
                {:sub/letter ltr :sub/bounds [x0 (ys i) x1 (ys (inc i))]
                 :sub/split-y (if (= k 2) (first cuts) (ys (inc i)))})
              letters))))))

(defn- piece-side-points [r c {:keys [rows cols junctions]} em]
  [(if (zero? r) [(junctions [0 c]) (junctions [0 (inc c)])]
       (:edge/points (em (edge-id :horizontal (dec r) c))))
   (if (= c (dec cols)) [(junctions [r cols]) (junctions [(inc r) cols])]
       (:edge/points (em (edge-id :vertical r c))))
   (if (= r (dec rows)) [(junctions [rows c]) (junctions [rows (inc c)])]
       (:edge/points (em (edge-id :horizontal r c))))
   (if (zero? c) [(junctions [r 0]) (junctions [(inc r) 0])]
       (:edge/points (em (edge-id :vertical r (dec c)))))])

(defn- piece-edge-refs [r c rows cols]
  {:top (if (zero? r) (str "border-t-" c) (edge-id :horizontal (dec r) c))
   :right (if (= c (dec cols)) (str "border-r-" r) (edge-id :vertical r c))
   :bottom (if (= r (dec rows)) (str "border-b-" c) (edge-id :horizontal r c))
   :left (if (zero? c) (str "border-l-" r) (edge-id :vertical r (dec c)))})

(defn- assemble-piece [r c ctx edges-map]
  (let [{:keys [rows cols piece-letters]} ctx
        [top right bottom left] (piece-side-points r c ctx edges-map)
        contour (ensure-ccw (concat (butlast top) (butlast right)
                                    (butlast (reverse bottom))
                                    (butlast (reverse left))))
        box (bbox contour)
        letters (vec (or (get piece-letters [r c])
                         [(keyword (str "L" (+ (* r cols) c)))]))]
    {:piece/id (piece-id r c) :piece/row r :piece/col c
     :piece/letters letters :piece/label (str/join " / " (map name letters))
     :piece/bbox box :piece/centroid (centroid contour)
     :piece/area (polygon-area contour) :piece/contour contour
     :piece/edges (piece-edge-refs r c rows cols)
     :piece/sub-splits (build-sub-splits r c letters box ctx)}))

(defn- trace-cut-edges [axis cut r0 r1 c0 c1 ctx edges-map]
  (reduce (fn [[es em] k]
            (let [[er ec] (if (= axis :horizontal) [(dec cut) k] [k (dec cut)])
                  [e em2] (ensure-edge em axis er ec ctx)]
              [(conj es e) em2]))
          [[] edges-map]
          (if (= axis :horizontal) (range c0 c1) (range r0 r1))))

(defn- leaf-result [r0 r1 c0 c1 depth nid ctx edges-map]
  (let [p (assemble-piece r0 c0 ctx edges-map)]
    [{:node/id nid :node/bounds [r0 r1 c0 c1] :node/depth depth :node/axis :leaf
      :node/cut-index nil :node/seam-points nil :node/children nil
      :node/piece-id (:piece/id p)}
     [p] edges-map]))

(defn- divide-region [r0 r1 c0 c1 depth nid ctx edges-map]
  (if (and (= 1 (- r1 r0)) (= 1 (- c1 c0)))
    (leaf-result r0 r1 c0 c1 depth nid ctx edges-map)
    (let [axis (if (>= (- r1 r0) (- c1 c0)) :horizontal :vertical)
          cut (if (= axis :horizontal) (quot (+ r0 r1) 2) (quot (+ c0 c1) 2))
          [cut-es em1] (trace-cut-edges axis cut r0 r1 c0 c1 ctx edges-map)
          [b0 b1] (if (= axis :horizontal)
                    [[r0 cut c0 c1] [cut r1 c0 c1]]
                    [[r0 r1 c0 cut] [r0 r1 cut c1]])
          [n0 p0 em2] (divide-region (b0 0) (b0 1) (b0 2) (b0 3)
                                     (inc depth) (str nid "-0") ctx em1)
          [n1 p1 em3] (divide-region (b1 0) (b1 1) (b1 2) (b1 3)
                                     (inc depth) (str nid "-1") ctx em2)]
      [{:node/id nid :node/bounds [r0 r1 c0 c1] :node/depth depth
        :node/axis axis :node/cut-index cut :node/seam-points (join-seam cut-es)
        :node/children [n0 n1]}
       (into p0 p1) em3])))

(defn- tree-stats [node]
  (if (= :leaf (:node/axis node))
    [1 (:node/depth node)]
    (let [[c0 d0] (tree-stats (first (:node/children node)))
          [c1 d1] (tree-stats (second (:node/children node)))]
      [(+ 1 c0 c1) (max d0 d1)])))

(defn divide-and-conquer-split
  "Splits a grid spec recursively via Grid-BSP into interlocking pieces."
  [grid-spec]
  (let [{:keys [rows cols width height] :as ctx} (parse-grid-spec grid-spec)
        [tree raw-ps em] (divide-region 0 rows 0 cols 0 "root" ctx {})
        pieces (vec (sort-by (juxt :piece/row :piece/col) raw-ps))
        edges (vec (sort-by
                    (juxt #(if (= :horizontal (:edge/orientation %)) 0 1)
                          :edge/row :edge/col)
                    (vals em)))
        [node-count max-depth] (tree-stats tree)
        letter-count (reduce + 0 (map (comp count :piece/letters) pieces))]
    {:split/tree tree :split/pieces pieces :split/edges edges
     :split/metrics {:rows rows :cols cols :width width :height height
                     :board-area (* (double width) (double height))
                     :piece-count (count pieces) :letter-count letter-count
                     :edge-count (count edges) :tree-node-count node-count
                     :max-depth max-depth}}))

(defn split-tree->cut-lines
  "Returns pre-order vector of cut-line maps from a BSP split-tree."
  [split-tree]
  (if (or (nil? split-tree) (= :leaf (:node/axis split-tree)))
    []
    (let [[c0 c1] (:node/children split-tree)]
      (into [{:depth (:node/depth split-tree) :axis (:node/axis split-tree)
              :points (:node/seam-points split-tree)
              :node/id (:node/id split-tree)
              :cut-index (:node/cut-index split-tree)}]
            (concat (split-tree->cut-lines c0) (split-tree->cut-lines c1))))))

(defn- cyclic-subseq? [ring seg tol]
  (let [n (count ring) m (count seg)]
    (boolean
     (and (>= n m) (>= m 2)
          (some (fn [start]
                  (and (pt-close? (ring start) (seg 0) tol)
                       (every? #(pt-close? (ring (mod (+ start %) n))
                                           (seg %) tol)
                               (range m))))
                (range n))))))

(defn- single-piece-errors [p w h]
  (let [pid (:piece/id p) c (vec (:piece/contour p))
        sa (signed-area c) actual-a (abs sa) raw-a (:piece/area p)
        [x0 y0 x1 y1] (bbox c)
        dups? (some (fn [[a b]] (pt-close? a b eps)) (partition 2 1 c))
        area-ok? (and (number? raw-a)
                      (<= (abs (- actual-a (double raw-a)))
                          (max 1.0 (* 1e-3 actual-a))))]
    (cond-> []
      (< (count c) 3) (conj (str pid ": contour has < 3 vertices"))
      dups? (conj (str pid ": duplicate consecutive vertices"))
      (and (> (count c) 1) (pt-close? (first c) (peek c) eps))
      (conj (str pid ": contour must be open ring"))
      (not (pos? sa)) (conj (str pid ": non-positive signed-area"))
      (not area-ok?) (conj (str pid ": piece/area mismatches contour area"))
      (not (and (>= x0 (- coord-tol)) (>= y0 (- coord-tol))
                (<= x1 (+ w coord-tol)) (<= y1 (+ h coord-tol))))
      (conj (str pid ": bbox exceeds board bounds")))))

(defn- validate-pieces [pieces rows cols w h]
  (let [exp-ids (set (for [r (range rows) c (range cols)] (piece-id r c)))
        base (cond-> []
               (not= (count pieces) (* rows cols)) (conj "piece count mismatch")
               (not= (set (map :piece/id pieces)) exp-ids)
               (conj "piece IDs do not match grid"))]
    (into base (mapcat #(single-piece-errors % w h) pieces))))

(defn- check-edge-sides [{:edge/keys [id orientation row col points]} by-id]
  (let [pts (vec points) rev (vec (rseq pts))
        [p-f p-r] (if (= orientation :horizontal)
                    [(by-id (piece-id (inc row) col))
                     (by-id (piece-id row col))]
                    [(by-id (piece-id row col))
                     (by-id (piece-id row (inc col)))])
        f? (and p-f (cyclic-subseq? (vec (:piece/contour p-f)) pts coord-tol))
        r? (and p-r (cyclic-subseq? (vec (:piece/contour p-r)) rev coord-tol))]
    [(+ (if f? 0 1) (if r? 0 1))
     (cond-> []
       (not f?) (conj (str id ": forward side mismatch"))
       (not r?) (conj (str id ": reversed side mismatch")))]))

(defn- validate-edges [edges pieces rows cols]
  (let [exp-ids (set (concat (for [r (range (dec rows)) c (range cols)]
                               (edge-id :horizontal r c))
                             (for [r (range rows) c (range (dec cols))]
                               (edge-id :vertical r c))))
        by-id (into {} (map (juxt :piece/id identity)) pieces)
        [mm errs] (reduce (fn [[m es] e]
                            (let [[m2 e2] (check-edge-sides e by-id)]
                              [(+ m m2) (into es e2)]))
                          [0 []] edges)]
    [mm (cond-> errs
          (not= (count edges) (count exp-ids))
          (conj (str "expected " (count exp-ids) " edges, got " (count edges)))
          (not= (set (map :edge/id edges)) exp-ids)
          (conj "edge IDs do not match grid"))]))

(defn- check-branch-node [node [r0 r1 c0 c1] depth]
  (let [{:node/keys [id axis cut-index seam-points children]} node
        [e0 e1] (if (= axis :horizontal)
                  [[r0 cut-index c0 c1] [cut-index r1 c0 c1]]
                  [[r0 r1 c0 cut-index] [r0 r1 cut-index c1]])]
    [(cond-> []
       (not (#{:horizontal :vertical} axis)) (conj (str id ": bad axis"))
       (not (integer? cut-index)) (conj (str id ": missing cut-index"))
       (< (count seam-points) 2) (conj (str id ": seam-points < 2"))
       (not= (count children) 2) (conj (str id ": expected 2 children")))
     (when (= (count children) 2)
       [[(first children) e0 (inc depth)]
        [(second children) e1 (inc depth)]])]))

(defn- check-leaf-node [node bounds acc]
  (let [id (:node/id node) pid (:node/piece-id node)
        ok-b? (and (vector? bounds) (= 4 (count bounds))
                   (every? integer? bounds))
        [r0 r1 c0 c1] (when ok-b? bounds)
        errs (cond-> []
               (not ok-b?) (conj (str id ": malformed leaf bounds"))
               (and ok-b? (or (not= 1 (- r1 r0)) (not= 1 (- c1 c0))))
               (conj (str id ": leaf bounds not 1x1"))
               (and ok-b? (not= pid (piece-id r0 c0)))
               (conj (str id ": leaf piece-id mismatch"))
               (some? (:node/children node))
               (conj (str id ": leaf must not have children")))]
    (-> acc (update :leaf-pids conj pid) (update :errors into errs))))

(defn- walk-split-tree [node exp-bounds exp-depth acc]
  (if (nil? node)
    (update acc :errors conj "nil split-tree node")
    (let [{:node/keys [id bounds depth axis]} node
          errs (cond-> []
                 (contains? (:seen acc) id) (conj (str "dup node id " id))
                 (not= bounds exp-bounds) (conj (str id ": bounds mismatch"))
                 (not= depth exp-depth) (conj (str id ": depth mismatch")))
          acc1 (-> acc (update :nodes inc) (update :seen conj id)
                   (update :errors into errs))]
      (if (= axis :leaf)
        (check-leaf-node node bounds acc1)
        (let [[berrs kids] (check-branch-node node exp-bounds exp-depth)]
          (reduce (fn [a [ch eb ed]] (walk-split-tree ch eb ed a))
                  (update acc1 :errors into berrs) (or kids [])))))))

(defn- validate-tree [tree pieces rows cols]
  (let [res (walk-split-tree tree [0 rows 0 cols] 0
                             {:nodes 0 :seen #{} :leaf-pids #{} :errors []})
        exp (dec (* 2 rows cols))]
    (cond-> (:errors res)
      (and tree (not= "root" (:node/id tree))) (conj "root id must be \"root\"")
      (not= (:nodes res) exp)
      (conj (str "expected " exp " tree nodes, got " (:nodes res)))
      (not= (:leaf-pids res) (set (map :piece/id pieces)))
      (conj "leaf piece-ids do not match pieces"))))

(defn- extract-partition-view [res]
  (if (:split/pieces res)
    (let [{:keys [rows cols width height]} (:split/metrics res)]
      {:rows rows :cols cols :width (double width) :height (double height)
       :pieces (:split/pieces res) :edges (:split/edges res)
       :tree (:split/tree res) :letters nil})
    (let [{:board/keys [width height]} (:puzzle/board res)]
      {:rows (:puzzle/rows res) :cols (:puzzle/cols res)
       :width (double (or width 0.0)) :height (double (or height 0.0))
       :pieces (:puzzle/pieces res) :edges (:puzzle/edges res)
       :tree (:puzzle/split-tree res) :letters (:puzzle/letters res)})))

(defn validate-partition
  "Validates a divide-and-conquer-split result or raw puzzle manifest."
  [result]
  (let [{:keys [rows cols width height pieces edges tree letters]}
        (extract-partition-view result)
        board-a (* width height)
        tot-a (reduce + 0.0 (map #(polygon-area (:piece/contour %)) pieces))
        a-err (if (pos? board-a) (/ (abs (- tot-a board-a)) board-a) 1.0)
        l-cnt (reduce + 0 (map (comp count :piece/letters) pieces))
        [edge-mm edge-errs] (validate-edges edges pieces rows cols)
        errs (cond-> (into (validate-pieces pieces rows cols width height)
                           (concat edge-errs
                                   (validate-tree tree pieces rows cols)))
               (not (<= a-err 1e-3)) (conj (str "area error " a-err))
               (and letters (not= l-cnt (count letters)))
               (conj "piece letter count mismatches :puzzle/letters"))]
    {:valid? (and (empty? errs) (zero? edge-mm))
     :piece-count (count pieces) :letter-count l-cnt
     :area-error a-err :shared-edge-mismatches edge-mm :errors errs}))
