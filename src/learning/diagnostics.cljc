(ns learning.diagnostics
  (:require [datascript.core :as d]
            [learning.session :as session]))

(def schema
  {:run/id {:db/unique :db.unique/identity}
   :run/lesson-id {:db/index true}
   :run/status {:db/index true}
   :attempt/id {:db/unique :db.unique/identity}
   :attempt/run-id {:db/index true}
   :attempt/lesson-id {:db/index true}
   :attempt/exercise-id {:db/index true}
   :attempt/correct? {:db/index true}
   :attempt/retry? {:db/index true}})

(def run-attributes
  [:run/id :run/lesson-id :run/pack-id :run/pack-version :run/status
   :run/outcome :run/started-at-ms :run/updated-at-ms :run/ended-at-ms
   :run/score :run/attempt-points :run/correct-count :run/exercise-count
   :run/completion-bonus :run/time-bonus :run/remaining-ms :run/rules])

(def attempt-attributes
  [:attempt/id :attempt/run-id :attempt/lesson-id :attempt/number
   :attempt/exercise-id :attempt/exercise-version :attempt/choice-id
   :attempt/correct? :attempt/input-method :attempt/response-mode
   :attempt/points-delta :attempt/retry? :attempt/at-ms])

(defn create-conn []
  (d/create-conn schema))

(defn- present [entity]
  (into {} (remove (comp nil? val)) entity))

(defn transact-entities! [conn {:keys [runs attempts]}]
  (d/transact! conn
               (mapv present (concat runs attempts))))

(defn restore! [conn runs attempts]
  (transact-entities! conn {:runs runs :attempts attempts}))

(defn- run-status [state]
  (cond
    (not (:lesson-complete? state)) :in-progress
    (= :expired (:timer-status state)) :expired
    :else :completed))

(defn- run-entity [pack state now-ms]
  (let [lesson (session/current-lesson pack state)
        status (run-status state)
        finished? (not= :in-progress status)]
    {:run/id (:run-id state)
     :run/lesson-id (:lesson/id lesson)
     :run/pack-id (get-in pack [:content-pack/id])
     :run/pack-version (get-in pack [:content-pack/version])
     :run/status status
     :run/outcome (when finished? status)
     :run/started-at-ms (or (:run-started-at-ms state)
                            (:started-at-ms state)
                            now-ms)
     :run/updated-at-ms now-ms
     :run/ended-at-ms (when finished?
                        (or (:completed-at-ms state) now-ms))
     :run/score (:score state)
     :run/attempt-points (:attempt-points state)
     :run/correct-count (session/correct-count pack state)
     :run/exercise-count (count (:exercise-refs lesson))
     :run/completion-bonus (:completion-bonus state)
     :run/time-bonus (:time-bonus state)
     :run/remaining-ms (:remaining-ms state)
     :run/rules (session/effective-rules pack state)}))

(defn abandon-interrupted [run now-ms]
  (if (= :in-progress (:run/status run))
    (assoc run
           :run/status :abandoned
           :run/outcome :abandoned
           :run/updated-at-ms now-ms
           :run/ended-at-ms now-ms)
    run))

