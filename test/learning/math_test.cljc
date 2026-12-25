(ns learning.math-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [learning.cli :as cli]
            [learning.math :as math]
            [learning.registry :as registry]))

(def sample-math-exercise
  {:schema/version 1
   :exercise/id "math-1"
   :exercise/version 1
   :exercise/type math/exercise-type
   :locale "en-GB"
   :prompt {:text/i18n {"en-GB" {:text "7 + 8"}}}
   :response {:modes [:keypad]
              :keypad {:number-format :integer :minimum -99 :maximum 99}}
   :answer-key {:numeric "15"}
   :grading {:method :exact-numeric :grader/version "math-integer-1"}})

(deftest numeric-normalization-handles-zeros-signs-and-decimals
  (is (= "0" (math/normalize-numeric-string "-0")))
  (is (= "0" (math/normalize-numeric-string "-0.00")))
  (is (= "15" (math/normalize-numeric-string " 0015 ")))
  (is (= "-3.5" (math/normalize-numeric-string "-03.500")))
  (is (nil? (math/normalize-numeric-string "1.2.3")))
  (is (nil? (math/normalize-numeric-string "abc"))))

(deftest grade-answer-checks-exact-values-and-bounds
  (testing "Exact integer grading includes schema version"
    (let [res (math/grade-answer sample-math-exercise "15")]
      (is (= 1 (:schema/version res)))
      (is (= :correct (:grade/outcome res))))
    (is (= :correct
           (:grade/outcome (math/grade-answer sample-math-exercise "015"))))
    (is (= :incorrect
           (:grade/outcome (math/grade-answer sample-math-exercise "14")))))
  (testing "Invalid or out-of-bounds input returns uncertain"
    (is (= :uncertain
           (:grade/outcome (math/grade-answer sample-math-exercise "100"))))
    (is (= :uncertain
           (:grade/outcome (math/grade-answer sample-math-exercise "15.5"))))
    (is (= :uncertain
           (:grade/outcome (math/grade-answer sample-math-exercise "nope")))))
  (testing "Decimal bounds and big-integer precision work without floats"
    (let [dec-ex (-> sample-math-exercise
                       (assoc-in [:response :keypad]
                                 {:number-format :decimal
                                  :minimum -10 :maximum 10})
                       (assoc-in [:answer-key :numeric] "5.5"))
          big-ex (-> sample-math-exercise
                       (assoc-in [:response :keypad]
                                 {:number-format :integer})
                       (assoc-in [:answer-key :numeric]
                                 "9007199254740993"))]
      (is (= :correct (:grade/outcome (math/grade-answer dec-ex "5.50"))))
      (is (= :uncertain (:grade/outcome (math/grade-answer dec-ex "999.5"))))
      (is (= :correct
             (:grade/outcome (math/grade-answer big-ex "9007199254740993"))))
      (is (= :incorrect
             (:grade/outcome (math/grade-answer big-ex "9007199254740992")))))))

(defspec integer-addition-grades-consistently 100
  (prop/for-all [a (gen/choose -40 40)
                 b (gen/choose -40 40)]
    (let [sum (+ a b)
          ex (assoc-in sample-math-exercise [:answer-key :numeric] (str sum))]
      (and (= :correct (:grade/outcome (math/grade-answer ex (str sum))))
           (= :incorrect (:grade/outcome (math/grade-answer ex (str (inc sum)))))))))

(defmethod registry/validate-exercise-type :music/interval-id
  [_ pack _]
  (for [[idx ex] (map-indexed vector (:exercises pack))
        :when (and (= :music/interval-id (:exercise/type ex))
                   (nil? (get-in ex [:answer-key :semitones])))]
    {:code :music/missing-semitones
     :path [:exercises idx :answer-key :semitones]
     :message "Music exercise needs semitones"}))

(deftest registry-supports-third-custom-subject-without-core-changes
  (let [pack {:schema/version 1
              :content-pack/id "pack-music"
              :content-pack/version 1
              :content-pack/slug "music-test"
              :title/i18n {"en-GB" {:text "Music"}}
              :owner/id "owner-1"
              :default-locale "en-GB"
              :supported-locales ["en-GB"]
              :visibility :private
              :status :draft
              :license {:license/id "lic-1"
                        :license/name "Test"
                        :usage/rights {:private-use true}}
              :lessons []
              :assets []
              :exercises [{:schema/version 1
                           :exercise/id "ex-music-1"
                           :exercise/version 1
                           :exercise/type :music/interval-id
                           :locale "en-GB"
                           :prompt {}
                           :response {}
                           :answer-key {}
                           :grading {}}]}
        errors (cli/validation-errors pack {:exercise-types #{:music/interval-id}})]
    (is (some #(= :music/missing-semitones (:code %)) errors))))
