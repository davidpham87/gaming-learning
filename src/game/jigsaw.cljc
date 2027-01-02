(ns game.jigsaw
  "Pure, reusable .cljc jigsaw puzzle state machine supporting any grid size,
  3 difficulty levels, free placement anywhere on the board for sorting,
  magnetic target snapping, and fullscreen toggling."
  (:require [game.alphabet-schema :as schema]
            [game.jigsaw-rng :as rng]))

(def valid-modes #{:discovery :intermediate :challenge})
(def valid-renderers #{:webgl :svg :split})
(def valid-cameras #{:angled :top})

(def mode-snap-radii
  {:discovery 180.0
   :intermediate 125.0
   :challenge 85.0})

(def normalize-seed rng/normalize-seed)
(def next-rand rng/next-rand)
(def init-rng rng/init-rng)
(def rand-int-bounded rng/rand-int-bounded)
(def deterministic-shuffle rng/deterministic-shuffle)

(defn- dist-sq [[x1 y1] [x2 y2]]
  (let [dx (- (double x1) (double x2)) dy (- (double y1) (double y2))]
    (+ (* dx dx) (* dy dy))))

(defn- clamp [x lo hi] (max lo (min hi x)))

(defn- point2? [p]
  (and (sequential? p) (= 2 (count p))
       (schema/finite-number? (first p)) (schema/finite-number? (second p))))

(defn- board-size-of [state] (or (:puzzle/board-size state) [2048 2048]))

(defn snap-radius
  "Returns magnetic snap radius in board units for difficulty mode."
  ([mode] (snap-radius mode [2048 2048]))
  ([mode [bw bh]]
   (* (get mode-snap-radii mode 125.0) (/ (double (min bw bh)) 2048.0))))

(defn tray-position
  "Computes deterministic tray centroid [x y] for tray-index."
  [tray-index board-w board-h]
  (let [bw (double board-w) bh (double board-h)
        col (mod tray-index 5) row (quot tray-index 5)]
    [(+ bw (* 0.12 bw) (* col 0.18 bw))
     (+ (* 0.12 bh) (* row 0.19 bh))]))

(defn on-board?
  "True when [x y] falls on the puzzle board (with 5% edge tolerance)."
  [[x y] [bw bh]]
  (let [w (double bw) h (double bh) mx (* 0.05 w) my (* 0.05 h)]
    (and (<= (- mx) (double x) (+ w mx))
         (<= (- my) (double y) (+ h my)))))

(defn clamp-board-pos
  "Clamps a free piece coordinate cleanly onto the board [0..bw, 0..bh]."
  [[x y] [bw bh]]
  [(clamp (double x) 0.0 (double bw))
   (clamp (double y) 0.0 (double bh))])

(defn- clamp-drag-pos [[x y] [bw bh]]
  [(clamp (double x) (* -1.25 (double bw)) (* 2.25 (double bw)))
   (clamp (double y) (* -0.4 (double bh)) (* 1.5 (double bh)))])

(defn- assign-challenge-rotations [piece-ids rng-state]
  (let [sorted-ids (vec (sort piece-ids))
        [rots rng2] (reduce (fn [[acc s] pid]
                              (let [[s2 r] (rand-int-bounded s 4)]
                                [(assoc acc pid r) s2]))
                            [{} rng-state] sorted-ids)]
    (if (and (seq sorted-ids) (every? zero? (vals rots)))
      (let [[s3 idx] (rand-int-bounded rng2 (count sorted-ids))
            [_ r] (rand-int-bounded s3 3)]
        (assoc rots (nth sorted-ids idx) (inc r)))
      rots)))

(defn- build-piece-entry [piece tray-idx rot [bw bh]]
  (let [pid (:piece/id piece)
        [tx ty] (:piece/centroid piece)
        letters (:piece/letters piece)]
    (cond-> {:piece/id pid :piece/status :tray
             :piece/pos (tray-position tray-idx bw bh)
             :piece/target-pos [(double tx) (double ty)]
             :piece/rotation rot :piece/tray-index tray-idx :piece/z-order 0}
      (seq letters) (assoc :piece/letters (vec letters)))))

(defn- build-pieces [manifest-pieces mode rng-state board-size]
  (let [sorted (vec (sort-by :piece/id manifest-pieces))
        [shuffled rng2] (deterministic-shuffle sorted rng-state)
        rots (if (= mode :challenge)
               (assign-challenge-rotations (mapv :piece/id sorted) rng2)
               {})]
    (into {}
          (map-indexed
           (fn [idx p]
             (let [pid (:piece/id p)]
               [pid (build-piece-entry p idx (get rots pid 0) board-size)]))
           shuffled))))

(defn- restore-to-origin [state dragging piece]
  (let [pid (:piece/id dragging)
        [bw bh] (board-size-of state)
        orig-status (or (:origin-status dragging) :tray)
        orig-pos (if (= :free orig-status)
                   (clamp-board-pos (or (:origin-pos dragging)
                                        (:piece/pos piece)) [bw bh])
                   (tray-position (:piece/tray-index piece) bw bh))]
    (-> state
        (assoc :puzzle/dragging nil)
        (update-in [:puzzle/pieces pid]
                   assoc :piece/status orig-status :piece/pos orig-pos))))

(defn cancel-drag
  "Cancels active drag, restoring piece to tray or prior free board pos."
  [state]
  (if-let [dragging (:puzzle/dragging state)]
    (let [pid (:piece/id dragging)
          piece (get-in state [:puzzle/pieces pid])]
      (if (and piece (= :dragging (:piece/status piece)))
        (restore-to-origin state dragging piece)
        (assoc state :puzzle/dragging nil)))
    state))

(defn- clear-refs-for [state piece-id]
  (cond-> state
    (= piece-id (:puzzle/selected-id state)) (assoc :puzzle/selected-id nil)
    (= piece-id (:puzzle/hint-piece-id state))
    (assoc :puzzle/hint-piece-id nil)
    (= piece-id (get-in state [:puzzle/dragging :piece/id]))
    (assoc :puzzle/dragging nil)))

(defn- mark-placed [state piece-id]
  (let [target (get-in state [:puzzle/pieces piece-id :piece/target-pos])]
    (-> state
        (update-in [:puzzle/pieces piece-id]
                   assoc
                   :piece/status :placed
                   :piece/pos target
                   :piece/rotation 0
                   :piece/z-order 0)
        (clear-refs-for piece-id))))

(defn- mark-free [state piece-id pos]
  (let [z (inc (long (or (:puzzle/z-counter state) 0)))
        clamped (clamp-board-pos pos (board-size-of state))]
    (-> state
        (assoc :puzzle/dragging nil :puzzle/z-counter z)
        (update-in [:puzzle/pieces piece-id]
                   assoc :piece/status :free :piece/pos clamped
                   :piece/z-order z))))

(defn return-to-tray
  "Returns an unplaced piece (tray, free, or dragging) to its side tray slot."
  [state piece-id]
  (let [piece (get-in state [:puzzle/pieces piece-id])]
    (if (or (nil? piece) (= :placed (:piece/status piece)))
      state
      (let [[bw bh] (board-size-of state)]
        (cond-> (update-in state [:puzzle/pieces piece-id]
                           assoc :piece/status :tray
                           :piece/pos (tray-position (:piece/tray-index piece)
                                                     bw bh)
                           :piece/z-order 0)
          (= piece-id (get-in state [:puzzle/dragging :piece/id]))
          (assoc :puzzle/dragging nil))))))

(defn- sanitize-opts [opts defaults]
  (let [mode (if (valid-modes (:mode opts)) (:mode opts) (:mode defaults))
        ren (if (valid-renderers (:renderer opts))
              (:renderer opts) (:renderer defaults))
        cam (if (valid-cameras (:camera-preset opts))
              (:camera-preset opts) (:camera-preset defaults))
        hints? (if (contains? opts :show-hints?)
                 (boolean (:show-hints? opts)) (= mode :discovery))
        split? (if (contains? opts :show-split-tree?)
                 (boolean (:show-split-tree? opts))
                 (boolean (:show-split-tree? defaults)))]
    {:mode mode :renderer ren :camera cam :hints? hints? :split? split?}))

(defn- positive-dim [v]
  (if (schema/positive-finite? v) v 2048))

(defn init-game
  "Initializes a pure jigsaw game-state from any conforming puzzle manifest."
  ([manifest] (init-game manifest {}))
  ([manifest opts]
   (let [seed (if (int? (:seed opts)) (:seed opts) 42)
         {:keys [mode renderer camera hints? split?]}
         (sanitize-opts opts {:mode :discovery :renderer :webgl
                              :camera-preset :angled :show-split-tree? false})
         bw (positive-dim (get-in manifest [:puzzle/board :board/width]))
         bh (positive-dim (get-in manifest [:puzzle/board :board/height]))
         bsize [bw bh]]
     {:puzzle/mode mode :puzzle/renderer renderer :puzzle/seed seed
      :puzzle/show-hints? hints? :puzzle/show-split-tree? split?
      :puzzle/fullscreen? (boolean (:fullscreen? opts))
      :puzzle/camera-preset camera :puzzle/selected-id nil
      :puzzle/dragging nil :puzzle/hint-piece-id nil :puzzle/board-size bsize
      :puzzle/z-counter 0
      :puzzle/pieces (build-pieces (:puzzle/pieces manifest) mode
                                   (init-rng seed) bsize)})))

(defn- pick-pos-and-offset [[cx cy] [px py] [bw bh]]
  (let [grab-r (* 0.12 (double (min bw bh)))
        cxd (double cx)
        cyd (double cy)]
    (if (<= (dist-sq [cxd cyd] [px py]) (* grab-r grab-r))
      [[cxd cyd] [(- cxd px) (- cyd py)]]
      [[px py] [0.0 0.0]])))

(defn- begin-drag-state [s1 piece-id ptr]
  (let [p1 (get-in s1 [:puzzle/pieces piece-id])
        cur-pos (:piece/pos p1)
        orig-status (if (= :free (:piece/status p1)) :free :tray)
        [pos offset] (pick-pos-and-offset cur-pos ptr (board-size-of s1))
        z (inc (long (or (:puzzle/z-counter s1) 0)))]
    (-> s1
        (assoc :puzzle/z-counter z :puzzle/selected-id piece-id
               :puzzle/dragging {:piece/id piece-id :pointer ptr
                                 :offset offset :origin-status orig-status
                                 :origin-pos cur-pos})
        (update-in [:puzzle/pieces piece-id]
                   assoc :piece/status :dragging :piece/pos pos
                   :piece/z-order z))))

(defn pick-piece
  "Begins dragging an unplaced piece (tray or free on board) from pointer-pos."
  [state piece-id pointer-pos]
  (let [piece (get-in state [:puzzle/pieces piece-id])]
    (if (or (nil? piece) (= :placed (:piece/status piece))
            (not (point2? pointer-pos)))
      state
      (let [same? (= piece-id (get-in state [:puzzle/dragging :piece/id]))
            s1 (if same? state (cancel-drag state))
            ptr [(double (first pointer-pos)) (double (second pointer-pos))]]
        (begin-drag-state s1 piece-id ptr)))))

(defn move-piece
  "Updates the position of the currently dragged piece to pointer-pos."
  [state pointer-pos]
  (let [dragging (:puzzle/dragging state)]
    (cond
      (or (nil? dragging) (not (point2? pointer-pos))) state
      (nil? (get-in state [:puzzle/pieces (:piece/id dragging)]))
      (assoc state :puzzle/dragging nil)
      :else
      (let [pid (:piece/id dragging)
            [px py] [(double (first pointer-pos))
                     (double (second pointer-pos))]
            [ox oy] (:offset dragging)
            pos (clamp-drag-pos [(+ px (double ox)) (+ py (double oy))]
                                (board-size-of state))]
        (-> state
            (assoc-in [:puzzle/pieces pid :piece/pos] pos)
            (assoc-in [:puzzle/dragging :pointer] [px py]))))))

(defn- settle-dropped-piece [state pid piece]
  (let [bsize (board-size-of state)
        pos (:piece/pos piece)
        r (snap-radius (:puzzle/mode state) bsize)
        in-range? (<= (dist-sq pos (:piece/target-pos piece)) (* r r))]
    (cond
      (and in-range? (zero? (:piece/rotation piece)))
      {:state (mark-placed state pid) :event :placed :piece-id pid}
      (on-board? pos bsize)
      {:state (mark-free state pid pos) :event :free :piece-id pid}
      :else
      {:state (return-to-tray state pid) :event :returned :piece-id pid})))

(defn drop-piece
  "Drops the dragged piece: snaps (:placed), parks on board (:free), or tray."
  [state]
  (let [dragging (:puzzle/dragging state)
        pid (:piece/id dragging)
        piece (when pid (get-in state [:puzzle/pieces pid]))]
    (cond
      (nil? dragging) {:state state :event :none :piece-id nil}
      (nil? piece) {:state (assoc state :puzzle/dragging nil)
                    :event :none :piece-id nil}
      :else (settle-dropped-piece state pid piece))))

(defn place-selected-at-slot
  "Places piece-id directly into slot-id when valid and properly rotated."
  [state piece-id slot-id]
  (let [piece (get-in state [:puzzle/pieces piece-id])
        slot (get-in state [:puzzle/pieces slot-id])]
    (cond
      (or (nil? piece) (nil? slot) (= :placed (:piece/status piece)))
      {:state state :event :none}
      (or (not= piece-id slot-id) (not (zero? (:piece/rotation piece))))
      {:state (if (= piece-id (get-in state [:puzzle/dragging :piece/id]))
                (cancel-drag state) state)
       :event :wrong}
      :else
      {:state (mark-placed state piece-id) :event :placed})))

(defn select-piece
  "Idempotently selects an unplaced piece (or clears selection on nil)."
  [state piece-id]
  (cond
    (nil? piece-id) (assoc state :puzzle/selected-id nil)
    :else
    (let [piece (get-in state [:puzzle/pieces piece-id])]
      (if (and piece (not= :placed (:piece/status piece)))
        (assoc state :puzzle/selected-id piece-id)
        state))))

(defn rotate-piece
  "Rotates an unplaced piece clockwise by 90 degrees (mod 4) in :challenge."
  [state piece-id]
  (let [piece (get-in state [:puzzle/pieces piece-id])]
    (if (and (= :challenge (:puzzle/mode state))
             piece
             (not= :placed (:piece/status piece)))
      (update-in state [:puzzle/pieces piece-id :piece/rotation]
                 #(mod (inc %) 4))
      state)))

(defn- unplaced-ids [pieces]
  (->> (vals pieces)
       (remove #(= :placed (:piece/status %)))
       (sort-by :piece/tray-index)
       (mapv :piece/id)))

(defn set-mode
  "Switches difficulty mode mid-game while preserving placed & free pieces."
  [state mode]
  (if (or (not (valid-modes mode)) (= mode (:puzzle/mode state)))
    state
    (let [s1 (cancel-drag state)
          pieces (:puzzle/pieces s1)
          unplaced (vec (sort (unplaced-ids pieces)))
          rots (if (= mode :challenge)
                 (assign-challenge-rotations unplaced
                                             (init-rng (:puzzle/seed s1)))
                 {})
          updated (reduce #(assoc-in %1 [%2 :piece/rotation] (get rots %2 0))
                          pieces unplaced)]
      (assoc s1 :puzzle/mode mode :puzzle/show-hints? (= mode :discovery)
             :puzzle/pieces updated))))

(defn set-renderer
  "Switches renderer mode (:webgl | :svg | :split), preserving progress."
  [state renderer]
  (if (valid-renderers renderer)
    (assoc (cancel-drag state) :puzzle/renderer renderer)
    state))

(defn toggle-hints
  "Toggles :puzzle/show-hints?."
  [state]
  (assoc state :puzzle/show-hints? (not (boolean (:puzzle/show-hints? state)))))

(defn toggle-split-tree
  "Toggles :puzzle/show-split-tree?."
  [state]
  (assoc state :puzzle/show-split-tree?
         (not (boolean (:puzzle/show-split-tree? state)))))

(defn toggle-camera-preset
  "Toggles :puzzle/camera-preset between :angled and :top."
  [state]
  (assoc state :puzzle/camera-preset
         (if (= :top (:puzzle/camera-preset state)) :angled :top)))

(defn set-camera-preset
  "Sets :puzzle/camera-preset when preset is :angled or :top."
  [state preset]
  (if (valid-cameras preset)
    (assoc state :puzzle/camera-preset preset)
    state))

(defn set-fullscreen
  "Sets :puzzle/fullscreen? boolean cleanly."
  [state flag]
  (assoc state :puzzle/fullscreen? (boolean flag)))

(defn toggle-fullscreen
  "Toggles :puzzle/fullscreen?."
  [state]
  (assoc state :puzzle/fullscreen? (not (boolean (:puzzle/fullscreen? state)))))

(defn- index-of [coll target]
  (first (keep-indexed (fn [i x] (when (= x target) i)) coll)))

(defn- next-hint-target [state unplaced]
  (let [sel (:puzzle/selected-id state)
        cur (:puzzle/hint-piece-id state)
        in-unplaced? (set unplaced)]
    (cond
      (and (in-unplaced? sel) (not= sel cur)) sel
      (and (in-unplaced? cur) (> (count unplaced) 1))
      (nth unplaced (mod (inc (index-of unplaced cur)) (count unplaced)))
      (in-unplaced? sel) sel
      :else (first unplaced))))

(defn apply-hint
  "Highlights and selects an unplaced piece deterministically."
  [state]
  (let [unplaced (unplaced-ids (:puzzle/pieces state))]
    (if (empty? unplaced)
      (assoc state :puzzle/hint-piece-id nil)
      (let [target (next-hint-target state unplaced)]
        (assoc state :puzzle/hint-piece-id target
               :puzzle/selected-id target)))))

(defn- reset-pieces [pieces mode rng-state [bw bh]]
  (let [ids (vec (sort (keys pieces)))
        [shuffled rng2] (deterministic-shuffle ids rng-state)
        rots (if (= mode :challenge)
               (assign-challenge-rotations ids rng2)
               {})]
    (into {}
          (map-indexed
           (fn [idx pid]
             [pid (assoc (get pieces pid)
                         :piece/status :tray :piece/tray-index idx
                         :piece/pos (tray-position idx bw bh)
                         :piece/rotation (get rots pid 0)
                         :piece/z-order 0)])
           shuffled))))

(defn reset-game
  "Resets all pieces to tray with fresh deterministic shuffle and options."
  ([state] (reset-game state {}))
  ([state opts]
   (let [seed (if (int? (:seed opts))
                (:seed opts)
                (first (next-rand (init-rng (:puzzle/seed state)))))
         defaults {:mode (:puzzle/mode state)
                   :renderer (:puzzle/renderer state)
                   :camera-preset (:puzzle/camera-preset state)
                   :show-split-tree? (:puzzle/show-split-tree? state)}
         {:keys [mode renderer camera hints? split?]}
         (sanitize-opts opts defaults)
         pcs (reset-pieces (:puzzle/pieces state) mode
                           (init-rng seed) (board-size-of state))]
     (assoc state :puzzle/mode mode :puzzle/renderer renderer :puzzle/seed seed
            :puzzle/show-hints? hints? :puzzle/show-split-tree? split?
            :puzzle/camera-preset camera :puzzle/selected-id nil
            :puzzle/dragging nil :puzzle/hint-piece-id nil
            :puzzle/z-counter 0 :puzzle/pieces pcs))))

(defn- reassign-tray-slots [pieces tray-pieces new-slots [bw bh]]
  (reduce (fn [acc [piece idx]]
            (assoc-in acc [(:piece/id piece)]
                      (assoc piece
                             :piece/tray-index idx
                             :piece/pos (tray-position idx bw bh))))
          pieces
          (map vector tray-pieces new-slots)))

(defn shuffle-tray
  "Shuffles positions of pieces currently in :tray without resetting :placed
  or :free pieces on the board. Preserves the tray-index bijection."
  ([state] (shuffle-tray state nil))
  ([state seed-override]
   (let [s1 (cancel-drag state)
         tray-pcs (->> (vals (:puzzle/pieces s1))
                       (filter #(= :tray (:piece/status %)))
                       (sort-by :piece/tray-index)
                       vec)]
     (if (< (count tray-pcs) 2)
       s1
       (let [seed (if (int? seed-override)
                    seed-override
                    (first (next-rand (init-rng (:puzzle/seed s1)))))
             slots (mapv :piece/tray-index tray-pcs)
             [new-slots _] (rng/shuffle-distinct slots (init-rng seed))
             pcs (reassign-tray-slots (:puzzle/pieces s1) tray-pcs new-slots
                                      (board-size-of s1))]
         (assoc s1 :puzzle/seed seed :puzzle/pieces pcs))))))

(defn progress-summary
  "Computes piece/sub-item completion counts and :won? status."
  [state]
  (let [pieces (vals (:puzzle/pieces state))
        placed (filter #(= :placed (:piece/status %)) pieces)
        total-p (count pieces)
        placed-p (count placed)
        total-l (reduce + 0 (map (comp count :piece/letters) pieces))
        placed-l (reduce + 0 (map (comp count :piece/letters) placed))]
    {:placed-pieces placed-p
     :total-pieces total-p
     :placed-letters placed-l
     :total-letters total-l
     :won? (and (pos? total-p)
                (= placed-p total-p)
                (or (zero? total-l) (= placed-l total-l)))}))

(defn board-counts
  "Returns counts of pieces in each status {:tray :free :dragging :placed}."
  [state]
  (merge {:tray 0 :free 0 :dragging 0 :placed 0}
         (frequencies (map :piece/status (vals (:puzzle/pieces state))))))
