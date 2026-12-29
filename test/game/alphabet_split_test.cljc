(ns game.alphabet-split-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [game.alphabet-schema :as schema]
            [game.alphabet-split :as split]
            [malli.core :as m]
            [malli.generator :as mg]))

(defn- read-edn-file [path]
  #?(:clj (edn/read-string (slurp path))
     :cljs (edn/read-string
            (.readFileSync (js/require "fs") path "utf8"))))

(def ^:private real-manifest-path "docs/assets/puzzles/alphabet-puzzle.edn")

(defn- open-ccw-piece? [p]
  (let [c (:piece/contour p)]
    (and (>= (count c) 3)
         (not= (first c) (peek c))
         (pos? (split/signed-area c)))))

(defspec dc-split-partition-invariants 30
  (prop/for-all [rows (gen/choose 1 6)
                 cols (gen/choose 1 6)
                 w (gen/choose 200 2048)
                 h (gen/choose 200 2048)
                 seed (gen/choose 1 10000)
                 amp (gen/elements [0.0 0.08 0.14])]
    (let [res (split/divide-and-conquer-split
               {:grid/rows rows :grid/cols cols :grid/width w
                :grid/height h :grid/seed seed :grid/tab-amplitude amp})
          v (split/validate-partition res)
          exp-edges (+ (* (dec rows) cols) (* rows (dec cols)))
          cuts (split/split-tree->cut-lines (:split/tree res))]
      (and (:valid? v)
           (< (:area-error v) 1e-6)
           (zero? (:shared-edge-mismatches v))
           (= (* rows cols) (:piece-count v))
           (= exp-edges (count (:split/edges res)))
           (= (dec (* rows cols)) (count cuts))
           (schema/valid-split-tree? (:split/tree res))
           (every? open-ccw-piece? (:split/pieces res))))))

(defn- make-test-rect [x y w h rev? close? dup?]
  (let [base [[x y] [(+ x w) y] [(+ x w) (+ y h)] [x (+ y h)]]
        pts (if rev? (vec (rseq base)) base)
        pts (if dup? (into [(first pts)] pts) pts)]
    (if close? (conj pts (first pts)) pts)))

(defspec ensure-ccw-idempotent-and-area-preserving 50
  (prop/for-all [x (gen/choose -500 500)
                 y (gen/choose -500 500)
                 w (gen/choose 1 400)
                 h (gen/choose 1 400)
                 rev? gen/boolean
                 close? gen/boolean
                 dup? gen/boolean]
    (let [pts (make-test-rect x y w h rev? close? dup?)
          ccw (split/ensure-ccw pts)
          ccw-rev (split/ensure-ccw (vec (reverse pts)))
          area (double (* w h))]
      (and (pos? (split/signed-area ccw))
           (= ccw (split/ensure-ccw ccw))
           (< (abs (- (split/polygon-area pts) area)) 1e-6)
           (< (abs (- (split/polygon-area ccw) area)) 1e-6)
           (pos? (split/signed-area ccw-rev))
           (< (abs (- (split/polygon-area ccw-rev) area)) 1e-6)))))

(defspec malli-generated-schemas-and-open-maps-conform 25
  (prop/for-all [tree (mg/generator schema/split-tree-schema
                                    {:malli.generator/recursion-limit 3})
                 manifest (mg/generator schema/manifest-schema
                                        {:malli.generator/recursion-limit 2})]
    (and (schema/valid-split-tree? tree)
         (vector? (split/split-tree->cut-lines tree))
         (schema/valid-manifest? manifest)
         (schema/valid-manifest? (assoc manifest :custom/open-ext true)))))

(deftest real-manifest-validates-cleanly
  (let [m (read-edn-file real-manifest-path)
        v (split/validate-partition m)
        cuts (split/split-tree->cut-lines (:puzzle/split-tree m))]
    (is (schema/valid-manifest? m))
    (is (nil? (schema/explain-manifest m)))
    (is (schema/valid-manifest? (assoc m :extra/tag :ok)))
    (is (true? (:valid? v)))
    (is (= 25 (:piece-count v)))
    (is (= 26 (:letter-count v)))
    (is (< (:area-error v) 1e-3))
    (is (zero? (:shared-edge-mismatches v)))
    (is (empty? (:errors v)))
    (is (= 24 (count cuts)))
    (is (every? #(pos? (split/signed-area (:piece/contour %)))
                (:puzzle/pieces m)))
    (is (every? #(= (:piece/contour %) (split/ensure-ccw (:piece/contour %)))
                (:puzzle/pieces m)))))

