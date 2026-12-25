(ns learning.diagnostics-test
  (:require [clojure.test :refer [deftest is]]
            [learning.diagnostics :as diagnostics]
            [learning.session :as session]))

(def pack
  {:content-pack/id "pack-test"
   :content-pack/version 1
   :lessons [{:lesson/id "lesson-scored"
              :playback {:requires-start? true}
              :retry-on-error? true
              :scoring {:correct-points 10
                        :mistake-points -3
                        :completion-bonus 50
                        :time-bonus-per-second 1
                        :time-limit-ms 60000}
              :exercise-refs [{:exercise/id "first" :exercise/version 1 :position 0}
                              {:exercise/id "second" :exercise/version 1 :position 1}]
              :completion-rule {:required-correct 2}}]
   :exercises [{:exercise/id "first"
                :exercise/version 1
                :answer-key {:choice-ids ["right"]}}
               {:exercise/id "second"
                :exercise/version 1
                :answer-key {:choice-ids ["also-right"]}}]})

(defn initial []
  (assoc (session/start) :response-mode :grapheme->sound))

(defn started []
  (session/start-lesson pack
                        (assoc (initial)
                               :run-id "run-1"
                               :run-started-at-ms 1000)
                        1000))

(defn record! [conn previous next now-ms]
  (let [entities (diagnostics/transition-entities pack previous next now-ms)]
    (diagnostics/transact-entities! conn entities)
    entities))

(deftest attempts-retries-and-final-score-are-queryable
  (let [conn (diagnostics/create-conn)
        initial-state (initial)
        started-state (started)
        _ (record! conn initial-state started-state 1000)
        wrong (session/answer pack started-state "wrong" nil :choice 2000)
        wrong-entities (record! conn started-state wrong 2000)
        retried (session/retry pack wrong)
        first-correct (session/answer pack retried "right" nil :voice 3000)
        _ (record! conn retried first-correct 3000)
        second-state (session/advance pack first-correct 3000)
        second-correct (session/answer pack second-state "also-right" nil :choice 4500)
        _ (record! conn second-state second-correct 4500)
        completed (session/advance pack second-correct 4500)
        _ (record! conn second-correct completed 4500)
        overall (diagnostics/overall conn)
        lesson (diagnostics/lesson-summary conn "lesson-scored")
        history (diagnostics/attempt-history conn)
        run (first (diagnostics/recent-runs conn))]
    (is (= 1 (count (:runs wrong-entities))))
    (is (= 1 (count (:attempts wrong-entities))))
    (is (= 1 (:runs overall)))
    (is (= 1 (:completed-runs overall)))
    (is (= 3 (:attempts overall)))
    (is (= 2 (:correct overall)))
    (is (= 1 (:mistakes overall)))
    (is (= 1 (:retries overall)))
    (is (= (/ 2 3) (:accuracy overall)))
    (is (= 124 (:score overall)))
    (is (= 3 (:attempts lesson)))
    (is (= 124 (:best-score lesson)))
    (is (= [3 2 1] (mapv :attempt/number history)))
    (is (= [false true false] (mapv :attempt/retry? (reverse history))))
    (is (= :voice (:attempt/input-method (second history))))
    (is (= :completed (:run/status run)))
    (is (= 124 (:run/score run)))
    (is (= 50 (:run/completion-bonus run)))
    (is (= 57 (:run/time-bonus run)))
    (is (= 1 (count (diagnostics/score-evolution conn))))))

(deftest changing-or-restarting-a-lesson-abandons-only-the-active-run
  (let [conn (diagnostics/create-conn)
        initial-state (initial)
        started-state (started)
        _ (record! conn initial-state started-state 1000)
        wrong (session/answer pack started-state "wrong" nil nil 2000)
        _ (record! conn started-state wrong 2000)
        restarted (session/restart-lesson wrong)
        entities (record! conn wrong restarted 3000)
        run (first (diagnostics/recent-runs conn))]
    (is (nil? (:run-id restarted)))
    (is (= :abandoned (:run/status run)))
    (is (= 3000 (:run/ended-at-ms run)))
    (is (= 1 (count (:runs entities))))
    (is (empty? (:attempts entities)))
    (is (= 1 (:abandoned-runs (diagnostics/overall conn))))
    (is (= 1 (:attempts (diagnostics/overall conn))))))

(deftest expiry-preserves-attempts-but-not-bonuses
  (let [conn (diagnostics/create-conn)
        started-state (started)
        wrong (session/answer pack started-state "wrong" nil nil 2000)
        expired (session/tick pack wrong 61000)
        _ (record! conn started-state expired 61000)
        run (first (diagnostics/recent-runs conn))]
    (is (= :expired (:run/status run)))
    (is (= -3 (:run/score run)))
    (is (zero? (:run/completion-bonus run)))
    (is (zero? (:run/time-bonus run)))
    (is (= 1 (:expired-runs (diagnostics/overall conn))))
    (is (= 1 (:attempts (diagnostics/overall conn))))))

(deftest restoring-the-same-records-is-idempotent
  (let [conn (diagnostics/create-conn)
        started-state (started)
        answered (session/answer pack started-state "right" nil nil 2000)
        entities (diagnostics/transition-entities pack started-state answered 2000)]
    (diagnostics/restore! conn (:runs entities) (:attempts entities))
    (diagnostics/restore! conn (:runs entities) (:attempts entities))
    (is (= 1 (:runs (diagnostics/overall conn))))
    (is (= 1 (:attempts (diagnostics/overall conn))))))

(deftest negative-best-score-and-last-run-past-100-runs-are-preserved
  (let [conn (diagnostics/create-conn)
        neg-run {:run/id "run-neg"
                 :run/lesson-id "lesson-target"
                 :run/status :completed
                 :run/outcome :completed
                 :run/started-at-ms 1000
                 :run/updated-at-ms 2000
                 :run/ended-at-ms 2000
                 :run/score -12
                 :run/attempt-points -12
                 :run/correct-count 0
                 :run/exercise-count 1
                 :run/completion-bonus 0
                 :run/time-bonus 0
                 :run/rules (assoc session/default-learner-rules
                                   :scoring? true)}
        nil-score-run (dissoc (assoc neg-run
                                     :run/id "run-nil-score"
                                     :run/lesson-id "lesson-other")
                              :run/score)
        noise-runs (mapv (fn [i]
                           (assoc neg-run
                                  :run/id (str "noise-" i)
                                  :run/lesson-id "lesson-other"
                                  :run/started-at-ms (+ 3000 i)
                                  :run/updated-at-ms (+ 3000 i)
                                  :run/ended-at-ms (+ 3000 i)
                                  :run/score 10))
                         (range 105))]
    (diagnostics/restore! conn (conj noise-runs neg-run nil-score-run) [])
    (let [summary (diagnostics/lesson-summary conn "lesson-target")
          overall (diagnostics/overall conn)]
      (is (= -12 (:best-score summary)))
      (is (= -12 (:last-score summary)))
      (is (= "run-neg" (get-in summary [:last-run :run/id])))
      (is (= 107 (:scored-completed-runs overall)))
      (is (= 1 (count (:scores-by-rules overall)))))))
