(ns learning.session)

(def default-learner-rules
  {:scoring? false
   :timer? false
   :correct-points 10
   :mistake-points -3
   :completion-bonus 50
   :time-bonus-per-second 1
   :time-limit-ms 60000})

(def learner-rule-keys
  [:scoring? :timer? :correct-points :mistake-points :completion-bonus
   :time-bonus-per-second :time-limit-ms])

(defn normalize-rules [rules]
  (merge default-learner-rules (select-keys rules learner-rule-keys)))

(defn valid-learner-rules? [rules]
  (and (boolean? (:scoring? rules))
       (boolean? (:timer? rules))
       (int? (:correct-points rules))
       (<= 0 (:correct-points rules) 10000)
       (int? (:mistake-points rules))
       (<= -10000 (:mistake-points rules) 0)
       (int? (:completion-bonus rules))
       (<= 0 (:completion-bonus rules) 100000)
       (int? (:time-bonus-per-second rules))
       (<= 0 (:time-bonus-per-second rules) 1000)
       (int? (:time-limit-ms rules))
       (<= 1000 (:time-limit-ms rules) 3600000)))

(defn effective-rules [pack session]
  (normalize-rules
   (or (:rules session)
       (when-let [rule (:scoring (get-in pack [:lessons (:lesson-index session)]))]
         (assoc rule
                :scoring? true
                :timer? (some? (:time-limit-ms rule)))))))

(defn scoring-enabled? [pack session]
  (:scoring? (effective-rules pack session)))

(defn timer-enabled? [pack session]
  (:timer? (effective-rules pack session)))

