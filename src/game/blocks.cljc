(ns game.blocks)

(def board-width 10)
(def board-height 20)
(def piece-types [:I :O :T :S :Z :J :L])

(def piece-colors
  {:I "#22d3ee"
   :O "#facc15"
   :T "#c084fc"
   :S "#4ade80"
   :Z "#fb7185"
   :J "#60a5fa"
   :L "#fb923c"})

(def shapes
  {:I [[-1 0] [0 0] [1 0] [2 0]]
   :O [[0 0] [1 0] [0 1] [1 1]]
   :T [[-1 0] [0 0] [1 0] [0 1]]
   :S [[0 0] [1 0] [-1 1] [0 1]]
   :Z [[-1 0] [0 0] [0 1] [1 1]]
   :J [[-1 0] [0 0] [1 0] [-1 1]]
   :L [[-1 0] [0 0] [1 0] [1 1]]})

(defn next-rand [seed]
  (let [s (mod (+ (* 1103515245 (long (or seed 1))) 12345) 2147483648)]
    [s (quot s 65536)]))

(defn- fisher-yates [items seed]
  (loop [v (vec items)
         i (dec (count v))
         s seed]
    (if (zero? i)
      [v s]
      (let [[s2 r] (next-rand s)
            j (mod r (inc i))
            swapped (assoc v i (v j) j (v i))]
        (recur swapped (dec i) s2)))))

(defn refill-bag [seed]
  (fisher-yates piece-types seed))

(defn- draw-kind [bag seed]
  (if (seq bag)
    [(first bag) (vec (rest bag)) seed]
    (let [[fresh next-seed] (refill-bag seed)]
      [(first fresh) (vec (rest fresh)) next-seed])))

(defn spawn-piece [kind]
  {:kind kind
   :x 4
   :y 0
   :cells (get shapes kind)})

(defn piece-cells [{:keys [x y cells]}]
  (mapv (fn [[dx dy]] [(+ x dx) (+ y dy)]) cells))

(defn rotate-cells [kind cells]
  (if (= :O kind)
    cells
    (mapv (fn [[dx dy]] [(- dy) dx]) cells)))

(defn- cell-open? [board [cx cy]]
  (and (>= cx 0)
       (< cx board-width)
       (>= cy 0)
       (< cy board-height)
       (not (contains? board [cx cy]))))

(defn valid-piece? [board piece]
  (every? #(cell-open? board %) (piece-cells piece)))

(defn ghost-piece [board piece]
  (loop [p piece]
    (let [down (update p :y inc)]
      (if (valid-piece? board down)
        (recur down)
        p))))

(defn- compact-board [board]
  (let [rows (for [y (range board-height)]
               [y (filter (fn [[[ _ cy] _]] (= cy y)) board)])
        full-ys (vec (keep (fn [[y entries]]
                             (when (= board-width (count entries)) y))
                           rows))
        kept (remove (fn [[y _]] (some #{y} full-ys)) rows)
        rebuilt (reduce
                 (fn [acc [new-y [_ entries]]]
                   (reduce (fn [m [[cx _] kind]] (assoc m [cx new-y] kind))
                           acc entries))
                 {}
                 (map-indexed vector (reverse kept)))]
    {:board (into {}
                  (map (fn [[[cx ry] kind]]
                         [[cx (- (dec board-height) ry)] kind])
                       rebuilt))
     :cleared (count full-ys)
     :cleared-rows full-ys}))

(defn lock-and-clear [board piece]
  (let [kind (:kind piece)
        merged (reduce (fn [b pos] (assoc b pos kind))
                       board
                       (piece-cells piece))]
    (compact-board merged)))

(defn line-points [cleared level]
  (* (or level 1) (get {0 0 1 100 2 300 3 500 4 800} cleared 800)))

(defn drop-interval-ms [level kid-mode]
  (let [lvl (max 1 (or level 1))]
    (if (= :discovery kid-mode)
      (max 260 (- 950 (* 45 (dec lvl))))
      (max 120 (- 650 (* 55 (dec lvl)))))))

(defn new-game
  ([] (new-game {}))
  ([{:keys [seed kid-mode] :or {seed 42 kid-mode :discovery}}]
   (let [[cur-k b1 s1] (draw-kind [] seed)
         [nxt-k b2 s2] (draw-kind b1 s1)]
     {:board {}
      :current (spawn-piece cur-k)
      :next nxt-k
      :bag b2
      :seed s2
      :score 0
      :lines 0
      :level 1
      :status :playing
      :kid-mode kid-mode
      :last-event nil
      :last-cleared-rows []})))

(defn- try-move [state dx dy event-key]
  (let [cand (-> (:current state) (update :x + dx) (update :y + dy))]
    (if (valid-piece? (:board state) cand)
      (assoc state :current cand :last-event event-key :last-cleared-rows [])
      nil)))

(defn- try-rotate [state]
  (let [cur (:current state)
        rotated (update cur :cells #(rotate-cells (:kind cur) %))
        board (:board state)]
    (or (some (fn [kx]
                (let [kicked (update rotated :x + kx)]
                  (when (valid-piece? board kicked)
                    (assoc state :current kicked :last-event :rotate
                           :last-cleared-rows []))))
              [0 -1 1 -2 2])
        state)))

(defn- lock-step [state bonus]
  (let [{:keys [board cleared cleared-rows]}
        (lock-and-clear (:board state) (:current state))
        lines (+ (:lines state) cleared)
        level (inc (quot lines 10))
        score (+ (:score state) bonus (line-points cleared (:level state)))
        [nxt-k next-bag next-seed] (draw-kind (:bag state) (:seed state))
        spawned (spawn-piece (:next state))
        over? (not (valid-piece? board spawned))
        evt (cond over? :game-over
                  (>= cleared 4) :tetris
                  (pos? cleared) :clear
                  :else :lock)]
    (assoc state
           :board board
           :current spawned
           :next nxt-k
           :bag next-bag
           :seed next-seed
           :score score
           :lines lines
           :level level
           :status (if over? :game-over :playing)
           :last-event evt
           :last-cleared-rows cleared-rows)))

(defn- hard-drop [state]
  (let [target (ghost-piece (:board state) (:current state))
        dist (- (:y target) (:y (:current state)))]
    (-> state
        (assoc :current target)
        (lock-step (* 2 dist)))))

(defn- toggle-pause [state]
  (cond
    (= :playing (:status state)) (assoc state :status :paused :last-event nil)
    (= :paused (:status state)) (assoc state :status :playing :last-event nil)
    :else state))

(defn step [state cmd]
  (cond
    (= :toggle-pause cmd) (toggle-pause state)
    (not= :playing (:status state)) state
    :else
    (case cmd
      :left (or (try-move state -1 0 :move) state)
      :right (or (try-move state 1 0 :move) state)
      :rotate (try-rotate state)
      :soft-drop (if-let [moved (try-move state 0 1 :move)]
                   (update moved :score inc)
                   (lock-step state 0))
      :hard-drop (hard-drop state)
      :tick (or (try-move state 0 1 nil) (lock-step state 0))
      state)))
