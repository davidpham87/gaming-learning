(ns app.views.math
  (:require [app.config :as config]
            [app.state :as st]
            [app.views.home :as home]
            [cljs-components.ui.button :as button]
            [cljs-components.ui.card :as card]
            [clojure.string :as str]
            [learning.math-quests :as mq]))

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
    "±" "Changer le signe"
    "⌫" "Effacer"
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
    [:div.math-keypad {:role "group" :aria-label "Clavier numérique"}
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
      "Vérifier"]]))

(defn- dot-group [n color-class]
  [:span {:class (str "math-dots-group " color-class)
          :aria-hidden "true"}
   (for [i (range n)]
     ^{:key i}
     [:span.math-dot])])

(defn- visual-dots-hint [groups]
  (when (= 2 (count groups))
    (let [[a b] groups]
      [:div.math-dots-hint {:aria-label (str a " points plus " b " points")}
       [dot-group a "group-a"]
       [:span.math-dots-plus {:aria-hidden "true"} "+"]
       [dot-group b "group-b"]])))

(defn- math-complete-view [session]
  (let [total (count (:exercises session))
        correct (mq/session-correct-count session)
        stars (st/star-rating (mq/session-accuracy session))]
    [:div.math-complete
     [home/stars-row stars]
     [:p.lesson-score (str correct " / " total " réussis")]
     [:div.lesson-actions
      [button/button {:skin config/component-skin :variant :primary :size :lg
                      :class "app-button" :on-click st/math-restart!}
       "Recommencer"]
      [button/button {:skin config/component-skin :variant :tonal :size :lg
                      :class "app-button secondary"
                      :on-click #(st/set-section! :learning)}
       "← Retour aux jeux"]]]))

(defn- math-active-view [session]
  (let [ex (mq/current-exercise session)
        total (count (:exercises session))
        feedback (:feedback session)]
    [:div.math-active
     [home/progress-trail (:index session) total]
     [:p.math-equation (:prompt/text ex)]
     [visual-dots-hint (:visual-groups ex)]
     (when (= :incorrect feedback)
       [:p.math-feedback {:role "status" :data-state "incorrect"}
        "Pas encore — recompte doucement et réessaie !"])
     (when (= :correct feedback)
       [:p.math-feedback {:role "status" :data-state "correct"}
        "★ Bravo !"])
     [keypad-view {:value (:draft session)
                   :allow-negative? false
                   :disabled? (= :correct feedback)
                   :on-change st/math-input!
                   :on-submit st/math-submit!}]]))

(defn math-practice-view [state]
  (let [session (or (:math-session state) (mq/start-session (:kid-mode state)))]
    [card/card {:skin config/component-skin
                :class "app-status math-practice"
                :data-math-practice "true"
                :aria-labelledby "math-title"}
     [:div.toybox-header
      [:h2 {:id "math-title"} "Calcul mental"]
      [button/button {:skin config/component-skin :variant :tonal :size :sm
                      :on-click #(st/set-section! :learning)}
       "← Retour aux jeux"]]
     (if (:complete? session)
       [math-complete-view session]
       [math-active-view session])]))
