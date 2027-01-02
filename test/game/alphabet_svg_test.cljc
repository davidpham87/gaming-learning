(ns game.alphabet-svg-test
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [game.alphabet-svg :as svg]))

(defn- load-manifest
  []
  #?(:clj (edn/read-string
           (slurp "docs/assets/puzzles/alphabet-puzzle.edn"))
     :cljs (let [fs (js/require "fs")]
             (edn/read-string
              (.readFileSync fs "docs/assets/puzzles/alphabet-puzzle.edn"
                             "utf8")))))

(defn- parse-num
  [s]
  #?(:clj (Double/parseDouble s)
     :cljs (js/parseFloat s)))

(defn- all-nodes
  [hiccup]
  (tree-seq vector?
            (fn [v]
              (let [start (if (map? (second v)) 2 1)]
                (filter vector? (subvec v start))))
            hiccup))

(defn- nodes-by-tag
  [hiccup tag]
  (filterv #(= tag (first %)) (all-nodes hiccup)))

(defn- nodes-by-attr
  [hiccup attr]
  (filterv #(and (map? (second %)) (contains? (second %) attr))
           (all-nodes hiccup)))

(defn- make-piece-state
  [piece idx status rot]
  (let [c (:piece/centroid piece)]
    {:piece/id (:piece/id piece)
     :piece/status status
     :piece/pos c
     :piece/target-pos c
     :piece/rotation rot
     :piece/tray-index idx
     :piece/letters (:piece/letters piece)}))

(defn- build-state
  [manifest {:keys [mode status-fn rot-fn hints? split-tree?
                    selected-id hint-id dragging]}]
  (let [mk (fn [idx p]
             [(:piece/id p)
              (make-piece-state p idx
                                (if status-fn (status-fn idx p) :tray)
                                (if rot-fn (rot-fn idx p) 0))])]
    {:puzzle/mode (or mode :discovery)
     :puzzle/renderer :svg
     :puzzle/seed 42
     :puzzle/show-hints? (boolean hints?)
     :puzzle/show-split-tree? (boolean split-tree?)
     :puzzle/selected-id selected-id
     :puzzle/dragging dragging
     :puzzle/hint-piece-id hint-id
     :puzzle/pieces (into {} (map-indexed mk (:puzzle/pieces manifest)))}))

(defn- apply-svg-op
  [[x y] [op nums]]
  (case op
    "translate" [(+ x (first nums)) (+ y (or (second nums) 0.0))]
    "scale" [(* x (first nums)) (* y (or (second nums) (first nums)))]
    "rotate" (let [rad (* (first nums) (/ Math/PI 180.0))
                   cx (or (nth nums 1 nil) 0.0)
                   cy (or (nth nums 2 nil) 0.0)
                   dx (- x cx)
                   dy (- y cy)
                   c (Math/cos rad)
                   s (Math/sin rad)]
               [(+ cx (- (* dx c) (* dy s)))
                (+ cy (* dx s) (* dy c))])
    [x y]))

(defn- eval-transform
  [tf pt]
  (let [ops (for [[_ op args] (re-seq #"([a-z]+)\(([^)]+)\)" tf)]
              [op (mapv parse-num (re-seq #"-?\d+(?:\.\d+)?" args))])]
    (reduce apply-svg-op pt (reverse ops))))

(defn- approx=
  [a b tol]
  (<= (Math/abs (- (double a) (double b))) tol))

(def ^:private coord-gen
  (gen/double* {:min -5000.0 :max 5000.0 :NaN? false :infinite? false}))

(def ^:private point-gen
  (gen/tuple coord-gen coord-gen))

(defspec prop-contour-path-valid 60
  (prop/for-all [pts (gen/vector point-gen 1 35)]
    (let [d (svg/contour->path-d pts)
          open-d (svg/points->polyline-d pts)
          nums (re-seq #"-?\d+(?:\.\d+)?" d)
          m-cnt (count (re-seq #"M " d))
          l-cnt (count (re-seq #"L " d))]
      (and (str/starts-with? d "M ")
           (str/ends-with? d " Z")
           (not (str/ends-with? open-d "Z"))
           (nil? (re-find #"[eE]" d))
           (= 1 m-cnt)
           (= (dec (count pts)) l-cnt)
           (= (* 2 (count pts)) (count nums))
           (= d (svg/contour->path-d pts))))))

(defspec prop-board-piece-transform-maps-centroid 60
  (prop/for-all [[px py] point-gen
                 [tx ty] point-gen
                 rot (gen/choose -12 15)
                 status (gen/elements [:placed :dragging])]
    (let [piece {:piece/id :p-0-0 :piece/centroid [tx ty]}
          pstate {:piece/status status :piece/pos [px py]
                  :piece/target-pos [tx ty] :piece/rotation rot}
          tf (svg/piece-transform piece pstate)
          [rx ry] (eval-transform tf [tx ty])]
      (and (approx= rx px 0.001)
           (approx= ry py 0.001)
           (nil? (re-find #"\d[eE][+-]?\d" tf))))))

(defspec prop-tray-piece-transform-maps-centroid 60
  (prop/for-all [[tx ty] point-gen
                 tidx (gen/choose 0 24)
                 rot (gen/choose -12 15)]
    (let [piece {:piece/id :p-0-0 :piece/centroid [tx ty]}
          pstate {:piece/status :tray :piece/pos [tx ty]
                  :piece/target-pos [tx ty]
                  :piece/rotation rot :piece/tray-index tidx}
          tf (svg/piece-transform piece pstate)
          [ex ey] (svg/tray-slot-center tidx)
          [rx ry] (eval-transform tf [tx ty])]
      (and (approx= rx ex 0.001)
           (approx= ry ey 0.001)))))

(deftest path-and-identity-edge-cases-test
  (testing "empty and nil inputs return empty path string"
    (is (= "" (svg/contour->path-d nil)))
    (is (= "" (svg/contour->path-d [])))
    (is (= "" (svg/points->polyline-d nil))))
  (testing "exact placed identity transform"
    (let [p {:piece/id :p-0-0 :piece/centroid [200.0 200.0]}
          ps {:piece/status :placed :piece/pos [200.0 200.0]
              :piece/target-pos [200.0 200.0] :piece/rotation 0}]
      (is (= "translate(0 0)" (svg/piece-transform p ps))))))

(deftest malformed-centroid-transform-test
  (testing "malformed centroids never throw and emit finite transforms"
    (doseq [bad [[] [nil 1.0] [##NaN nil] [##Inf ##-Inf] nil]
            st [:tray :dragging :placed]]
      (let [p {:piece/id :p-0-0 :piece/centroid bad}
            ps {:piece/status st :piece/pos [100.0 200.0]
                :piece/rotation 1 :piece/tray-index 0}
            tf (svg/piece-transform p ps)]
        (is (string? tf))
        (is (seq tf))
        (is (not (str/includes? tf "NaN")))
        (is (not (str/includes? tf "Infinity")))
        (is (not (str/includes? tf "nil")))))))

(deftest tray-layout-non-overlapping-test
  (let [centers (mapv svg/tray-slot-center (range 25))
        lefts (filter #(< (first %) 0.0) centers)
        rights (filter #(> (first %) 2048.0) centers)
        dists (for [i (range 25) j (range (inc i) 25)
                    :let [[x1 y1] (nth centers i)
                          [x2 y2] (nth centers j)]]
                (Math/hypot (- x2 x1) (- y2 y1)))]
    (is (>= svg/tray-scale 1.0))
    (is (= 13 (count lefts)))
    (is (= 12 (count rights)))
    (is (every? (fn [[x y]]
                  (and (or (< -2032.0 x -64.0) (< 2112.0 x 4080.0))
                       (< -608.0 y 2656.0)))
                centers))
    (is (> (apply min dists) 600.0))))

(deftest split-tree-overlay-lines-test
  (let [manifest (load-manifest)
        lines (svg/split-tree->overlay-lines (:puzzle/split-tree manifest))
        depths (set (map :node/depth lines))
        widths-by-depth (into {} (map (juxt :node/depth :cut/width) lines))]
    (is (= 24 (count lines)))
    (is (= #{0 1 2 3 4 5} depths))
    (is (every? #(str/starts-with? (:cut/d %) "M ") lines))
    (is (> (get widths-by-depth 0) (get widths-by-depth 3)
           (get widths-by-depth 5)))))

(deftest view-box-collapse-and-drag-stability-test
  (let [manifest (load-manifest)
        tray-st (build-state manifest {:status-fn (constantly :tray)})
        placed-st (build-state manifest {:status-fn (constantly :placed)})
        drag-st (build-state
                 manifest
                 {:status-fn (fn [i _] (if (zero? i) :dragging :placed))
                  :dragging {:piece/id :p-0-0 :pointer [100 100]
                             :offset [0 0]}})]
    (is (= "-2088 -664 6224 3376" (svg/board-view-box manifest tray-st)))
    (is (= "-96 -96 2240 2240" (svg/board-view-box manifest placed-st)))
    (is (= "-2088 -664 6224 3376" (svg/board-view-box manifest drag-st)))
    (is (= "0 0 500 500"
           (svg/board-view-box manifest placed-st {:view-box "0 0 500 500"})))))

(deftest manifest-svg-contract-and-defs-test
  (let [manifest (load-manifest)
        st (build-state manifest {:hints? true :split-tree? false})
        root (svg/render-board-svg manifest st)
        clips (nodes-by-tag root :clipPath)
        patterns (nodes-by-tag root :pattern)
        images (nodes-by-tag root :image)
        piece-gs (nodes-by-attr root :data-piece-id)
        slot-gs (nodes-by-attr root :data-slot-id)]
    (is (= :svg (first root)))
    (is (= "true" (:data-puzzle-svg (second root))))
    (is (= 25 (count clips)))
    (is (every? #(>= (count (re-seq #"-?\d+(?:\.\d+)?"
                                    (:d (second (nth % 2)))))
                     24)
                clips))
    (is (some #(str/includes? (str (:href (second %))) "alphabet-board.webp")
              images))
    (is (>= (count patterns) 2))
    (is (= 25 (count piece-gs)))
    (is (= 25 (count slot-gs)))
    (is (empty? (nodes-by-attr root :data-tray-piece)))
    (is (empty? (nodes-by-attr root :data-board-slot)))))

(deftest pieces-metadata-zorder-and-paths-test
  (let [manifest (load-manifest)
        st (build-state
            manifest
            {:status-fn (fn [_ p]
                          (case (:piece/id p)
                            :p-0-0 :placed
                            :p-4-1 :dragging
                            :tray))
             :selected-id :p-2-2
             :dragging {:piece/id :p-4-1 :pointer [600 1800] :offset [0 0]}})
        root (svg/render-board-svg manifest st)
        piece-gs (nodes-by-attr root :data-piece-id)
        ids (mapv #(:data-piece-id (second %)) piece-gs)
        vw (first (filter #(= "p-4-1" (:data-piece-id (second %))) piece-gs))
        placed (first (filter #(= "p-0-0" (:data-piece-id (second %)))
                              piece-gs))
        piece-paths (mapcat #(nodes-by-tag % :path) piece-gs)]
    (is (= "V,W" (:data-letters (second vw))))
    (is (= "dragging" (:data-state (second vw))))
    (is (= "none" (:pointer-events (second placed))))
    (is (= "p-0-0" (first ids)))
    (is (= "p-4-1" (last ids)))
    (is (= "p-2-2" (nth ids (- (count ids) 2))))
    (is (>= (count piece-paths) 100))))

(deftest split-tree-toggle-and-difficulty-modes-test
  (let [manifest (load-manifest)
        disc (svg/render-board-svg
              manifest
              (build-state manifest {:mode :discovery :hints? true
                                     :hint-id :p-2-2 :split-tree? false}))
        inter (svg/render-board-svg
               manifest
               (build-state manifest {:mode :intermediate :hints? false
                                      :split-tree? false}))
        chal (svg/render-board-svg
              manifest
              (build-state manifest {:mode :challenge :hints? false
                                     :rot-fn (fn [i _] (mod i 4))
                                     :split-tree? true}))
        overlay (first (nodes-by-attr chal :data-split-tree-overlay))]
    (is (seq (nodes-by-attr disc :data-ghost-guide)))
    (is (= 2 (count (nodes-by-attr disc :data-hinted))))
    (is (empty? (nodes-by-attr disc :data-split-tree-overlay)))
    (is (empty? (nodes-by-attr inter :data-ghost-guide)))
    (is (some? overlay))
    (is (= "none" (:pointer-events (second overlay))))
    (is (= 48 (count (nodes-by-tag overlay :path))))
    (is (some #(str/includes? (str (:transform (second %))) "rotate(90)")
              (nodes-by-attr chal :data-piece-id)))))

(deftest keyword-only-svg-attrs-test
  (let [manifest (load-manifest)
        root (svg/render-board-svg
              manifest
              (build-state manifest {:hints? true :split-tree? true}))
        attr-maps (keep #(when (map? (second %)) (second %)) (all-nodes root))]
    (is (every? #(every? keyword? (keys %)) attr-maps))))
