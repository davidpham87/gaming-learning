(ns app.core-test
  (:require [app.config :as config]
            [app.core :as core]
            [cljs.test :refer [deftest is]]
            [clojure.string :as str]
            [re-frame.db :as rf-db]
            [reagent.dom.server :as server]))

(defn render-app [theme]
  (server/render-to-static-markup [core/app theme]))

(deftest semantic-skin-renders-component-library
  (let [html (render-app :dark)]
    (is (str/includes? html "data-slot=\"page\""))
    (is (str/includes? html "data-slot=\"main\""))
    (is (str/includes? html "cc-page"))
    (is (str/includes? html "cc-card"))
    (is (str/includes? html "cc-btn"))
    (is (str/includes? html "cc-theme-select"))
    (is (str/includes? html "aria-labelledby=\"foundation-title\""))
    (is (str/includes? html "href=\"./docs/\""))
    (is (str/includes? html "Dark"))))

(deftest action-link-preserves-app-and-skin-classes
  (let [html (server/render-to-static-markup
              (core/action-link "./docs/" "Explore the design"))]
    (is (str/includes? html "app-button"))
    (is (str/includes? html "cc-btn"))
    (is (str/includes? html "href=\"./docs/\""))))

(deftest component-skin-is-switchable
  (with-redefs [config/component-skin :unstyled]
    (let [html (render-app :light)]
      (is (str/includes? html "data-slot=\"page\""))
      (is (str/includes? html "app-shell"))
      (is (str/includes? html "app-hero"))
      (is (not (str/includes? html "cc-page")))
      (is (not (str/includes? html "cc-card")))
      (is (not (str/includes? html "cc-btn"))))))

(deftest theme-control-dispatches-selection
  (let [on-change (-> (core/theme-control :system) second :on-change)]
    (on-change :dark)
    (is (= :dark (get-in @rf-db/app-db
                         [:cljs-components/state :theme])))))
