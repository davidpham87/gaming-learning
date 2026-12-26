(ns app.views.diagnostics
  (:require [app.config :as config]
            [app.playback :as playback]
            [app.state :as st]
            [cljs-components.ui.button :as button]
            [cljs-components.ui.card :as card]
            [clojure.string :as str]
            [learning.diagnostics :as diagnostics]
            [learning.session :as session]))

(defn parse-int-or [raw fallback]
  (if (str/blank? raw)
    fallback
    (let [parsed (js/parseInt raw 10)]
      (if (js/Number.isNaN parsed) fallback parsed))))

(defn- rule-number-field [label rule-key value minimum maximum]
  [:label.rule-field
   [:span label]
   [:input {:type "number" :value value :min minimum :max maximum :step 1
            :on-change #(st/update-draft-rule!
                         rule-key
                         (parse-int-or (-> % .-target .-value) 0))}]])

(defn- rule-checkbox [label rule-key checked?]
  [:label.rule-checkbox
   [:input {:type "checkbox" :checked checked?
            :on-change #(st/update-draft-rule!
                         rule-key (-> % .-target .-checked))}]
   [:span label]])

(defn- rule-fields [rules]
  [:div.rule-fields
   [rule-number-field "Points par bonne réponse" :correct-points
    (:correct-points rules) 0 10000]
   [rule-number-field "Points par erreur" :mistake-points
    (:mistake-points rules) -10000 0]
   [rule-number-field "Bonus de fin" :completion-bonus
    (:completion-bonus rules) 0 100000]
   [rule-number-field "Bonus par seconde" :time-bonus-per-second
    (:time-bonus-per-second rules) 0 1000]
   [:label.rule-field
    [:span "Durée en secondes"]
    [:input {:type "number" :value (quot (:time-limit-ms rules) 1000)
             :min 1 :max 3600 :step 1
             :on-change #(st/update-draft-rule!
                          :time-limit-ms
                          (* 1000 (parse-int-or (-> % .-target .-value) 0)))}]]])

(defn rules-editor [state]
  (when (:pack state)
    (let [rules (or (:draft-rules state)
                    (session/effective-rules (:pack state) state))]
      [card/card {:skin config/component-skin :class "app-status rules-card"}
       [:details.lesson-settings
        [:summary "Minuteur et score"]
        [:form.rules-form {:data-rules-form "true"
                           :on-submit playback/apply-rules!}
         [:div.rule-toggles
          [rule-checkbox "Activer les points" :scoring? (:scoring? rules)]
          [rule-checkbox "Activer le minuteur" :timer? (:timer? rules)]]
         [rule-fields rules]
         (when (:rules-error state)
           [:p.form-error {:role "alert"} (:rules-error state)])
         [:p.rules-help
          (str "Appliquer enregistre ces règles et recommence la leçon. "
               "Une leçon en cours est marquée comme interrompue.")]
         [:div.rules-actions
          [button/button {:skin config/component-skin :variant :primary
                          :size :lg :type "submit"
                          :class "app-button apply-rules-button"}
           "Appliquer et recommencer"]
          [button/button {:skin config/component-skin :variant :tonal
                          :size :lg :type "button"
                          :class "app-button secondary"
                          :on-click st/reset-draft-rules!}
           "Valeurs de la leçon"]]]]])))

(defn- format-time [timestamp]
  (if timestamp (.toLocaleString (js/Date. timestamp) "fr-FR") "—"))

(defn- percent [value]
  (str (js/Math.round (* 100 (or value 0))) " %"))

(def outcome-labels
  {:in-progress "En cours"
   :completed "Terminée"
   :expired "Temps écoulé"
   :abandoned "Interrompue"})

(defn- storage-message [state]
  (case (:storage-status state)
    :ready (if (= :opfs-worker (:storage-mode state))
             "Sauvegarde SQLite WASM (OPFS · Web Worker) active."
             "Sauvegarde SQLite WASM active sur cet appareil.")
    :memory (str "Mode mémoire : SQLite WASM est indisponible. "
                 "Les nouveaux résultats ne survivront pas au rechargement.")
    "Initialisation de la sauvegarde SQLite WASM…"))

