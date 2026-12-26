(ns app.views.parent
  (:require [app.config :as config]
            [app.state :as st]
            [app.views.diagnostics :as diag-views]
            [cljs-components.theme :as theme]
            [cljs-components.ui.button :as button]
            [cljs-components.ui.card :as card]
            [cljs-components.ui.theme-switcher :as theme-switcher]
            [learning.schema :as schema]
            [re-frame.core :as rf]
            [reagent.core :as r]))

(defn theme-control [current-theme]
  [theme-switcher/theme-select
   {:skin config/component-skin
    :value current-theme
    :aria-label "Color theme"
    :on-change #(rf/dispatch-sync
                 [::theme/set %
                  {:theme/storage-key config/theme-storage-key}])}])

(defn foundation-status []
  [card/card {:skin config/component-skin :class "app-status"
              :aria-labelledby "foundation-title"}
   [:h3 {:id "foundation-title"} "Foundation implemented"]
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

(defn- gate-actions []
  [:div.rules-actions
   [button/button {:skin config/component-skin :variant :primary :size :lg
                   :type "submit" :class "app-button"}
    "Déverrouiller"]
   [button/button {:skin config/component-skin :variant :tonal :size :lg
                   :type "button" :class "app-button secondary"
                   :on-click st/close-parent-modal!}
    "Retour au jeu"]])

(defn- gate-view [state]
  (let [{:keys [a b input error?]} (:parent-gate state)]
    [:form.parent-gate-form {:data-parent-gate "true"
                             :on-submit st/submit-parent-gate!}
     [:p.app-lead
      (str "Pour protéger les réglages et l’historique, "
           "réponds à cette opération :")]
     [:label.rule-field {:for "parent-gate-input"}
      [:span (str "Combien font " a " × " b " ?")]
      [:input#parent-gate-input
       {:type "text" :inputMode "numeric" :autoComplete "off"
        :value (or input "")
        :aria-invalid (when error? "true")
        :aria-describedby (when error? "parent-gate-error")
        :on-change #(st/update-parent-gate-input! (-> % .-target .-value))}]]
     (when error?
       [:p#parent-gate-error.form-error {:role "alert"}
        "Ce n’est pas le bon résultat. Réessaie."])
     [gate-actions]]))

(defn- kid-mode-group [state]
  [:div.mode-switcher {:role "group" :aria-label "Mode enfant"}
   [button/button {:skin config/component-skin
                   :variant (if (st/discovery-mode? state) :primary :tonal)
                   :size :sm :aria-pressed (st/discovery-mode? state)
                   :on-click #(st/set-kid-mode! :discovery)}
    "Découverte (3–5 ans)"]
   [button/button {:skin config/component-skin
                   :variant (if (st/discovery-mode? state) :tonal :primary)
                   :size :sm :aria-pressed (not (st/discovery-mode? state))
                   :on-click #(st/set-kid-mode! :challenge)}
    "Défi (6–8 ans)"]])

(defn- parent-preferences [current-theme state]
  [card/card {:skin config/component-skin :class "app-status parent-prefs"}
   [:h3 "Préférences d’affichage et audio"]
   [:div.parent-prefs-grid
    [:div.rule-field
     [:span "Thème visuel"]
     [theme-control current-theme]]
    [:div.rule-field
     [:span "Mode enfant"]
     [kid-mode-group state]]
    [button/button {:skin config/component-skin :variant :tonal :size :sm
                    :aria-pressed (boolean (:sfx-enabled? state))
                    :on-click st/toggle-sfx!}
     (if (:sfx-enabled? state)
       "Effets sonores : activés"
       "Effets sonores : coupés")]]])

(defn- parent-links []
  [card/card {:skin config/component-skin :class "app-status parent-links"}
   [:h3 "Documentation et aperçu"]
   [:div.rules-actions
    [:a.app-button.secondary {:href "./docs/"} "Documentation"]
    [:a.app-button.secondary {:href "./docs/cli/"} "CLI"]
    [button/button {:skin config/component-skin :variant :tonal :size :sm
                    :class "app-button secondary"
                    :on-click #(do (st/set-section! :games)
                                   (st/close-parent-modal!))}
     "Aperçu Jeux (Phase 5)"]
    [button/button {:skin config/component-skin :variant :tonal :size :sm
                    :class "app-button secondary"
                    :on-click #(do (st/set-section! :learning)
                                   (st/close-parent-modal!))}
     "Retour aux leçons"]]])

(defn- unlocked-content [current-theme state]
  [:div.parent-content {:data-parent-unlocked "true"}
   [:p.draft-notice
    (str "Brouillon d’entraînement local : audio à valider. "
         "Aucun crédit ni classement.")]
   [parent-preferences current-theme state]
   [diag-views/rules-editor state]
   [diag-views/diagnostics-view state]
   [foundation-status]
   [parent-links]])

(defn- sync-dialog! [^js el open?]
  (when (and el (fn? (.-showModal el)))
    (cond
      (and open? (not (.-open el))) (.showModal el)
      (and (not open?) (.-open el)) (.close el))))

(defn- parent-dialog-header [state]
  [:div.parent-dialog-header
   [:h2 {:id "parent-dialog-title"}
    (if (:parent-unlocked? state)
      "Espace parents"
      "Accès réservé aux parents")]
   [button/button {:skin config/component-skin :variant :tonal :size :sm
                   :class "parent-close-button"
                   :aria-label "Fermer l’espace parents"
                   :on-click st/close-parent-modal!}
    "Fermer"]])

(defn parent-dialog [current-theme state]
  (let [el-ref (r/atom nil)
        open? (boolean (:parent-modal-open? state))]
    (sync-dialog! @el-ref open?)
    [:dialog.parent-dialog
     {:ref (fn [el] (reset! el-ref el) (sync-dialog! el open?))
      :aria-labelledby "parent-dialog-title"
      :data-parent-open (when open? "true")
      :on-cancel (fn [e] (.preventDefault e) (st/close-parent-modal!))
      :on-close (fn [_] (when (:parent-modal-open? @st/practice-state)
                          (st/close-parent-modal!)))}
     [parent-dialog-header state]
     (if (:parent-unlocked? state)
       [unlocked-content current-theme state]
       [gate-view state])]))
