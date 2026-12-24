(ns learning.animation)

(defn playback-phase [{:keys [current-ms duration-ms]}]
  (if (and (number? current-ms) (number? duration-ms)
           (pos? duration-ms) (<= 0 current-ms))
    (min 0.999999 (double (/ current-ms duration-ms)))
    0.0))

(defn- interpolate [from to amount]
  (if (and (number? from) (number? to))
    (+ (double from) (* (double (- to from)) (double amount)))
    (mapv (fn [a b] (+ (double a) (* (double (- b a)) (double amount)))) from to)))

(defn- smoothstep [value]
  (* value value (- 3 (* 2 value))))

(defn transform-at [object duration-ms time-ms]
  (let [base (select-keys object [:position :rotation :scale])
        frames (sort-by :at-ms (:keyframes object))]
    (if (empty? frames)
      base
      (let [time (max 0.0 (mod (double time-ms) (double duration-ms)))
            ordered (vec frames)
            last-index (dec (count ordered))
            segment (loop [index 0]
                      (if (or (= index last-index)
                              (<= time (:at-ms (nth ordered (inc index)))))
                        index
                        (recur (inc index))))
            from (nth ordered segment)
            to (nth ordered (min last-index (inc segment)))
            span (- (:at-ms to) (:at-ms from))
            amount (if (pos? span)
                     (smoothstep (/ (- time (:at-ms from)) span))
                     0.0)]
        (into base
              (map (fn [property]
                     [property (interpolate (property from) (property to) amount)])
                   [:position :rotation :scale]))))))

(defn- issue [code path message]
  {:code code :path path :message message})

(def positive-geometry-keys
  {:box [:size]
   :sphere [:radius]
   :cylinder [:radius-top :radius-bottom :height]
   :cone [:radius-top :radius-bottom :height]
   :torus [:radius :tube]
   :octahedron [:radius]
   :plane [:size]
   :circle [:radius]
   :star [:outer-radius :inner-radius]})

(def optional-positive-geometry-keys
  {:torus [:arc]
   :star [:depth]})

(defn- positive-numbers? [value]
  (cond
    (number? value) (and (pos? value) (< value ##Inf))
    (sequential? value) (and (seq value) (every? positive-numbers? value))
    :else false))

(defn- non-negative-numbers? [value]
  (cond
    (number? value) (and (<= 0 value) (< value ##Inf))
    (sequential? value) (and (seq value) (every? non-negative-numbers? value))
    :else false))

(defn- valid-geometry? [shape geometry]
  (and (every? (fn [key]
                 (let [value (key geometry)]
                   (if (and (#{:cone :cylinder} shape)
                            (#{:radius-top :radius-bottom} key))
                     (non-negative-numbers? value)
                     (positive-numbers? value))))
               (positive-geometry-keys shape))
       (every? (fn [key]
                 (or (not (contains? geometry key))
                     (positive-numbers? (key geometry))))
               (optional-positive-geometry-keys shape))))

(defn- object-errors [object path scene-duration ids]
  (let [object-path (conj path :id)
        shape (:shape object)
        geometry (:geometry object)
        frames (:keyframes object)
        frame-path (conj path :keyframes)
        child-errors (mapcat (fn [[index child]]
                               (object-errors child (conj path :children index)
                                              scene-duration ids))
                             (map-indexed vector (:children object)))]
    (vec
     (concat
      (when (contains? @ids (:id object))
        [(issue :animation/duplicate-object-id object-path
                "Animation object identifiers must be unique")])
      (do (swap! ids conj (:id object)) [])
      (when (and (not= :group shape)
                 (not (valid-geometry? shape geometry)))
        [(issue :animation/invalid-geometry (conj path :geometry)
                "Animation geometry dimensions must be positive numbers")])
      (when (and (= :star shape)
                 (not (and (int? (:points geometry)) (>= (:points geometry) 3))))
        [(issue :animation/invalid-geometry (conj path :geometry :points)
                "A star needs at least three integer points")])
      (when (and (contains? object :color)
                 (not (re-matches #"#[0-9a-fA-F]{6}" (:color object))))
        [(issue :animation/invalid-color (conj path :color)
                "Animation colors must use six-digit RGB hex")])
      (when (seq frames)
        (concat
         (when (or (not= 0 (:at-ms (first frames)))
                   (not= scene-duration (:at-ms (last frames))))
           [(issue :animation/invalid-keyframe-bounds frame-path
                   "Keyframes must start at zero and end at the scene duration")])
         (when (some (fn [[a b]] (>= (:at-ms a) (:at-ms b)))
                     (partition 2 1 frames))
           [(issue :animation/invalid-keyframe-order frame-path
                   "Keyframe times must be strictly increasing")])))
      child-errors))))

(defn scene-errors [scene path]
  (let [duration (:duration-ms scene)
        ids (atom #{})
        object-errors (mapcat (fn [[index object]]
                                (object-errors object (conj path :objects index)
                                               duration ids))
                              (map-indexed vector (:objects scene)))]
    (vec
     (concat
      (when (empty? (:objects scene))
        [(issue :animation/missing-objects (conj path :objects)
                "An animation scene needs at least one object")])
      object-errors))))

