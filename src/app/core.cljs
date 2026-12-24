(ns app.core
  (:require [app.config :as config]
            [app.tts :as tts]
            [cljs.reader :as reader]
            [cljs-components.style.core :as style]
            [cljs-components.style.semantic-css]
            [cljs-components.style.unstyled]
            [cljs-components.theme :as theme]
            [cljs-components.ui.button :as button]
            [cljs-components.ui.card :as card]
            [cljs-components.ui.layout :as layout]
            [cljs-components.ui.theme-switcher :as theme-switcher]
            [clojure.string :as str]
            [learning.cli :as cli]
            [learning.content :as content]
            [learning.reading :as reading]
            [learning.schema :as schema]
            [learning.session :as session]
            [re-frame.core :as rf]
            [reagent.core :as r]
            [reagent.dom.client :as reagent-dom]))

(defn initial-state []
  (merge {:status :loading
          :pack nil
          :error nil
          :tts-status :idle
          :tts-supported false
          :tts-voices []}
         (session/start)))

(defonce practice-state (r/atom (initial-state)))
(defonce react-root (atom nil))
(defonce pack-request-started? (atom false))
(defonce tts-cleanup (atom nil))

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

(defn- validation-errors [pack]
  (concat (content/validate-pack pack cli/default-exercise-types)
          (reading/pack-errors pack true)))

(defn- install-pack! [edn]
  (let [pack (reader/read-string edn)
        errors (validation-errors pack)]
    (if (seq errors)
      (throw (ex-info "French pack validation failed" {:errors errors}))
      (swap! practice-state
             (fn [state]
               (merge state
                      {:status :ready :pack pack :error nil}
                      (session/start)))))))

(defn load-pack! []
  (-> (js/fetch "./packs/french-foundations.edn")
      (.then (fn [response]
               (if (.-ok response)
                 (.text response)
                 (throw (js/Error. (str "Pack HTTP " (.-status response)))))))
      (.then install-pack!)
      (.catch (fn [error]
                (swap! practice-state assoc
                       :status :error
                       :error (or (.-message error) (str error)))))))

(defn start-pack-load! []
  (when (compare-and-set! pack-request-started? false true)
    (load-pack!)))

(defn retry-load! []
  (reset! pack-request-started? false)
  (swap! practice-state
         (fn [state]
           (merge state {:status :loading :error nil} (session/start))))
  (start-pack-load!))

(defn- status-keyword [value]
  (if (keyword? value) value (keyword (str value))))

(defn speak-text! [text]
  (if (str/blank? text)
    (swap! practice-state assoc :tts-status :voice-unavailable)
    (do
      (swap! practice-state assoc :tts-status :speaking)
      (let [result (tts/speak!
                    text
                    {:locale tts/default-locale
                     :on-end #(swap! practice-state assoc :tts-status :idle)
                     :on-error #(swap! practice-state assoc
                                       :tts-status (status-keyword %))})]
        (when-not (= :speaking result)
          (swap! practice-state assoc :tts-status result))))))

(defn stop-speech! []
  (tts/stop!)
  (swap! practice-state assoc :tts-status :idle))

(defn answer! [choice-id]
  (stop-speech!)
  (swap! practice-state
         (fn [state]
           (merge state (session/answer (:pack state) state choice-id)))))

(defn advance! []
  (stop-speech!)
  (swap! practice-state
         (fn [state]
           (merge state (session/advance (:pack state) state)))))

(defn restart! []
  (stop-speech!)
  (swap! practice-state
         (fn [state]
           (merge state (session/restart-lesson state)))))

(defn next-lesson! []
  (stop-speech!)
  (swap! practice-state
         (fn [state]
           (merge state (session/next-lesson (:pack state) state)))))

(defn- french-voice [state]
  (when (:tts-supported state)
    (tts/select-voice (:tts-voices state) tts/default-locale)))

(defn- audio-enabled? [state]
  (some? (french-voice state)))

