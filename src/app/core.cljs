(ns app.core
  (:require [app.animation :as animation]
            [app.audio :as audio]
            [app.config :as config]
            [app.tts :as tts]
            [app.voice-input :as voice-input]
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
          :tts-voices []
          :immersive? false
          :fullscreen? false
          :fullscreen-error? false
          :response-mode :grapheme->sound
          :voice-input-status :idle}
         (session/start)))

(defonce practice-state (r/atom (initial-state)))
(defonce react-root (atom nil))
(defonce pack-request-started? (atom false))
(defonce tts-cleanup (atom nil))
(defonce fullscreen-cleanup (atom nil))
(defonce auto-advance-timer (atom nil))
(defonce playback-generation (atom 0))

(declare advance! stop-speech!)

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
                      {:status :ready :pack pack :error nil
                       :response-mode :grapheme->sound}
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
           (merge state {:status :loading :error nil
                         :response-mode :grapheme->sound}
                  (session/start))))
  (start-pack-load!))

(defn lesson-playback [state]
  (get-in state [:pack :lessons (:lesson-index state) :playback] {}))

(defn immersive-lesson? [state]
  (true? (:immersive? (lesson-playback state))))

(defn minimal-layout? [state]
  (= :minimal (:layout (lesson-playback state))))

(defn auto-mode? [state]
  (and (:immersive? state) (immersive-lesson? state)))

(defn auto-prompt? [state]
  (and (auto-mode? state)
       (true? (:auto-prompt? (lesson-playback state)))))

(defn auto-reference? [state]
  (and (auto-mode? state)
       (true? (:auto-reference? (lesson-playback state)))))

(defn auto-advance-ms [state]
  (when (auto-mode? state)
    (:auto-advance-ms (lesson-playback state))))

(defn cancel-auto-advance! []
  (swap! playback-generation inc)
  (when-let [timer @auto-advance-timer]
    (js/clearTimeout timer))
  (reset! auto-advance-timer nil))

(defn- set-body-immersive! [enabled?]
  (when (and (exists? js/document) (.-body js/document))
    (.toggle (.-classList (.-body js/document)) "immersive-active" enabled?)))

(defn- exit-browser-fullscreen! []
  (when (and (exists? js/document)
             (.-fullscreenElement js/document)
             (fn? (.-exitFullscreen js/document)))
    (let [result (.exitFullscreen js/document)]
      (when result
        (.catch result (fn [_] nil))))))

(defn- request-browser-fullscreen! []
  (let [element (when (exists? js/document)
                  (.getElementById js/document "lesson-player"))]
    (if (and element (fn? (.-requestFullscreen element)))
      (try
        (let [request (.requestFullscreen element)]
          (when request
            (-> request
                (.then (fn [_]
                         (swap! practice-state assoc
                                :fullscreen? true :fullscreen-error? false)))
                (.catch (fn [_]
                          (swap! practice-state assoc
                                 :fullscreen? false :fullscreen-error? true))))))
        (catch :default _
          (swap! practice-state assoc :fullscreen? false :fullscreen-error? true)))
      (swap! practice-state assoc :fullscreen? false :fullscreen-error? true))))

(defn- status-keyword [value]
  (if (keyword? value) value (keyword (str value))))

(defn- asset-by-id [state asset-id]
  (some #(when (= asset-id (:asset/id %)) %)
        (get-in state [:pack :assets])))

(defn- speak-browser! [text {:keys [on-end on-error]}]
  (if (str/blank? text)
    (do
      (swap! practice-state assoc :tts-status :voice-unavailable)
      (when on-error (on-error :voice-unavailable))
      :voice-unavailable)
    (let [result (tts/speak!
                  text
                  {:locale tts/default-locale
                   :on-end (fn []
                             (swap! practice-state assoc :tts-status :idle)
                             (when on-end (on-end)))
                   :on-error (fn [error]
                               (swap! practice-state assoc
                                      :tts-status (status-keyword error))
                               (when on-error (on-error error)))})]
      (when-not (= :speaking result)
        (swap! practice-state assoc :tts-status result))
      result)))

