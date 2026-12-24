(ns learning.session)

(defn start []
  {:lesson-index 0
   :exercise-index 0
   :answers {}
   :selected-choice nil
   :answered? false
   :lesson-complete? false})

(defn current-lesson [pack session]
  (get-in pack [:lessons (:lesson-index session)]))

(defn current-reference [pack session]
  (get-in pack [:lessons (:lesson-index session)
                :exercise-refs (:exercise-index session)]))

(defn current-exercise [pack session]
  (let [reference (current-reference pack session)
        exercise-id (:exercise/id reference)
        version (:exercise/version reference)]
    (some (fn [exercise]
            (when (and (= exercise-id (:exercise/id exercise))
                       (= version (:exercise/version exercise)))
              exercise))
          (:exercises pack))))

(defn- answer-key [exercise]
  [(:exercise/id exercise) (:exercise/version exercise)])

(defn correct-count [pack session]
  (let [lesson (current-lesson pack session)]
    (count
     (filter (fn [reference]
               (get-in session [:answers
                                [(:exercise/id reference)
                                 (:exercise/version reference)]
                                :correct?]))
             (:exercise-refs lesson)))))

(defn lesson-passed? [pack session]
  (let [lesson (current-lesson pack session)
        required (or (get-in lesson [:completion-rule :required-correct])
                     (count (:exercise-refs lesson)))]
    (>= (correct-count pack session) required)))

(defn answer
  ([pack session choice-id]
   (answer pack session choice-id nil nil))
  ([pack session choice-id correct-choice-ids]
   (answer pack session choice-id correct-choice-ids nil))
  ([pack session choice-id correct-choice-ids input-method]
   (let [exercise (current-exercise pack session)]
     (if (or (nil? exercise) (:answered? session) (:lesson-complete? session))
       session
       (let [correct-ids (or correct-choice-ids
                             (get-in exercise [:answer-key :choice-ids]))
             correct? (contains? (set correct-ids) choice-id)]
         (-> session
             (assoc :selected-choice choice-id
                    :answered? true)
             (assoc-in [:answers (answer-key exercise)]
                       (cond-> {:choice/id choice-id :correct? correct?}
                         input-method (assoc :input/method input-method)))))))))

(defn advance [pack session]
  (if-not (:answered? session)
    session
    (let [lesson (current-lesson pack session)
          last? (= (:exercise-index session)
                   (dec (count (:exercise-refs lesson))))]
      (if last?
        (assoc session :lesson-complete? true)
        (-> session
            (update :exercise-index inc)
            (assoc :selected-choice nil
                   :answered? false))))))

(defn restart-lesson [session]
  (assoc (start) :lesson-index (:lesson-index session)))

(defn next-lesson-available? [pack session]
  (< (inc (:lesson-index session)) (count (:lessons pack))))

(defn next-lesson [pack session]
  (if (and (:lesson-complete? session)
           (next-lesson-available? pack session))
    (assoc (start) :lesson-index (inc (:lesson-index session)))
    session))
