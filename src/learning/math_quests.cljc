(ns learning.math-quests
  (:require [learning.math :as math]))

(def discovery-exercises
  [{:exercise/id "math-d-1" :exercise/type :math/mental-arithmetic
    :prompt/text "2 + 1" :visual-groups [2 1]
    :answer-key {:numeric "3"}
    :response {:keypad {:number-format :integer :minimum 0 :maximum 20}}}
   {:exercise/id "math-d-2" :exercise/type :math/mental-arithmetic
    :prompt/text "3 + 2" :visual-groups [3 2]
    :answer-key {:numeric "5"}
    :response {:keypad {:number-format :integer :minimum 0 :maximum 20}}}
   {:exercise/id "math-d-3" :exercise/type :math/mental-arithmetic
    :prompt/text "4 + 2" :visual-groups [4 2]
    :answer-key {:numeric "6"}
    :response {:keypad {:number-format :integer :minimum 0 :maximum 20}}}
   {:exercise/id "math-d-4" :exercise/type :math/mental-arithmetic
    :prompt/text "5 + 3" :visual-groups [5 3]
    :answer-key {:numeric "8"}
    :response {:keypad {:number-format :integer :minimum 0 :maximum 20}}}
   {:exercise/id "math-d-5" :exercise/type :math/mental-arithmetic
    :prompt/text "4 + 5" :visual-groups [4 5]
    :answer-key {:numeric "9"}
    :response {:keypad {:number-format :integer :minimum 0 :maximum 20}}}
   {:exercise/id "math-d-6" :exercise/type :math/mental-arithmetic
    :prompt/text "6 + 4" :visual-groups [6 4]
    :answer-key {:numeric "10"}
    :response {:keypad {:number-format :integer :minimum 0 :maximum 20}}}])

(def challenge-exercises
  [{:exercise/id "math-c-1" :exercise/type :math/mental-arithmetic
    :prompt/text "12 + 7" :answer-key {:numeric "19"}
    :response {:keypad {:number-format :integer :minimum 0 :maximum 200}}}
   {:exercise/id "math-c-2" :exercise/type :math/mental-arithmetic
    :prompt/text "15 − 6" :answer-key {:numeric "9"}
    :response {:keypad {:number-format :integer :minimum 0 :maximum 200}}}
   {:exercise/id "math-c-3" :exercise/type :math/mental-arithmetic
    :prompt/text "4 × 3" :answer-key {:numeric "12"}
    :response {:keypad {:number-format :integer :minimum 0 :maximum 200}}}
   {:exercise/id "math-c-4" :exercise/type :math/mental-arithmetic
    :prompt/text "24 + 15" :answer-key {:numeric "39"}
    :response {:keypad {:number-format :integer :minimum 0 :maximum 200}}}
   {:exercise/id "math-c-5" :exercise/type :math/mental-arithmetic
    :prompt/text "30 − 12" :answer-key {:numeric "18"}
    :response {:keypad {:number-format :integer :minimum 0 :maximum 200}}}
   {:exercise/id "math-c-6" :exercise/type :math/mental-arithmetic
    :prompt/text "6 × 7" :answer-key {:numeric "42"}
    :response {:keypad {:number-format :integer :minimum 0 :maximum 200}}}])

(defn exercises-for-mode [mode]
  (if (= :challenge mode) challenge-exercises discovery-exercises))

(defn start-session [mode]
  {:mode (if (= :challenge mode) :challenge :discovery)
   :exercises (exercises-for-mode mode)
   :index 0
   :draft ""
   :attempts []
   :feedback nil
   :complete? false})

(defn current-exercise [session]
  (get (:exercises session) (:index session)))

(defn submit-answer [session draft]
  (if (:complete? session)
    session
    (let [ex (current-exercise session)
          grade (math/grade-answer ex draft)
          correct? (= :correct (:grade/outcome grade))
          attempt {:exercise/id (:exercise/id ex)
                   :input draft
                   :correct? correct?}]
      (assoc session
             :draft draft
             :attempts (conj (:attempts session) attempt)
             :feedback (if correct? :correct :incorrect)))))

(defn advance-session [session]
  (let [next-idx (inc (:index session))
        done? (>= next-idx (count (:exercises session)))]
    (if done?
      (assoc session :complete? true :feedback nil :draft "")
      (assoc session :index next-idx :feedback nil :draft ""))))

(defn session-correct-count [session]
  (->> (:attempts session)
       (filter :correct?)
       (map :exercise/id)
       set
       count))

(defn session-accuracy [session]
  (let [total (count (:attempts session))]
    (if (zero? total)
      0
      (/ (count (filter :correct? (:attempts session))) total))))
