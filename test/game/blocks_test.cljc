(ns game.blocks-test
  (:require [clojure.test :refer [deftest is]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [game.blocks :as blocks]))

(def cmd-gen
  (gen/elements [:left :right :rotate :soft-drop :hard-drop :tick]))

(defspec seeded-games-are-deterministic 50
  (prop/for-all [seed (gen/choose 1 100000)
                 cmds (gen/vector cmd-gen 1 30)]
    (let [g1 (reduce blocks/step (blocks/new-game {:seed seed}) cmds)
          g2 (reduce blocks/step (blocks/new-game {:seed seed}) cmds)]
      (and (= (:board g1) (:board g2))
           (= (:score g1) (:score g2))
           (= (:lines g1) (:lines g2))
           (= (:current g1) (:current g2))))))

(defspec board-cells-always-stay-in-bounds 50
  (prop/for-all [seed (gen/choose 1 100000)
                 cmds (gen/vector cmd-gen 1 40)]
    (let [g (reduce blocks/step (blocks/new-game {:seed seed}) cmds)]
      (every? (fn [[x y]]
                (and (<= 0 x (dec blocks/board-width))
                     (<= 0 y (dec blocks/board-height))))
              (keys (:board g))))))

(deftest hard-drop-lands-at-ghost-row
  (let [g0 (blocks/new-game {:seed 7})
        ghost (blocks/ghost-piece (:board g0) (:current g0))
        g1 (blocks/step g0 :hard-drop)
        locked-ys (set (map second (keys (:board g1))))]
    (is (every? #(contains? locked-ys (second %))
                (blocks/piece-cells ghost)))
    (is (pos? (:score g1)))))

(deftest full-row-clears-and-awards-points
  (let [bottom-row (into {}
                         (for [x (range blocks/board-width)
                               :when (not= x 4)]
                           [[x 19] :J]))
        piece {:kind :O :x 4 :y 18 :cells [[0 0] [0 1]]}
        {:keys [board cleared cleared-rows]}
        (blocks/lock-and-clear bottom-row piece)]
    (is (= 1 cleared))
    (is (= [19] cleared-rows))
    (is (= 1 (count board)))
    (is (contains? board [4 19]))))

(deftest discovery-drop-interval-is-gentler-than-challenge
  (is (> (blocks/drop-interval-ms 1 :discovery)
         (blocks/drop-interval-ms 1 :challenge)))
  (is (>= (blocks/drop-interval-ms 20 :challenge) 120))
  (is (>= (blocks/drop-interval-ms 20 :discovery) 260)))

(deftest pause-blocks-movement-until-resumed
  (let [g0 (blocks/new-game {:seed 11})
        paused (blocks/step g0 :toggle-pause)
        still (blocks/step paused :left)
        resumed (blocks/step paused :toggle-pause)]
    (is (= :paused (:status paused)))
    (is (= paused still))
    (is (= :playing (:status resumed)))))
