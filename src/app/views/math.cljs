(ns app.views.math
  (:require [app.config :as config]
            [cljs-components.ui.button :as button]
            [clojure.string :as str]))

(def keypad-rows
  [["7" "8" "9"]
   ["4" "5" "6"]
   ["1" "2" "3"]
   ["±" "0" "⌫"]])

(defn- toggle-sign [draft allow-negative?]
  (cond
    (not allow-negative?) draft
    (empty? draft) "-"
    (str/starts-with? draft "-") (subs draft 1)
    (= "0" draft) draft
    :else (str "-" draft)))

(defn- append-digit [draft key]
  (cond
    (= "0" draft) key
    (= "-0" draft) (str "-" key)
    :else (str draft key)))

(defn apply-key [draft key allow-negative?]
  (let [current (or draft "")]
    (case key
      "⌫" (if (seq current) (subs current 0 (dec (count current))) "")
      "±" (toggle-sign current allow-negative?)
      (append-digit current key))))

(defn- key-label [label]
  (case label
    "±" "Toggle sign"
    "⌫" "Backspace"
    label))

(defn- key-button [draft label allow-negative? disabled? on-change]
  [button/button {:skin config/component-skin
                  :variant :tonal
                  :size :lg
                  :class "math-key"
                  :disabled (or disabled?
                                (and (= "±" label) (not allow-negative?)))
                  :aria-label (key-label label)
                  :on-click #(when on-change
                               (on-change
                                (apply-key draft label allow-negative?)))}
   label])

(defn- submittable? [draft]
  (and (seq draft) (not= "-" draft)))

(defn keypad-view
  [{:keys [value on-change on-submit allow-negative? disabled?]}]
  (let [draft (or value "")]
    [:div.math-keypad {:role "group" :aria-label "Numeric keypad"}
     [:output.math-display {:aria-live "polite"}
      (if (seq draft) draft "0")]
     (for [row keypad-rows]
       ^{:key (first row)}
       [:div.math-keypad-row
        (for [label row]
          ^{:key label}
          [key-button draft label allow-negative? disabled? on-change])])
     [button/button {:skin config/component-skin
                     :variant :primary
                     :size :lg
                     :class "app-button math-submit"
                     :disabled (or disabled? (not (submittable? draft)))
                     :on-click #(when on-submit (on-submit draft))}
      "Check answer"]]))
