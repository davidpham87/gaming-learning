(ns learning.schema-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [learning.generators :as generators]
            [learning.schema :as schema]))

(defspec localized-text-accepts-valid-values 100
  (prop/for-all [value generators/localized-text]
    (schema/valid? schema/localized-text value)))

(defspec exercise-authoring-and-view-accept-valid-values 100
  (prop/for-all [value generators/exercise]
    (and (schema/valid-exercise-authoring? value)
         (schema/valid-exercise-view? (dissoc value :answer-key :grading)))))

(defspec exercise-view-rejects-answer-keys 100
  (prop/for-all [value generators/exercise]
    (let [view (dissoc value :answer-key :grading)]
      (and (schema/valid-exercise-view? view)
           (not (schema/valid-exercise-view? (assoc view :answer-key {})))))))

(defspec exercise-version-must-be-positive 100
  (prop/for-all [value generators/exercise
                 version (gen/choose -100 0)]
    (not (schema/valid-exercise-authoring?
          (assoc value :exercise/version version)))))

(defspec ledger-entry-accepts-valid-values 100
  (prop/for-all [value generators/ledger-entry]
    (schema/valid-credit-ledger-entry? value)))

(defspec ledger-entry-rejects-zero-delta 100
  (prop/for-all [value generators/ledger-entry]
    (not (schema/valid-credit-ledger-entry?
          (assoc value :entry/delta 0)))))

(defspec ledger-entry-rejects-non-numeric-delta 100
  (prop/for-all [value generators/ledger-entry
                 delta (gen/elements [nil "1" :one])]
    (not (schema/valid-credit-ledger-entry?
          (assoc value :entry/delta delta)))))

(defspec ledger-reward-requires-positive-delta 100
  (prop/for-all [value generators/ledger-entry]
    (not (schema/valid-credit-ledger-entry?
          (assoc value :entry/kind :reward :entry/delta -1)))))

(defspec ledger-reward-requires-session 100
  (prop/for-all [value generators/ledger-entry]
    (not (schema/valid-credit-ledger-entry?
          (assoc value
                 :entry/kind :reward
                 :entry/delta 1
                 :game-session/id nil)))))

(defspec ledger-reversal-requires-negative-delta 100
  (prop/for-all [value generators/ledger-entry]
    (not (schema/valid-credit-ledger-entry?
          (assoc value :entry/kind :reversal :entry/delta 1)))))

(defspec ledger-reversal-requires-original-entry 100
  (prop/for-all [value generators/ledger-entry]
    (not (schema/valid-credit-ledger-entry?
          (assoc value
                 :entry/kind :reversal
                 :entry/delta -1
                 :reverses/entry-id nil)))))

(defspec ledger-manual-adjustment-requires-audit-actor 100
  (prop/for-all [value generators/ledger-entry
                 bad (gen/elements [nil "" "   "])]
    (and (not (schema/valid-credit-ledger-entry?
               (assoc (dissoc value :audit/actor-id)
                      :entry/kind :manual-adjustment
                      :entry/delta 5)))
         (not (schema/valid-credit-ledger-entry?
               (assoc value
                      :entry/kind :manual-adjustment
                      :entry/delta 5
                      :audit/actor-id bad))))))

(deftest grade-confidence-accepts-integer-and-float-bounds
  (let [base {:schema/version 1
              :grade/outcome :correct
              :grade/method "exact"
              :grade/grader-version "v1"}]
    (doseq [confidence [0 1 0.0 0.5 1.0]]
      (is (schema/valid? schema/grade
                         (assoc base :grade/confidence confidence))))
    (doseq [bad [-0.1 1.1 "0.5" nil]]
      (is (not (schema/valid? schema/grade
                              (assoc base :grade/confidence bad)))))))

