(ns app.core
  (:require [app.config :as config]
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

(defn action-link [href label]
  (let [props {:skin config/component-skin
               :variant :primary
               :size :lg
               :class "app-button"}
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

(defn app-header [current-theme]
  [layout/header {:skin config/component-skin :class "app-header"}
   [:a.app-brand {:href "./"} "Gaming Learning"]
   [:nav.app-nav {:aria-label "Primary"}
    [:a {:href "./docs/"} "Documentation"]
    [:a {:href "./docs/cli/"} "CLI"]
    [theme-control current-theme]]])

(defn hero []
  [card/card {:skin config/component-skin :class "app-hero"}
   [:p.app-eyebrow "Mobile-first, multi-language learning"]
   [:h1 "Read, calculate, and play."]
   [:p.app-lead
    "The future webapp for vocal reading practice, mental arithmetic, "
    "user-authored lessons, and separate Three.js games."]
   [:div.app-actions
    [action-link "./docs/" "Explore the design"]
    [button/button
     {:skin config/component-skin
      :variant :tonal
      :size :lg
      :disabled true
      :class "app-button secondary"}
     "Lessons coming soon"]]])

(defn foundation-status []
  [card/card {:skin config/component-skin
              :class "app-status"
              :aria-labelledby "foundation-title"}
   [:h2 {:id "foundation-title"} "Foundation implemented"]
   [:ul
    [:li "Shared CLJC schema version " schema/version]
    [:li "Semantic pack validation and answer-key redaction"]
    [:li "Property-based tests on JVM Clojure and Node ClojureScript"]
    [:li "Matching JVM and Node command-line workflows"]
    [:li "Reusable components with switchable skins and color themes"]]])

(defn app
  ([] (app @(rf/subscribe [::theme/current])))
  ([current-theme]
   [layout/page-container
    {:skin config/component-skin :class "app-shell"}
    [app-header current-theme]
    [layout/main
     {:skin config/component-skin
      :id "main-content"
      :class "app-main"}
     [hero]
     [foundation-status]]
    [:footer.app-footer
     [:span "Built with Clojure, ClojureScript, and Three.js planned next."]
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
      (let [root (or @react-root
                     (reset! react-root
                             (reagent-dom/create-root element)))]
        (reagent-dom/render root [app])))))

(init)
