(ns learning.session-test
  (:require [clojure.test :refer [deftest is]]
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
