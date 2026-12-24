(ns generate-word-animations
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.walk :as walk]
            [pack-edit :as pack])
  (:import (java.nio.charset StandardCharsets)
           (java.security MessageDigest)
           (java.text Normalizer Normalizer$Form)))

(def duration-ms 2400)
(def pi Math/PI)

(defn mesh [id shape geometry color position & {:keys [rotation scale opacity metalness roughness]}]
  (cond-> {:id id
           :shape shape
           :geometry geometry
           :color color
           :position position
           :rotation (or rotation [0 0 0])
           :scale (or scale [1 1 1])}
    (some? opacity) (assoc :opacity opacity)
    (some? metalness) (assoc :metalness metalness)
    (some? roughness) (assoc :roughness roughness)))

(defn group [id position children & {:keys [rotation scale]}]
  {:id id
   :shape :group
   :position position
   :rotation (or rotation [0 0 0])
   :scale (or scale [1 1 1])
   :children (vec (flatten children))})

(defn animate [object frames]
  (if-let [existing (seq (:keyframes object))]
    (let [existing-by-time (into {} (map (juxt :at-ms identity) existing))
          changes-by-time (into {} frames)
          times (sort (distinct (concat (map :at-ms existing) (keys changes-by-time))))
          combined (mapv (fn [at-ms]
                           (merge (or (get existing-by-time at-ms)
                                      (merge {:at-ms at-ms}
                                             (select-keys object [:position :rotation :scale])))
                                  (get changes-by-time at-ms {})
                                  {:at-ms at-ms}))
                         times)]
      (assoc object :keyframes combined))
    (assoc object :keyframes
           (mapv (fn [[at-ms changes]]
                   (merge {:at-ms at-ms}
                          (select-keys object [:position :rotation :scale])
                          changes))
                 frames))))

(defn bob [object & {:keys [height turn] :or {height 0.22 turn 0.08}}]
  (let [[x y z] (:position object)
        [rx ry rz] (:rotation object)]
    (animate object [[0 {}]
                     [(/ duration-ms 2) {:position [x (+ y height) z]
                                         :rotation [rx ry (+ rz turn)]}]
                     [duration-ms {}]])))

(defn spin [object & {:keys [axis] :or {axis :y}}]
  (let [rotation (:rotation object)
        changed (fn [amount]
                  (assoc rotation (case axis :x 0 :y 1 :z 2)
                         (+ (nth rotation (case axis :x 0 :y 1 :z 2)) amount)))]
    (animate object [[0 {}]
                     [(/ duration-ms 2) {:rotation (changed pi)}]
                     [duration-ms {:rotation (changed (* 2 pi))}]])))

