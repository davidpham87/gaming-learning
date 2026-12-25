(ns learning.math
  (:require [clojure.string :as str]))

(def exercise-type :math/mental-arithmetic)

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
              zero? (and (= "0" norm-int) (nil? norm-frac))
              norm-sign (if zero? "" sign)]
          (str norm-sign norm-int (when norm-frac (str "." norm-frac))))))))

(defn- within-bounds? [canonical {:keys [minimum maximum number-format]}]
  (let [integer? (not (str/includes? canonical "."))
        format-ok? (if (= :integer number-format) integer? true)]
    (if-not (and format-ok? integer? (or (some? minimum) (some? maximum)))
      format-ok?
      (let [parsed (try
                     #?(:clj (Long/parseLong canonical)
                        :cljs (js/Number canonical))
                     (catch #?(:clj Exception :cljs :default) _ nil))]
        (and (some? parsed)
             (or (nil? minimum) (>= parsed minimum))
             (or (nil? maximum) (<= parsed maximum)))))))

(defn grade-answer [exercise input]
  (let [expected (normalize-numeric-string
                  (get-in exercise [:answer-key :numeric]))
        actual (normalize-numeric-string input)
        keypad (get-in exercise [:response :keypad])]
    (cond
      (nil? expected)
      {:grade/outcome :unsupported
       :grade/method "exact-numeric"
       :grade/grader-version (or (get-in exercise [:grading :grader/version])
                                 "math-1")}

      (or (nil? actual) (and keypad (not (within-bounds? actual keypad))))
      {:grade/outcome :uncertain
       :grade/method "exact-numeric"
       :grade/grader-version (or (get-in exercise [:grading :grader/version])
                                 "math-1")}

      (= expected actual)
      {:grade/outcome :correct
       :grade/method "exact-numeric"
       :grade/grader-version (or (get-in exercise [:grading :grader/version])
                                 "math-1")}

      :else
      {:grade/outcome :incorrect
       :grade/method "exact-numeric"
       :grade/grader-version (or (get-in exercise [:grading :grader/version])
                                 "math-1")})))

(defn- issue [code path message]
  {:code code :path path :message message})

(defn- exercise-errors [exercise index]
  (let [numeric (get-in exercise [:answer-key :numeric])
        canonical (normalize-numeric-string numeric)
        keypad (get-in exercise [:response :keypad])
        base [:exercises index]]
    (cond-> []
      (nil? canonical)
      (conj (issue :math/invalid-numeric-answer
                   (conj base :answer-key :numeric)
                   "Math answer key needs a canonical numeric string"))

      (and canonical keypad (not (within-bounds? canonical keypad)))
      (conj (issue :math/answer-out-of-bounds
                   (conj base :answer-key :numeric)
                   "Math answer key is outside keypad format or bounds")))))

(defn pack-errors [pack]
  (vec
   (mapcat (fn [[index exercise]]
             (if (= exercise-type (:exercise/type exercise))
               (exercise-errors exercise index)
               []))
           (map-indexed vector (:exercises pack)))))