(deftest learner-rules-schema-supports-independent-options-and-bounds
  (let [rules {:scoring? false
               :timer? true
               :correct-points 0
               :mistake-points 0
               :completion-bonus 0
               :time-bonus-per-second 0
               :time-limit-ms 1000}]
    (is (schema/valid-learner-rules? rules))
    (is (schema/valid-learner-rules? (assoc rules :scoring? true :timer? false)))
    (is (not (schema/valid-learner-rules? (assoc rules :correct-points -1))))
    (is (not (schema/valid-learner-rules? (assoc rules :time-limit-ms 999))))))

(deftest lesson-playback-validates-automatic-timing
  (let [lesson {:schema/version 1
                :lesson/id "lesson-1"
                :title/i18n {"fr-FR" {:text "Premiers sons"}}
                :exercise-refs []
                :completion-rule {}}]
    (is (schema/valid? schema/lesson
                       (assoc lesson :playback
                              {:immersive? true
                               :layout :minimal
                               :auto-prompt? true
                               :auto-reference? true
                               :auto-advance-ms 500})))
    (doseq [delay [-1 0 499 60001 1.5]]
      (is (not (schema/valid? schema/lesson
                              (assoc lesson :playback {:auto-advance-ms delay})))))
    (is (not (schema/valid? schema/lesson
                            (assoc lesson :playback {:auto-prompt? "yes"}))))
    (is (not (schema/valid? schema/lesson
                            (assoc lesson :playback {:layout :compact}))))))

(deftest lesson-scoring-and-retry-validate-their-rules
  (let [lesson {:schema/version 1
                :lesson/id "lesson-scored"
                :title/i18n {"fr-FR" {:text "Alphabet"}}
                :exercise-refs []
                :completion-rule {}}
        scoring {:correct-points 10
                 :mistake-points -3
                 :completion-bonus 50
                 :time-bonus-per-second 1
                 :time-limit-ms 60000}]
    (is (schema/valid? schema/lesson
                       (assoc lesson :scoring scoring
                              :retry-on-error? true
                              :playback {:requires-start? true})))
    (doseq [invalid [{:correct-points 0}
                     {:mistake-points 0}
                     {:mistake-points 3}
                     {:completion-bonus -1}
                     {:time-bonus-per-second -1}
                     {:time-limit-ms 999}
                     {:time-limit-ms 1000.5}]]
      (is (not (schema/valid? schema/lesson
                              (assoc lesson :scoring (merge scoring invalid))))))
    (is (not (schema/valid? schema/lesson
                            (assoc lesson :retry-on-error? "yes"))))))

(deftest supporting-schemas-accept-valid-values
  (testing "Attempt"
    (is (schema/valid-attempt?
         {:schema/version 1
          :attempt/id "attempt-1"
          :user/id "user-1"
          :content-pack/id "pack-1"
          :content-pack/version 1
          :exercise/id "exercise-1"
          :exercise/version 1
          :attempt/started-at "2026-12-24T10:00:00Z"
          :response {}
          :provenance {:processing-location :on-device
                       :offline-provisional? true
                       :app/version "0.1.0"
                       :schema/version 1}
          :sync/status :local})))
  (testing "Game session"
    (is (schema/valid-game-session?
         {:schema/version 1
          :game-session/id "session-1"
          :user/id "user-1"
          :game/id "falling-block"
          :game/version "1"
          :game/seed "seed-1"
          :reward-rule/version "reward-1"
          :session/status :started
          :session/started-at "2026-12-24T10:00:00Z"
          :validation/status :pending})))
  (testing "Leaderboard entry"
    (is (schema/valid-leaderboard-entry?
         {:schema/version 1
          :leaderboard/scope "global"
          :leaderboard/period "weekly"
          :leaderboard/metric :learning-mastery
          :user/id "user-1"
          :display/pseudonym "learner-1"
          :entry/value 100
          :entry/verified? true
          :entry/updated-at "2026-12-24T10:00:00Z"})))
  (testing "Sync command"
    (is (schema/valid-sync-command?
         {:schema/version 1
          :command/id "command-1"
          :command/type :attempt/create
          :device/id "device-1"
          :user/id "user-1"
          :idempotency/key "attempt-1"
          :payload {:attempt/id "attempt-1"}
          :created-at "2026-12-24T10:00:00Z"}))))
