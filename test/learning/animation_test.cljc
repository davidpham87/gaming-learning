(ns learning.animation-test
  (:require [clojure.test :refer [deftest is testing]]
            [learning.animation :as animation]
            [learning.schema :as schema]))

(defn sample-scene []
  {:version 1
   :duration-ms 1000
   :background "#ffffff"
   :camera-position [0 0 5]
   :camera-look-at [0 0 0]
   :objects [{:id "gem"
              :shape :octahedron
              :geometry {:radius 1}
              :color "#48cae4"
              :position [0 0 0]
              :rotation [0 0 0]
              :scale [1 1 1]
              :keyframes [{:at-ms 0
                           :position [0 0 0]
                           :rotation [0 0 0]
                           :scale [1 1 1]}
                          {:at-ms 1000
                           :position [0 2 0]
                           :rotation [0 2 0]
                           :scale [2 2 2]}]}]})

(deftest playback-position-is-normalized-and-safe
  (is (zero? (animation/playback-phase nil)))
  (is (zero? (animation/playback-phase {:current-ms 10 :duration-ms 0})))
  (is (zero? (animation/playback-phase {:current-ms 10 :duration-ms nil})))
  (is (zero? (animation/playback-phase {:current-ms -1 :duration-ms 100})))
  (is (= 0.25 (animation/playback-phase {:current-ms 25 :duration-ms 100})))
  (is (= 0.999999 (animation/playback-phase {:current-ms 200 :duration-ms 100}))))

(deftest keyframes-interpolate-smoothly-and-loop
  (let [object (first (:objects (sample-scene)))]
    (is (= [0.0 0.0 0.0] (:position (animation/transform-at object 1000 0))))
    (is (= [0.0 1.0 0.0] (:position (animation/transform-at object 1000 500))))
    (is (= [0.0 0.3125 0.0] (:position (animation/transform-at object 1000 250))))
    (is (= [0.0 0.0 0.0] (:position (animation/transform-at object 1000 1000))))
    (is (= [1.5 1.5 1.5] (:scale (animation/transform-at object 1000 500))))))

(deftest static-objects-keep-their-transform
  (let [object (-> (first (:objects (sample-scene)))
                   (dissoc :keyframes)
                   (assoc :position [1 2 3]))]
    (is (= [1 2 3] (:position (animation/transform-at object 1000 500))))))

(deftest scene-schema-and-semantics-reject-broken-descriptors
  (let [scene (sample-scene)]
    (is (schema/valid? schema/animation-scene scene))
    (is (empty? (animation/scene-errors scene [])))
    (is (not (schema/valid? schema/animation-scene
                            (assoc-in scene [:camera-position] [0 1]))))
    (is (some #(= :animation/duplicate-object-id (:code %))
              (animation/scene-errors
               (assoc-in scene [:objects 0 :children]
                         [(first (:objects scene))]) [])))
    (is (some #(= :animation/invalid-keyframe-order (:code %))
              (animation/scene-errors
               (assoc-in scene [:objects 0 :keyframes]
                         (reverse (get-in scene [:objects 0 :keyframes]))) [])))
    (is (some #(= :animation/invalid-geometry (:code %))
              (animation/scene-errors
               (assoc-in scene [:objects 0 :geometry :radius] 0) [])))
    (is (some #(= :animation/invalid-color (:code %))
              (animation/scene-errors
               (assoc-in scene [:objects 0 :color] "blue") [])))))

(deftest optional-geometry-dimensions-are-finite-and-positive
  (let [star (fn [geometry]
               (assoc-in (sample-scene) [:objects 0]
                         {:id "star" :shape :star :geometry geometry :color "#ff0000"
                          :position [0 0 0] :rotation [0 0 0] :scale [1 1 1]}))]
    (is (some #(= :animation/invalid-geometry (:code %))
              (animation/scene-errors
               (star {:outer-radius 2 :inner-radius 1 :points 5 :depth 0}) [])))
    (is (some #(= :animation/invalid-geometry (:code %))
              (animation/scene-errors
               (star {:outer-radius 2 :inner-radius 1 :points ##Inf :depth 0.12}) [])))
    (is (some #(= :animation/invalid-geometry (:code %))
              (animation/scene-errors
               (-> (sample-scene)
                   (assoc-in [:objects 0 :shape] :torus)
                   (assoc-in [:objects 0 :geometry] {:radius 1 :tube 0.1 :arc -1})) [])))))

(deftest cone-permits-a-zero-top-radius
  (let [scene (assoc-in (sample-scene) [:objects 0]
                        {:id "cone"
                         :shape :cone
                         :geometry {:radius-top 0 :radius-bottom 1 :height 2}
                         :color "#ff0000"
                         :position [0 0 0]
                         :rotation [0 0 0]
                         :scale [1 1 1]})]
    (is (schema/valid? schema/animation-scene scene))
    (is (empty? (animation/scene-errors scene [])))))

(deftest active-cue-resolves-timed-sync-tracks
  (let [tracks [{:cue/id "intro" :start-ms 0 :end-ms 500 :animation/clip "a"}
                {:cue/id "focus" :start-ms 500 :end-ms 1200 :animation/clip "b"}]]
    (is (= "intro" (:cue/id (animation/active-cue tracks 0))))
    (is (= "focus" (:cue/id (animation/active-cue tracks 500))))
    (is (= "focus" (:cue/id (animation/active-cue tracks 1199))))
    (is (nil? (animation/active-cue tracks 1200)))
    (is (nil? (animation/active-cue tracks -1)))))
