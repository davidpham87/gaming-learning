(ns game.jigsaw-reuse-test
  "Unit & property-based tests for free-board piece sorting and non-alphabet
  jigsaw puzzle reusability across game.jigsaw, SVG, and WebGL pipelines."
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [game.alphabet-schema :as schema]
            [game.alphabet-split :as split]
            [game.alphabet-svg :as svg]
            [game.alphabet-webgl-geom :as geom]
            [game.jigsaw :as jigsaw]))

(def ^:private animal-board
  {:board/width 1600 :board/height 1200
   :board/image-url "./assets/puzzles/animals.webp"
   :board/source-crop [0 0 1600 1200]
   :board/paper-hex "#f5efe6" :board/cardboard-hex "#8d7b60"
   :board/table-hex "#9e6f41" :board/print-hex "#225786"})

(defn- build-animal-manifest
  "Construct a 3x4 12-piece non-alphabet jigsaw manifest via D&C split."
  []
  (let [res (split/divide-and-conquer-split
             {:grid/rows 3 :grid/cols 4 :grid/width 1600 :grid/height 1200
              :grid/seed 77 :grid/tab-amplitude 0.12})
        label-fn #(-> (dissoc % :piece/letters)
                      (assoc :piece/label (str "Animal " (inc (:piece/row %))
                                               "-" (inc (:piece/col %)))))]
    {:puzzle/version 1 :puzzle/id :forest-animals-3x4
     :puzzle/title "Puzzle Animaux" :puzzle/rows 3 :puzzle/cols 4
     :puzzle/board animal-board :puzzle/split-tree (:split/tree res)
     :puzzle/edges (:split/edges res)
     :puzzle/pieces (mapv label-fn (:split/pieces res))}))

(defn- drop-at [state pid pt]
  (-> state (jigsaw/pick-piece pid pt) (jigsaw/move-piece pt) jigsaw/drop-piece))

(deftest free-board-sorting-redrag-cancel-and-tray-return
  (let [m (build-animal-manifest)
        g0 (jigsaw/init-game m {:mode :discovery :seed 11})
        d1 (drop-at g0 :p-0-0 [1200.0 900.0])
        s1 (:state d1)
        d2 (drop-at s1 :p-0-1 [1210.0 910.0])
        s2 (:state d2)
        drag-p0 (jigsaw/move-piece (jigsaw/pick-piece s2 :p-0-0 [1200.0 900.0])
                                   [600.0 500.0])
        cancelled (jigsaw/cancel-drag drag-p0)
        to-tray (drop-at s2 :p-0-0 [-400.0 600.0])
        target (get-in s2 [:puzzle/pieces :p-0-1 :piece/target-pos])
        snapped (drop-at (:state to-tray) :p-0-1 target)]
    (is (= :free (:event d1)))
    (is (= :free (get-in s1 [:puzzle/pieces :p-0-0 :piece/status])))
    (is (= [1200.0 900.0] (get-in s1 [:puzzle/pieces :p-0-0 :piece/pos])))
    (is (> (get-in s2 [:puzzle/pieces :p-0-1 :piece/z-order])
           (get-in s2 [:puzzle/pieces :p-0-0 :piece/z-order])))
    (is (= :free (get-in cancelled [:puzzle/pieces :p-0-0 :piece/status])))
    (is (= [1200.0 900.0]
           (get-in cancelled [:puzzle/pieces :p-0-0 :piece/pos])))
    (is (= :returned (:event to-tray)))
    (is (= :tray (get-in (:state to-tray) [:puzzle/pieces :p-0-0 :piece/status])))
    (is (= :placed (:event snapped)))
    (is (= :placed (get-in (:state snapped) [:puzzle/pieces :p-0-1 :piece/status])))))

(deftest free-pieces-render-properly-in-svg-and-webgl
  (let [m (build-animal-manifest)
        g0 (jigsaw/init-game m {:mode :discovery :seed 5})
        s1 (:state (drop-at g0 :p-0-0 [1100.0 800.0]))
        s2 (:state (drop-at s1 :p-0-1 [1120.0 810.0]))
        svg-tree (svg/render-board-svg m s2)
        mp0 (first (filter #(= :p-0-0 (:piece/id %)) (:puzzle/pieces m)))
        mp1 (first (filter #(= :p-0-1 (:piece/id %)) (:puzzle/pieces m)))
        xf0 (geom/piece-world-transform (:puzzle/board m) mp0
                                        (get-in s2 [:puzzle/pieces :p-0-0]) s2)
        xf1 (geom/piece-world-transform (:puzzle/board m) mp1
                                        (get-in s2 [:puzzle/pieces :p-0-1]) s2)]
    (is (= "Puzzle Animaux" (:aria-label (second svg-tree))))
    (is (= :free (:status xf0) (:status xf1)))
    (is (= 1.0 (:scale xf0) (:scale xf1)))
    (is (> (second (:position xf1)) (second (:position xf0))
           (:elevation/placed geom/default-config)))))

(deftest non-alphabet-animal-puzzle-completes-end-to-end
  (let [m (build-animal-manifest)
        g0 (jigsaw/init-game m {:mode :discovery :seed 3})
        final (reduce (fn [s p]
                        (:state (jigsaw/place-selected-at-slot
                                 s (:piece/id p) (:piece/id p))))
                      g0
                      (:puzzle/pieces m))
        prog (jigsaw/progress-summary final)]
    (is (schema/valid-manifest? m))
    (is (nil? (:puzzle/letters m)))
    (is (schema/valid-game-state? g0))
    (is (schema/valid-game-state? final))
    (is (= {:placed-pieces 12 :total-pieces 12
            :placed-letters 0 :total-letters 0 :won? true}
           prog))))

(defspec prop-drop-classifies-placed-free-or-returned 60
  (prop/for-all [x (gen/choose -800 2600)
                 y (gen/choose -400 1800)]
    (let [m (build-animal-manifest)
          g0 (jigsaw/init-game m {:mode :discovery :seed 9})
          pid :p-1-1
          target (get-in g0 [:puzzle/pieces pid :piece/target-pos])
          r (jigsaw/snap-radius :discovery [1600 1200])
          res (drop-at g0 pid [(double x) (double y)])
          [px py] (get-in (:state res) [:puzzle/pieces pid :piece/pos])
          dx (- (double x) (first target))
          dy (- (double y) (second target))
          near? (<= (+ (* dx dx) (* dy dy)) (* r r))
          on-b? (jigsaw/on-board? [x y] [1600 1200])]
      (and (schema/valid-game-state? (:state res))
           (cond
             near? (= :placed (:event res))
             on-b? (and (= :free (:event res))
                        (<= 0.0 px 1600.0)
                        (<= 0.0 py 1200.0))
             :else (= :returned (:event res)))))))