(defn speak-text!
  ([text]
   (speak-text! text {}))
  ([text {:keys [asset-id on-end on-error]}]
   (stop-speech!)
   (let [asset (asset-by-id @practice-state asset-id)
         src (:media/uri asset)
         handle-end (fn []
                      (swap! practice-state assoc :tts-status :idle)
                      (when on-end (on-end)))]
     (swap! practice-state assoc :tts-status :speaking)
     (if (seq src)
       (let [result (audio/play!
                     src
                     {:on-end handle-end
                      :duration-ms (:duration-ms asset)
                      :on-error (fn [_]
                                  (speak-browser! text
                                                  {:on-end on-end :on-error on-error}))})]
         (if (= :unsupported result)
           (speak-browser! text {:on-end on-end :on-error on-error})
           result))
       (speak-browser! text {:on-end on-end :on-error on-error})))))

(defn play-prompt! []
  (let [state @practice-state]
    (when-not (:lesson-complete? state)
      (when-let [exercise (session/current-exercise (:pack state) state)]
        (speak-text! (reading/prompt-speech-text exercise)
                     {:asset-id (get-in exercise [:prompt :audio-asset/id])})))))

(defn schedule-auto-advance! []
  (when-let [delay-ms (auto-advance-ms @practice-state)]
    (cancel-auto-advance!)
    (let [generation @playback-generation
          lesson-index (:lesson-index @practice-state)
          exercise-index (:exercise-index @practice-state)]
      (reset! auto-advance-timer
              (js/setTimeout
               (fn []
                 (reset! auto-advance-timer nil)
                 (let [state @practice-state]
                   (when (and (= generation @playback-generation)
                              (auto-mode? state)
                              (:answered? state)
                              (= lesson-index (:lesson-index state))
                              (= exercise-index (:exercise-index state)))
                     (advance!))))
               delay-ms)))))

(defn play-reference! []
  (let [state @practice-state]
    (when-let [exercise (session/current-exercise (:pack state) state)]
      (cancel-auto-advance!)
      (let [text (reading/reference-speech-text exercise)
            asset-id (get-in exercise [:answer-key :reference-answer :audio-asset/id])]
        (if (auto-reference? state)
          (speak-text! text
                       {:asset-id asset-id
                        :on-end #(schedule-auto-advance!)
                        :on-error (fn [_] (schedule-auto-advance!))})
          (speak-text! text {:asset-id asset-id}))))))

(defn stop-speech! []
  (audio/stop!)
  (voice-input/stop!)
  (tts/stop!)
  (swap! practice-state assoc :tts-status :idle :voice-input-status :idle))

(defn exit-immersive! []
  (cancel-auto-advance!)
  (stop-speech!)
  (set-body-immersive! false)
  (swap! practice-state assoc
         :immersive? false :fullscreen? false :fullscreen-error? false
         :response-mode :grapheme->sound)
  (exit-browser-fullscreen!))

(defn start-immersive! []
  (cancel-auto-advance!)
  (stop-speech!)
  (swap! practice-state assoc :immersive? true :fullscreen-error? false)
  (set-body-immersive! true)
  (request-browser-fullscreen!)
  (when (auto-prompt? @practice-state)
    (play-prompt!)))

(defn sync-fullscreen! []
  (when (exists? js/document)
    (let [was-active? (true? (:fullscreen? @practice-state))
          active? (some? (.-fullscreenElement js/document))]
      (swap! practice-state assoc :fullscreen? active?)
      (when (and was-active? (not active?) (:immersive? @practice-state))
        (exit-immersive!)))))

