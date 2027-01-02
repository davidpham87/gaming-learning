(ns game.alphabet-puzzle-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [game.alphabet-puzzle :as puzzle]
            [game.alphabet-schema :as schema]
            [malli.generator :as mg]))

(defn- read-edn-file [path]
  #?(:clj (edn/read-string (slurp path))
     :cljs (edn/read-string
            (.readFileSync (js/require "fs") path "utf8"))))

(def ^:private real-manifest-path "docs/assets/puzzles/alphabet-puzzle.edn")

(def ^:private alphabet-grid-letters
  [[:A] [:B] [:C] [:D] [:E] [:F] [:G] [:H] [:I] [:J]
   [:K] [:L] [:M] [:N] [:O] [:P] [:Q] [:R] [:S] [:T]
   [:U] [:V :W] [:X] [:Y] [:Z]])

(defn- make-synthetic-manifest
  ([] (make-synthetic-manifest 2048 2048))
  ([bw bh]
   {:puzzle/board {:board/width bw :board/height bh}
    :puzzle/pieces
    (vec (for [r (range 5) c (range 5)]
           (let [idx (+ (* r 5) c)
                 cx (* (+ c 0.5) (/ (double bw) 5.0))
                 cy (* (+ r 0.5) (/ (double bh) 5.0))]
             {:piece/id (keyword (str "p-" r "-" c))
              :piece/row r :piece/col c
              :piece/centroid [cx cy]
              :piece/letters (nth alphabet-grid-letters idx)})))}))

(def ^:private synth-manifest (make-synthetic-manifest))
(def ^:private all-pids (mapv :piece/id (:puzzle/pieces synth-manifest)))

(defn- dragging-consistent? [state]
  (let [d (:puzzle/dragging state)
        ds (filter #(= :dragging (:piece/status %))
                   (vals (:puzzle/pieces state)))]
    (if (nil? d)
      (empty? ds)
      (and (= 1 (count ds)) (= (:piece/id d) (:piece/id (first ds)))))))