(defn pulse [object & {:keys [amount] :or {amount 1.12}}]
  (let [scale (:scale object)
        enlarged (mapv #(* % amount) scale)]
    (animate object [[0 {}]
                     [(/ duration-ms 2) {:scale enlarged}]
                     [duration-ms {}]])))

(defn beam [id color from to radius]
  (let [[x1 y1 z1] from
        [x2 y2 z2] to
        dx (- x2 x1)
        dy (- y2 y1)
        length (Math/sqrt (+ (* dx dx) (* dy dy) (* (- z2 z1) (- z2 z1))))
        angle (Math/atan2 (- dx) dy)]
    (mesh id :cylinder
          {:radius-top radius :radius-bottom radius :height length :radial-segments 8}
          color
          [(/ (+ x1 x2) 2) (/ (+ y1 y2) 2) (/ (+ z1 z2) 2)]
          :rotation [0 0 angle])))

(defn sphere [id color position radius & {:keys [scale]}]
  (mesh id :sphere {:radius radius :width-segments 20 :height-segments 14}
        color position :scale (or scale [1 1 1])))

(defn box [id color position size & {:keys [rotation]}]
  (mesh id :box {:size size} color position :rotation (or rotation [0 0 0])))

(defn cylinder [id color position radius height & {:keys [rotation radius-top radial-segments scale]}]
  (mesh id :cylinder
        {:radius-top (or radius-top radius) :radius-bottom radius
         :height height :radial-segments (or radial-segments 20)}
        color position :rotation (or rotation [0 0 0]) :scale (or scale [1 1 1])))

(defn cone [id color position radius height & {:keys [rotation]}]
  (mesh id :cone
        {:radius-top 0 :radius-bottom radius :height height :radial-segments 20}
        color position :rotation (or rotation [0 0 0])))

(defn torus [id color position radius tube & {:keys [rotation arc scale]}]
  (mesh id :torus
        (cond-> {:radius radius :tube tube :radial-segments 10 :tubular-segments 32}
          (some? arc) (assoc :arc arc))
        color position :rotation (or rotation [0 0 0]) :scale (or scale [1 1 1])))

(defn circle [id color position radius & {:keys [scale]}]
  (mesh id :circle {:radius radius :segments 32} color position
        :scale (or scale [1 1 1])))

(defn star [id color position outer inner & {:keys [rotation scale points]}]
  (mesh id :star
        {:outer-radius outer :inner-radius inner :points (or points 5) :depth 0.12}
        color position :rotation (or rotation [0 0 0]) :scale (or scale [1 1 1])))

(defn arrow [id color position & {:keys [scale]}]
  (group id position
         [(beam (str id "-shaft") color [-0.8 0 0] [0.45 0 0] 0.09)
          (cone (str id "-head") color [0.67 0 0] 0.26 0.52
                :rotation [0 0 (- (/ pi 2))])]
         :scale (or scale [1 1 1])))

(defn person [id position color & {:keys [scale skirt? wave?]}]
  (let [body (if skirt?
               (cone (str id "-body") color [0 -0.35 0] 0.58 1.25)
               (cylinder (str id "-body") color [0 -0.35 0] 0.38 1.2 :radius-top 0.3))
        right-arm (group (str id "-right-arm") [0.38 0.05 0]
                         [(beam (str id "-right-arm-beam") color [0 0 0] [0.55 -0.45 0] 0.1)])
        arm (if wave?
              (animate right-arm [[0 {}]
                                  [(/ duration-ms 2) {:rotation [0 0 -0.75]}]
                                  [duration-ms {}]])
              right-arm)]
    (group id position
           [(sphere (str id "-head") "#f2b58d" [0 0.72 0] 0.38 :scale [1 1 0.9])
            (sphere (str id "-hair") "#4b3428" [0 0.91 -0.03] 0.39 :scale [1 0.55 0.9])
            body
            (beam (str id "-left-arm") color [-0.35 0.05 0] [-0.75 -0.55 0] 0.1)
            arm
            (beam (str id "-left-leg") "#34495e" [-0.18 -0.9 0] [-0.32 -1.65 0] 0.11)
            (beam (str id "-right-leg") "#34495e" [0.18 -0.9 0] [0.32 -1.65 0] 0.11)
            (circle (str id "-eye-left") "#263238" [-0.13 0.75 0.34] 0.035)
            (circle (str id "-eye-right") "#263238" [0.13 0.75 0.34] 0.035)]
           :scale (or scale [1 1 1]))))

(defn flower [id position petal-color]
  (let [petals (for [index (range 6)
                     :let [angle (* index (/ (* 2 pi) 6))]]
                 (sphere (str id "-petal-" index) petal-color
                         [(* 0.55 (Math/cos angle)) (* 0.55 (Math/sin angle)) 0]
                         0.42 :scale [1 1 0.45]))]
    (bob (group id position
                [(beam (str id "-stem") "#2e7d32" [0 -1.55 0] [0 0 0] 0.09)
                 (sphere (str id "-leaf-left") "#43a047" [-0.28 -0.85 0] 0.28 :scale [1.4 0.55 0.35])
                 (sphere (str id "-leaf-right") "#43a047" [0.28 -1.15 0] 0.28 :scale [1.4 0.55 0.35])
                 petals
                 (sphere (str id "-center") "#f9c74f" [0 0 0.18] 0.34 :scale [1 1 0.5])]))))

(defn sun [id position color]
  (let [rays (for [index (range 8)
                   :let [angle (* index (/ (* 2 pi) 8))
                         x1 (* 0.85 (Math/cos angle))
                         y1 (* 0.85 (Math/sin angle))
                         x2 (* 1.25 (Math/cos angle))
                         y2 (* 1.25 (Math/sin angle))]]
               (beam (str id "-ray-" index) color [x1 y1 0] [x2 y2 0] 0.055))]
    (spin (group id position
                 [(sphere (str id "-core") color [0 0 0] 0.68 :scale [1 1 0.45]) rays])
          :axis :z)))

(defn eye [id position]
  (animate
   (group id position
          [(sphere (str id "-white") "#ffffff" [0 0 0] 0.72 :scale [1 0.58 0.35])
           (circle (str id "-iris") "#5b8def" [0 0 0.27] 0.3 :scale [1 1 1])
           (circle (str id "-pupil") "#17202a" [0 0 0.29] 0.14)
           (circle (str id "-glint") "#ffffff" [0.08 0.09 0.3] 0.045)])
   [[0 {}] [1000 {}]
    [1150 {:scale [1 0.08 1]}]
    [1300 {}] [duration-ms {}]]))

(defn heart [id position color scale]
  (pulse
   (group id position
          [(sphere (str id "-left") color [-0.28 0.25 0] 0.48 :scale [1 1 0.55])
           (sphere (str id "-right") color [0.28 0.25 0] 0.48 :scale [1 1 0.55])
           (cone (str id "-point") color [0 -0.35 0] 0.68 0.95 :rotation [0 0 pi])]
          :scale scale)))

(defn crown [id position]
  (bob (group id position
              [(box (str id "-base") "#f4b942" [0 -0.35 0] [1.8 0.38 0.55])
               (cone (str id "-point-left") "#f4b942" [-0.65 0.15 0] 0.36 0.95)
               (cone (str id "-point-middle") "#f4b942" [0 0.35 0] 0.4 1.25)
               (cone (str id "-point-right") "#f4b942" [0.65 0.15 0] 0.36 0.95)
               (sphere (str id "-jewel-left") "#e63946" [-0.65 0.67 0.1] 0.12)
               (sphere (str id "-jewel-middle") "#457b9d" [0 1.02 0.1] 0.14)
               (sphere (str id "-jewel-right") "#e63946" [0.65 0.67 0.1] 0.12)])))

(defn bread [id position]
  (bob (group id position
              [(sphere (str id "-loaf") "#c97b3d" [0 0 0] 1.0 :scale [1.45 0.78 0.62])
               (beam (str id "-score-1") "#f2c48d" [-0.65 0.35 0.58] [-0.35 -0.05 0.62] 0.055)
               (beam (str id "-score-2") "#f2c48d" [0 0.48 0.62] [0.3 0.05 0.64] 0.055)
               (beam (str id "-score-3") "#f2c48d" [0.62 0.35 0.58] [0.9 -0.05 0.55] 0.055)])))

(defn calendar [id position]
  (bob (group id position
              [(box (str id "-page") "#f8f9fa" [0 0 0] [2.1 1.8 0.25])
               (box (str id "-header") "#e76f51" [0 0.58 0.15] [2.1 0.55 0.12])
               (torus (str id "-ring-left") "#495057" [-0.55 0.98 0] 0.16 0.045)
               (torus (str id "-ring-right") "#495057" [0.55 0.98 0] 0.16 0.045)
               (star (str id "-star") "#f4b942" [0 -0.25 0.22] 0.55 0.24)]
              :rotation [0 0 -0.08])))

(defn train [id position]
  (animate
   (group id position
          [(box (str id "-body") "#e63946" [-0.35 -0.15 0] [2.1 0.85 0.8])
           (box (str id "-cab") "#457b9d" [0.85 0.35 0] [0.85 1.25 0.8])
           (box (str id "-window") "#caf0f8" [0.88 0.55 0.43] [0.5 0.42 0.08])
           (cylinder (str id "-chimney") "#263238" [-0.85 0.65 0] 0.18 0.75)
           (torus (str id "-wheel-left") "#263238" [-0.85 -0.72 0.42] 0.3 0.1)
           (torus (str id "-wheel-right") "#263238" [0.65 -0.72 0.42] 0.3 0.1)
           (beam (str id "-track") "#6c757d" [-1.8 -1.08 0] [1.8 -1.08 0] 0.06)])
   [[0 {:position [-0.35 0 0]}]
    [(/ duration-ms 2) {:position [0.35 0 0]}]
    [duration-ms {:position [-0.35 0 0]}]]))

(defn normalize-numbers [value]
  (walk/postwalk
   (fn [item]
     (if (and (double? item)
              (Double/isFinite (double item))
              (== item (Math/rint (double item)))
              (<= Long/MIN_VALUE item Long/MAX_VALUE))
       (long item)
       item))
   value))

(defn scene [background objects]
  (normalize-numbers
   {:version 1
    :duration-ms duration-ms
    :background background
    :camera-position [0 0 10]
    :camera-look-at [0 0 0]
    :objects (vec (flatten objects))}))

(def scenes
  {"papa" (scene "#e8f4ff"
                 [(bob (group "papa-family" [0 0.35 0]
                              [(person "papa-adult" [-0.65 0 0] "#457b9d" :wave? true)
                               (person "papa-child" [0.85 -0.55 0.2] "#f4a261" :scale [0.62 0.62 0.62])]
                              :scale [0.9 0.9 0.9]))])
   "bébé" (scene "#fff0f6"
                 [(bob (group "baby" [-0.35 0.1 0]
                              [(person "baby-body" [0 0 0] "#f72585" :scale [0.78 0.78 0.78])
                               (group "baby-rattle" [0.85 0.35 0]
                                      [(beam "baby-rattle-handle" "#8ecae6" [0 -0.65 0] [0 0.25 0] 0.07)
                                       (sphere "baby-rattle-top" "#ffb703" [0 0.48 0] 0.28)])
                               (heart "baby-heart" [-0.95 0.75 0] "#ef476f" [0.45 0.45 0.45])]))])
   "tulipe" (scene "#eefbf2" [(flower "tulipe-flower" [0 0.45 0] "#e63946")])
   "diamant" (scene "#e9f7ff"
                    [(pulse (spin (mesh "diamant-gem" :octahedron {:radius 1.35 :detail 0}
                                        "#48cae4" [0 0 0]
                                        :scale [1 1.25 1] :metalness 0.35 :roughness 0.2)
                                   :axis :y)
                            :amount 1.08)
                     (star "diamant-sparkle-left" "#ffffff" [-1.65 1.25 0] 0.28 0.12)
                     (star "diamant-sparkle-right" "#ffffff" [1.55 -1.1 0] 0.22 0.1)])
   "camion" (scene "#eef6ff"
                   [(animate (group "camion-truck" [0 0.15 0]
                                    [(box "camion-cargo" "#e76f51" [-0.55 0.35 0] [2.2 1.45 1.0])
                                     (box "camion-cab" "#457b9d" [1.05 -0.05 0.05] [1.05 1.15 1.0])
                                     (box "camion-hood" "#457b9d" [1.75 -0.5 0.05] [0.55 0.45 1.0])
                                     (box "camion-windshield" "#caf0f8" [1.15 0.25 0.56] [0.65 0.45 0.08])
                                     (torus "camion-wheel-left" "#263238" [-1.1 -0.75 0.55] 0.32 0.11)
                                     (torus "camion-wheel-middle" "#263238" [0.35 -0.75 0.55] 0.32 0.11)
                                     (torus "camion-wheel-right" "#263238" [1.45 -0.75 0.55] 0.32 0.11)
                                     (circle "camion-hub-left" "#adb5bd" [-1.1 -0.75 0.66] 0.12)
                                     (circle "camion-hub-middle" "#adb5bd" [0.35 -0.75 0.66] 0.12)
                                     (circle "camion-hub-right" "#adb5bd" [1.45 -0.75 0.66] 0.12)
                                     (circle "camion-headlight" "#ffd166" [2.0 -0.4 0.56] 0.12)
                                     (beam "camion-road" "#6c757d" [-2.4 -1.15 0] [2.4 -1.15 0] 0.06)])
                            [[0 {:position [-0.35 0.15 0]}]
                             [(/ duration-ms 2) {:position [0.35 0.15 0]}]
                             [duration-ms {:position [-0.35 0.15 0]}]])])
   "gare" (scene "#edf6ff" [(train "gare-train" [0 0.25 0])
                            (box "gare-platform" "#adb5bd" [0 -1.25 0] [4.6 0.25 1.4])])
   "famille" (scene "#fff4e6"
                    [(bob (group "famille-group" [0 0.45 0]
                                 [(person "famille-parent-left" [-1.25 0 0] "#6d597a" :scale [0.78 0.78 0.78])
                                  (person "famille-parent-right" [1.25 0 0] "#457b9d" :skirt? true :scale [0.78 0.78 0.78])
                                  (person "famille-child" [0 -0.55 0.2] "#f4a261" :scale [0.52 0.52 0.52])]))])
   "vallée" (scene "#e8f4ff"
                   [(cone "vallee-mountain-left" "#6c757d" [-1.25 -0.35 0] 1.35 2.8)
                    (cone "vallee-mountain-right" "#495057" [1.25 -0.35 0] 1.35 2.8)
                    (sphere "vallee-hill" "#52b788" [0 -0.85 0.2] 1.0 :scale [1.25 0.55 0.6])
                    (animate (group "vallee-cloud" [0 1.45 0]
                                    [(sphere "vallee-cloud-left" "#ffffff" [-0.45 0 0] 0.42)
                                     (sphere "vallee-cloud-middle" "#ffffff" [0 0.18 0] 0.55)
                                     (sphere "vallee-cloud-right" "#ffffff" [0.48 0 0] 0.4)])
                             [[0 {:position [-0.5 1.45 0]}]
                              [(/ duration-ms 2) {:position [0.5 1.45 0]}]
                              [duration-ms {:position [-0.5 1.45 0]}]])])
   "salut" (scene "#fff3e8"
                  [(animate (group "salut-hand" [0 -0.15 0]
                                   [(sphere "salut-palm" "#f2b58d" [0 -0.35 0] 0.72 :scale [0.85 1 0.42])
                                    (beam "salut-finger-1" "#f2b58d" [-0.45 0.1 0] [-0.55 1.25 0] 0.13)
                                    (beam "salut-finger-2" "#f2b58d" [-0.15 0.25 0] [-0.18 1.55 0] 0.13)
                                    (beam "salut-finger-3" "#f2b58d" [0.15 0.25 0] [0.2 1.5 0] 0.13)
                                    (beam "salut-finger-4" "#f2b58d" [0.43 0.1 0] [0.58 1.2 0] 0.13)
                                    (beam "salut-thumb" "#f2b58d" [-0.5 -0.35 0] [-1.05 0.05 0] 0.15)])
                            [[0 {:rotation [0 0 -0.18]}]
                             [(/ duration-ms 2) {:rotation [0 0 0.22]}]
                             [duration-ms {:rotation [0 0 -0.18]}]])])
   "zèbre" (scene "#f4f7f5"
                  [(bob (group "zebre" [0 -0.05 0]
                               [(sphere "zebre-body" "#f8f9fa" [-0.25 0 0] 0.9 :scale [1.45 0.75 0.6])
                                (sphere "zebre-head" "#f8f9fa" [1.05 0.65 0] 0.52 :scale [0.8 1 0.65])
                                (cone "zebre-ear-left" "#f8f9fa" [0.85 1.25 0] 0.16 0.55)
                                (cone "zebre-ear-right" "#f8f9fa" [1.25 1.25 0] 0.16 0.55)
                                (beam "zebre-leg-left" "#343a40" [-0.85 -0.45 0] [-0.9 -1.55 0] 0.11)
                                (beam "zebre-leg-right" "#343a40" [0.35 -0.45 0] [0.4 -1.55 0] 0.11)
                                (box "zebre-stripe-1" "#343a40" [-0.75 0.05 0.56] [0.16 1.05 0.08] :rotation [0 0 -0.25])
                                (box "zebre-stripe-2" "#343a40" [-0.25 0.05 0.62] [0.16 1.15 0.08] :rotation [0 0 -0.25])
                                (box "zebre-stripe-3" "#343a40" [0.25 0.05 0.56] [0.16 1.05 0.08] :rotation [0 0 -0.25])
                                (box "zebre-mane" "#343a40" [0.75 1.05 -0.05] [0.18 0.85 0.3] :rotation [0 0 -0.35])
                                (circle "zebre-eye" "#17202a" [1.25 0.78 0.36] 0.055)]))])
   "chat" (scene "#fff4e6"
                 [(bob (group "chat" [0 -0.1 0]
                              [(sphere "chat-body" "#e89b4a" [-0.35 -0.45 0] 0.85 :scale [1 1.1 0.65])
                               (sphere "chat-head" "#e89b4a" [0.45 0.55 0] 0.72 :scale [1 0.9 0.65])
                               (cone "chat-ear-left" "#e89b4a" [0.05 1.25 0] 0.28 0.65)
                               (cone "chat-ear-right" "#e89b4a" [0.85 1.25 0] 0.28 0.65)
                               (circle "chat-eye-left" "#263238" [0.2 0.65 0.47] 0.07 :scale [0.65 1 1])
                               (circle "chat-eye-right" "#263238" [0.7 0.65 0.47] 0.07 :scale [0.65 1 1])
                               (cone "chat-nose" "#e63946" [0.45 0.4 0.5] 0.09 0.16 :rotation [0 0 pi])
                               (animate (group "chat-tail" [-1.05 -0.55 0]
                                               [(beam "chat-tail-beam" "#e89b4a" [0 0 0] [-0.65 0.65 0] 0.13)])
                                        [[0 {}] [(/ duration-ms 2) {:rotation [0 0 0.55]}] [duration-ms {}]])]))])
   "jour" (scene "#dff3ff"
                 [(animate (sun "jour-sun" [0 -0.25 0] "#f9c74f")
                           [[0 {:position [0 -0.85 0]}]
                            [(/ duration-ms 2) {:position [0 0.65 0]}]
                            [duration-ms {:position [0 -0.85 0]}]])
                  (sphere "jour-hill-left" "#52b788" [-1.25 -1.35 0] 1.25 :scale [1.4 0.55 0.6])
                  (sphere "jour-hill-right" "#40916c" [1.25 -1.35 0] 1.25 :scale [1.4 0.55 0.6])])
   "maman" (scene "#fff0f6"
                  [(bob (group "maman-group" [0 0.35 0]
                               [(person "maman-adult" [-0.55 0 0] "#9b5de5" :skirt? true :scale [0.9 0.9 0.9])
                                (person "maman-child" [0.95 -0.55 0.2] "#f15bb5" :scale [0.58 0.58 0.58])
                                (heart "maman-heart" [0.25 1.25 0] "#ef476f" [0.5 0.5 0.5])]))])
   "non" (scene "#fff1f1"
                [(pulse (group "non-sign" [0 0 0]
                               [(torus "non-circle" "#d00000" [0 0 0] 1.25 0.17)
                                (box "non-slash" "#d00000" [0 0 0.05] [2.25 0.25 0.18] :rotation [0 0 (/ pi -4)])]))])
   "gnome" (scene "#eef7ff"
                  [(bob (group "gnome" [0 -0.05 0]
                               [(sphere "gnome-body" "#2a9d8f" [0 -0.85 0] 0.75 :scale [1 1.1 0.65])
                                (sphere "gnome-face" "#f2b58d" [0 0.15 0] 0.55 :scale [1 1 0.7])
                                (cone "gnome-beard" "#f8f9fa" [0 -0.45 0.25] 0.58 1.1 :rotation [0 0 pi])
                                (cone "gnome-hat" "#457b9d" [0 1.05 0] 0.72 1.65 :rotation [0 0 -0.18])
                                (circle "gnome-eye-left" "#263238" [-0.18 0.25 0.4] 0.045)
                                (circle "gnome-eye-right" "#263238" [0.18 0.25 0.4] 0.045)
                                (sphere "gnome-nose" "#e76f51" [0 0.05 0.48] 0.13)]))])
   "lune" (scene "#e9edff"
                 [(bob (group "lune-moon" [-0.25 0 0]
                              [(sphere "lune-disc" "#ffd166" [0 0 0] 1.25 :scale [1 1 0.35])
                               (sphere "lune-cutout" "#e9edff" [0.52 0.25 0.42] 1.05 :scale [1 1 0.35])]
                              :rotation [0 0 -0.25])
                        :turn -0.12)
                  (pulse (star "lune-star-left" "#ffd166" [1.45 1.1 0] 0.32 0.14))
                  (star "lune-star-right" "#ffd166" [1.55 -0.85 0] 0.22 0.1)])
   "rouge" (scene "#fff1f1"
                  [(pulse (group "rouge-drop" [0 -0.15 0]
                                 [(sphere "rouge-drop-body" "#d00000" [0 -0.25 0] 0.95 :scale [1 1 0.55])
                                  (cone "rouge-drop-top" "#d00000" [0 0.85 0] 0.68 1.35)])
                          :amount 1.1)
                   (circle "rouge-swatch-left" "#ef476f" [-1.65 -1.25 0] 0.28)
                   (circle "rouge-swatch-right" "#9d0208" [1.65 -1.25 0] 0.28)])
   "yeux" (scene "#eef4ff" [(eye "yeux-left" [-1.05 0 0]) (eye "yeux-right" [1.05 0 0])])
   "week-end" (scene "#fff7e6" [(calendar "week-end-calendar" [0 0 0])
                                 (star "week-end-star" "#f4b942" [1.55 1.25 0] 0.35 0.15)])
   "huit" (scene "#f3edff"
                 [(spin (group "huit-number" [0 0 0]
                               [(torus "huit-loop-top" "#7b2cbf" [0 0.65 0] 0.68 0.2)
                                (torus "huit-loop-bottom" "#7b2cbf" [0 -0.65 0] 0.82 0.2)])
                       :axis :y)])
   "ici" (scene "#eaf7ff"
                [(bob (group "ici-pin" [0 0.25 0]
                             [(sphere "ici-pin-head" "#e63946" [0 0.45 0] 0.9 :scale [1 1 0.55])
                              (cone "ici-pin-point" "#e63946" [0 -0.65 0] 0.65 1.35 :rotation [0 0 pi])
                              (circle "ici-pin-center" "#ffffff" [0 0.45 0.51] 0.32)])
                      :height 0.35)
                 (torus "ici-ground" "#90e0ef" [0 -1.45 0] 0.85 0.06 :scale [1 0.35 1])])
   "jou" (scene "#fff4e6"
                [(spin (group "jou-yo-yo" [0 -0.25 0]
                              [(torus "jou-ring-front" "#f72585" [0 0 0.32] 0.85 0.2)
                               (torus "jou-ring-back" "#7209b7" [0 0 -0.32] 0.85 0.2)
                               (cylinder "jou-axis" "#ffb703" [0 0 0] 0.28 0.75 :rotation [(/ pi 2) 0 0])
                               (beam "jou-string" "#6c757d" [0 0.85 0] [0 2.0 0] 0.035)])
                      :axis :z)])
   "été" (scene "#e8f7ff"
                [(sun "ete-sun" [-1.1 0.65 0] "#f9c74f")
                 (bob (group "ete-ice-cream" [0.85 -0.35 0]
                             [(cone "ete-cone" "#d89c60" [0 -0.75 0] 0.55 1.45 :rotation [0 0 pi])
                              (sphere "ete-scoop-pink" "#ff8fab" [-0.28 0.15 0] 0.55)
                              (sphere "ete-scoop-cream" "#fff3cd" [0.3 0.18 0] 0.55)
                              (sphere "ete-scoop-top" "#ffb703" [0 0.68 0] 0.48)]))])
   "peu" (scene "#f5f7fa"
                [(pulse (sphere "peu-one" "#f9c74f" [0 0 0] 0.38) :amount 1.25)
                 (torus "peu-ring-inner" "#adb5bd" [0 0 0] 0.85 0.035)
                 (torus "peu-ring-outer" "#dee2e6" [0 0 0] 1.35 0.035)])
   "beau" (scene "#fff9e8"
                 [(pulse (spin (star "beau-star" "#f4b942" [0 0.45 0] 1.25 0.55)
                               :axis :z))
                  (cylinder "beau-pedestal" "#adb5bd" [0 -1.25 0] 0.85 0.45)
                  (star "beau-sparkle-left" "#e76f51" [-1.55 1.2 0] 0.25 0.1)
                  (star "beau-sparkle-right" "#e76f51" [1.55 1.2 0] 0.25 0.1)])
   "le" (scene "#eef4ff"
               [(box "le-block-left" "#adb5bd" [-1.25 0 0] [0.85 0.85 0.85])
                (pulse (box "le-block-selected" "#457b9d" [0 0 0] [0.95 0.95 0.95]))
                (box "le-block-right" "#adb5bd" [1.25 0 0] [0.85 0.85 0.85])
                (animate (arrow "le-arrow" "#e63946" [0 -1.35 0.4])
                         [[0 {:position [-0.35 -1.35 0.4]}]
                          [(/ duration-ms 2) {:position [0.35 -1.35 0.4]}]
                          [duration-ms {:position [-0.35 -1.35 0.4]}]])])
   "père" (scene "#edf6ff"
                 [(bob (group "pere-group" [0 0.35 0]
                              [(person "pere-adult" [-0.65 0 0] "#343a40" :wave? true)
                               (box "pere-tie" "#e63946" [-0.65 -0.05 0.36] [0.16 0.65 0.08] :rotation [0 0 pi])
                               (person "pere-child" [0.9 -0.55 0.2] "#e76f51" :scale [0.6 0.6 0.6])]))])
   "peur" (scene "#f0edff"
                 [(bob (group "peur-ghost" [0 0 0]
                              [(sphere "peur-body" "#f8f9fa" [0 0.25 0] 1.0 :scale [1 1.2 0.55])
                               (sphere "peur-foot-left" "#f8f9fa" [-0.65 -0.85 0] 0.38)
                               (sphere "peur-foot-middle" "#f8f9fa" [0 -0.95 0] 0.38)
                               (sphere "peur-foot-right" "#f8f9fa" [0.65 -0.85 0] 0.38)
                               (circle "peur-eye-left" "#343a40" [-0.3 0.45 0.56] 0.14 :scale [0.8 1.2 1])
                               (circle "peur-eye-right" "#343a40" [0.3 0.45 0.56] 0.14 :scale [0.8 1.2 1])
                               (circle "peur-mouth" "#343a40" [0 -0.05 0.57] 0.18 :scale [0.75 1 1])])
                        :height 0.3)])
   "porte" (scene "#fff4e6"
                  [(circle "porte-light" "#ffd166" [0 0 -0.4] 1.1)
                   (box "porte-frame-left" "#6f4e37" [-1.15 0 0] [0.25 3.0 0.5])
                   (box "porte-frame-right" "#6f4e37" [1.15 0 0] [0.25 3.0 0.5])
                   (box "porte-frame-top" "#6f4e37" [0 1.4 0] [2.55 0.25 0.5])
                   (animate (group "porte-door" [-0.98 0 0.1]
                                   [(box "porte-door-panel" "#457b9d" [0.98 0 0] [1.95 2.65 0.28])
                                    (sphere "porte-knob" "#ffd166" [1.65 0 0.25] 0.12)])
                            [[0 {}] [(/ duration-ms 2) {:rotation [0 -1.15 0]}] [duration-ms {}]])])
   "pâte" (scene "#fff7e6"
                 [(box "pate-board" "#b8804a" [0 -0.85 0] [3.4 0.35 1.5])
                  (sphere "pate-dough" "#f2d3a0" [0 -0.35 0] 1.0 :scale [1.35 0.48 0.75])
                  (animate (group "pate-rolling-pin" [0 0.65 0.35]
                                  [(cylinder "pate-pin" "#d89c60" [0 0 0] 0.2 1.8 :rotation [0 0 (/ pi 2)])
                                   (beam "pate-handle-left" "#6f4e37" [-0.9 0 0] [-1.35 0 0] 0.1)
                                   (beam "pate-handle-right" "#6f4e37" [0.9 0 0] [1.35 0 0] 0.1)])
                           [[0 {:position [-0.45 0.65 0.35]}]
                            [(/ duration-ms 2) {:position [0.45 0.65 0.35]}]
                            [duration-ms {:position [-0.45 0.65 0.35]}]])])
   "pain" (scene "#fff7e6" [(bread "pain-loaf" [0 0 0])])
   "ange" (scene "#edf6ff"
                 [(bob (group "ange" [0 0.1 0]
                              [(person "ange-person" [0 -0.15 0] "#f8f9fa" :scale [0.85 0.85 0.85])
                               (torus "ange-halo" "#f4b942" [0 1.45 0] 0.48 0.08 :scale [1 0.45 1])
                               (sphere "ange-wing-left" "#caf0f8" [-0.85 0.05 -0.1] 0.65 :scale [1.1 0.45 0.3])
                               (sphere "ange-wing-right" "#caf0f8" [0.85 0.05 -0.1] 0.65 :scale [1.1 0.45 0.3])]))])
   "nom" (scene "#eef4ff"
                [(bob (group "nom-tag" [0 0 0]
                             [(box "nom-card" "#ffffff" [0 0 0] [2.5 1.35 0.22])
                              (torus "nom-ring" "#6c757d" [-0.85 0.82 0] 0.2 0.05)
                              (box "nom-line-1" "#457b9d" [0.15 0.35 0.15] [1.55 0.16 0.06])
                              (box "nom-line-2" "#adb5bd" [0.15 0 0.15] [1.55 0.13 0.06])
                              (box "nom-line-3" "#adb5bd" [-0.15 -0.35 0.15] [1.05 0.13 0.06])
                              (beam "nom-pencil" "#f4b942" [1.0 -0.85 0.3] [1.55 -0.15 0.3] 0.09)])
                        :turn -0.08)])
   "brun" (scene "#f7f1eb"
                 [(circle "brun-swatch-light" "#b8804a" [-1.35 0 0] 0.72)
                  (pulse (circle "brun-swatch-middle" "#6f4e37" [0 0 0.1] 0.9))
                  (circle "brun-swatch-dark" "#3e2c23" [1.35 0 0] 0.72)
                  (beam "brun-brush" "#457b9d" [-1.25 -1.45 0] [1.25 -1.45 0] 0.11)])
   "moi" (scene "#eaf7ff"
                [(person "moi-person" [-0.85 0.25 0] "#457b9d" :scale [0.9 0.9 0.9])
                 (animate (arrow "moi-arrow" "#e63946" [0.85 0.25 0.4] :scale [-1 1 1])
                          [[0 {:position [1.15 0.25 0.4] :scale [-1 1 1]}]
                           [(/ duration-ms 2) {:position [0.55 0.25 0.4] :scale [-1 1 1]}]
                           [duration-ms {:position [1.15 0.25 0.4] :scale [-1 1 1]}]])])
   "toi" (scene "#fff4e6"
                [(person "toi-self" [-1.35 0.2 0] "#6d597a" :scale [0.75 0.75 0.75])
                 (person "toi-other" [1.35 0.2 0] "#457b9d" :scale [0.75 0.75 0.75])
                 (animate (arrow "toi-arrow" "#e63946" [0 0.35 0.5])
                          [[0 {:position [-0.35 0.35 0.5]}]
                           [(/ duration-ms 2) {:position [0.35 0.35 0.5]}]
                           [duration-ms {:position [-0.35 0.35 0.5]}]])])
   "roi" (scene "#fff9e8" [(crown "roi-crown" [0 0.25 0])
                            (cylinder "roi-cushion" "#9b5de5" [0 -1.15 0] 1.25 0.45 :scale [1 1 1])])})

(defn slug [word]
  (-> (Normalizer/normalize word Normalizer$Form/NFD)
      (str/replace #"\p{M}+" "")
      str/lower-case
      (str/replace #"[^a-z0-9]+" "-")
      (str/replace #"(^-|-$)" "")))

(defn sha-256 [bytes]
  (apply str (map #(format "%02x" (bit-and % 0xff))
                  (.digest (MessageDigest/getInstance "SHA-256") bytes))))

(defn digest [value]
  (sha-256 (.getBytes (str value) StandardCharsets/UTF_8)))

(def license
  {:license/id "license-original-word-animation-draft"
   :license/name "Original procedural word animation — review required"
   :attribution "Original geometric art generated for Gaming Learning"
   :usage/rights {:private-use true :review-required true :original-procedural-art true
                  :license "Apache-2.0"}})

(defn animation-asset [word scene]
  (let [scene-digest (digest (pr-str scene))
        id (str "animation-fr-" (slug word) "-" (subs scene-digest 0 12))]
    {:schema/version 1
     :asset/id id
     :asset/kind :animation
     :asset/role :word-hint
     :media/mime "application/vnd.gaming-learning.scene+edn"
     :media/bytes (count (.getBytes (pr-str scene) StandardCharsets/UTF_8))
     :media/sha-256 scene-digest
     :locale "fr-FR"
     :duration-ms duration-ms
     :animation/scene scene
     :license license
     :upload/status :draft}))

(defn escape-xml [value]
  (-> value
      (str/replace "&" "&amp;")
      (str/replace "<" "&lt;")
      (str/replace ">" "&gt;")
      (str/replace "\"" "&quot;")))

(defn first-shape [objects]
  (some (fn [object]
          (if (= :group (:shape object))
            (first-shape (:children object))
            (:shape object)))
        objects))

(defn first-color [objects]
  (some (fn [object]
          (or (:color object)
              (when (= :group (:shape object))
                (first-color (:children object)))))
        objects))

(defn fallback-svg [word scene]
  (let [background (:background scene)
        shape (first-shape (:objects scene))
        color (or (first-color (:objects scene)) "#457b9d")
        icon (case shape
               :sphere (str "<circle cx=\"160\" cy=\"92\" r=\"58\" fill=\"" color "\"/>")
               :torus (str "<circle cx=\"160\" cy=\"92\" r=\"55\" fill=\"none\" stroke=\"" color "\" stroke-width=\"18\"/>")
               :circle (str "<circle cx=\"160\" cy=\"92\" r=\"58\" fill=\"" color "\"/>")
               :cone (str "<path d=\"M160 30 L105 150 L215 150 Z\" fill=\"" color "\"/>")
               :octahedron (str "<path d=\"M160 25 L225 92 L160 160 L95 92 Z\" fill=\"" color "\"/>")
               :star (str "<path d=\"M160 25 L183 75 L238 78 L195 115 L207 170 L160 140 L113 170 L125 115 L82 78 L137 75 Z\" fill=\"" color "\"/>")
               (str "<rect x=\"100\" y=\"35\" width=\"120\" height=\"120\" rx=\"18\" fill=\"" color "\"/>"))]
    (str "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 320 240\" role=\"img\" aria-labelledby=\"title\">\n"
         "<title id=\"title\">" (escape-xml word) "</title>\n"
         "<rect width=\"320\" height=\"240\" rx=\"24\" fill=\"" background "\"/>\n"
         icon "\n"
         "<text x=\"160\" y=\"205\" text-anchor=\"middle\" font-family=\"system-ui,sans-serif\" font-size=\"30\" font-weight=\"700\" fill=\"#17202a\">"
         (escape-xml word) "</text>\n</svg>\n")))

(defn fallback-asset [word scene]
  (let [svg (fallback-svg word scene)
        bytes (.getBytes svg StandardCharsets/UTF_8)
        checksum (sha-256 bytes)
        id (str "image-fr-" (slug word) "-fallback-" (subs checksum 0 12))]
    {:schema/version 1
     :asset/id id
     :asset/kind :image
     :asset/role :word-hint-fallback
     :media/mime "image/svg+xml"
     :media/bytes (count bytes)
     :media/sha-256 checksum
     :media/uri (str "assets/animations/fr/" id ".svg")
     :locale "fr-FR"
     :license license
     :upload/status :draft}))

(defn hint [exercise animation fallback]
  {:hint/id (str "hint-" (:exercise/id exercise) "-word")
   :animation-asset/id (:asset/id animation)
   :audio-asset/id (get-in exercise [:answer-key :reference-answer :audio-asset/id])
   :locale (:locale exercise)
   :caption/i18n {(:locale exercise) {:text (or (get-in exercise [:prompt :word])
                                                (get-in exercise [:prompt :example]))}}
   :static-fallback-asset/id (:asset/id fallback)
   :sync {:master-clock :audio
          :tracks [{:cue/id "word-loop"
                    :start-ms 0
                    :end-ms duration-ms
                    :animation/clip "loop"}]}})

(defn write-fallbacks! [scenes-by-word]
  (let [output-dir (io/file "docs/assets/animations/fr")]
    (.mkdirs output-dir)
    (doseq [file (file-seq output-dir)
            :when (and (.isFile file)
                       (str/starts-with? (.getName file) "image-fr-")
                       (str/ends-with? (.getName file) ".svg"))]
      (io/delete-file file))
    (doseq [[word scene] scenes-by-word]
      (let [asset (fallback-asset word scene)
            file (io/file "docs" (:media/uri asset))]
        (spit file (fallback-svg word scene))))
    (spit (io/file output-dir "LICENSE.md")
          (str "# Original procedural word animations\n\n"
               "The Three.js scenes and simplified SVG fallbacks are original geometric art generated "
               "by `scripts/generate_word_animations.clj`. They contain no downloaded models, textures, "
               "or fonts. They remain draft until French and accessibility review.\n\n"
               "The renderer uses Three.js 0.180.0 (MIT); its license is distributed at "
               "`docs/assets/three-LICENSE.txt`. Scene descriptors, checksums, captions, fallbacks, "
               "and review status are embedded in `docs/packs/french-foundations.edn`.\n"))))

(defn -main [& [pack-path]]
  (let [pack-file (io/file (or pack-path "docs/packs/french-foundations.edn"))
        original (slurp pack-file)
        current (edn/read-string original)
        exercises (:exercises current)
        words (keep #(or (get-in % [:prompt :word]) (get-in % [:prompt :example]))
                    exercises)
        missing (remove #(contains? scenes %) (distinct words))]
    (when (seq missing)
      (throw (ex-info "Missing word scenes" {:words missing})))
    (let [scenes-by-word (into {} (map (fn [word] [word (get scenes word)]) (distinct words)))
          animations (into {} (map (fn [[word scene]]
                                     [word (animation-asset word scene)])
                                   scenes-by-word))
          fallbacks (into {} (map (fn [[word scene]]
                                    [word (fallback-asset word scene)])
                                  scenes-by-word))
          hints (mapv (fn [exercise]
                        (if-let [word (or (get-in exercise [:prompt :word])
                                          (get-in exercise [:prompt :example]))]
                          [(hint exercise (get animations word) (get fallbacks word))]
                          (:hints exercise)))
                      exercises)
          with-hints (pack/replace-key-values original :hints hints)
          new-assets (mapcat (fn [word]
                               [(get animations word) (get fallbacks word)])
                             (distinct words))
          updated (pack/replace-assets with-hints
                                       (fn [asset]
                                         (not (or (= :animation (:asset/kind asset))
                                                  (= :word-hint-fallback (:asset/role asset)))))
                                       new-assets)]
      (write-fallbacks! scenes-by-word)
      (spit pack-file updated)
      (println {:exercises (count hints)
                :animated-exercises (count words)
                :unique-words (count scenes-by-word)
                :animation-assets (count animations)
                :fallback-assets (count fallbacks)
                :pack (str pack-file)}))))