(defn init-fullscreen! []
  (when-let [cleanup @fullscreen-cleanup]
    (cleanup))
  (when (exists? js/document)
    (let [handler (fn [_] (sync-fullscreen!))]
      (.addEventListener js/document "fullscreenchange" handler)
      (reset! fullscreen-cleanup
              (fn [] (.removeEventListener js/document "fullscreenchange" handler))))))

(defn answer!
  ([choice-id]
   (answer! choice-id nil))
  ([choice-id input-method]
   (let [state @practice-state
         exercise (session/current-exercise (:pack state) state)
         correct-ids (reading/correct-choice-ids exercise (:response-mode state))]
     (cancel-auto-advance!)
     (stop-speech!)
     (let [next-state (swap! practice-state
                             (fn [current]
                               (merge current
                                      (session/answer (:pack current) current choice-id
                                                      correct-ids input-method))))]
       (cond
         (auto-reference? next-state)
         (play-reference!)

         (some? (auto-advance-ms next-state))
         (schedule-auto-advance!))))))

(defn advance! []
  (cancel-auto-advance!)
  (stop-speech!)
  (let [next-state (swap! practice-state
                          (fn [state]
                            (merge state (session/advance (:pack state) state))))]
    (when (auto-prompt? next-state)
      (play-prompt!))))

(defn restart! []
  (cancel-auto-advance!)
  (stop-speech!)
  (let [next-state (swap! practice-state
                          (fn [state]
                            (merge state (session/restart-lesson state))))]
    (when (auto-prompt? next-state)
      (play-prompt!))))

(defn next-lesson! []
  (exit-immersive!)
  (swap! practice-state
         (fn [state]
           (merge state (session/next-lesson (:pack state) state)))))

(defn- french-voice [state]
  (when (:tts-supported state)
    (tts/select-voice (:tts-voices state) tts/default-locale)))

(defn authored-audio? [state]
  (let [exercise (session/current-exercise (:pack state) state)
        prompt-asset (asset-by-id state (get-in exercise [:prompt :audio-asset/id]))
        reference-asset (asset-by-id state
                                     (get-in exercise
                                             [:answer-key :reference-answer :audio-asset/id]))]
    (boolean (or (seq (:media/uri prompt-asset))
                 (seq (:media/uri reference-asset))))))

(defn- audio-enabled? [state]
  (or (authored-audio? state)
      (some? (french-voice state))))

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

(defn- sound-mode? [state]
  (= :sound->grapheme (:response-mode state)))

(defn- word-animation-view [exercise state]
  (when-not (sound-mode? state)
    (when-let [[hint asset]
               (some (fn [candidate]
                       (let [asset (asset-by-id state (:animation-asset/id candidate))]
                         (when (= :word-hint (:asset/role asset))
                           [candidate asset])))
                     (:hints exercise))]
      (let [fallback (asset-by-id state (:static-fallback-asset/id hint))
            word (reading/prompt-word exercise)]
        (when word
          [animation/view
           {:key (:asset/id asset)
            :asset asset
            :fallback-uri (:media/uri fallback)
            :word word
            :clock audio/playback-position}])))))

(defn sound-mode-supported? [exercise]
  (seq (get-in exercise [:presentation :sound-choices])))

(defn response-choices [exercise state]
  (if (and (sound-mode? state) (sound-mode-supported? exercise))
    (get-in exercise [:presentation :sound-choices])
    (get-in exercise [:response :choices])))

