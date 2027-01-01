(ns game.alphabet-webgl-geom-test
  (:require #?(:clj [clojure.edn :as edn])
            [clojure.test :refer [deftest is testing]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [game.alphabet-webgl-geom :as geom]
            [malli.generator :as mg]))

(def ^:private sample-board
  {:board/width 2048 :board/height 2048})

(defn- abs-val [x]
  (#?(:clj Math/abs :cljs js/Math.abs) (double x)))

(defn- approx= [a b eps]
  (<= (abs-val (- (double a) (double b))) (double eps)))

(defn- dot-3 [[ax ay az] [bx by bz]]
  (+ (* (double ax) (double bx))
     (* (double ay) (double by))
     (* (double az) (double bz))))

(defn- vec-norm [v]
  (#?(:clj Math/sqrt :cljs js/Math.sqrt) (dot-3 v v)))

(defn- norm-3 [v]
  (let [n (vec-norm v)]
    (mapv #(/ (double %) n) v)))

(defn- cross-3 [[ax ay az] [bx by bz]]
  [(- (* ay bz) (* az by))
   (- (* az bx) (* ax bz))
   (- (* ax by) (* ay bx))])

(defn- project-ndc
  "Exact right-handed PerspectiveCamera.lookAt projection into NDC."
  [{:keys [position target up fov near far]} aspect pt]
  (let [z-axis (norm-3 (mapv - position target))
        x-axis (norm-3 (cross-3 up z-axis))
        y-axis (cross-3 z-axis x-axis)
        rel (mapv - pt position)
        depth (- (dot-3 rel z-axis))
        half-rad (* 0.5 (double fov) (/ geom/pi 180.0))
        f (/ 1.0 (#?(:clj Math/tan :cljs js/Math.tan) half-rad))
        nx (/ (* (dot-3 rel x-axis) (/ f (double aspect))) depth)
        ny (/ (* (dot-3 rel y-axis) f) depth)]
    {:ndc-x nx :ndc-y ny :depth depth
     :in-frustum? (and (< (abs-val nx) 1.0)
                       (< (abs-val ny) 1.0)
                       (> depth (double near))
                       (< depth (double far)))}))

#?(:clj
   (defn- load-real-manifest []
     (edn/read-string (slurp "docs/assets/puzzles/alphabet-puzzle.edn"))))

(def ^:private board-pt-schema
  [:tuple [:double {:min 0.0 :max 2048.0}]
   [:double {:min 0.0 :max 2048.0}]])

(defspec board-world-round-trip-spec 100
  (prop/for-all [pt (mg/generator board-pt-schema)
                 elev (gen/double* {:min -2.0 :max 5.0 :NaN? false
                                    :infinite? false})]
    (let [w (geom/board-px->world sample-board pt elev geom/default-config)
          back (geom/world->board-px sample-board w geom/default-config)]
      (and (approx= (first pt) (first back) 1e-6)
           (approx= (second pt) (second back) 1e-6)
           (approx= elev (second w) 1e-9)))))

(defspec uv-bounds-and-equivalence-spec 100
  (prop/for-all [pt (mg/generator board-pt-schema)
                 centroid (mg/generator board-pt-schema)]
    (let [[u v] (geom/board-px->uv sample-board pt)
          [sx sy] (geom/board-px->shape-local sample-board centroid pt)
          [lu lv] (geom/local-xz->uv sample-board centroid [sx (- sy)])]
      (and (<= 0.0 u 1.0)
           (<= 0.0 v 1.0)
           (approx= u lu 1e-6)
           (approx= v lv 1e-6)))))

(deftest four-corner-uv-and-world-test
  (testing "A(0,0), E(2048,0), U(0,2048), Z(2048,2048) have zero mirroring"
    (is (= [0.0 1.0] (geom/board-px->uv sample-board [0 0])))
    (is (= [1.0 1.0] (geom/board-px->uv sample-board [2048 0])))
    (is (= [0.0 0.0] (geom/board-px->uv sample-board [0 2048])))
    (is (= [1.0 0.0] (geom/board-px->uv sample-board [2048 2048])))
    (is (= [-5.0 0.0 -5.0] (geom/board-px->world sample-board [0 0] 0.0)))
    (is (= [5.0 0.0 -5.0] (geom/board-px->world sample-board [2048 0] 0.0)))
    (is (= [-5.0 0.0 5.0] (geom/board-px->world sample-board [0 2048] 0.0)))
    (is (= [5.0 0.0 5.0] (geom/board-px->world sample-board [2048 2048] 0.0)))))

(defn- regular-poly [n r cx cy cw?]
  (let [step (/ (* 2.0 geom/pi) (double n))
        pts (mapv (fn [i]
                    (let [a (* (double i) step)]
                      [(+ cx (* r (#?(:clj Math/cos :cljs js/Math.cos) a)))
                       (+ cy (* r (#?(:clj Math/sin :cljs js/Math.sin) a)))]))
                  (range n))]
    (if cw? (vec (reverse pts)) pts)))

(defspec ensure-ccw-idempotent-spec 100
  (prop/for-all [n (gen/choose 3 16)
                 r (gen/double* {:min 0.2 :max 5.0 :NaN? false
                                 :infinite? false})
                 cw? gen/boolean
                 closed? gen/boolean]
    (let [raw (regular-poly n r 1.0 -0.5 cw?)
          poly (if closed? (conj raw (first raw)) raw)
          ccw (geom/ensure-ccw-2d poly)]
      (and (= n (count ccw))
           (pos? (geom/signed-area-2d ccw))
           (= ccw (geom/ensure-ccw-2d ccw))))))

(deftest quarter-turn-clockwise-cycle-test
  (let [rot-xz (fn [rot [x z]]
                 (let [th (geom/quarter-turn->rad-y rot)
                       c (#?(:clj Math/cos :cljs js/Math.cos) th)
                       s (#?(:clj Math/sin :cljs js/Math.sin) th)]
                   [(+ (* x c) (* z s))
                    (+ (* (- x) s) (* z c))]))]
    (is (approx= 0.0 (geom/quarter-turn->rad-y 0) 1e-9))
    (is (approx= 0.0 (geom/quarter-turn->rad-y 4) 1e-9))
    (let [[x1 z1] (rot-xz 1 [1.0 0.0])
          [x2 z2] (rot-xz 2 [1.0 0.0])
          [x3 z3] (rot-xz 3 [1.0 0.0])]
      (is (and (approx= x1 0.0 1e-9) (approx= z1 1.0 1e-9)))
      (is (and (approx= x2 -1.0 1e-9) (approx= z2 0.0 1e-9)))
      (is (and (approx= x3 0.0 1e-9) (approx= z3 -1.0 1e-9))))))

(defn- slot-pair-metrics [slots max-half-ext]
  (for [i (range (count slots))
        j (range (inc i) (count slots))
        :let [[x0 _ z0] (nth slots i)
              [x1 _ z1] (nth slots j)
              dx (abs-val (- x1 x0))
              dz (abs-val (- z1 z0))
              dist (#?(:clj Math/sqrt :cljs js/Math.sqrt)
                    (+ (* dx dx) (* dz dz)))
              gap (max (- dx (* 2.0 max-half-ext))
                       (- dz (* 2.0 max-half-ext)))]]
    {:i i :j j :dist dist :gap gap}))

(deftest tray-slots-non-overlapping-test
  (let [slots (mapv geom/tray-slot-world-pos (range 25))
        max-half-ext (* 1.53 (:piece/tray-scale geom/default-config))]
    (is (= 25 (count slots)))
    (doseq [{:keys [i j dist gap]} (slot-pair-metrics slots max-half-ext)]
      (is (>= dist 1.0) (str "Slots " i " and " j " too close: " dist))
      (is (>= gap 0.15) (str "Slots " i " and " j " AABB gap too small: " gap)))
    (doseq [[wx _ _] slots]
      (is (>= (- (abs-val wx) 5.18 max-half-ext) 0.15)
          (str "Slot too close to board frame at x=" wx)))))

(defn- framing-bounds-points [max-half-ext]
  (let [cfg geom/default-config
        ph (geom/piece-height cfg)
        board-top (+ (:elevation/placed cfg) ph)
        tray-top (+ (:elevation/selected cfg) (* ph (:piece/tray-scale cfg)))
        slots (mapv geom/tray-slot-world-pos (range 25))]
    (concat
     (for [x [-5.18 5.18] z [-5.18 5.18] y [0.0 board-top]] [x y z])
     (for [[tx ty tz] slots
           dx [(- max-half-ext) max-half-ext]
           dz [(- max-half-ext) max-half-ext]
           y [ty tray-top]]
       [(+ tx dx) y (+ tz dz)]))))

(deftest camera-framing-ndc-test
  (let [viewports [[375 812] [390 844] [768 1024]
                   [1024 768] [1280 900] [1440 900] [1920 1080]]
        max-half-ext (* 1.53 (:piece/tray-scale geom/default-config))
        pts (framing-bounds-points max-half-ext)]
    (doseq [preset [:angled :top]
            [vw vh] viewports]
      (let [aspect (/ (double vw) (double vh))
            cam (geom/camera-params preset aspect)
            projs (map #(project-ndc cam aspect %) pts)]
        (is (every? :in-frustum? projs)
            (str "Clipped in " preset " @ " vw "x" vh))))))

(deftest piece-world-transform-states-test
  (let [mp {:piece/id :p-0-0 :piece/centroid [200.0 200.0]}
        st-tray {:piece/status :tray :piece/tray-index 3 :piece/rotation 1}
        st-drag {:piece/status :dragging :piece/pos [1024.0 1024.0]
                 :piece/rotation 2}
        st-done {:piece/status :placed :piece/rotation 3}
        xf-tray (geom/piece-world-transform sample-board mp st-tray
                                            {:puzzle/selected-id :p-0-0})
        xf-hint (geom/piece-world-transform sample-board mp st-tray
                                            {:puzzle/hint-piece-id :p-0-0})
        xf-drag (geom/piece-world-transform sample-board mp st-drag {})
        xf-done (geom/piece-world-transform sample-board mp st-done {})]
    (is (approx= 0.180 (geom/piece-height) 1e-9))
    (is (true? (:highlighted? xf-tray)))
    (is (true? (:highlighted? xf-hint)))
    (is (= (:elevation/selected geom/default-config)
           (second (:position xf-tray))))
    (is (= (:elevation/dragging geom/default-config)
           (second (:position xf-drag))))
    (is (= 1.0 (:scale xf-drag)))
    (is (= 0.0 (:rotation-y xf-done)))
    (is (false? (:highlighted? xf-done)))))

(defspec camera-gimbal-lock-free-spec 80
  (prop/for-all [aspect (gen/double* {:min 0.25 :max 3.0 :NaN? false
                                      :infinite? false})
                 preset (gen/elements [:top :angled])]
    (let [{:keys [position target up near far]}
          (geom/camera-params preset aspect)
          dir (mapv - target position)
          u-dir (norm-3 dir)
          sin-a (vec-norm (cross-3 u-dir up))]
      (and (pos? (second position))
           (< (double near) (double far))
           (>= (double far) 150.0)
           (every? #(not (#?(:clj Double/isNaN :cljs js/isNaN) %)) position)
           (if (= preset :top)
             (> sin-a 0.99)
             (> sin-a 0.5))))))

(defspec ribbon-geometry-invariants-spec 60
  (prop/for-all [n (gen/choose 2 18)
                 hw (gen/double* {:min 0.01 :max 0.2 :NaN? false
                                  :infinite? false})]
    (let [pts (mapv (fn [i] [(* (double i) 0.4) 0.22 (* 0.2 (mod i 3))])
                    (range n))
          verts (geom/polyline->ribbon-positions pts hw)
          [a b] (take 2 verts)
          w (vec-norm (mapv - b a))]
      (and (= (* 6 (dec n)) (count verts))
           (approx= w (* 2.0 hw) 1e-6)
           (every? #(approx= 0.22 (second %) 1e-9) verts)))))

(deftest defensive-edge-cases-test
  (testing "strip-closing-point handles mixed numeric types & double-closed"
    (let [mixed (geom/ensure-ccw-2d [[0 0] [1 0] [0 1] [0.0 0.0]])
          dbl (geom/ensure-ccw-2d [[0.0 0.0] [1.0 0.0] [0.0 1.0]
                                   [0.0 0.0] [0.0 0.0]])
          eps-pt (geom/ensure-ccw-2d [[0.0 0.0] [1.0 0.0] [0.0 1.0]
                                      [1e-13 -1e-13]])]
      (is (= 3 (count mixed) (count dbl) (count eps-pt)))
      (is (pos? (geom/signed-area-2d mixed)))
      (is (pos? (geom/signed-area-2d dbl)))))
  (testing "nearest-slot-id handles nil board-pt and negative max-dist-px"
    (let [m {:puzzle/pieces [{:piece/id :p-0-0 :piece/centroid [200.0 200.0]}]}]
      (is (nil? (geom/nearest-slot-id m nil 320.0)))
      (is (nil? (geom/nearest-slot-id m [200.0 200.0] -10.0)))
      (is (= :p-0-0 (geom/nearest-slot-id m [200.0 200.0] 0.0)))
      (is (nil? (geom/nearest-slot-id m [201.0 200.0] 0.0)))))
  (testing "non-positive board dims safely fall back to 2048.0 without div0"
    (let [bad {:board/width 0 :board/height -10}]
      (is (approx= (/ 10.0 2048.0) (geom/board-scale bad) 1e-12))
      (is (= [0.5 0.5] (geom/board-px->uv bad [1024 1024])))
      (is (= [0.0 0.0 0.0] (geom/board-px->world bad [1024 1024] 0.0))))))

#?(:clj
   (deftest real-manifest-pieces-and-split-tree-test
     (let [manifest (load-real-manifest)
           board (:puzzle/board manifest)
           pieces (:puzzle/pieces manifest)
           vw (first (filter #(= :p-4-1 (:piece/id %)) pieces))
           tree (:puzzle/split-tree manifest)
           lines (geom/split-tree->world-lines board tree)
           ribbons (geom/split-tree->ribbons board tree)
           grouped (geom/ribbons-by-depth ribbons)]
       (is (= 25 (count pieces)))
       (is (= [:V :W] (:piece/letters vw)))
       (doseq [p pieces]
         (let [pts (geom/piece-shape-points board p)]
           (is (>= (count pts) 10))
           (is (pos? (geom/signed-area-2d pts)))))
       (is (= 24 (count lines)))
       (is (= #{0 1 2 3 4 5} (set (map :depth lines))))
       (is (= 6 (count grouped)))
       (is (= :p-0-0 (geom/nearest-slot-id manifest
                                           (:piece/centroid (first pieces)))))
       (is (= :p-4-1 (geom/nearest-slot-id manifest (:piece/centroid vw)))))))

#?(:clj
   (deftest real-manifest-tray-and-camera-test
     (let [manifest (load-real-manifest)
           board (:puzzle/board manifest)
           max-raw (apply max
                          (for [p (:puzzle/pieces manifest)
                                [sx sy] (geom/piece-shape-points board p)]
                            (max (abs-val sx) (abs-val sy))))
           max-tray (* max-raw (:piece/tray-scale geom/default-config))
           slots (mapv geom/tray-slot-world-pos (range 25))]
       (doseq [{:keys [gap]} (slot-pair-metrics slots max-tray)]
         (is (pos? gap)))
       (doseq [[wx _ _] slots]
         (is (pos? (- (abs-val wx) 5.18 max-tray))))
       (doseq [preset [:angled :top]
               [vw vh] [[375 812] [390 844] [1024 768] [1920 1080]]]
         (let [a (/ (double vw) (double vh))
               cam (geom/camera-params preset a)]
           (is (every? :in-frustum?
                       (map #(project-ndc cam a %)
                            (framing-bounds-points max-tray)))))))))

(deftest nearest-tray-piece-id-test
  (let [gs {:puzzle/pieces
            {:p-0-0 {:piece/id :p-0-0 :piece/status :tray :piece/tray-index 0}
             :p-0-1 {:piece/id :p-0-1 :piece/status :placed :piece/tray-index 1}
             :p-0-2 {:piece/id :p-0-2 :piece/status :tray :piece/tray-index 13}}}
        [x0 _ z0] (geom/tray-slot-world-pos 0)
        [x1 _ z1] (geom/tray-slot-world-pos 1)
        [x13 _ z13] (geom/tray-slot-world-pos 13)]
    (is (= :p-0-0 (geom/nearest-tray-piece-id gs [(+ x0 0.4) (- z0 0.3)])))
    (is (nil? (geom/nearest-tray-piece-id gs [x1 z1])))
    (is (= :p-0-2 (geom/nearest-tray-piece-id gs [x13 z13])))
    (is (nil? (geom/nearest-tray-piece-id gs [0.0 0.0])))
    (is (nil? (geom/nearest-tray-piece-id gs nil)))))

(defspec clamp-drag-offset-bounds-spec 60
  (prop/for-all [ox (gen/double* {:min -2000.0 :max 2000.0 :NaN? false
                                  :infinite? false})
                 oy (gen/double* {:min -2000.0 :max 2000.0 :NaN? false
                                  :infinite? false})
                 lim (gen/double* {:min 0.0 :max 500.0 :NaN? false
                                   :infinite? false})]
    (let [[cx cy] (geom/clamp-drag-offset [ox oy] lim)]
      (and (<= (- lim) cx lim)
           (<= (- lim) cy lim)))))
