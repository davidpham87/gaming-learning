(ns learning.quests)

(def default-quest-size 6)
(def min-time-limit-ms 20000)

(defn lesson-quests
  ([lesson] (lesson-quests lesson default-quest-size))
  ([lesson size]
   (let [refs (vec (:exercise-refs lesson))
         chunk-size (max 1 (or size default-quest-size))
         lid (:lesson/id lesson)]
     (if (empty? refs)
       []
       (->> (partition-all chunk-size refs)
            (map-indexed
             (fn [idx chunk]
               (let [start (* idx chunk-size)
                     items (vec chunk)]
                 {:quest/id (str lid "-q" idx)
                  :quest/index idx
                  :quest/number (inc idx)
                  :quest/start start
                  :quest/end (+ start (count items))
                  :quest/exercise-refs items})))
            vec)))))

(defn- scaled-scoring [scoring quest-count total-count]
  (when scoring
    (let [limit (:time-limit-ms scoring)]
      (if (and limit (pos? total-count))
        (let [raw (quot (* limit quest-count) total-count)]
          (assoc scoring :time-limit-ms (max min-time-limit-ms raw)))
        scoring))))

(defn quest-pack
  ([pack lesson-index quest-index]
   (quest-pack pack lesson-index quest-index default-quest-size))
  ([pack lesson-index quest-index size]
   (let [lesson (get-in pack [:lessons lesson-index])
         quests (lesson-quests lesson size)
         quest (get quests quest-index)]
     (if-not quest
       pack
       (let [refs (:quest/exercise-refs quest)
             total (count (:exercise-refs lesson))
             updated (-> lesson
                         (assoc :exercise-refs refs
                                :completion-rule {:required-correct (count refs)})
                         (cond-> (:scoring lesson)
                           (assoc :scoring
                                  (scaled-scoring (:scoring lesson)
                                                  (count refs)
                                                  total))))]
         (assoc-in pack [:lessons lesson-index] updated))))))

(defn missed-exercise-refs [pack session]
  (let [lesson (get-in pack [:lessons (:lesson-index session)])
        missed-keys (->> (:attempts session)
                         (remove :correct?)
                         (map (fn [a] [(:exercise/id a) (:exercise/version a)]))
                         set)]
    (->> (:exercise-refs lesson)
         (filter (fn [r]
                   (contains? missed-keys
                              [(:exercise/id r) (:exercise/version r)])))
         vec)))

(defn review-pack [pack session]
  (let [lesson (get-in pack [:lessons (:lesson-index session)])
        refs (missed-exercise-refs pack session)]
    (when (seq refs)
      (let [review-lesson (-> lesson
                              (assoc :exercise-refs refs
                                     :retry-on-error? true
                                     :completion-rule
                                     {:required-correct (count refs)})
                              (dissoc :scoring))]
        (assoc pack :lessons [review-lesson])))))
