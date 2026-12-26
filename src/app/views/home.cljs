(ns app.views.home
  (:require [app.config :as config]
            [app.playback :as playback]
            [app.state :as st]
            [cljs-components.ui.button :as button]
            [cljs-components.ui.card :as card]
            [learning.diagnostics :as diagnostics]
            [learning.reading :as reading]))

(defn- lesson-icon [lesson-id]
  (case lesson-id
    "lesson-fr-all-sounds" "🎵"
    "lesson-fr-oi-words" "⛵"
    "lesson-fr-more-words" "☀️"
    "lesson-fr-alphabet" "🔤"
    "⭐"))

(defn stars-row [count]
  [:span.lesson-stars {:aria-label (str count " étoiles sur 3")}
   (for [i (range 3)]
     ^{:key i}
     [:span {:class (if (< i count) "star-filled" "star-empty")
             :aria-hidden "true"}
      (if (< i count) "★" "☆")])])

(defn progress-trail [index total]
  (let [current (inc index)
        pct (if (pos? total) (js/Math.round (* 100 (/ current total))) 0)]
    [:div.progress-trail {:role "progressbar"
                          :aria-label (str "Progression : " current " sur " total)
                          :aria-valuemin 0
                          :aria-valuemax total
                          :aria-valuenow current}
     (if (<= total 12)
       [:div.progress-pips {:aria-hidden "true"}
        (for [i (range total)]
          ^{:key i}
          [:span {:class (str "progress-pip"
                              (cond (< i index) " done"
                                    (= i index) " active"))}
           (if (< i index) "★" "•")])]
       [:div.progress-bar-track {:aria-hidden "true"}
        [:div.progress-bar-fill {:style {:width (str pct "%")}}]])
     [:span.progress-count {:aria-hidden "true"}
      (str "★ " current " / " total)]]))

(defn celebration-banner [state]
  (when (:celebrating? state)
    [:div.celebration-banner {:role "status" :aria-live "polite"
                              :data-celebrating "true"}
     [:span.celebration-stars {:aria-hidden "true"} "★ ★ ★"]
     [:span "Bravo !"]]))

(defn- lesson-title-at [state idx]
  (reading/localized-text (get-in state [:pack :lessons idx :title/i18n])
                          (st/current-locale state)))

(defn- mode-pill [active? mode label]
  [button/button {:skin config/component-skin
                  :variant (if active? :primary :tonal)
                  :size :sm
                  :class (str "mode-pill" (when active? " selected"))
                  :aria-pressed active?
                  :on-click #(st/set-kid-mode! mode)}
   label])

(defn kid-home-header [state]
  [:div.kid-home-header
   [:h1.kid-heading "Bonjour ! Choisis ton jeu"]
   [:div.mode-switcher {:role "group" :aria-label "Mode d’apprentissage"}
    [mode-pill (st/discovery-mode? state) :discovery "Découverte (3–5 ans)"]
    [mode-pill (not (st/discovery-mode? state)) :challenge "Défi (6–8 ans)"]]])

(defn- lesson-card [state idx lesson]
  (let [lid (:lesson/id lesson)
        summary (diagnostics/lesson-summary (:diagnostics-conn state) lid)
        selected? (= idx (:lesson-index state))
        stars (if (pos? (:attempts summary))
                (st/star-rating (:accuracy summary))
                0)]
    ^{:key lid}
    [button/button {:skin config/component-skin
                    :variant (if selected? :primary :tonal) :size :lg
                    :class (str "lesson-choice" (when selected? " selected"))
                    :data-lesson-id lid :aria-pressed selected?
                    :on-click #(playback/select-and-start-lesson! idx)}
     [:span.lesson-choice-icon {:aria-hidden "true"} (lesson-icon lid)]
     [:span.lesson-choice-body
      [:span.lesson-choice-title (lesson-title-at state idx)]
      [:span.lesson-choice-meta (str (count (:exercise-refs lesson)) " exercices")]
      [stars-row stars]]]))

(defn lesson-picker-view [state]
  (when (:pack state)
    [card/card {:skin config/component-skin
                :class "app-status lesson-picker-card"
                :aria-labelledby "lesson-picker-title"}
     [:h2#lesson-picker-title.sr-only "Choisis une leçon"]
     [:div.lesson-picker {:role "group" :aria-label "Leçons disponibles"}
      (for [[idx lesson] (map-indexed vector (get-in state [:pack :lessons]))]
        (lesson-card state idx lesson))]]))
