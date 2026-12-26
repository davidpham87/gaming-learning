(ns app.core
  (:require [app.config :as config]
            [app.keyboard :as keyboard]
            [app.playback :as playback]
            [app.state :as st]
            [app.views.home :as home]
            [app.views.lesson :as lesson-views]
            [app.views.math :as math-views]
            [app.views.parent :as parent]
            [app.views.toybox :as toybox-views]
            [cljs-components.style.core :as style]
            [cljs-components.style.semantic-css]
            [cljs-components.style.unstyled]
            [cljs-components.theme :as theme]
            [cljs-components.ui.button :as button]
            [cljs-components.ui.card :as card]
            [cljs-components.ui.layout :as layout]
            [re-frame.core :as rf]
            [reagent.dom.client :as reagent-dom]))

(defonce react-root (atom nil))

;; Compatible state/action exports for existing callers and tests.
(def practice-state st/practice-state)
(def initial-state st/initial-state)
(def now-ms st/now-ms)
(def new-run-id st/new-run-id)
(def immersive-lesson? st/immersive-lesson?)
(def auto-mode? st/auto-mode?)
(def requires-start? st/requires-start?)
(def auto-prompt? st/auto-prompt?)
(def auto-reference? st/auto-reference?)
(def auto-advance-ms st/auto-advance-ms)
(def authored-audio? st/authored-audio?)
(def response-choices st/response-choices)
(def voice-input-available? st/voice-input-available?)
(def cancel-countdown! playback/cancel-countdown!)
(def start-countdown! playback/start-countdown!)
(def play-prompt! playback/play-prompt!)
(def schedule-auto-advance! playback/schedule-auto-advance!)
(def speak-text! playback/speak-text!)
(def start-lesson! playback/start-lesson!)
(def retry! playback/retry!)
(def exit-immersive! playback/exit-immersive!)
(def start-immersive! playback/start-immersive!)
(def answer! playback/answer!)
(def advance! playback/advance!)
(def select-lesson! playback/select-lesson!)
(def restart! playback/restart!)
(def next-lesson! playback/next-lesson!)
(def apply-rules! playback/apply-rules!)
(def set-response-mode! playback/set-response-mode!)
(def start-voice-input! playback/start-voice-input!)
(def toggle-voice-input! playback/toggle-voice-input!)
(def theme-control parent/theme-control)
(def foundation-status parent/foundation-status)

(defn action-link [href label]
  (let [props {:skin config/component-skin :variant :primary
               :size :lg :class "app-button"}
        slots (style/resolve-slots props :button
                                   {:variant :primary :size :lg})]
    [:a (style/slot-attrs slots :root nil {:href href}) label]))

(defn- sfx-button [sfx?]
  [button/button {:skin config/component-skin
                  :variant :tonal :size :sm
                  :class "header-icon-btn"
                  :aria-pressed sfx?
                  :aria-label (if sfx?
                                "Couper les effets sonores"
                                "Activer les effets sonores")
                  :on-click st/toggle-sfx!}
   (if sfx? "Son" "Muet")])

(defn app-header [state]
  (let [sfx? (boolean (:sfx-enabled? state))
        immersive? (boolean (:immersive? state))]
    [layout/header {:skin config/component-skin
                    :class "app-header"
                    :inert (when immersive? true)}
     [:a.app-brand {:href "./"} "Gaming Learning"]
     [:nav.app-nav {:aria-label "Contrôles"}
      [sfx-button sfx?]
      [button/button {:skin config/component-skin :variant :tonal :size :sm
                      :class "parent-gate-trigger"
                      :on-click st/open-parent-modal!}
       "Espace parents"]]]))

(defn- games-placeholder []
  [card/card {:skin config/component-skin :class "app-status"}
   [:h2 "Games (coming in Phase 5)"]
   [:p.app-lead
    (str "Learning and games remain strictly separated with distinct state, "
         "timers, and metrics. No credits or rankings are active yet.")]])

(defn- learning-section [state]
  [:section {:id "lesson-player"
             :class (str "lesson-section"
                         (when (:immersive? state) " immersive"))
             :lang "fr"
             :aria-label "Leçons de français"}
   (when-not (:immersive? state)
     [home/lesson-picker-view state])
   [lesson-views/practice-view state]])

(defn- main-section [state]
  (case (:active-section state)
    :games [games-placeholder]
    :toybox [toybox-views/toybox-view state]
    :math [math-views/math-practice-view state]
    [learning-section state]))

(defn app
  ([] (app @(rf/subscribe [::theme/current]) @st/practice-state))
  ([current-theme] (app current-theme @st/practice-state))
  ([current-theme state]
   (let [immersive? (boolean (:immersive? state))]
     [layout/page-container {:skin config/component-skin :class "app-shell"}
      [app-header state]
      [layout/main {:skin config/component-skin :id "main-content"
                    :tabIndex -1 :class "app-main kid-main"}
       (when-not immersive? [home/kid-home-header state])
       [main-section state]]
      [:div#app-announcer.sr-only {:role "status" :aria-live "polite"
                                   :aria-atomic "true"}
       (:announcement state)]
      [:footer.app-footer {:inert (when immersive? true)}
       [:span "Gaming Learning · hors ligne"]
       [:button.footer-parent-link {:type "button" :on-click st/open-parent-modal!}
        "Espace parents"]]
      [parent/parent-dialog current-theme state]])))

(defn init-theme! []
  (rf/dispatch-sync
   [::theme/sync
    (or (theme/read-persisted-theme config/theme-storage-key) :system)
    {:theme/storage-key config/theme-storage-key}]))

(defn init []
  (when (exists? js/document)
    (when-let [element (js/document.getElementById "app")]
      (init-theme!)
      (playback/init-tts!)
      (playback/init-fullscreen!)
      (keyboard/init!)
      (st/start-pack-load!)
      (st/init-storage!)
      (let [root (or @react-root
                     (reset! react-root (reagent-dom/create-root element)))]
        (reagent-dom/render root [app])))))

(init)
