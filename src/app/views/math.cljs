(ns app.views.math
  (:require [app.config :as config]
            [cljs-components.ui.button :as button]))

(def keypad-rows
  [["7" "8" "9"]
   ["4" "5" "6"]
   ["1" "2" "3"]
   ["±" "0" "⌫"]])

(defn- apply-key [draft key allow-negative?]
  (case key
    "⌫" (if (seq draft) (subs draft 0 (dec (count draft))) "")
    "±" (cond
          (not allow-negative?) draft
          (= "-" (subs draft 0 1)) (subs draft 1)
          (empty? draft) "-"
          :else (str "-" draft))
    (str draft key)))

(defn keypad-view [{:keys [value on-change on-submit allow-negative? disabled?]}]
  (let [draft (or value "")]
    [:div.math-keypad {:role "group" :aria-label "Numeric keypad"}
     [:output.math-display {:aria-live "polite"}
      (if (seq draft) draft "0")]
     (for [row keypad-rows]
       ^{:key (first row)}
       [:div.math-keypad-row
        (for [label row]
          ^{:key label}
          [button/button {:skin config/component-skin
                          :variant :tonal
                          :size :lg
                          :class "math-key"
                          :disabled (or disabled?
                                        (and (= "±" label)
                                             (not allow-negative?)))
                          :aria-label (case label
                                        "±" "Toggle sign"
                                        "⌫" "Backspace"
                                        label)
                          :on-click #(when on-change
                                       (on-change
                                        (apply-key draft label
                                                   allow-negative?)))}
           label])])
     [button/button {:skin config/component-skin
                     :variant :primary
                     :size :lg
                     :class "app-button math-submit"
                     :disabled (or disabled? (empty? draft))
                     :on-click #(when on-submit (on-submit draft))}
      "Check answer"]]))
