(ns app.views.toybox
  (:require [app.animation :as animation]
            [app.audio :as audio]
            [app.config :as config]
            [app.playback :as playback]
            [app.state :as st]
            [cljs-components.ui.button :as button]
            [cljs-components.ui.card :as card]
            [learning.toybox :as toybox]))

(defn- featured-toy [toys unlocked selected-id]
  (let [by-id (into {} (map (juxt :toy/id identity) toys))]
    (or (when (contains? unlocked selected-id) (get by-id selected-id))
        (some #(when (contains? unlocked (:toy/id %)) %) toys))))

(defn- toy-stage [toy]
  [:div.toybox-stage {:data-toy-stage (:toy/id toy)}
   ^{:key (:toy/id toy)}
   [animation/view {:asset (:toy/asset toy)
                    :fallback-uri (:toy/fallback-uri toy)
                    :word (:toy/word toy)
                    :clock audio/playback-position
                    :subscribe audio/add-listener!
                    :transparent? true}]
   [:div.toybox-stage-actions
    [:h3.toybox-word (:toy/word toy)]
    [button/button {:skin config/component-skin :variant :primary :size :lg
                    :class "app-button"
                    :on-click #(playback/speak-text!
                                (:toy/speech-text toy)
                                {:asset-id (:toy/audio-asset-id toy)})}
     "Réécouter"]]])

(defn- toy-card [toy unlocked? selected?]
  [button/button {:skin config/component-skin
                  :variant (cond selected? :primary
                                 unlocked? :tonal
                                 :else :tonal)
                  :size :sm
                  :class (str "toy-card"
                              (when unlocked? " unlocked")
                              (when selected? " selected"))
                  :disabled (not unlocked?)
                  :aria-pressed (when unlocked? selected?)
                  :data-toy-id (:toy/id toy)
                  :data-unlocked (if unlocked? "true" "false")
                  :on-click #(when unlocked?
                               (st/select-toy! (:toy/id toy))
                               (playback/speak-text!
                                (:toy/speech-text toy)
                                {:asset-id (:toy/audio-asset-id toy)}))}
   [:span.toy-card-label (if unlocked? (:toy/word toy) "?")]
   [:span.toy-card-badge {:aria-hidden "true"} (if unlocked? "★" "🔒")]])

(defn toybox-view [state]
  (let [toys (toybox/pack-toys (st/active-base-pack state))
        unlocked (toybox/unlocked-toy-ids toys (:diagnostics-conn state))
        active-toy (featured-toy toys unlocked (:selected-toy-id state))]
    [card/card {:skin config/component-skin
                :class "app-status toybox-view"
                :data-toybox "true"
                :aria-labelledby "toybox-title"}
     [:div.toybox-header
      [:h2 {:id "toybox-title"}
       (str "Ma boîte à jouets 3D · " (count unlocked) " / " (count toys))]
      [button/button {:skin config/component-skin :variant :tonal :size :sm
                      :on-click #(st/set-section! :learning)}
       "← Retour aux jeux"]]
     (if active-toy
       [toy-stage active-toy]
       [:p.app-lead
        (str "Réussis un exercice pour débloquer ton premier jouet 3D "
             "animé !")])
     [:div.toybox-grid {:role "group" :aria-label "Jouets 3D"}
      (for [toy toys]
        ^{:key (:toy/id toy)}
        [toy-card toy
         (contains? unlocked (:toy/id toy))
         (= (:toy/id toy) (:toy/id active-toy))])]]))
