(ns learning.registry
  (:require [learning.math :as math]
            [learning.reading :as reading]))

(defmulti validate-exercise-type
  (fn [exercise-type _pack _opts] exercise-type))

(defmethod validate-exercise-type :default [_ _ _]
  [])

(defmethod validate-exercise-type reading/exercise-type
  [_ pack {:keys [strict?]}]
  (reading/pack-errors pack (boolean strict?)))

(defmethod validate-exercise-type math/exercise-type
  [_ pack {:keys [strict?]}]
  (math/pack-errors pack (boolean strict?)))

(defn validate-pack
  ([pack]
   (validate-pack pack {}))
  ([pack {:keys [exercise-types] :as opts}]
   (let [types (or exercise-types
                   (set (map :exercise/type (:exercises pack))))]
     (vec
      (mapcat #(validate-exercise-type % pack opts)
              (sort-by pr-str types))))))
