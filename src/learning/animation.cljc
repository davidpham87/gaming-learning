(ns learning.animation)

(defn playback-phase [{:keys [current-ms duration-ms]}]
  (if (and (number? current-ms) (number? duration-ms)
           (pos? duration-ms) (<= 0 current-ms))
    (min 0.999999 (double (/ current-ms duration-ms)))
    0.0))

(defn active-cue [tracks current-ms]
  (when (and (number? current-ms) (<= 0 current-ms))
    (some (fn [{:keys [start-ms end-ms] :as track}]
            (when (and (number? start-ms) (number? end-ms)
                       (<= start-ms current-ms) (< current-ms end-ms))
              track))
          tracks)))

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

(defn- valid-radii? [shape geometry]
  (if (#{:cone :cylinder} shape)
    (let [top (:radius-top geometry)
          bottom (:radius-bottom geometry)]
      (or (pos? (or top 0)) (pos? (or bottom 0))))
    true))

(defn- valid-geometry? [shape geometry]
  (and (every? (fn [key]
                 (let [value (key geometry)]
                   (if (and (#{:cone :cylinder} shape)
                            (#{:radius-top :radius-bottom} key))
                     (non-negative-numbers? value)
                     (positive-numbers? value))))
               (positive-geometry-keys shape))
       (valid-radii? shape geometry)
       (every? (fn [key]
                 (or (not (contains? geometry key))
                     (positive-numbers? (key geometry))))
               (optional-positive-geometry-keys shape))))

(defn- keyframe-errors [frames path scene-duration]
  (when (seq frames)
    (cond-> []
      (or (not= 0 (:at-ms (first frames)))
          (not= scene-duration (:at-ms (last frames))))
      (conj (issue :animation/invalid-keyframe-bounds path
                   "Keyframes must start at zero and end at scene duration"))

      (some (fn [[a b]] (>= (:at-ms a) (:at-ms b))) (partition 2 1 frames))
      (conj (issue :animation/invalid-keyframe-order path
                   "Keyframe times must be strictly increasing")))))

(defn- own-object-errors [object path scene-duration ids]
  (let [shape (:shape object)
        geometry (:geometry object)
        color (:color object)]
    (cond-> []
      (contains? ids (:id object))
      (conj (issue :animation/duplicate-object-id (conj path :id)
                   "Animation object identifiers must be unique"))
      (and (not= :group shape) (not (valid-geometry? shape geometry)))
      (conj (issue :animation/invalid-geometry (conj path :geometry)
                   "Animation geometry dimensions must be positive numbers"))
      (and (= :star shape)
           (not (and (int? (:points geometry)) (>= (:points geometry) 3))))
      (conj (issue :animation/invalid-geometry (conj path :geometry :points)
                   "A star needs at least three integer points"))
      (and (contains? object :color)
           (not (and (string? color) (re-matches #"#[0-9a-fA-F]{6}" color))))
      (conj (issue :animation/invalid-color (conj path :color)
                   "Animation colors must use six-digit RGB hex"))
      true (into (keyframe-errors (:keyframes object)
                                  (conj path :keyframes) scene-duration)))))

(defn- collect-objects-errors [objects path scene-duration ids]
  (reduce
   (fn [[errors seen] [index object]]
     (let [child-path (conj path index)
           own (own-object-errors object child-path scene-duration seen)
           seen' (conj seen (:id object))
           [child-errors seen''] (collect-objects-errors
                                  (:children object)
                                  (conj child-path :children)
                                  scene-duration
                                  seen')]
       [(into (into errors own) child-errors) seen'']))
   [[] ids]
   (map-indexed vector objects)))

(defn scene-errors [scene path]
  (let [duration (:duration-ms scene)
        [object-errors _] (collect-objects-errors
                           (:objects scene)
                           (conj path :objects)
                           duration
                           #{})]
    (cond-> []
      (empty? (:objects scene))
      (conj (issue :animation/missing-objects (conj path :objects)
                   "An animation scene needs at least one object"))
      true (into object-errors))))

