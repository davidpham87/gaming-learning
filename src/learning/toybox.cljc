(ns learning.toybox
  (:require [learning.diagnostics :as diagnostics]
            [learning.reading :as reading]))

(defn- asset-map [pack]
  (into {} (map (juxt :asset/id identity) (:assets pack))))

(defn- exercise-toy [assets ex]
  (when-let [hint (some (fn [h]
                          (let [a (get assets (:animation-asset/id h))]
                            (when (= :word-hint (:asset/role a)) [h a])))
                        (:hints ex))]
    (let [[h asset] hint
          fb (get assets (:static-fallback-asset/id h))
          word (reading/prompt-word ex)]
      (when word
        {:toy/id (:asset/id asset)
         :toy/word word
         :toy/exercise-id (:exercise/id ex)
         :toy/asset asset
         :toy/fallback-uri (:media/uri fb)
         :toy/audio-asset-id (get-in ex [:prompt :audio-asset/id])
         :toy/speech-text (reading/prompt-speech-text ex)}))))

(defn pack-toys [pack]
  (let [assets (asset-map pack)]
    (->> (:exercises pack)
         (keep #(exercise-toy assets %))
         (reduce (fn [{:keys [seen items] :as acc} toy]
                   (let [tid (:toy/id toy)
                         eid (:toy/exercise-id toy)]
                     (if-let [idx (get seen tid)]
                       (update-in acc [:items idx :toy/exercise-ids] conj eid)
                       {:seen (assoc seen tid (count items))
                        :items (conj items
                                     (-> toy
                                         (dissoc :toy/exercise-id)
                                         (assoc :toy/exercise-ids #{eid})))})))
                 {:seen {} :items []})
         :items)))

(defn unlocked-toy-ids [toys conn]
  (if (nil? conn)
    #{}
    (let [solved-ids (->> (diagnostics/attempt-history conn 500)
                          (filter :attempt/correct?)
                          (map :attempt/exercise-id)
                          set)]
      (->> toys
           (filter #(some solved-ids (:toy/exercise-ids %)))
           (map :toy/id)
           set))))
