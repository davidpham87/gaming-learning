(ns app.core-test
  (:require [app.config :as config]
            [app.core :as core]
            [app.tts :as tts]
            [cljs.test :refer [deftest is]]
            [clojure.string :as str]
            [learning.session :as session]
            [re-frame.db :as rf-db]
            [reagent.dom.server :as server]))

(def sample-pack
  {:default-locale "fr-FR"
   :lessons [{:lesson/id "lesson-fr"
              :title/i18n {"fr-FR" {:text "Premiers sons"}}
              :playback {:immersive? true
                         :auto-prompt? true
                         :auto-reference? true
                         :auto-advance-ms 1000}
              :exercise-refs [{:exercise/id "ex-oi"
                               :exercise/version 1
                               :position 0}]
              :completion-rule {:required-correct 1}}]
   :exercises [{:exercise/id "ex-oi"
                :exercise/version 1
                :exercise/type :reading/grapheme-recognition
                :locale "fr-FR"
                :prompt {:grapheme "oi"
                         :grapheme-upper "OI"
                         :instruction/i18n {"fr-FR" {:text "Quel son ?"}}
                         :speech-text "o i"}
                :response {:choices [{:choice/id "wa" :label "/wa/"}
                                     {:choice/id "o" :label "/o/"}]}
                :answer-key {:choice-ids ["wa"]
                             :expected {:grapheme "oi" :phoneme "/wa/"}
                             :reference-answer {:text "oi"
                                                :speech-text "moi"
                                                :locale "fr-FR"
                                                :audio-engine :browser-tts}}
                :grading {:method :exact-choice}}]})

(defn ready-state []
  (merge (core/initial-state)
         {:status :ready
          :pack sample-pack
          :tts-supported false
          :tts-voices []}
         (session/start)))

(defn immersive-state []
  (assoc (ready-state) :immersive? true))

(defn render-app [theme]
  (server/render-to-static-markup [core/app theme]))

(defn render-state [state]
  (server/render-to-static-markup [core/app :light state]))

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

(deftest french-player-renders-lesson-and-local-tts-fallback
  (let [html (render-state (ready-state))]
    (is (str/includes? html "Premiers sons"))
    (is (str/includes? html "oi · OI"))
    (is (str/includes? html "/wa/"))
    (is (str/includes? html "Écouter la consigne"))
    (is (str/includes? html "Commencer en plein écran"))
    (is (str/includes? html "Synthèse vocale indisponible"))
    (is (str/includes? html "lang=\"fr\""))
    (is (not (str/includes? html "Écouter la réponse")))
    (is (not (str/includes? html "moi")))))

(deftest correct-answer-renders-feedback-and-reference-audio-action
  (let [state (session/answer sample-pack (ready-state) "wa")
        html (render-state state)]
    (is (str/includes? html "Bravo !"))
    (is (str/includes? html "Bonne réponse"))
    (is (str/includes? html "Écouter la réponse"))
    (is (str/includes? html "Terminer la leçon"))))

(deftest incorrect-answer-still-shows-the-deterministic-correct-answer
  (let [state (session/answer sample-pack (ready-state) "o")
        html (render-state state)]
    (is (str/includes? html "Pas encore"))
    (is (str/includes? html "data-state=\"incorrect\""))
    (is (str/includes? html "/wa/"))))

(deftest completed-lesson-renders-score-and-restart
  (let [answered (session/answer sample-pack (ready-state) "wa")
        completed (session/advance sample-pack answered)
        html (render-state completed)]
    (is (str/includes? html "Leçon terminée"))
    (is (str/includes? html "1 / 1 bonnes réponses"))
    (is (str/includes? html "Objectif atteint"))
    (is (str/includes? html "Recommencer"))))

(deftest playback-options-require-immersive-opt-in
  (let [manual (ready-state)
        immersive (immersive-state)]
    (is (core/immersive-lesson? manual))
    (is (not (core/auto-mode? manual)))
    (is (nil? (core/auto-advance-ms manual)))
    (is (core/auto-mode? immersive))
    (is (core/auto-prompt? immersive))
    (is (core/auto-reference? immersive))
    (is (= 1000 (core/auto-advance-ms immersive)))))

(deftest immersive-player-renders-automatic-audio-and-exit-control
  (let [html (render-state (immersive-state))]
    (is (str/includes? html "lesson-section immersive"))
    (is (str/includes? html "Quitter le mode immersif"))
    (is (str/includes? html "Lecture automatique de la consigne"))
    (is (not (str/includes? html "Écouter la consigne")))
    (is (not (str/includes? html "Commencer en plein écran")))))

(deftest automatic-answer-speaks-reference-and-schedules-advancement
  (reset! core/practice-state (immersive-state))
  (let [spoken (atom [])
        advancements (atom 0)]
    (with-redefs [tts/speak! (fn [text {:keys [on-end]}]
                               (swap! spoken conj text)
                               (on-end)
                               :speaking)
                  core/schedule-auto-advance! (fn [] (swap! advancements inc))]
      (core/answer! "wa"))
    (is (= ["moi"] @spoken))
    (is (= 1 @advancements))
    (is (:answered? @core/practice-state))))

(deftest manual-answer-does-not-start-automatic-playback
  (reset! core/practice-state (ready-state))
  (let [spoken (atom [])
        advancements (atom 0)]
    (with-redefs [tts/speak! (fn [& args] (swap! spoken conj args))
                  core/schedule-auto-advance! (fn [] (swap! advancements inc))]
      (core/answer! "wa"))
    (is (empty? @spoken))
    (is (zero? @advancements))
    (is (:answered? @core/practice-state))))
