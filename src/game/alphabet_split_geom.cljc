(ns game.alphabet-split-geom
  "Pure .cljc 2D polygon and puzzle-tab geometry utilities."
  (:require [clojure.math :as math]))

(def eps 1e-6)

(def ^:private tab-profile
  [[0.0 0.0] [0.35 0.0] [0.40 0.4] [0.45 1.0]
   [0.55 1.0] [0.60 0.4] [0.65 0.0] [1.0 0.0]])

(defn pt-close?
  "Returns true when 2D points are within tol on both axes."
  [[x1 y1] [x2 y2] tol]
  (and (<= (abs (- (double x1) (double x2))) tol)
       (<= (abs (- (double y1) (double y2))) tol)))

(defn round2
  "Rounds a number to 2 decimal places."
  [x]
  (/ (double (math/round (* 100.0 (double x)))) 100.0))

(defn finite-number?
  "Returns true when x is a finite number on both JVM and CLJS."
  [x]
  (and (number? x)
       #?(:clj (and (not (Double/isNaN (double x)))
                    (not (Double/isInfinite (double x))))
          :cljs (js/Number.isFinite x))))

(defn positive-finite?
  "Returns true when x is a strictly positive finite number."
  [x]
  (and (finite-number? x) (pos? x)))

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
  (if (< (count pts) 2)
    (if (= orientation :horizontal) :down :left)
    (let [[[x0 y0] [x1 y1]] [(first pts) (peek (vec pts))]
          dx (- (double x1) (double x0)) dy (- (double y1) (double y0))
          score (fn [[x y]] (+ (* (- (double x) (double x0)) (- dy))
                               (* (- (double y) (double y0)) dx)))
          best (reduce (fn [cur s] (if (> (abs s) (abs cur)) s cur))
                       0.0 (map score pts))]
      (if (= orientation :horizontal)
        (if (>= best 0.0) :down :up)
        (if (>= best 0.0) :left :right)))))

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
