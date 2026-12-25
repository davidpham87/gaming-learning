(ns learning.session-test
  (:require [clojure.test :refer [deftest is]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [learning.session :as session]))

(def pack
  {:lessons [{:lesson/id "lesson-1"
              :exercise-refs [{:exercise/id "shared" :exercise/version 2 :position 0}
                              {:exercise/id "second" :exercise/version 1 :position 1}]
              :completion-rule {:required-correct 2}}
             {:lesson/id "lesson-2"
              :exercise-refs [{:exercise/id "third" :exercise/version 1 :position 0}]
              :completion-rule {:required-correct 1}}]
   :exercises [{:exercise/id "shared"
                :exercise/version 1
                :answer-key {:choice-ids ["old"]}}
               {:exercise/id "shared"
                :exercise/version 2
                :answer-key {:choice-ids ["new"]}}
               {:exercise/id "second"
                :exercise/version 1
                :answer-key {:choice-ids ["right"]}}
               {:exercise/id "third"
                :exercise/version 1
                :answer-key {:choice-ids ["third-right"]}}]})

(deftest versioned-reference-selects-the-exact-exercise
  (let [initial (session/start)
        exercise (session/current-exercise pack initial)]
    (is (= 2 (:exercise/version exercise)))
    (is (get-in (session/answer pack initial "new")
                [:answers ["shared" 2] :correct?]))
    (is (false? (get-in (session/answer pack initial "old")
                        [:answers ["shared" 2] :correct?])))))

(deftest answers-and-next-are-idempotent
  (let [initial (session/start)
        answered (session/answer pack initial "new")]
    (is (= initial (session/advance pack initial)))
    (is (= answered (session/answer pack answered "old")))
    (is (= answered (session/answer pack answered "new")))))

(deftest alternate-answer-keys-remain-deterministic
  (let [initial (session/start)
        alternate (session/answer pack initial "old" ["old"])
        default (session/answer pack initial "old")]
    (is (true? (get-in alternate [:answers ["shared" 2] :correct?])))
    (is (false? (get-in default [:answers ["shared" 2] :correct?])))
    (is (= "old" (:selected-choice alternate)))))

(deftest voice-answers-record-their-input-method
  (let [initial (session/start)
        voice (session/answer pack initial "new" ["new"] :voice)
        choice (session/answer pack initial "new" ["new"] :choice)
        legacy (session/answer pack initial "new" ["new"])]
    (is (= :voice (get-in voice [:answers ["shared" 2] :input/method])))
    (is (= :choice (get-in choice [:answers ["shared" 2] :input/method])))
    (is (not (contains? (get-in legacy [:answers ["shared" 2]]) :input/method)))))

(deftest progression-scoring-and-restart
  (let [initial (session/start)
        first-answer (session/answer pack initial "new")
        second (session/advance pack first-answer)
        wrong-answer (session/answer pack second "wrong")
        completed (session/advance pack wrong-answer)]
    (is (= 1 (:exercise-index second)))
    (is (nil? (:selected-choice second)))
    (is (false? (:answered? second)))
    (is (:lesson-complete? completed))
    (is (= 1 (session/correct-count pack completed)))
    (is (false? (session/lesson-passed? pack completed)))
    (is (= initial (session/next-lesson pack initial)))
    (let [restarted (session/start)
          first-correct (session/answer pack restarted "new")
          second-correct (session/answer pack (session/advance pack first-correct) "right")
          passed (session/advance pack second-correct)
          following (session/next-lesson pack passed)
          restarted-following (session/restart-lesson following)]
      (is (session/lesson-passed? pack passed))
      (is (= 1 (:lesson-index following)))
      (is (= 0 (:exercise-index following)))
      (is (empty? (:answers following)))
      (is (= 1 (:lesson-index restarted-following)))
      (is (= 0 (:exercise-index restarted-following)))
      (is (empty? (:answers restarted-following)))
      (is (false? (session/next-lesson-available? pack following))))))

(def scored-pack
  {:lessons [{:lesson/id "lesson-scored"
              :playback {:requires-start? true}
              :retry-on-error? true
              :scoring {:correct-points 10
                        :mistake-points -3
                        :completion-bonus 50
                        :time-bonus-per-second 1
                        :time-limit-ms 60000}
              :exercise-refs [{:exercise/id "shared" :exercise/version 2 :position 0}
                              {:exercise/id "second" :exercise/version 1 :position 1}]
              :completion-rule {:required-correct 2}}]
   :exercises (:exercises pack)})

(deftest scored-lesson-starts-only-on-explicit-request
  (let [initial (session/start)
        started (session/start-lesson scored-pack initial 1000)
        ticked (session/tick scored-pack started 11000)]
    (is (= initial (session/answer scored-pack initial "new")))
    (is (:lesson-started? started))
    (is (= :running (:timer-status started)))
    (is (= 60000 (:remaining-ms started)))
    (is (= 61000 (:deadline-ms started)))
    (is (= 60 (session/remaining-seconds started)))
    (is (= started (session/start-lesson scored-pack started 2000)))
    (is (= 50000 (:remaining-ms ticked)))
    (is (= 50 (session/remaining-seconds ticked)))
    (doseq [[milliseconds seconds] [[0 0] [1 1] [999 1] [1000 1]
                                    [1001 2] [60000 60]]]
      (is (= seconds (session/remaining-seconds {:remaining-ms milliseconds}))))))

(deftest retries-preserve-penalties-and-completion-bonuses-apply-once
  (let [started (session/start-lesson scored-pack (session/start) 1000)
        wrong (session/answer scored-pack started "old" nil nil 2000)
        retried (session/retry scored-pack wrong)
        first-correct (session/answer scored-pack retried "new" nil nil 3000)
        second (session/advance scored-pack first-correct 3000)
        second-correct (session/answer scored-pack second "right" nil nil 4500)
        completed (session/advance scored-pack second-correct 4500)]
    (is (= -3 (:score wrong)))
    (is (= 1 (count (:attempts wrong))))
    (is (= wrong (session/advance scored-pack wrong 2000)))
    (is (false? (:answered? retried)))
    (is (nil? (:selected-choice retried)))
    (is (= -3 (:score retried)))
    (is (= 1 (count (:attempts retried))))
    (is (= retried (session/retry scored-pack retried)))
    (is (= 7 (:score first-correct)))
    (is (= 1 (:exercise-index second)))
    (is (= 17 (:score second-correct)))
    (is (= 3 (count (:attempts completed))))
    (is (= [-3 10 10] (map :points/delta (:attempts completed))))
    (is (= 17 (:attempt-points completed)))
    (is (= 50 (:completion-bonus completed)))
    (is (= 56500 (:remaining-ms completed)))
    (is (= 57 (:time-bonus completed)))
    (is (= 124 (:score completed)))
    (is (= :completed (:timer-status completed)))
    (is (session/lesson-passed? scored-pack completed))
    (is (= completed (session/advance scored-pack completed 4500)))
    (is (= completed (session/tick scored-pack completed 99999)))))

(deftest deadline-expires-without-completion-or-time-bonuses
  (let [started (session/start-lesson scored-pack (session/start) 1000)
        wrong (session/answer scored-pack started "old" nil nil 2000)
        expired (session/tick scored-pack wrong 61000)]
    (is (:lesson-complete? expired))
    (is (= :expired (:timer-status expired)))
    (is (= 0 (:remaining-ms expired)))
    (is (= -3 (:score expired)))
    (is (zero? (:completion-bonus expired)))
    (is (zero? (:time-bonus expired)))
    (is (= expired (session/answer scored-pack expired "new" nil nil 61001)))
    (is (= expired (session/advance scored-pack expired 61001)))
    (let [at-deadline (session/answer scored-pack started "new" nil nil 61000)]
      (is (= :expired (:timer-status at-deadline)))
      (is (empty? (:answers at-deadline)))
      (is (zero? (:score at-deadline))))))

(deftest scored-lesson-without-a-time-limit-does-not-expire
  (let [untimed-pack (assoc-in scored-pack [:lessons 0 :scoring]
                               (dissoc (:scoring (first (:lessons scored-pack)))
                                       :time-limit-ms))
        started (session/start-lesson untimed-pack (session/start) 1000)]
    (is (nil? (:deadline-ms started)))
    (is (= started (session/tick untimed-pack started 999999)))
    (is (:answered? (session/answer untimed-pack started "new" nil nil 999999)))))

(defspec answer-score-uses-the-configured-delta 100
  (prop/for-all [correct? gen/boolean
                 correct-points (gen/choose 1 100)
                 mistake-points (gen/choose -100 -1)]
    (let [rule {:correct-points correct-points
                :mistake-points mistake-points
                :completion-bonus 50
                :time-bonus-per-second 1
                :time-limit-ms 60000}
          configured-pack (assoc-in scored-pack [:lessons 0 :scoring] rule)
          started (session/start-lesson configured-pack (session/start) 0)
          answered (session/answer configured-pack started
                                   (if correct? "new" "old") nil nil 1)
          expected (if correct? correct-points mistake-points)]
      (and (= expected (:score answered))
           (= expected (:attempt-points answered))
           (= expected
              (get-in answered [:attempts 0 :points/delta]))))))

(deftest learner-rules-control-scoring-and-timer-independently
  (let [scoring-rules (assoc session/default-learner-rules
                             :scoring? true :timer? false)
        scoring-start (assoc (session/start) :rules scoring-rules)
        started (session/start-lesson pack scoring-start 1000)
        first-answer (session/answer pack started "new" nil nil 2000)
        second (session/advance pack first-answer 2000)
        second-answer (session/answer pack second "wrong" nil nil 3000)
        completed (session/advance pack second-answer 3000)]
    (is (= :untimed (:timer-status started)))
    (is (nil? (:deadline-ms started)))
    (is (= 57 (:score completed)))
    (is (= 50 (:completion-bonus completed)))
    (is (zero? (:time-bonus completed)))
    (is (= scoring-rules (:rules (session/restart-lesson completed)))))
  (let [timer-rules (assoc session/default-learner-rules
                           :scoring? false :timer? true :time-limit-ms 5000)
        timer-start (assoc (session/start) :rules timer-rules)
        started (session/start-lesson pack timer-start 1000)
        first-answer (session/answer pack started "new" nil nil 2000)
        second (session/advance pack first-answer 2000)
        second-answer (session/answer pack second "right" nil nil 3000)
        completed (session/advance pack second-answer 3000)]
    (is (= 6000 (:deadline-ms started)))
    (is (= :completed (:timer-status completed)))
    (is (= 3000 (:remaining-ms completed)))
    (is (zero? (:score completed)))
    (is (zero? (:attempt-points completed)))
    (is (zero? (:completion-bonus completed)))
    (is (zero? (:time-bonus completed)))))

(deftest learner-rule-validation-checks-bounds-and-types
  (is (session/valid-learner-rules? session/default-learner-rules))
  (is (not (session/valid-learner-rules?
            (assoc session/default-learner-rules :correct-points -1))))
  (is (not (session/valid-learner-rules?
            (assoc session/default-learner-rules :mistake-points 1))))
  (is (not (session/valid-learner-rules?
            (assoc session/default-learner-rules :time-limit-ms 999))))
  (is (not (session/valid-learner-rules?
            (assoc session/default-learner-rules :timer? "yes")))))

(defspec learner-rule-score-uses-the-configured-delta 100
  (prop/for-all [correct? gen/boolean
                 correct-points (gen/choose 0 100)
                 mistake-points (gen/choose -100 0)]
    (let [rules (assoc session/default-learner-rules
                       :scoring? true
                       :timer? false
                       :correct-points correct-points
                       :mistake-points mistake-points)
          initial (assoc (session/start) :rules rules)
          answered (session/answer pack initial (if correct? "new" "old"))
          expected (if correct? correct-points mistake-points)]
      (and (= expected (:score answered))
           (= expected (:attempt-points answered))
           (= expected (get-in answered [:attempts 0 :points/delta]))))))

(deftest next-lesson-preserves-rules-and-retry-falls-back-without-seen-set
  (let [rules (assoc session/default-learner-rules :scoring? true)
        initial (assoc (session/start) :rules rules)
        a1 (session/answer pack initial "new")
        a2 (session/advance pack a1)
        a3 (session/answer pack a2 "right")
        done (session/advance pack a3)
        nxt (session/next-lesson pack done)
        legacy-session (dissoc a1 :attempted-keys)
        legacy-retry (session/answer pack (assoc legacy-session :answered? false) "old")]
    (is (= rules (:rules nxt)))
    (is (= 1 (:lesson-index nxt)))
    (is (true? (get-in legacy-retry [:attempts 1 :attempt/retry?])))))

(deftest effective-difficulty-merges-profile-and-exercise-overrides
  (let [p {:difficulty-profiles [{:difficulty/id "hard"
                                  :case-mode :upper
                                  :distractor-count 4
                                  :hint-policy :delayed}]
           :lessons [{:lesson/id "l"
                      :exercise-refs [{:exercise/id "e" :exercise/version 1
                                       :position 0 :difficulty/id "hard"}]}]
           :exercises [{:exercise/id "e" :exercise/version 1
                        :difficulty {:distractor-count 5}}]}
        eff (session/effective-difficulty p (session/start))]
    (is (= :upper (:case-mode eff)))
    (is (= :delayed (:hint-policy eff)))
    (is (= 5 (:distractor-count eff)))))
