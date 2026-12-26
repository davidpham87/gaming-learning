(ns app.core
  (:require [app.config :as config]
            [app.playback :as playback]
            [app.state :as st]
            [app.views.diagnostics :as diag-views]
            [app.views.lesson :as lesson-views]
            [cljs-components.style.core :as style]
            [cljs-components.style.semantic-css]
            [cljs-components.style.unstyled]
            [cljs-components.theme :as theme]
            [cljs-components.ui.button :as button]
            [cljs-components.ui.card :as card]
            [cljs-components.ui.layout :as layout]
            [cljs-components.ui.theme-switcher :as theme-switcher]
            [learning.schema :as schema]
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

(defn action-link [href label]
  (let [props {:skin config/component-skin :variant :primary
               :size :lg :class "app-button"}
        slots (style/resolve-slots props :button
                                   {:variant :primary :size :lg})]
    [:a (style/slot-attrs slots :root nil {:href href}) label]))

(defn theme-control [current-theme]
  [theme-switcher/theme-select
   {:skin config/component-skin
    :value current-theme
    :aria-label "Color theme"
    :on-change #(rf/dispatch-sync
                 [::theme/set %
                  {:theme/storage-key config/theme-storage-key}])}])

(defn- section-tab [active section label]
  [button/button {:skin config/component-skin
                  :variant (if (= active section) :primary :tonal)
                  :size :sm
                  :aria-pressed (= active section)
                  :on-click #(st/set-section! section)}
   label])

(defn app-header [current-theme state]
  (let [active (:active-section state :learning)]
    [layout/header {:skin config/component-skin :class "app-header"}
     [:a.app-brand {:href "./"} "Gaming Learning"]
     [:nav.app-nav {:aria-label "Primary"}
      [section-tab active :learning "Learning"]
      [section-tab active :games "Games"]
      [:a {:href "./docs/"} "Documentation"]
      [:a {:href "./docs/cli/"} "CLI"]
      [theme-control current-theme]]]))

(defn- games-placeholder []
  [card/card {:skin config/component-skin :class "app-status"}
   [:h2 "Games (coming in Phase 5)"]
   [:p.app-lead
    (str "Learning and games remain strictly separated with distinct state, "
         "timers, and metrics. No credits or rankings are active yet.")]])

(defn hero []
  [card/card {:skin config/component-skin :class "app-hero"}
   [:p.app-eyebrow "French reading · mobile first"]
   [:h1 "Read, calculate, and play."]
   [:p.app-lead
    (str "Choose any French lesson, configure its timer and scoring, and "
         "review saved progress with bundled audio, animated Three.js word "
         "hints, and text-based fallbacks.")]
   [:div.app-actions
    [action-link "#lesson-player" "Start French lessons"]]])

(defn foundation-status []
  [card/card {:skin config/component-skin :class "app-status"
              :aria-labelledby "foundation-title"}
   [:h2 {:id "foundation-title"} "Foundation implemented"]
   [:ul
    [:li "Shared CLJC schema version " schema/version]
    [:li "Semantic pack validation and nested answer-key redaction"]
    [:li "Property-based tests on JVM Clojure and Node ClojureScript"]
    [:li "Matching JVM and Node CLIs with --strict validation"]
    [:li "Reusable components with switchable skins and color themes"]
    [:li "Four French lessons with prosody-aware bundled audio"]
    [:li "Configurable timers, pause/extend controls, and scoring"]
    [:li "DataScript progress queries synchronized with SQLite WASM"]
    [:li "Idle-safe Three.js word animations with static fallbacks"]]])

(defn app
  ([] (app @(rf/subscribe [::theme/current]) @st/practice-state))
  ([current-theme] (app current-theme @st/practice-state))
  ([current-theme state]
   [layout/page-container {:skin config/component-skin :class "app-shell"}
    [app-header current-theme state]
    [layout/main {:skin config/component-skin :id "main-content"
                  :tabIndex -1 :class "app-main"}
     [hero]
     [foundation-status]
     (if (= :games (:active-section state))
       [games-placeholder]
       [:section {:id "lesson-player"
                  :class (str "lesson-section"
                              (when (:immersive? state) " immersive"))
                  :lang "fr"
                  :aria-label "Leçons de français"}
        (when-not (:immersive? state)
          [lesson-views/lesson-picker-view state])
        [lesson-views/practice-view state]
        (when-not (:immersive? state)
          [:div.lesson-support
           [diag-views/rules-editor state]
           [diag-views/diagnostics-view state]])])]
    [:div#app-announcer.sr-only {:role "status" :aria-live "polite"
                                 :aria-atomic "true"}
     (:announcement state)]
    [:footer.app-footer
     [:span "Built with Clojure, ClojureScript, and Three.js."]
     [:a {:href "https://github.com/davidpham87/gaming-learning"} "GitHub"]]]))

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
      (st/start-pack-load!)
      (st/init-storage!)
      (let [root (or @react-root
                     (reset! react-root (reagent-dom/create-root element)))]
        (reagent-dom/render root [app])))))

(init)
