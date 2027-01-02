(ns game.jigsaw-rng
  "Deterministic Park-Miller MINSTD PRNG and Fisher-Yates shuffle helpers.")

(def ^:private prng-mod 2147483647)
(def ^:private prng-mul 48271)

(defn normalize-seed
  "Normalizes any int (or non-int) seed into [1, prng-mod - 1]."
  [seed]
  (inc (mod (if (int? seed) seed 42) (dec prng-mod))))

(defn next-rand
  "Advances Park-Miller MINSTD PRNG safely within JS 53-bit integer range."
  [rng-state]
  (let [s (mod (* prng-mul rng-state) prng-mod)]
    [s s]))

(defn init-rng
  "Initializes deterministic PRNG state from seed with 2-step warmup."
  [seed]
  (let [[s1 _] (next-rand (normalize-seed seed))
        [s2 _] (next-rand s1)]
    s2))

(defn rand-int-bounded
  "Returns [next-rng int-in-0..bound-1]."
  [rng-state bound]
  (let [[s1 v] (next-rand rng-state)]
    [s1 (mod v bound)]))

(defn deterministic-shuffle
  "Pure Fisher-Yates shuffle returning [shuffled-vec next-rng]."
  [items rng-state]
  (loop [v (vec items) i (dec (count v)) s rng-state]
    (if (<= i 0)
      [v s]
      (let [[s2 j] (rand-int-bounded s (inc i))]
        (recur (assoc v i (v j) j (v i)) (dec i) s2)))))

(defn shuffle-distinct
  "Shuffles items deterministically; when (count items) >= 2 and the result
  equals the input order, rotates left by 1 so positions visibly change."
  [items rng-state]
  (let [orig (vec items)
        [shuffled rng2] (deterministic-shuffle orig rng-state)]
    (if (and (>= (count orig) 2) (= shuffled orig))
      [(conj (subvec shuffled 1) (first shuffled)) rng2]
      [shuffled rng2])))