(deftest real-manifest-round-trip-through-dc-split
  (let [m (read-edn-file real-manifest-path)
        res (split/divide-and-conquer-split m)
        v (split/validate-partition res)
        orig-areas (mapv :piece/area (:puzzle/pieces m))
        new-areas (mapv :piece/area (:split/pieces res))]
    (is (true? (:valid? v)))
    (is (= 25 (:piece-count v)))
    (is (= 26 (:letter-count v)))
    (is (< (:area-error v) 1e-6))
    (is (zero? (:shared-edge-mismatches v)))
    (is (schema/valid-split-tree? (:split/tree res)))
    (is (every? #(m/validate schema/manifest-piece-schema %)
                (:split/pieces res)))
    (is (every? #(m/validate schema/edge-schema %) (:split/edges res)))
    (is (every? (fn [[a b]] (< (abs (- (double a) (double b))) 1e-3))
                (map vector orig-areas new-areas)))))

(deftest vw-logical-sub-split-and-unqualified-keys-test
  (let [res (split/divide-and-conquer-split
             {:rows 5 :cols 5 :width 2048 :height 2048 :seed 99
              :piece-letters {[4 1] [:V :W]}
              :sub-splits {[4 1] {:ratio 0.491}}})
        v (split/validate-partition res)
        vw (first (filter #(= :p-4-1 (:piece/id %)) (:split/pieces res)))
        subs (:piece/sub-splits vw)]
    (is (true? (:valid? v)))
    (is (= 25 (:piece-count v)))
    (is (= 26 (:letter-count v)))
    (is (= [:V :W] (:piece/letters vw)))
    (is (= "V / W" (:piece/label vw)))
    (is (= 2 (count subs)))
    (is (= [:V :W] (mapv :sub/letter subs)))
    (is (= (:sub/split-y (first subs)) (:sub/split-y (second subs))))
    (is (m/validate schema/manifest-piece-schema vw))))

(deftest edge-case-1x1-and-skinny-grids
  (let [res (split/divide-and-conquer-split
             {:grid/rows 1 :grid/cols 1 :grid/width 400 :grid/height 300})
        v (split/validate-partition res)
        tall (split/divide-and-conquer-split
              {:rows 6 :cols 1 :width 246 :height 200 :seed 1
               :tab-amplitude 0.14})
        wide (split/divide-and-conquer-split
              {:rows 1 :cols 6 :width 200 :height 246 :seed 1
               :tab-amplitude 0.14})]
    (is (true? (:valid? v)))
    (is (= 1 (:piece-count v)))
    (is (= 0 (count (:split/edges res))))
    (is (= [] (split/split-tree->cut-lines (:split/tree res))))
    (is (= [] (split/split-tree->cut-lines nil)))
    (is (= :leaf (:node/axis (:split/tree res))))
    (is (true? (:valid? (split/validate-partition tall))))
    (is (true? (:valid? (split/validate-partition wide))))))

(deftest corrupted-partitions-are-rejected
  (let [base (split/divide-and-conquer-split
              {:rows 2 :cols 2 :width 400 :height 400 :seed 7})
        rev-p0 (update-in base [:split/pieces 0 :piece/contour]
                          #(vec (rseq %)))
        bad-e (update-in base [:split/pieces 0 :piece/contour 1 0] + 25.0)
        shrunk (assoc-in base [:split/pieces 0 :piece/contour]
                         [[0 0] [50 0] [50 50] [0 50]])
        bad-area (assoc-in base [:split/pieces 0 :piece/area] 1.0)]
    (is (false? (:valid? (split/validate-partition rev-p0))))
    (is (false? (:valid? (split/validate-partition bad-e))))
    (is (pos? (:shared-edge-mismatches (split/validate-partition bad-e))))
    (is (false? (:valid? (split/validate-partition shrunk))))
    (is (false? (:valid? (split/validate-partition bad-area))))))

(deftest corrupted-area-and-tree-leaf-defects
  (let [base (split/divide-and-conquer-split
              {:rows 2 :cols 2 :width 400 :height 400 :seed 1})
        leaf-path [:split/tree :node/children 0 :node/children 0]]
    (doseq [bad-a [##NaN ##Inf ##-Inf nil]]
      (is (false? (:valid? (split/validate-partition
                            (assoc-in base [:split/pieces 0 :piece/area]
                                      bad-a))))))
    (doseq [bad-b [nil [0 1]]]
      (let [v (split/validate-partition
               (assoc-in base (conj leaf-path :node/bounds) bad-b))]
        (is (false? (:valid? v)))
        (is (seq (:errors v)))))
    (let [v (split/validate-partition
             (assoc-in base (conj leaf-path :node/children) []))]
      (is (false? (:valid? v)))
      (is (seq (:errors v))))))

(deftest duplicate-edge-and-subpixel-tolerance-defects
  (let [base (split/divide-and-conquer-split
              {:rows 3 :cols 3 :width 600 :height 600 :seed 11})
        dup-e (assoc-in base [:split/edges 1] (first (:split/edges base)))
        sub-e (update-in base [:split/pieces 0 :piece/contour 1 0] + 0.5)
        sub-v (split/validate-partition sub-e)
        oob-c (update-in (get-in base [:split/pieces 0 :piece/contour])
                         [0 0] - 0.5)
        oob-p (-> base
                  (assoc-in [:split/pieces 0 :piece/contour] oob-c)
                  (assoc-in [:split/pieces 0 :piece/area]
                            (split/polygon-area oob-c)))]
    (is (false? (:valid? (split/validate-partition dup-e))))
    (is (false? (:valid? sub-v)))
    (is (pos? (:shared-edge-mismatches sub-v)))
    (is (false? (:valid? (split/validate-partition oob-p))))))

(deftest schema-negative-checks
  (let [m (read-edn-file real-manifest-path)
        bad-tree (assoc (:puzzle/split-tree m) :node/axis :diagonal)]
    (testing "invalid numbers, colors, and tree axes fail validation"
      (is (false? (schema/valid-manifest?
                   (assoc-in m [:puzzle/pieces 0 :piece/area] -5))))
      (is (false? (schema/valid-manifest?
                   (assoc-in m [:puzzle/pieces 0 :piece/area] ##NaN))))
      (is (false? (schema/valid-manifest?
                   (assoc-in m [:puzzle/board :board/paper-hex] "bad"))))
      (is (false? (schema/valid-manifest?
                   (assoc-in m [:puzzle/board :board/paper-hex] "#123456\n"))))
      (is (false? (schema/valid-manifest?
                   (assoc-in m [:puzzle/board :board/paper-hex] "\n#123456"))))
      (is (nil? (schema/explain-split-tree (:puzzle/split-tree m))))
      (is (false? (schema/valid-split-tree? bad-tree)))
      (is (some? (schema/explain-split-tree bad-tree)))
      (is (some? (schema/explain-manifest
                  (dissoc m :puzzle/pieces)))))))

(deftest geometry-utility-edge-cases
  (is (= 0.0 (split/signed-area [])))
  (is (= 0.0 (split/signed-area [[0 0] [10 0]])))
  (is (= 0.0 (split/signed-area [[0 0] [5 0] [10 0]])))
  (is (= [0.0 0.0 0.0 0.0] (split/bbox [])))
  (is (= [0.0 0.0] (split/centroid [])))
  (is (= [5.0 0.0] (split/centroid [[0 0] [10 0]])))
  (is (= [5.0 0.0] (split/centroid [[0 0] [5 0] [10 0]])))
  (let [tri [[0 0] [6 0] [0 6] [0 0]]]
    (is (= 18.0 (split/signed-area tri)))
    (is (= 18.0 (split/polygon-area tri)))
    (is (= [0 0 6 6] (split/bbox tri)))
    (is (= [2.0 2.0] (split/centroid tri)))
    (is (= [[0 0] [6 0] [0 6]] (split/normalize-ring tri)))))

(defn- throws-ex-info? [f]
  (try
    (f)
    false
    (catch #?(:clj clojure.lang.ExceptionInfo :cljs ExceptionInfo) _
      true)))

(deftest test-degenerate-grid-and-malformed-partition-guards
  (doseq [bad [{:grid/rows 0 :grid/cols 5}
               {:grid/rows 5 :grid/cols 0}
               {:grid/rows -1 :grid/cols 2}
               {:grid/rows 2 :grid/cols -3}
               {:grid/rows 2.5 :grid/cols 2}]]
    (is (throws-ex-info? #(split/divide-and-conquer-split bad))))
  (is (= :down (split/infer-tab-dir [] :horizontal)))
  (is (= :left (split/infer-tab-dir [] :vertical)))
  (is (true? (:valid? (split/validate-partition
                       (split/divide-and-conquer-split nil)))))
  (is (true? (:valid? (split/validate-partition
                       (split/divide-and-conquer-split
                        {:grid/rows 2 :grid/cols 2
                         :grid/edges {"h-0-0" []}})))))
  (doseq [mal [nil {} {:split/pieces []} {:puzzle/rows 0 :puzzle/cols 5}]]
    (let [v (split/validate-partition mal)]
      (is (false? (:valid? v)))
      (is (= ["invalid or missing grid dimensions"] (:errors v))))))

(deftest test-degenerate-board-dims-and-tab-amplitude-guards
  (doseq [bad [0 -200 ##NaN ##Inf "bad"]]
    (is (throws-ex-info?
         #(split/divide-and-conquer-split
           {:rows 2 :cols 2 :grid/width bad :grid/height 2048})))
    (is (throws-ex-info?
         #(split/divide-and-conquer-split
           {:rows 2 :cols 2 :grid/width 2048 :grid/height bad}))))
  (doseq [bad [-0.1 ##NaN ##Inf "bad"]]
    (is (throws-ex-info?
         #(split/divide-and-conquer-split
           {:rows 2 :cols 2 :tab-amplitude bad})))
    (is (throws-ex-info?
         #(split/divide-and-conquer-split
           {:rows 2 :cols 2 :grid/tab-amplitude bad}))))
  (doseq [spec [{:rows 2 :cols 2 :tab-amplitude 0.0}
                {:rows 2 :cols 2 :grid/tab-amplitude nil}]]
    (is (true? (:valid? (split/validate-partition
                         (split/divide-and-conquer-split spec)))))))

