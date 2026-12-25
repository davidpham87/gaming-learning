(ns learning.math
  (:require [clojure.string :as str]))

(def exercise-type :math/mental-arithmetic)
(def schema-version 1)

(defn normalize-numeric-string [value]
  (when (string? value)
    (let [trimmed (str/trim value)]
      (when (re-matches #"-?\d+(?:\.\d+)?" trimmed)
        (let [[_ sign int-part frac-part]
              (re-matches #"(-?)(\d+)(?:\.(\d+))?" trimmed)
              norm-int (let [stripped (str/replace int-part #"^0+" "")]
                         (if (empty? stripped) "0" stripped))
              norm-frac (when frac-part
                          (let [stripped (str/replace frac-part #"0+$" "")]
                            (when (seq stripped) stripped)))
              zero? (and (= "0" norm-int) (nil? norm-frac))]
          (str (if zero? "" sign)
               norm-int
               (when norm-frac (str "." norm-frac))))))))

(defn- split-decimal [canonical]
  (let [neg? (str/starts-with? canonical "-")
        unsigned (if neg? (subs canonical 1) canonical)
        [int-part frac-part] (str/split unsigned #"\.")]
    [neg? int-part (or frac-part "")]))

(defn- compare-unsigned [int-a frac-a int-b frac-b]
  (let [len-cmp (compare (count int-a) (count int-b))]
    (if (not (zero? len-cmp))
      len-cmp
      (let [int-cmp (compare int-a int-b)]
        (if (not (zero? int-cmp))
          int-cmp
          (let [max-len (max (count frac-a) (count frac-b))
                pad #(str % (apply str (repeat (- max-len (count %)) "0")))]
            (compare (pad frac-a) (pad frac-b))))))))

(defn compare-decimal-strings [a b]
  (let [[neg-a? int-a frac-a] (split-decimal a)
        [neg-b? int-b frac-b] (split-decimal b)]
    (cond
      (and neg-a? (not neg-b?)) -1
      (and (not neg-a?) neg-b?) 1
      neg-a? (- (compare-unsigned int-a frac-a int-b frac-b))
      :else (compare-unsigned int-a frac-a int-b frac-b))))

(defn- bound-ok? [canonical bound cmp-fn]
  (if (nil? bound)
    true
    (when-let [norm-bound (normalize-numeric-string (str bound))]
      (cmp-fn (compare-decimal-strings canonical norm-bound) 0))))

(defn- within-bounds? [canonical {:keys [minimum maximum number-format]}]
  (let [integer? (not (str/includes? canonical "."))
        format-ok? (if (= :integer number-format) integer? true)]
    (and format-ok?
         (boolean (bound-ok? canonical minimum >=))
         (boolean (bound-ok? canonical maximum <=)))))

(defn- grade-result [exercise outcome]
  {:schema/version schema-version
   :grade/outcome outcome
   :grade/method "exact-numeric"
   :grade/grader-version (or (get-in exercise [:grading :grader/version])
                             "math-1")})

(defn grade-answer [exercise input]
  (let [expected (normalize-numeric-string
                  (get-in exercise [:answer-key :numeric]))
        actual (normalize-numeric-string input)
        keypad (get-in exercise [:response :keypad])
        outcome (cond
                  (nil? expected) :unsupported
                  (or (nil? actual)
                      (and keypad (not (within-bounds? actual keypad))))
                  :uncertain
                  (= expected actual) :correct
                  :else :incorrect)]
    (grade-result exercise outcome)))

(defn- issue [code path message]
  {:code code :path path :message message})

(defn- exercise-errors [exercise index required?]
  (let [answer-key (:answer-key exercise)
        numeric (:numeric answer-key)
        present? (contains? answer-key :numeric)
        canonical (when present? (normalize-numeric-string numeric))
        keypad (get-in exercise [:response :keypad])
        base [:exercises index]]
    (cond-> []
      (and (or required? present?) (nil? canonical))
      (conj (issue :math/invalid-numeric-answer
                   (conj base :answer-key :numeric)
                   "Math answer key needs a canonical numeric string"))

      (and canonical keypad (not (within-bounds? canonical keypad)))
      (conj (issue :math/answer-out-of-bounds
                   (conj base :answer-key :numeric)
                   "Math answer key is outside keypad format or bounds")))))

(defn pack-errors
  ([pack]
   (pack-errors pack false))
  ([pack required?]
   (vec
    (mapcat (fn [[index exercise]]
              (if (= exercise-type (:exercise/type exercise))
                (exercise-errors exercise index required?)
                []))
            (map-indexed vector (:exercises pack))))))