(defn start []
  {:lesson-index 0
   :exercise-index 0
   :answers {}
   :attempts []
   :selected-choice nil
   :answered? false
   :lesson-complete? false
   :lesson-started? false
   :score 0
   :attempt-points 0
   :completion-bonus 0
   :time-bonus 0
   :timer-status :idle
   :remaining-ms nil
   :deadline-ms nil
   :started-at-ms nil
   :completed-at-ms nil
   :rules nil
   :run-id nil
   :run-started-at-ms nil
   :attempted-keys #{}})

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

(defn effective-difficulty [pack session]
  (let [reference (current-reference pack session)
        exercise (current-exercise pack session)
        diff-id (:difficulty/id reference)
        profile (when diff-id
                  (some #(when (= diff-id (:difficulty/id %)) %)
                        (:difficulty-profiles pack)))]
    (merge profile (:difficulty exercise))))

(defn- answer-key [exercise]
  [(:exercise/id exercise) (:exercise/version exercise)])

(defn current-answer [pack session]
  (when-let [exercise (current-exercise pack session)]
    (get-in session [:answers (answer-key exercise)])))

(defn current-correct? [pack session]
  (true? (:correct? (current-answer pack session))))

(defn correct-count [pack session]
  (let [lesson (current-lesson pack session)]
    (count
     (filter (fn [reference]
               (get-in session
                       [:answers
                        [(:exercise/id reference)
                         (:exercise/version reference)]
                        :correct?]))
             (:exercise-refs lesson)))))

(defn lesson-passed? [pack session]
  (let [lesson (current-lesson pack session)
        required (or (get-in lesson [:completion-rule :required-correct])
                     (count (:exercise-refs lesson)))]
    (>= (correct-count pack session) required)))

(defn- scoring [pack session]
  (let [rule (effective-rules pack session)]
    (when (:scoring? rule) rule)))

(defn- timer-rule [pack session]
  (let [rule (effective-rules pack session)]
    (when (:timer? rule) rule)))

(defn timer-running? [session]
  (= :running (:timer-status session)))

(defn remaining-seconds [session]
  (when-let [remaining (:remaining-ms session)]
    (quot (+ remaining 999) 1000)))

(defn- remaining-at [session now-ms]
  (if (and (timer-running? session)
           (some? now-ms)
           (some? (:deadline-ms session)))
    (max 0 (- (:deadline-ms session) now-ms))
    (or (:remaining-ms session) 0)))

(defn- expire-lesson [session now-ms]
  (if (:lesson-complete? session)
    session
    (assoc session
           :lesson-complete? true
           :timer-status :expired
           :remaining-ms 0
           :completion-bonus 0
           :time-bonus 0
           :completed-at-ms now-ms)))

(defn- finish-lesson [pack session now-ms]
  (if (:lesson-complete? session)
    session
    (let [rule (scoring pack session)
          timer (timer-rule pack session)
          remaining (remaining-at session now-ms)
          expired? (and (timer-running? session)
                        (some? (:deadline-ms session))
                        (some? now-ms)
                        (zero? remaining))]
      (if expired?
        (expire-lesson session now-ms)
        (let [completion (get rule :completion-bonus 0)
              time-bonus (if (and rule timer)
                           (* (remaining-seconds {:remaining-ms remaining})
                              (:time-bonus-per-second rule))
                           0)]
          (cond-> (assoc session
                         :lesson-complete? true
                         :completed-at-ms now-ms)
            timer (assoc :timer-status :completed
                         :remaining-ms remaining)
            rule (assoc :timer-status (if timer :completed :untimed)
                        :completion-bonus completion
                        :time-bonus time-bonus
                        :score (+ (:score session) completion time-bonus))))))))

(defn start-lesson
  ([pack session]
   (start-lesson pack session nil))
  ([pack session now-ms]
   (if (:lesson-started? session)
     session
     (let [timer (timer-rule pack session)
           time-limit (:time-limit-ms timer)
           started-at (or now-ms 0)]
       (cond-> (assoc session
                      :lesson-started? true
                      :started-at-ms started-at)
         timer (assoc :timer-status :running
                      :remaining-ms time-limit
                      :deadline-ms (+ started-at time-limit))
         (not timer) (assoc :timer-status :untimed
                            :remaining-ms nil
                            :deadline-ms nil))))))

(defn tick [pack session now-ms]
  (if-not (and (timer-running? session)
               (some? (:deadline-ms session)))
    session
    (let [remaining (remaining-at session now-ms)]
      (if (zero? remaining)
        (expire-lesson session now-ms)
        (assoc session :remaining-ms remaining)))))

(defn- record-attempt [session exercise lesson choice-id correct?
                       input-method now-ms rule delta]
  (let [key (answer-key exercise)
        seen-keys (:attempted-keys session)
        retry? (if (some? seen-keys)
                 (contains? seen-keys key)
                 (boolean
                  (some (fn [prev]
                          (= key (answer-key prev)))
                        (:attempts session))))
        attempt (cond-> {:attempt/number (inc (count (:attempts session)))
                         :attempt/lesson-id (:lesson/id lesson)
                         :attempt/retry? retry?
                         :exercise/id (:exercise/id exercise)
                         :exercise/version (:exercise/version exercise)
                         :choice/id choice-id
                         :correct? correct?}
                  input-method (assoc :input/method input-method)
                  (some? now-ms) (assoc :attempt/at-ms now-ms)
                  rule (assoc :points/delta delta))
        answer-value (cond-> {:choice/id choice-id :correct? correct?}
                       input-method (assoc :input/method input-method)
                       rule (assoc :points/delta delta))]
    (cond-> (-> session
                (assoc :selected-choice choice-id
                       :answered? true
                       :attempts (conj (:attempts session) attempt)
                       :attempted-keys (conj (or seen-keys #{}) key))
                (assoc-in [:answers key] answer-value))
      rule (assoc :score (+ (:score session) delta)
                  :attempt-points (+ (:attempt-points session) delta)))))

(defn answer
  ([pack session choice-id]
   (answer pack session choice-id nil nil nil))
  ([pack session choice-id correct-choice-ids]
   (answer pack session choice-id correct-choice-ids nil nil))
  ([pack session choice-id correct-choice-ids input-method]
   (answer pack session choice-id correct-choice-ids input-method nil))
  ([pack session choice-id correct-choice-ids input-method now-ms]
   (let [exercise (current-exercise pack session)
         lesson (current-lesson pack session)
         requires-start? (get-in lesson [:playback :requires-start?])
         expired? (and (timer-running? session)
                       (some? (:deadline-ms session))
                       (some? now-ms)
                       (>= now-ms (:deadline-ms session)))]
     (cond
       expired?
       (expire-lesson session now-ms)

       (or (nil? exercise)
           (:answered? session)
           (:lesson-complete? session)
           (and requires-start? (not (:lesson-started? session))))
       session

       :else
       (let [correct-ids (or correct-choice-ids
                             (get-in exercise [:answer-key :choice-ids]))
             correct? (contains? (set correct-ids) choice-id)
             rule (scoring pack session)
             delta (if rule
                     (if correct?
                       (:correct-points rule)
                       (:mistake-points rule))
                     0)]
         (record-attempt session exercise lesson choice-id correct?
                         input-method now-ms rule delta))))))

(defn retry [pack session]
  (let [lesson (current-lesson pack session)]
    (if (and (:retry-on-error? lesson)
             (:answered? session)
             (not (current-correct? pack session))
             (not (:lesson-complete? session)))
      (assoc session :selected-choice nil :answered? false)
      session)))

(defn advance
  ([pack session]
   (advance pack session nil))
  ([pack session now-ms]
   (let [lesson (current-lesson pack session)
         retry-blocked? (and (:retry-on-error? lesson)
                             (not (current-correct? pack session)))]
     (if (or (not (:answered? session))
             (:lesson-complete? session)
             retry-blocked?)
       session
       (let [last? (= (:exercise-index session)
                      (dec (count (:exercise-refs lesson))))]
         (if last?
           (finish-lesson pack session now-ms)
           (-> session
               (update :exercise-index inc)
               (assoc :selected-choice nil
                      :answered? false))))))))

(defn restart-lesson [session]
  (assoc (start)
         :lesson-index (:lesson-index session)
         :rules (:rules session)))

(defn next-lesson-available? [pack session]
  (< (inc (:lesson-index session)) (count (:lessons pack))))

(defn next-lesson [pack session]
  (if (and (:lesson-complete? session)
           (next-lesson-available? pack session))
    (assoc (start)
           :lesson-index (inc (:lesson-index session))
           :rules (:rules session))
    session))
