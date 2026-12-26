(ns learning.math-quests-test
  (:require [clojure.test :refer [deftest is]]
            [learning.math :as math]
            [learning.math-quests :as mq]))

(deftest math-quest-exercises-are-valid-and-gradable
  (doseq [mode [:discovery :challenge]]
    (let [xs (mq/exercises-for-mode mode)]
      (is (= 6 (count xs)))
      (doseq [ex xs]
        (let [ans (get-in ex [:answer-key :numeric])]
          (is (= :correct (:grade/outcome (math/grade-answer ex ans)))))))))

(deftest math-session-handles-retry-and-completion
  (let [s0 (mq/start-session :discovery)
        s-wrong (mq/submit-answer s0 "99")
        s-right (mq/submit-answer s-wrong "3")
        s-next (mq/advance-session s-right)]
    (is (= :incorrect (:feedback s-wrong)))
    (is (= :correct (:feedback s-right)))
    (is (= 1 (:index s-next)))
    (is (= 1 (mq/session-correct-count s-next)))
    (is (= (/ 1 2) (mq/session-accuracy s-next)))))