(defn- run-history-table [runs]
  [:div.table-scroll {:tabIndex 0 :role "region" :aria-labelledby "runs-cap"}
   [:table
    [:caption#runs-cap.sr-only "Historique des leçons et minuteurs"]
    [:thead
     [:tr [:th {:scope "col"} "Date"] [:th {:scope "col"} "Leçon"]
      [:th {:scope "col"} "Résultat"] [:th {:scope "col"} "Score"]
      [:th {:scope "col"} "Bonnes réponses"]
      [:th {:scope "col"} "Temps restant"]]]
    [:tbody
     (for [run runs]
       ^{:key (:run/id run)}
       [:tr
        [:td {:data-label "Date"} (format-time (:run/started-at-ms run))]
        [:td {:data-label "Leçon"} (:run/lesson-id run)]
        [:td {:data-label "Résultat"}
         (get outcome-labels (:run/status run) "Inconnu")]
        [:td {:data-label "Score"} (:run/score run)]
        [:td {:data-label "Bonnes réponses"}
         (str (:run/correct-count run) " / " (:run/exercise-count run))]
        [:td {:data-label "Temps restant"}
         (if (some? (:run/remaining-ms run))
           (str (session/remaining-seconds
                 {:remaining-ms (:run/remaining-ms run)}) " s")
           "—")]])]]])

(defn- attempt-history-table [attempts]
  [:div.table-scroll {:tabIndex 0 :role "region"
                      :aria-labelledby "attempts-cap"}
   [:table
    [:caption#attempts-cap.sr-only "Historique des dernières réponses"]
    [:thead
     [:tr [:th {:scope "col"} "Date"] [:th {:scope "col"} "Exercice"]
      [:th {:scope "col"} "Réponse"] [:th {:scope "col"} "Résultat"]
      [:th {:scope "col"} "Entrée"] [:th {:scope "col"} "Points"]]]
    [:tbody
     (for [attempt attempts]
       ^{:key (:attempt/id attempt)}
       [:tr
        [:td {:data-label "Date"} (format-time (:attempt/at-ms attempt))]
        [:td {:data-label "Exercice"} (:attempt/exercise-id attempt)]
        [:td {:data-label "Réponse"} (:attempt/choice-id attempt)]
        [:td {:data-label "Résultat"}
         (str (if (:attempt/correct? attempt) "Correct" "Erreur")
              (when (:attempt/retry? attempt) " · réessai"))]
        [:td {:data-label "Entrée"}
         (case (:attempt/input-method attempt) :voice "Voix" "Choix")]
        [:td {:data-label "Points"} (:attempt/points-delta attempt)]])]]])

(defn- trigger-json-download! [json]
  (let [blob (js/Blob. #js [json] #js {:type "application/json"})
        url (.createObjectURL js/URL blob)
        link (.createElement js/document "a")]
    (set! (.-href link) url)
    (set! (.-download link) "gaming-learning-progress.json")
    (.click link)
    (.revokeObjectURL js/URL url)
    (st/announce! "Export JSON prêt.")))

(defn- download-export! []
  (when (and (exists? js/Blob) (exists? js/URL) (exists? js/document))
    (-> (st/export-diagnostics-json-async!)
        (.then trigger-json-download!))))

(defn- privacy-controls [state]
  [:div.privacy-controls
   [:div.rules-actions
    [button/button {:skin config/component-skin :variant :tonal
                    :size :lg :type "button"
                    :class "app-button secondary"
                    :on-click download-export!}
     "Exporter JSON"]
    [button/button {:skin config/component-skin :variant :tonal
                    :size :lg :type "button"
                    :class "app-button secondary"
                    :on-click st/request-clear-data!}
     "Effacer l’historique"]]
   (when (:confirm-clear? state)
     [:div.confirm-clear-box {:role "alertdialog"
                              :aria-labelledby "confirm-clear-title"
                              :data-confirm-clear "true"}
      [:p#confirm-clear-title "Tout effacer ? Cette action est définitive."]
      [:div.rules-actions
       [button/button {:skin config/component-skin :variant :danger
                       :size :sm :type "button"
                       :class "app-button confirm-clear-yes"
                       :on-click #(do (playback/cancel-auto-advance!)
                                      (playback/cancel-celebration!)
                                      (playback/cancel-countdown!)
                                      (playback/stop-speech!)
                                      (st/clear-local-data!))}
        "Confirmer"]
       [button/button {:skin config/component-skin :variant :tonal
                       :size :sm :type "button"
                       :class "app-button secondary"
                       :on-click st/cancel-clear-data!}
        "Annuler"]]])])

(defn- summary-list [overall]
  [:dl.diagnostic-summary
   [:div [:dt "Réponses"] [:dd (:attempts overall)]]
   [:div [:dt "Réussite"] [:dd (percent (:accuracy overall))]]
   [:div [:dt "Erreurs"] [:dd (:mistakes overall)]]
   [:div [:dt "Réessais"] [:dd (:retries overall)]]
   [:div [:dt "Leçons terminées"] [:dd (:completed-runs overall)]]
   [:div [:dt "Points des leçons terminées"] [:dd (:score overall)]]])

(defn diagnostics-view [state]
  (when (and (:pack state) (:diagnostics-conn state))
    (let [conn (:diagnostics-conn state)
          overall (diagnostics/overall conn)
          runs (diagnostics/recent-runs conn 20)
          attempts (diagnostics/attempt-history conn 50)]
      [card/card {:skin config/component-skin
                  :class "app-status diagnostics-card"
                  :data-diagnostics "true"
                  :aria-labelledby "diagnostics-title"}
       [:h2 {:id "diagnostics-title"} "Tes progrès"]
       [:p.storage-status {:data-storage-status (name (:storage-status state))
                           :role "status"}
        (storage-message state)]
       (when (:external-storage-change? state)
         [:p.draft-notice {:role "alert"}
          (str "Un autre onglet a modifié les données locales. "
               "Recharge la page pour éviter d’écraser l’historique.")])
       (when (and (= :memory (:storage-status state)) (:storage-error state))
         [:p.storage-error (:storage-error state)])
       [summary-list overall]
       (if (zero? (:attempts overall))
         [:p.empty-diagnostics
          (str "Réponds à un exercice pour voir ici tes progrès, "
               "tes erreurs et tes réessais.")]
         [:div.diagnostic-details
          [:section [:h3 "Évolution et minuteurs"] [run-history-table runs]]
          [:section [:h3 "Dernières réponses"]
           [attempt-history-table attempts]]])
       [privacy-controls state]])))
