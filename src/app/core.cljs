(ns app.core
  (:require [learning.schema :as schema]
            [reagent.dom.client :as reagent-dom]))

(defonce react-root (atom nil))

(defn app []
  [:div.app-shell
   [:header.app-header
    [:a.app-brand {:href "./"} "Gaming Learning"]
    [:nav.app-nav {:aria-label "Primary"}
     [:a {:href "./docs/"} "Documentation"]
     [:a {:href "./docs/cli/"} "CLI"]]]
   [:main.app-main
    [:section.app-hero
     [:p.app-eyebrow "Mobile-first, multi-language learning"]
     [:h1 "Read, calculate, and play."]
     [:p.app-lead
      "The future webapp for vocal reading practice, mental arithmetic, "
      "user-authored lessons, and separate Three.js games."]
     [:div.app-actions
      [:a.app-button {:href "./docs/"} "Explore the design"]
      [:button.app-button.secondary {:type "button" :disabled true}
       "Lessons coming soon"]]]
    [:section.app-status {:aria-labelledby "foundation-title"}
     [:h2 {:id "foundation-title"} "Foundation implemented"]
     [:ul
      [:li "Shared CLJC schema version " schema/version]
      [:li "Semantic pack validation and answer-key redaction"]
      [:li "Property-based tests on JVM Clojure and Node ClojureScript"]
      [:li "Matching JVM and Node command-line workflows"]]]]
   [:footer.app-footer
    [:span "Built with Clojure, ClojureScript, and Three.js planned next."]
    [:a {:href "https://github.com/davidpham87/gaming-learning"} "GitHub"]]])

(defn init []
  (when-let [element (js/document.getElementById "app")]
    (let [root (or @react-root
                   (reset! react-root (reagent-dom/create-root element)))]
      (reagent-dom/render root [app]))))

(init)