(defn set-response-mode! [mode]
  (let [state @practice-state
        exercise (session/current-exercise (:pack state) state)]
    (when (and (contains? #{:grapheme->sound :sound->grapheme} mode)
               (not (:answered? state))
               (or (not= :sound->grapheme mode)
                   (and (sound-mode-supported? exercise) (audio-enabled? state))))
      (cancel-auto-advance!)
      (stop-speech!)
      (swap! practice-state assoc :response-mode mode)
      (when (auto-prompt? @practice-state)
        (play-prompt!)))))

(defn- immersive-controls [state]
  (when (immersive-lesson? state)
    [:div.immersive-controls
     (if (auto-mode? state)
       [button/button
        {:skin config/component-skin
         :variant :tonal
         :size :lg
         :class "app-button secondary immersive-button"
         :on-click #(exit-immersive!)}
        "Quitter le mode immersif"]
       [button/button
        {:skin config/component-skin
         :variant :primary
         :size :lg
         :class "app-button immersive-button"
         :on-click #(start-immersive!)}
        "Commencer en plein écran"])
     [:p.immersive-help
      (if (auto-mode? state)
        "Audio et passage automatiques actifs. Tu peux aussi passer toi-même à l’exercice suivant."
        "Cette leçon lira chaque consigne et réponse, puis passera automatiquement à l’exercice suivant.")]
     (when (:fullscreen-error? state)
       [:p.immersive-help
        "Le plein écran natif est indisponible : le mode immersif reste affiché dans cette fenêtre."])]))

(defn- audio-button
  ([state text label]
   (audio-button state text label nil))
  ([state text label asset-id]
   [button/button
    {:skin config/component-skin
     :variant :tonal
     :size :lg
     :class "audio-button app-button secondary"
     :disabled (not (audio-enabled? state))
     :on-click #(speak-text! text {:asset-id asset-id})}
    label]))

(defn- tts-notice [state]
  (let [status (:tts-status state)
        voice (french-voice state)]
    [:p.tts-notice
     (cond
       (= :speaking status)
       "Lecture audio locale sur cet appareil…"

       (#{:unsupported :voice-unavailable} status)
       "Audio indisponible : utilise le texte et les choix."

       (not (#{:idle :speaking} status))
       "La lecture audio a échoué : utilise le texte et les choix."

       (authored-audio? state)
       "Audio intégré à la leçon, sans voix de l’appareil. Validation française requise."

       (not (:tts-supported state))
       "Synthèse vocale indisponible : utilise le texte et les choix."

       (nil? voice)
       "Voix française locale en chargement ou indisponible : utilise le texte."

       :else
       (str "Voix locale : " (tts/voice-label voice)
            ". Audio généré à ta demande ; validation française requise."))]))

(defn- current-locale [state]
  (or (get-in state [:pack :default-locale]) tts/default-locale))

(defn voice-input-available? [exercise state]
  (let [choices (response-choices exercise state)]
    (boolean
     (and (= :grapheme->sound (:response-mode state))
          (not (:answered? state))
          (voice-input/supported?)
          (seq choices)
          (every? #(seq (:voice-aliases %)) choices)))))

(defn- voice-status-message [status]
  (case status
    :idle nil
    :listening "J’écoute… via le navigateur"
    :uncertain "Je n’ai pas compris. Utilise les choix."
    "Micro indisponible"))

(defn start-voice-input! []
  (let [state @practice-state
        exercise (session/current-exercise (:pack state) state)]
    (if-not (voice-input-available? exercise state)
      (do
        (swap! practice-state assoc :voice-input-status :unsupported)
        :unsupported)
      (do
        (cancel-auto-advance!)
        (stop-speech!)
        (swap! practice-state assoc :voice-input-status :listening)
        (let [result (voice-input/start!
                      {:locale (current-locale state)
                       :on-result (fn [transcripts]
                                    (let [current @practice-state
                                          current-exercise (session/current-exercise
                                                            (:pack current) current)
                                          choice (reading/matching-voice-choice
                                                  (response-choices current-exercise current)
                                                  transcripts)]
                                      (if choice
                                        (answer! (:choice/id choice) :voice)
                                        (swap! practice-state assoc
                                               :voice-input-status :uncertain))))
                       :on-error (fn [error]
                                   (swap! practice-state assoc
                                          :voice-input-status (status-keyword error)))
                       :on-end (fn []
                                 (swap! practice-state
                                        (fn [current]
                                          (if (= :listening (:voice-input-status current))
                                            (assoc current :voice-input-status :idle)
                                            current))))})]
          (when-not (= :listening result)
            (swap! practice-state assoc :voice-input-status result))
          result)))))

(defn toggle-voice-input! []
  (if (= :listening (:voice-input-status @practice-state))
    (stop-speech!)
    (start-voice-input!)))

(defn- voice-input-button [exercise state]
  (when (voice-input-available? exercise state)
    (let [listening? (= :listening (:voice-input-status state))]
      [button/button
       {:skin config/component-skin
        :variant :tonal
        :size :lg
        :class "voice-input-button app-button secondary"
        :aria-label (if listening? "Arrêter l’écoute" "Répondre avec ma voix")
        :aria-pressed listening?
        :title "La reconnaissance utilise le fournisseur du navigateur"
        :on-click #(toggle-voice-input!)}
       (if listening? "Arrêter" "Micro")])))

(defn- lesson-title [state]
  (reading/localized-text
   (get-in state [:pack :lessons (:lesson-index state) :title/i18n])
   (current-locale state)))

(defn- prompt-view [exercise state]
  (let [prompt (:prompt exercise)
        locale (current-locale state)
        grapheme (:grapheme prompt)
        upper (:grapheme-upper prompt)]
    [:div.exercise-prompt
     [:div.prompt-visual
      [:p.grapheme-display {:lang locale}
       (if upper (str grapheme " · " upper) grapheme)]
      [word-animation-view exercise state]]
     [:p.app-lead
      (reading/localized-text (:instruction/i18n prompt) locale)]
     (if (auto-mode? state)
       [:p.auto-playback-label "Lecture automatique de la consigne"]
       [audio-button state (reading/prompt-speech-text exercise)
        "Écouter la consigne" (get-in prompt [:audio-asset/id])])
     [voice-input-button exercise state]
     (when-let [message (voice-status-message (:voice-input-status state))]
       [:p.tts-notice {:role "status"} message])]))

(defn- choice-view
  ([exercise state choice]
   (choice-view exercise state choice false))
  ([exercise state choice minimal?]
   (let [choice-id (:choice/id choice)
         selected? (= choice-id (:selected-choice state))
         answered? (:answered? state)
         correct? (reading/correct-choice? exercise choice-id (:response-mode state))
         variant (cond
                   (and answered? correct?) :primary
                   (and answered? selected?) :danger
                   :else :tonal)]
     [button/button
      {:skin config/component-skin
       :variant variant
       :size :lg
       :class (str "answer-button" (when minimal? " minimal-answer"))
       :disabled answered?
       :aria-pressed selected?
       :on-click #(answer! choice-id)}
      (reading/choice-label choice (current-locale state))])))

(defn- correct-choice [exercise state]
  (let [correct-ids (set (reading/correct-choice-ids exercise (:response-mode state)))]
    (first (filter #(contains? correct-ids (:choice/id %))
                   (response-choices exercise state)))))

(defn- feedback-view [exercise state]
  (when (:answered? state)
    (let [correct? (reading/correct-choice? exercise (:selected-choice state)
                                            (:response-mode state))
          correct (correct-choice exercise state)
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
       (if (auto-mode? state)
         [:p.auto-playback-label "Lecture automatique de la réponse"]
         [audio-button state (reading/reference-speech-text exercise)
          "Écouter la réponse"
          (get-in exercise [:answer-key :reference-answer :audio-asset/id])])
       [button/button
        {:skin config/component-skin
         :variant :primary
         :size :lg
         :class "app-button"
         :on-click #(advance!)}
        (if last? "Terminer la leçon" "Exercice suivant")]])))

(defn- minimal-toolbar [exercise state]
  (let [voice? (and (voice-input-available? exercise state)
                    (not (:answered? state)))]
    [:div.minimal-toolbar
     {:role "group"
      :aria-label "Mode d’exercice"
      :class (when voice? "has-voice-input")}
     [button/button
      {:skin config/component-skin
       :variant (if (sound-mode? state) :tonal :primary)
       :size :lg
       :class "minimal-mode-button"
       :disabled (:answered? state)
       :aria-pressed (not (sound-mode? state))
       :on-click #(set-response-mode! :grapheme->sound)}
      "Lettres"]
     [button/button
      {:skin config/component-skin
       :variant (if (sound-mode? state) :primary :tonal)
       :size :lg
       :class "minimal-mode-button"
       :disabled (or (:answered? state)
                     (not (sound-mode-supported? exercise))
                     (not (audio-enabled? state)))
       :aria-pressed (sound-mode? state)
       :on-click #(set-response-mode! :sound->grapheme)}
      "Son"]
     (when voice? (voice-input-button exercise state))
     [button/button
      {:skin config/component-skin
       :variant :tonal
       :size :lg
       :class "minimal-icon-button"
       :aria-label "Quitter le mode immersif"
       :on-click #(exit-immersive!)}
      "×"]]))

(defn- minimal-prompt-view [exercise state]
  (let [prompt (:prompt exercise)
        sound? (sound-mode? state)
        label (if sound?
                "▶"
                (str (:grapheme prompt) " · " (:grapheme-upper prompt)))]
    [button/button
     {:skin config/component-skin
      :variant :tonal
      :size :lg
      :class (if sound? "minimal-sound-prompt" "minimal-grapheme")
      :aria-label (if sound? "Réécouter le son" "Réécouter le mot")
      :disabled (and sound? (not (audio-enabled? state)))
      :on-click #(speak-text! (reading/prompt-speech-text exercise)
                              {:asset-id (get-in prompt [:audio-asset/id])})}
     label]))

(defn- minimal-status-view [exercise state]
  (let [status (:tts-status state)
        failed? (not (contains? #{:idle :speaking} status))]
    [:div.minimal-status-container
     (when (:answered? state)
       (let [correct? (reading/correct-choice? exercise (:selected-choice state)
                                               (:response-mode state))
             correct (correct-choice exercise state)]
         [:p.sr-only {:role "status" :aria-live "polite"}
          (if correct?
            "Bravo !"
            (str "Pas encore. Bonne réponse : "
                 (reading/choice-label correct (current-locale state))))]))
     (when failed?
       [:p.minimal-status {:role "status"} "Son indisponible"])
     (when (not= :idle (:voice-input-status state))
       [:p.minimal-status {:role "status" :aria-live "polite"}
        (voice-status-message (:voice-input-status state))])
     (when (:fullscreen-error? state)
       [:p.minimal-status {:role "status"} "Plein écran indisponible"])]))

(defn- minimal-exercise-view [exercise state]
  (let [lesson (session/current-lesson (:pack state) state)
        total (count (:exercise-refs lesson))
        last? (= (:exercise-index state) (dec total))]
    [card/card
     {:skin config/component-skin
      :class "app-status lesson-player minimal-lesson"
      :aria-label (str "Exercice " (inc (:exercise-index state)) " sur " total)
      :data-exercise (inc (:exercise-index state))
      :data-exercise-total total
      :data-response-mode (name (:response-mode state))}
     [minimal-toolbar exercise state]
     [:div.minimal-prompt-visual
      [minimal-prompt-view exercise state]
      [word-animation-view exercise state]]
     [:div.answer-list.minimal-answers {:role "group" :aria-label "Réponses"}
      (for [choice (response-choices exercise state)]
        ^{:key (:choice/id choice)}
        [choice-view exercise state choice true])]
     (when (:answered? state)
       [button/button
        {:skin config/component-skin
         :variant :primary
         :size :lg
         :class "minimal-next minimal-icon-button"
         :aria-label (if last? "Terminer la leçon" "Exercice suivant")
         :on-click #(advance!)}
        "→"])
     [minimal-status-view exercise state]]))

(defn- minimal-lesson-complete-view [state]
  (let [pack (:pack state)
        lesson (session/current-lesson pack state)
        total (count (:exercise-refs lesson))
        correct (session/correct-count pack state)]
    [card/card
     {:skin config/component-skin
      :class "app-status lesson-player minimal-lesson"
      :aria-label "Leçon terminée"}
     [:p.minimal-score (str correct " / " total)]
     [:p.sr-only {:role "status"}
      (str "Leçon terminée. " correct " / " total " bonnes réponses.")]
     [:div.minimal-completion-actions
      [button/button
       {:skin config/component-skin
        :variant :tonal
        :size :lg
        :class "minimal-icon-button"
        :aria-label "Quitter le mode immersif"
        :on-click #(exit-immersive!)}
       "×"]
      [button/button
       {:skin config/component-skin
        :variant :tonal
        :size :lg
        :class "minimal-icon-button"
        :aria-label "Recommencer"
        :on-click #(restart!)}
       "↻"]
      (when (session/next-lesson-available? pack state)
        [button/button
         {:skin config/component-skin
          :variant :primary
          :size :lg
          :class "minimal-icon-button"
          :aria-label "Leçon suivante"
          :on-click #(next-lesson!)}
         "→"])]]))

(defn- standard-exercise-view [state]
  (let [exercise (session/current-exercise (:pack state) state)
        lesson (session/current-lesson (:pack state) state)
        total (count (:exercise-refs lesson))]
    [card/card
     {:skin config/component-skin
      :class "app-status lesson-player"
      :aria-labelledby "exercise-title"}
     [immersive-controls state]
     [:p.draft-notice
      "Brouillon d’entraînement local : audio à valider. Aucun crédit ni classement."]
     [:div.lesson-meta
      [:span (lesson-title state)]
      [:span (str "Exercice " (inc (:exercise-index state)) " / " total)]]
     [:h2 {:id "exercise-title"} "Associe le graphème au son"]
     [prompt-view exercise state]
     [:div.answer-list {:role "group" :aria-label "Réponses"}
      (for [choice (response-choices exercise state)]
        ^{:key (:choice/id choice)}
        [choice-view exercise state choice])]
     [tts-notice state]
     [feedback-view exercise state]]))

(defn- exercise-view [state]
  (if (and (auto-mode? state) (minimal-layout? state))
    (minimal-exercise-view (session/current-exercise (:pack state) state) state)
    (standard-exercise-view state)))

(defn- standard-lesson-complete-view [state]
  (let [pack (:pack state)
        lesson (session/current-lesson pack state)
        total (count (:exercise-refs lesson))
        correct (session/correct-count pack state)
        passed? (session/lesson-passed? pack state)]
    [card/card
     {:skin config/component-skin
      :class "app-status lesson-player"
      :aria-labelledby "lesson-complete-title"}
     [immersive-controls state]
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

(defn- lesson-complete-view [state]
  (if (and (auto-mode? state) (minimal-layout? state))
    (minimal-lesson-complete-view state)
    (standard-lesson-complete-view state)))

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
    "Practice French letter sounds and short words with bundled audio, "
    "animated Three.js word hints, and text-based fallbacks."]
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
    [:li "French letter-sound lessons with bundled audio and Three.js word animations"]]])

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
     [:section
      {:id "lesson-player"
       :class (str "lesson-section" (when (:immersive? state) " immersive"))
       :lang "fr"
       :aria-label "Leçons de français"}
      [practice-view state]]
     [hero]
     [foundation-status]]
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
      (init-tts!)
      (init-fullscreen!)
      (start-pack-load!)
      (let [root (or @react-root
                     (reset! react-root
                             (reagent-dom/create-root element)))]
        (reagent-dom/render root [app])))))

(init)