(defn- attempt-entity [state run-id attempt now-ms]
  (let [number (:attempt/number attempt)
        earlier (filter #(< (:attempt/number %) number) (:attempts state))
        retry? (boolean
                (some (fn [previous]
                        (and (= (:exercise/id attempt) (:exercise/id previous))
                             (= (:exercise/version attempt)
                                (:exercise/version previous))))
                      earlier))]
    {:attempt/id (str run-id ":" number)
     :attempt/run-id run-id
     :attempt/lesson-id (:attempt/lesson-id attempt)
     :attempt/number number
     :attempt/exercise-id (:exercise/id attempt)
     :attempt/exercise-version (:exercise/version attempt)
     :attempt/choice-id (:choice/id attempt)
     :attempt/correct? (:correct? attempt)
     :attempt/input-method (or (:input/method attempt) :choice)
     :attempt/response-mode (or (:response-mode state) :grapheme->sound)
     :attempt/points-delta (or (:points/delta attempt) 0)
     :attempt/retry? (or (:attempt/retry? attempt) retry?)
     :attempt/at-ms (or (:attempt/at-ms attempt) now-ms)}))

(defn transition-entities [pack previous next now-ms]
  (let [previous-run-id (:run-id previous)
        next-run-id (:run-id next)
        same-run? (and previous-run-id (= previous-run-id next-run-id))
        abandon-previous? (and previous-run-id
                               (not (:lesson-complete? previous))
                               (not= previous-run-id next-run-id))
        previous-run (when abandon-previous?
                       (abandon-interrupted
                        (run-entity pack previous now-ms) now-ms))
        next-run (when next-run-id (run-entity pack next now-ms))
        new-attempts (drop (if same-run? (count (:attempts previous)) 0)
                           (:attempts next))]
    {:runs (vec (cond-> []
                  previous-run (conj previous-run)
                  next-run (conj next-run)))
     :attempts (mapv #(attempt-entity next next-run-id % now-ms) new-attempts)}))

(defn- ratio [numerator denominator]
  (if (pos? denominator) (/ numerator denominator) 0))

(defn overall [conn]
  (let [db (d/db conn)
        runs (count (d/q '[:find ?r :where [?r :run/id]] db))
        completed (count (d/q '[:find ?r :where [?r :run/status :completed]] db))
        expired (count (d/q '[:find ?r :where [?r :run/status :expired]] db))
        abandoned (count (d/q '[:find ?r :where [?r :run/status :abandoned]] db))
        attempts (count (d/q '[:find ?a :where [?a :attempt/id]] db))
        correct (count (d/q '[:find ?a :where [?a :attempt/correct? true]] db))
        retries (count (d/q '[:find ?a :where [?a :attempt/retry? true]] db))
        scores (d/q '[:find ?score
                      :where [?r :run/status :completed]
                             [?r :run/score ?score]] db)
        score (reduce + 0 (map first scores))]
    {:runs runs
     :completed-runs completed
     :expired-runs expired
     :abandoned-runs abandoned
     :attempts attempts
     :correct correct
     :mistakes (- attempts correct)
     :retries retries
     :accuracy (ratio correct attempts)
     :score (or score 0)}))

(defn- pull-runs [db run-ids]
  (map #(d/pull db run-attributes (first %)) run-ids))

(defn- pull-attempts [db attempt-ids]
  (map #(d/pull db attempt-attributes (first %)) attempt-ids))

(defn recent-runs
  ([conn] (recent-runs conn 20))
  ([conn limit]
   (let [db (d/db conn)
         run-ids (d/q '[:find ?r :where [?r :run/id]] db)]
     (->> (pull-runs db run-ids)
          (sort-by :run/started-at-ms #(compare %2 %1))
          (take limit)
          vec))))

(defn attempt-history
  ([conn] (attempt-history conn 50))
  ([conn limit]
   (let [db (d/db conn)
         attempt-ids (d/q '[:find ?a :where [?a :attempt/id]] db)]
     (->> (pull-attempts db attempt-ids)
          (sort-by :attempt/at-ms #(compare %2 %1))
          (take limit)
          vec))))

(defn score-evolution [conn]
  (let [db (d/db conn)
        run-ids (d/q '[:find ?r
                       :where [?r :run/status :completed]
                              [?r :run/id]] db)]
    (->> (pull-runs db run-ids)
         (sort-by :run/started-at-ms)
         vec)))

(defn lesson-summary [conn lesson-id]
  (let [db (d/db conn)
        runs (count (d/q '[:find ?r
                           :in $ ?lesson-id
                           :where [?r :run/lesson-id ?lesson-id]]
                         db lesson-id))
        completed (count (d/q '[:find ?r
                                :in $ ?lesson-id
                                :where [?r :run/lesson-id ?lesson-id]
                                       [?r :run/status :completed]]
                              db lesson-id))
        attempts (count (d/q '[:find ?a
                               :in $ ?lesson-id
                               :where [?a :attempt/lesson-id ?lesson-id]]
                             db lesson-id))
        correct (count (d/q '[:find ?a
                              :in $ ?lesson-id
                              :where [?a :attempt/lesson-id ?lesson-id]
                                     [?a :attempt/correct? true]]
                            db lesson-id))
        retries (count (d/q '[:find ?a
                              :in $ ?lesson-id
                              :where [?a :attempt/lesson-id ?lesson-id]
                                     [?a :attempt/retry? true]]
                            db lesson-id))
        scores (d/q '[:find ?score
                      :in $ ?lesson-id
                      :where [?r :run/lesson-id ?lesson-id]
                             [?r :run/status :completed]
                             [?r :run/score ?score]]
                    db lesson-id)
        best-score (reduce max 0 (map first scores))
        last-run (first (filter #(= lesson-id (:run/lesson-id %))
                                (recent-runs conn 100)))]
    {:lesson-id lesson-id
     :runs runs
     :completed-runs completed
     :attempts attempts
     :correct correct
     :mistakes (- attempts correct)
     :retries retries
     :accuracy (ratio correct attempts)
     :best-score best-score
     :last-score (or (:run/score last-run) 0)
     :last-run last-run}))
