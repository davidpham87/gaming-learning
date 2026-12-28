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

(defn- vec-norm [[x y z]]
  (#?(:clj Math/sqrt :cljs js/Math.sqrt)
   (+ (* x x) (* y y) (* z z))))

(defn- cross-3 [[ax ay az] [bx by bz]]
  [(- (* ay bz) (* az by))
   (- (* az bx) (* ax bz))
   (- (* ax by) (* ay bx))])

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

(deftest tray-slots-non-overlapping-test
  (let [slots (mapv geom/tray-slot-world-pos (range 25))
        max-half-ext (* 0.5 2.98 (:piece/tray-scale geom/default-config))]
    (is (= 25 (count slots)))
    (doseq [i (range 25) j (range (inc i) 25)]
      (let [[x0 _ z0] (nth slots i)
            [x1 _ z1] (nth slots j)
            d (#?(:clj Math/sqrt :cljs js/Math.sqrt)
               (+ (* (- x1 x0) (- x1 x0)) (* (- z1 z0) (- z1 z0))))]
        (is (>= d 1.9) (str "Slots " i " and " j " too close: " d))))
    (doseq [[wx _ wz] slots]
      (let [clear-x (- (abs-val wx) 5.0 max-half-ext)
            clear-z (- wz 5.0 max-half-ext)]
        (is (>= (max clear-x clear-z) 0.5))))))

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
  (prop/for-all [aspect (gen/double* {:min 0.5 :max 3.0 :NaN? false
                                      :infinite? false})
                 preset (gen/elements [:top :angled])]
    (let [{:keys [position target up]} (geom/camera-params preset aspect)
          dir (mapv - target position)
          d-norm (vec-norm dir)
          u-dir (mapv #(/ % d-norm) dir)
          sin-a (vec-norm (cross-3 u-dir up))]
      (and (pos? (second position))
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