(defn- state-invariants? [state]
  (let [pcs (vals (:puzzle/pieces state))
        placed (filter #(= :placed (:piece/status %)) pcs)
        prog (puzzle/progress-summary state)]
    (and (schema/valid-game-state? state)
         (dragging-consistent? state)
         (every? #(and (= (:piece/pos %) (:piece/target-pos %))
                       (zero? (:piece/rotation %)))
                 placed)
         (or (= :challenge (:puzzle/mode state))
             (every? #(zero? (:piece/rotation %)) pcs))
         (= (set (map :piece/tray-index pcs)) (set (range (count pcs))))
         (<= 0 (:placed-pieces prog) (:total-pieces prog))
         (<= 0 (:placed-letters prog) (:total-letters prog))
         (= (:won? prog) (and (pos? (:total-pieces prog))
                              (= (:placed-pieces prog) (:total-pieces prog))
                              (= (:placed-letters prog)
                                 (:total-letters prog)))))))

(def ^:private pid-gen (gen/elements (conj all-pids :p-9-9 nil)))
(def ^:private pt-gen (gen/tuple (gen/choose -600 4500) (gen/choose -600 3000)))
(def ^:private mode-gen
  (mg/generator [:enum :discovery :intermediate :challenge]))
(def ^:private ren-gen (mg/generator [:enum :webgl :svg :split]))

(def ^:private cmd-gen
  (gen/one-of
   [(gen/tuple (gen/return :pick) pid-gen pt-gen)
    (gen/tuple (gen/return :move) pt-gen)
    (gen/return [:drop])
    (gen/tuple (gen/return :place) pid-gen pid-gen)
    (gen/tuple (gen/return :select) pid-gen)
    (gen/tuple (gen/return :rotate) pid-gen)
    (gen/tuple (gen/return :mode) (gen/elements [:discovery :intermediate
                                                 :challenge :bad]))
    (gen/tuple (gen/return :renderer) (gen/elements [:webgl :svg :split :bad]))
    (gen/return [:toggle-hints])
    (gen/return [:toggle-split])
    (gen/return [:toggle-cam])
    (gen/return [:hint])
    (gen/return [:cancel-drag])
    (gen/tuple (gen/return :reset) (gen/choose 1 1000))]))

(defn- apply-cmd [state [op a b]]
  (case op
    :pick (puzzle/pick-piece state a b)
    :move (puzzle/move-piece state a)
    :drop (:state (puzzle/drop-piece state))
    :place (:state (puzzle/place-selected-at-slot state a b))
    :select (puzzle/select-piece state a)
    :rotate (puzzle/rotate-piece state a)
    :mode (puzzle/set-mode state a)
    :renderer (puzzle/set-renderer state a)
    :toggle-hints (puzzle/toggle-hints state)
    :toggle-split (puzzle/toggle-split-tree state)
    :toggle-cam (puzzle/toggle-camera-preset state)
    :hint (puzzle/apply-hint state)
    :cancel-drag (puzzle/cancel-drag state)
    :reset (puzzle/reset-game state {:seed a})))

(defspec prop-prng-determinism-and-safe-integer-bounds 60
  (prop/for-all [seed (gen/one-of [(gen/choose -1000000 2147483647)
                                   (gen/elements [0 1 2147483647 nil])])]
    (let [s0 (puzzle/init-rng seed)
          seq1 (take 25 (iterate #(first (puzzle/next-rand %)) s0))
          seq2 (take 25 (iterate #(first (puzzle/next-rand %))
                                 (puzzle/init-rng seed)))]
      (and (= seq1 seq2)
           (every? #(and (<= 1 % 2147483646)
                         (<= (* 48271 %) 9007199254740991))
                   seq1)))))

(defspec prop-init-game-determinism-and-mode-contracts 50
  (prop/for-all [mode mode-gen
                 ren ren-gen
                 seed (gen/choose -1000 100000)]
    (let [g1 (puzzle/init-game synth-manifest
                               {:mode mode :seed seed :renderer ren})
          g2 (puzzle/init-game synth-manifest
                               {:mode mode :seed seed :renderer ren})
          rots (map :piece/rotation (vals (:puzzle/pieces g1)))]
      (and (= g1 g2)
           (state-invariants? g1)
           (= (= mode :discovery) (:puzzle/show-hints? g1))
           (if (= mode :challenge)
             (some pos? rots)
             (every? zero? rots))))))

(defspec prop-random-command-sequences-preserve-all-invariants 50
  (prop/for-all [mode mode-gen
                 ren ren-gen
                 seed (gen/choose 1 10000)
                 cmds (gen/vector cmd-gen 1 40)]
    (let [g0 (puzzle/init-game synth-manifest
                               {:mode mode :seed seed :renderer ren})]
      (loop [s g0
             remaining cmds]
        (if (empty? remaining)
          (state-invariants? s)
          (let [s' (apply-cmd s (first remaining))]
            (if (state-invariants? s')
              (recur s' (rest remaining))
              false)))))))

(defspec prop-challenge-rotate-mod-4-and-alignment 50
  (prop/for-all [seed (gen/choose 1 10000)
                 pid (gen/elements all-pids)]
    (let [g0 (puzzle/init-game synth-manifest {:mode :challenge :seed seed})
          rot0 (get-in g0 [:puzzle/pieces pid :piece/rotation])
          g4 (nth (iterate #(puzzle/rotate-piece % pid) g0) 4)
          turns (mod (- 4 rot0) 4)
          g-aligned (nth (iterate #(puzzle/rotate-piece % pid) g0) turns)
          {:keys [state event]} (puzzle/place-selected-at-slot g-aligned
                                                               pid pid)]
      (and (= rot0 (get-in g4 [:puzzle/pieces pid :piece/rotation]))
           (zero? (get-in g-aligned [:puzzle/pieces pid :piece/rotation]))
           (= :placed event)
           (state-invariants? state)))))

(defspec prop-snap-radius-monotonic-and-boundary-behavior 40
  (prop/for-all [bw (gen/choose 256 4096)
                 bh (gen/choose 256 4096)
                 mode (gen/elements [:discovery :intermediate])]
    (let [m (make-synthetic-manifest bw bh)
          g0 (puzzle/init-game m {:mode mode :seed 42})
          pid :p-2-2
          [tx ty] (get-in g0 [:puzzle/pieces pid :piece/target-pos])
          r (puzzle/snap-radius mode [bw bh])
          near (-> g0 (puzzle/pick-piece pid [tx ty])
                   (puzzle/move-piece [(+ tx (* 0.9 r)) ty])
                   puzzle/drop-piece)
          far (-> g0 (puzzle/pick-piece pid [tx ty])
                  (puzzle/move-piece [(+ tx (* 1.1 r)) ty])
                  puzzle/drop-piece)
          off-board (-> g0 (puzzle/pick-piece pid [tx ty])
                        (puzzle/move-piece [(* -0.3 bw) ty])
                        puzzle/drop-piece)]
      (and (> (puzzle/snap-radius :discovery [bw bh])
              (puzzle/snap-radius :intermediate [bw bh])
              (puzzle/snap-radius :challenge [bw bh]) 0.0)
           (= :placed (:event near))
           (= :free (:event far))
           (= :free (get-in (:state far) [:puzzle/pieces pid :piece/status]))
           (= :returned (:event off-board))
           (= :tray (get-in (:state off-board)
                            [:puzzle/pieces pid :piece/status]))))))

(defspec prop-malli-generated-game-state-survives-ui-toggles 40
  (prop/for-all [st (mg/generator schema/game-state-schema)
                 ren ren-gen]
    (let [s1 (-> st puzzle/toggle-hints puzzle/toggle-hints
                 puzzle/toggle-split-tree puzzle/toggle-split-tree
                 puzzle/toggle-camera-preset puzzle/toggle-camera-preset
                 (puzzle/set-renderer ren))]
      (and (schema/valid-game-state? st)
           (schema/valid-game-state? s1)
           (= (:puzzle/show-hints? st) (:puzzle/show-hints? s1))
           (= (:puzzle/show-split-tree? st) (:puzzle/show-split-tree? s1))
           (= (:puzzle/camera-preset st) (:puzzle/camera-preset s1))
           (map? (puzzle/progress-summary s1))))))

(deftest test-three-difficulty-modes-defaults-and-snap
  (let [gd (puzzle/init-game synth-manifest {:mode :discovery :seed 42})
        gi (puzzle/init-game synth-manifest {:mode :intermediate :seed 42})
        gc (puzzle/init-game synth-manifest {:mode :challenge :seed 42})]
    (is (true? (:puzzle/show-hints? gd)))
    (is (false? (:puzzle/show-hints? gi)))
    (is (false? (:puzzle/show-hints? gc)))
    (is (= 180.0 (puzzle/snap-radius :discovery)))
    (is (= 125.0 (puzzle/snap-radius :intermediate)))
    (is (= 85.0 (puzzle/snap-radius :challenge)))
    (is (every? #(zero? (:piece/rotation %)) (vals (:puzzle/pieces gd))))
    (is (every? #(zero? (:piece/rotation %)) (vals (:puzzle/pieces gi))))
    (is (some #(pos? (:piece/rotation %)) (vals (:puzzle/pieces gc))))))

(defn- place-all-but [state skip-id]
  (reduce (fn [s pid]
            (if (= pid skip-id)
              s
              (:state (puzzle/place-selected-at-slot s pid pid))))
          state all-pids))

(deftest test-vw-shared-piece-and-24-piece-non-win-boundaries
  (let [g0 (puzzle/init-game synth-manifest {:mode :discovery :seed 42})
        vw-only (:state (puzzle/place-selected-at-slot g0 :p-4-1 :p-4-1))
        no-vw (place-all-but g0 :p-4-1)
        won1 (:state (puzzle/place-selected-at-slot no-vw :p-4-1 :p-4-1))
        no-z (place-all-but g0 :p-4-4)
        won2 (:state (puzzle/place-selected-at-slot no-z :p-4-4 :p-4-4))]
    (is (= {:placed-pieces 1 :total-pieces 25 :placed-letters 2
            :total-letters 26 :won? false} (puzzle/progress-summary vw-only)))
    (is (= {:placed-pieces 24 :total-pieces 25 :placed-letters 24
            :total-letters 26 :won? false} (puzzle/progress-summary no-vw)))
    (is (true? (:won? (puzzle/progress-summary won1))))
    (is (= {:placed-pieces 24 :total-pieces 25 :placed-letters 25
            :total-letters 26 :won? false} (puzzle/progress-summary no-z)))
    (is (true? (:won? (puzzle/progress-summary won2))))))

(deftest test-drag-pick-move-drop-edge-cases
  (let [g0 (puzzle/init-game synth-manifest {:mode :discovery :seed 42})
        [cx cy] (get-in g0 [:puzzle/pieces :p-0-0 :piece/pos])
        p1 (puzzle/pick-piece g0 :p-0-0 [(+ cx 10.0) (+ cy 5.0)])
        p2 (puzzle/pick-piece p1 :p-0-1 [100.0 100.0])
        tray-y (puzzle/move-piece p2 [1024.0 2800.0])
        left-x (puzzle/move-piece p2 [-1208.0 1024.0])
        oob (puzzle/move-piece p2 [-9999.0 9999.0])
        dropped (puzzle/drop-piece oob)]
    (is (= [-10.0 -5.0] (get-in p1 [:puzzle/dragging :offset])))
    (is (= :tray (get-in p2 [:puzzle/pieces :p-0-0 :piece/status])))
    (is (= [0.0 0.0] (get-in p2 [:puzzle/dragging :offset])))
    (is (= [1024.0 2800.0] (get-in tray-y [:puzzle/pieces :p-0-1 :piece/pos])))
    (is (= [-1208.0 1024.0] (get-in left-x [:puzzle/pieces :p-0-1 :piece/pos])))
    (is (= [-2560.0 3072.0] (get-in oob [:puzzle/pieces :p-0-1 :piece/pos])))
    (is (= :returned (:event dropped)))
    (is (= :none (:event (puzzle/drop-piece g0))))
    (is (= g0 (puzzle/pick-piece g0 :p-9-9 [0 0])))))

(deftest test-non-int-and-bigint-seed-conformance
  (let [bad-seed #?(:clj 100000000000000000000N :cljs 42.5)
        g0 (puzzle/init-game synth-manifest {:mode :challenge :seed bad-seed})
        g1 (puzzle/reset-game g0 {:seed bad-seed})]
    (is (int? (:puzzle/seed g0)))
    (is (schema/valid-game-state? g0))
    (is (int? (:puzzle/seed g1)))
    (is (schema/valid-game-state? g1))))

(deftest test-select-and-place-at-slot-edge-cases
  (let [g0 (puzzle/init-game synth-manifest {:mode :challenge :seed 42})
        s1 (puzzle/select-piece (puzzle/select-piece g0 :p-0-0) :p-0-0)
        pid (first (filter
                    #(pos? (get-in g0 [:puzzle/pieces % :piece/rotation]))
                    all-pids))
        bad-rot (puzzle/place-selected-at-slot g0 pid pid)
        rot (get-in g0 [:puzzle/pieces pid :piece/rotation])
        turns (mod (- 4 rot) 4)
        aligned (nth (iterate #(puzzle/rotate-piece % pid) g0) turns)
        ok (puzzle/place-selected-at-slot aligned pid pid)]
    (is (= :p-0-0 (:puzzle/selected-id s1)))
    (is (nil? (:puzzle/selected-id (puzzle/select-piece s1 nil))))
    (is (= :none (:event (puzzle/place-selected-at-slot g0 nil :p-0-0))))
    (is (= :wrong (:event (puzzle/place-selected-at-slot g0 :p-0-0 :p-0-1))))
    (is (= :wrong (:event bad-rot)))
    (is (= :placed (:event ok)))
    (is (= :none
           (:event (puzzle/place-selected-at-slot (:state ok) pid pid))))))

(deftest test-midgame-mode-switching
  (let [g0 (puzzle/init-game synth-manifest {:mode :discovery :seed 42})
        g1 (reduce #(:state (puzzle/place-selected-at-slot %1 %2 %2))
                   g0 [:p-0-0 :p-0-1 :p-0-2])
        g-ch (-> g1 (puzzle/pick-piece :p-1-0 [100 100])
                 (puzzle/set-mode :challenge))
        g-int (puzzle/set-mode g-ch :intermediate)
        g-dis (puzzle/set-mode g-int :discovery)]
    (is (nil? (:puzzle/dragging g-ch)))
    (is (= 3 (:placed-pieces (puzzle/progress-summary g-ch))))
    (is (some #(and (not= :placed (:piece/status %)) (pos? (:piece/rotation %)))
              (vals (:puzzle/pieces g-ch))))
    (is (false? (:puzzle/show-hints? g-int)))
    (is (every? #(zero? (:piece/rotation %)) (vals (:puzzle/pieces g-int))))
    (is (true? (:puzzle/show-hints? g-dis)))
    (is (= g-dis (puzzle/set-mode g-dis :nonexistent)))))

(deftest test-hints-toggles-renderer-and-reset
  (let [g0 (puzzle/init-game synth-manifest {:mode :discovery :seed 42})
        h1 (puzzle/apply-hint g0)
        h2 (puzzle/apply-hint h1)
        r1 (puzzle/set-renderer g0 :split)
        c1 (puzzle/set-camera-preset g0 :top)
        won (reduce #(:state (puzzle/place-selected-at-slot %1 %2 %2))
                    g0 all-pids)
        rst (puzzle/reset-game won)]
    (is (nil? (schema/explain-game-state g0)))
    (is (some? (schema/explain-game-state (assoc g0 :puzzle/mode :invalid))))
    (is (some? (:puzzle/hint-piece-id h1)))
    (is (not= (:puzzle/hint-piece-id h1) (:puzzle/hint-piece-id h2)))
    (is (= :split (:puzzle/renderer r1)))
    (is (= :split (:puzzle/renderer (puzzle/set-renderer r1 :bad))))
    (is (= :top (:puzzle/camera-preset c1)))
    (is (= :top (:puzzle/camera-preset (puzzle/set-camera-preset c1 :bad))))
    (is (nil? (:puzzle/hint-piece-id (puzzle/apply-hint won))))
    (is (false? (:won? (puzzle/progress-summary rst))))
    (is (not= (:puzzle/seed won) (:puzzle/seed rst)))
    (is (= 42 (:puzzle/seed (puzzle/reset-game won {:seed 42}))))))

(defn- solve-all [manifest mode]
  (let [g0 (puzzle/init-game manifest {:mode mode :seed 42})]
    (reduce (fn [s pid]
              (let [rot (get-in s [:puzzle/pieces pid :piece/rotation])
                    s1 (if (pos? rot)
                         (nth (iterate #(puzzle/rotate-piece % pid) s)
                              (mod (- 4 rot) 4))
                         s)]
                (:state (puzzle/place-selected-at-slot s1 pid pid))))
            g0 (mapv :piece/id (:puzzle/pieces manifest)))))

(deftest test-real-manifest-end-to-end-all-modes
  (let [m (read-edn-file real-manifest-path)]
    (is (schema/valid-manifest? m))
    (doseq [mode [:discovery :intermediate :challenge]]
      (let [final (solve-all m mode)
            prog (puzzle/progress-summary final)]
        (is (state-invariants? final))
        (is (= {:placed-pieces 25 :total-pieces 25
                :placed-letters 26 :total-letters 26 :won? true}
               prog))))))

(deftest test-malformed-board-dims-and-pointer-guards
  (let [bad-m (assoc synth-manifest :puzzle/board {:board/width 0
                                                   :board/height -10})
        nan-m (assoc synth-manifest :puzzle/board {:board/width ##NaN
                                                   :board/height ##Inf})
        g-bad (puzzle/init-game bad-m {:mode :discovery :seed 42})
        g-nan (puzzle/init-game nan-m {:mode :discovery :seed 42})
        drag (puzzle/pick-piece g-bad :p-0-0 [100.0 100.0])]
    (is (= [2048 2048] (:puzzle/board-size g-bad)))
    (is (= [2048 2048] (:puzzle/board-size g-nan)))
    (is (schema/valid-game-state? g-bad))
    (is (pos? (puzzle/snap-radius :discovery (:puzzle/board-size g-bad))))
    (is (= g-bad (puzzle/move-piece g-bad [500.0 500.0])))
    (doseq [pt [[##NaN 0] [##Inf 10] nil [1]]]
      (is (= g-bad (puzzle/pick-piece g-bad :p-0-0 pt)))
      (is (= drag (puzzle/move-piece drag pt))))))

(deftest test-placed-rotate-cancel-drag-and-renderer-switch-guards
  (let [g0 (puzzle/init-game synth-manifest {:mode :discovery :seed 42})
        gi (puzzle/init-game synth-manifest {:mode :intermediate :seed 42})
        gc (puzzle/init-game synth-manifest {:mode :challenge :seed 42})
        placed (:state (puzzle/place-selected-at-slot g0 :p-0-0 :p-0-0))
        rot (get-in gc [:puzzle/pieces :p-0-0 :piece/rotation])
        gc-a (nth (iterate #(puzzle/rotate-piece % :p-0-0) gc)
                  (mod (- 4 rot) 4))
        gc-p (:state (puzzle/place-selected-at-slot gc-a :p-0-0 :p-0-0))
        drag (puzzle/pick-piece g0 :p-0-1 [200.0 200.0])
        cancelled (puzzle/cancel-drag drag)
        switched (puzzle/set-renderer drag :svg)]
    (is (= placed (puzzle/pick-piece placed :p-0-0 [100.0 100.0])))
    (is (= g0 (puzzle/rotate-piece g0 :p-0-0)))
    (is (= gi (puzzle/rotate-piece gi :p-0-0)))
    (is (= gc-p (puzzle/rotate-piece gc-p :p-0-0)))
    (is (= g0 (puzzle/cancel-drag g0)))
    (is (nil? (:puzzle/dragging cancelled)))
    (is (= :tray (get-in cancelled [:puzzle/pieces :p-0-1 :piece/status])))
    (is (= :svg (:puzzle/renderer switched)))
    (is (nil? (:puzzle/dragging switched)))
    (is (= :tray (get-in switched [:puzzle/pieces :p-0-1 :piece/status])))))

(deftest test-fullscreen-toggle-and-set-preserve-invariants
  (let [g0 (puzzle/init-game synth-manifest {:mode :discovery :seed 42})
        g1 (puzzle/toggle-fullscreen g0)
        g2 (puzzle/toggle-fullscreen g1)
        g3 (puzzle/set-fullscreen g0 true)
        g4 (puzzle/set-fullscreen g3 false)]
    (is (false? (:puzzle/fullscreen? g0)))
    (is (true? (:puzzle/fullscreen? g1)))
    (is (false? (:puzzle/fullscreen? g2)))
    (is (true? (:puzzle/fullscreen? g3)))
    (is (false? (:puzzle/fullscreen? g4)))
    (is (every? state-invariants? [g0 g1 g2 g3 g4]))))

(deftest test-shuffle-tray-preserves-placed-and-free-pieces
  (let [g0 (puzzle/init-game synth-manifest {:mode :discovery :seed 42})
        p0 (:state (puzzle/place-selected-at-slot g0 :p-0-0 :p-0-0))
        freed (:state (-> p0 (puzzle/pick-piece :p-0-1 [1200.0 1200.0])
                          (puzzle/move-piece [1200.0 1200.0])
                          puzzle/drop-piece))
        tray-before (into {} (for [[k v] (:puzzle/pieces freed)
                                   :when (= :tray (:piece/status v))]
                               [k (:piece/tray-index v)]))
        shuffled (puzzle/shuffle-tray freed)
        tray-after (into {} (for [[k v] (:puzzle/pieces shuffled)
                                  :when (= :tray (:piece/status v))]
                              [k (:piece/tray-index v)]))]
    (is (state-invariants? shuffled))
    (is (= :placed (get-in shuffled [:puzzle/pieces :p-0-0 :piece/status])))
    (is (= :free (get-in shuffled [:puzzle/pieces :p-0-1 :piece/status])))
    (is (= [1200.0 1200.0]
           (get-in shuffled [:puzzle/pieces :p-0-1 :piece/pos])))
    (is (= (set (vals tray-before)) (set (vals tray-after))))
    (is (not= tray-before tray-after))))

(defspec prop-shuffle-tray-preserves-bijection-and-progress 50
  (prop/for-all [seed (gen/choose 1 10000)
                 place-n (gen/choose 0 24)]
    (let [g0 (puzzle/init-game synth-manifest {:mode :discovery :seed seed})
          placed (reduce (fn [s pid]
                           (:state (puzzle/place-selected-at-slot s pid pid)))
                         g0 (take place-n all-pids))
          s1 (puzzle/shuffle-tray placed)
          s2 (puzzle/shuffle-tray placed)]
      (and (state-invariants? s1)
           (= s1 s2)
           (= (puzzle/progress-summary placed) (puzzle/progress-summary s1))
           (every? #(= (get-in placed [:puzzle/pieces % :piece/pos])
                       (get-in s1 [:puzzle/pieces % :piece/pos]))
                   (take place-n all-pids))))))