(defn init-tts! []
  (when-let [cleanup @tts-cleanup]
    (cleanup))
  (let [supported? (tts/supported?)]
    (swap! practice-state assoc
           :tts-supported supported?
           :tts-voices (tts/voices))
    (reset! tts-cleanup
            (tts/watch-voices!
             #(swap! practice-state assoc :tts-voices %)))))

(defn- audio-button [state text label]
  [button/button
   {:skin config/component-skin
    :variant :tonal
    :size :lg
    :class "audio-button app-button secondary"
    :disabled (not (audio-enabled? state))
    :on-click #(speak-text! text)}
   label])

(defn- tts-notice [state]
  (let [status (:tts-status state)
        voice (french-voice state)]
    [:p.tts-notice
     (cond
       (= :speaking status)
       "Lecture de la voix locale sur cet appareil…"

       (#{:unsupported :voice-unavailable} status)
       "Voix française locale indisponible : utilise le texte et les choix."

       (not (#{:idle :speaking} status))
       "La lecture audio a échoué : utilise le texte et les choix."

       (not (:tts-supported state))
       "Synthèse vocale indisponible : utilise le texte et les choix."

       (nil? voice)
       "Voix française locale en chargement ou indisponible : utilise le texte."

       :else
       (str "Voix locale : " (tts/voice-label voice)
            ". Audio généré à ta demande ; validation française requise."))]))

(defn- current-locale [state]
  (or (get-in state [:pack :default-locale]) tts/default-locale))

(defn- lesson-title [state]
  (reading/localized-text
   (get-in state [:pack :lessons (:lesson-index state) :title/i18n])
   (current-locale state)))

(defn- prompt-view [exercise state]
  (let [prompt (:prompt exercise)
        locale (current-locale state)
        word (:word prompt)
        grapheme (:grapheme prompt)
        upper (:grapheme-upper prompt)]
    [:div.exercise-prompt
     (if word
       [:p.word-display {:lang locale} word]
       [:p.grapheme-display {:lang locale}
        (if upper (str grapheme " · " upper) grapheme)])
     [:p.app-lead
      (reading/localized-text (:instruction/i18n prompt) locale)]
     [audio-button state (reading/prompt-speech-text exercise)
      "Écouter la consigne"]]))

(defn- choice-view [exercise state choice]
  (let [choice-id (:choice/id choice)
        selected? (= choice-id (:selected-choice state))
        answered? (:answered? state)
        correct? (reading/correct-choice? exercise choice-id)
        variant (cond
                  (and answered? correct?) :primary
                  (and answered? selected?) :danger
                  :else :tonal)]
    [button/button
     {:skin config/component-skin
      :variant variant
      :size :lg
      :class "answer-button"
      :disabled answered?
      :aria-pressed selected?
      :on-click #(answer! choice-id)}
     (reading/choice-label choice (current-locale state))]))

(defn- correct-choice [exercise]
  (let [correct-ids (set (get-in exercise [:answer-key :choice-ids]))]
    (first (filter #(contains? correct-ids (:choice/id %))
                   (get-in exercise [:response :choices])))))

(defn- feedback-view [exercise state]
  (when (:answered? state)
    (let [correct? (reading/correct-choice? exercise (:selected-choice state))
          correct (correct-choice exercise)
          expected (get-in exercise [:answer-key :expected])
          lesson (session/current-lesson (:pack state) state)
          last? (= (:exercise-index state)
                   (dec (count (:exercise-refs lesson))))]
      [:div.feedback
       {:data-state (if correct? "correct" "incorrect")
        :role "status"
        :aria-live "polite"}
       [:h3 (if correct? "Bravo !" "Pas encore")]
       [:p "Bonne réponse : "
        [:strong (reading/choice-label correct (current-locale state))]]
       (when expected
         [:p (str "Graphème : " (:grapheme expected)
                  " · Son : " (:phoneme expected))])
       [audio-button state (reading/reference-speech-text exercise)
        "Écouter la réponse"]
       [button/button
        {:skin config/component-skin
         :variant :primary
         :size :lg
         :class "app-button"
         :on-click #(advance!)}
        (if last? "Terminer la leçon" "Exercice suivant")]])))

(defn- exercise-view [state]
  (let [exercise (session/current-exercise (:pack state) state)
        lesson (session/current-lesson (:pack state) state)
        total (count (:exercise-refs lesson))]
    [card/card
     {:skin config/component-skin
      :class "app-status lesson-player"
      :aria-labelledby "exercise-title"}
     [:p.draft-notice
      "Brouillon d’entraînement local : audio à valider. Aucun crédit ni classement."]
     [:div.lesson-meta
      [:span (lesson-title state)]
      [:span (str "Exercice " (inc (:exercise-index state)) " / " total)]]
     [:h2 {:id "exercise-title"} "Associe le graphème au son"]
     [prompt-view exercise state]
     [:div.answer-list {:role "group" :aria-label "Réponses"}
      (for [choice (get-in exercise [:response :choices])]
        ^{:key (:choice/id choice)}
        [choice-view exercise state choice])]
     [tts-notice state]
     [feedback-view exercise state]]))

(defn- lesson-complete-view [state]
  (let [pack (:pack state)
        lesson (session/current-lesson pack state)
        total (count (:exercise-refs lesson))
        correct (session/correct-count pack state)
        passed? (session/lesson-passed? pack state)]
    [card/card
     {:skin config/component-skin
      :class "app-status lesson-player"
      :aria-labelledby "lesson-complete-title"}
     [:h2 {:id "lesson-complete-title"} "Leçon terminée"]
     [:p.lesson-score (str correct " / " total " bonnes réponses")]
     [:p (if passed?
           "Objectif atteint !"
           "Continue à t’entraîner pour atteindre l’objectif.")]
     [:div.lesson-actions
      [button/button
       {:skin config/component-skin
        :variant :tonal
        :size :lg
        :class "app-button secondary"
        :on-click #(restart!)}
       "Recommencer"]
      (when (session/next-lesson-available? pack state)
        [button/button
         {:skin config/component-skin
          :variant :primary
          :size :lg
          :class "app-button"
          :on-click #(next-lesson!)}
         "Leçon suivante"])]]))

(defn practice-view [state]
  (cond
    (= :loading (:status state))
    [card/card {:skin config/component-skin :class "app-status lesson-player"}
     [:p {:role "status"} "Chargement des leçons françaises…"]]

    (= :error (:status state))
    [card/card {:skin config/component-skin :class "app-status lesson-player"}
     [:div {:role "alert"}
      [:h2 "Impossible de charger les leçons"]
      [:p (:error state)]
      [button/button
       {:skin config/component-skin
        :variant :primary
        :size :lg
        :class "app-button"
        :on-click #(retry-load!)}
       "Réessayer"]]]

    (:lesson-complete? state)
    [lesson-complete-view state]

    :else
    [exercise-view state]))

(defn hero []
  [card/card {:skin config/component-skin :class "app-hero"}
   [:p.app-eyebrow "French reading · mobile first"]
   [:h1 "Read, calculate, and play."]
   [:p.app-lead
    "Practice French letter sounds and short words with local browser audio "
    "and text-based fallbacks."]
   [:div.app-actions
    [action-link "#lesson-player" "Start French lessons"]]])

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
    [:li "Reusable components with switchable skins and color themes"]
    [:li "French letter-sound lessons with local browser TTS"]]])

(defn app
  ([] (app @(rf/subscribe [::theme/current]) @practice-state))
  ([current-theme]
   (app current-theme @practice-state))
  ([current-theme state]
   [layout/page-container
    {:skin config/component-skin :class "app-shell"}
    [app-header current-theme]
    [layout/main
     {:skin config/component-skin
      :id "main-content"
      :class "app-main"}
     [:section.lesson-section
      {:id "lesson-player"
       :lang "fr"
       :aria-label "Leçons de français"}
      [practice-view state]]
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
      (init-tts!)
      (start-pack-load!)
      (let [root (or @react-root
                     (reset! react-root
                             (reagent-dom/create-root element)))]
        (reagent-dom/render root [app])))))

(init)
