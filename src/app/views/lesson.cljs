(ns app.views.lesson
  (:require [app.animation :as animation]
            [app.audio :as audio]
            [app.config :as config]
            [app.playback :as playback]
            [app.state :as st]
            [app.tts :as tts]
            [cljs-components.ui.button :as button]
            [cljs-components.ui.card :as card]
            [learning.diagnostics :as diagnostics]
            [learning.reading :as reading]
            [learning.session :as session]))

(defn- lesson-title-at [state idx]
  (reading/localized-text (get-in state [:pack :lessons idx :title/i18n])
                          (st/current-locale state)))

(defn- lesson-title [state] (lesson-title-at state (:lesson-index state)))

(defn- percent [value] (str (js/Math.round (* 100 (or value 0))) " %"))

(defn lesson-picker-view [state]
  (when (:pack state)
    [card/card {:skin config/component-skin
                :class "app-status lesson-picker-card"
                :aria-labelledby "lesson-picker-title"}
     [:h2 {:id "lesson-picker-title"} "Choisis une leçon"]
     [:p.app-lead
      (str "Les quatre leçons sont accessibles directement. "
           "Tes règles sont enregistrées séparément pour chacune.")]
     [:div.lesson-picker {:role "group" :aria-label "Leçons disponibles"}
      (for [[idx lesson] (map-indexed vector (get-in state [:pack :lessons]))]
        (let [lid (:lesson/id lesson)
              summary (diagnostics/lesson-summary (:diagnostics-conn state) lid)
              selected? (= idx (:lesson-index state))]
          ^{:key lid}
          [button/button {:skin config/component-skin
                          :variant (if selected? :primary :tonal)
                          :size :lg
                          :class (str "lesson-choice" (when selected? " selected"))
                          :data-lesson-id lid
                          :aria-pressed selected?
                          :on-click #(playback/select-lesson! idx)}
           [:span.lesson-choice-title (lesson-title-at state idx)]
           [:span.lesson-choice-meta
            (str (count (:exercise-refs lesson)) " exercices · "
                 (if (pos? (:attempts summary))
                   (str (percent (:accuracy summary)) " de réussite · record "
                        (:best-score summary) " points")
                   "pas encore pratiquée"))]]))]]))

(defn- word-animation-view [exercise state]
  (when-not (st/sound-prompt? exercise state)
    (when-let [[hint asset]
               (some (fn [c]
                       (let [a (st/asset-by-id state (:animation-asset/id c))]
                         (when (= :word-hint (:asset/role a)) [c a])))
                     (:hints exercise))]
      (let [fb (st/asset-by-id state (:static-fallback-asset/id hint))
            word (reading/prompt-word exercise)]
        (when word
          ^{:key [(:asset/id asset) (:hint/id hint)]}
          [animation/view {:asset asset
                           :fallback-uri (:media/uri fb)
                           :word word
                           :tracks (get-in hint [:sync :tracks])
                           :clock audio/playback-position
                           :subscribe audio/add-listener!
                           :transparent? true}])))))

(defn- immersive-controls [state]
  (let [auto? (st/immersive-lesson? state)
        active? (boolean (:immersive? state))]
    [:div.immersive-controls
     [button/button
      {:skin config/component-skin :variant (if active? :tonal :primary)
       :size :lg :aria-pressed active?
       :class (str "app-button immersive-button" (when active? " secondary"))
       :on-click (if active? #(playback/exit-immersive!)
                     #(playback/start-immersive!))}
      (cond (and auto? active?) "Quitter le mode immersif"
            auto? "Commencer en plein écran"
            active? "Quitter le plein écran"
            :else "Plein écran")]
     [:p.immersive-help
      (cond (and auto? active?)
            "Audio et passage auto actifs. Tu peux avancer à la main."
            auto? "Lecture auto des consignes et réponses, puis passage auto."
            active? "Mode plein écran actif. Appuie sur Échap pour quitter."
            :else "Affiche cette leçon en plein écran sans distraction.")]
     (when (:fullscreen-error? state)
       [:p.immersive-help
        "Plein écran natif indisponible : mode fenêtre plein écran actif."])]))

(defn- audio-button
  ([state text label] (audio-button state text label nil))
  ([state text label asset-id]
   [button/button {:skin config/component-skin :variant :tonal :size :lg
                   :class "audio-button app-button secondary"
                   :disabled (not (st/audio-enabled? state))
                   :on-click #(playback/speak-text! text {:asset-id asset-id})}
    label]))

(defn- tts-notice [state]
  (let [status (:tts-status state)
        voice (st/french-voice state)]
    [:p.tts-notice
     (cond
       (= :speaking status) "Lecture audio locale sur cet appareil…"
       (#{:unsupported :voice-unavailable} status)
       "Audio indisponible : utilise le texte et les choix."
       (not (#{:idle :speaking} status))
       "La lecture audio a échoué : utilise le texte et les choix."
       (st/authored-audio? state)
       (str "Audio intégré à la leçon, sans voix de l’appareil. "
            "Validation française requise.")
       (not (:tts-supported state))
       "Synthèse vocale indisponible : utilise le texte et les choix."
       (nil? voice)
       "Voix française locale en chargement ou indisponible : utilise le texte."
       :else (str "Voix locale : " (tts/voice-label voice)
                  ". Audio généré à ta demande ; validation requise."))]))

(defn- voice-status-message [status]
  (case status
    :idle nil
    :listening "J’écoute… via le navigateur"
    :uncertain "Je n’ai pas compris. Utilise les choix."
    "Micro indisponible"))

(defn- voice-input-button [exercise state]
  (when (st/voice-input-available? exercise state)
    (let [listening? (= :listening (:voice-input-status state))]
      [button/button {:skin config/component-skin :variant :tonal :size :lg
                      :class "voice-input-button app-button secondary"
                      :aria-label (if listening?
                                    "Arrêter l’écoute"
                                    "Répondre avec ma voix")
                      :aria-pressed listening?
                      :title "La reconnaissance utilise le fournisseur du navigateur"
                      :on-click #(playback/toggle-voice-input!)}
       (if listening? "Arrêter" "Micro")])))

(defn- prompt-view [exercise state]
  (let [prompt (:prompt exercise)
        locale (st/current-locale state)
        grapheme (:grapheme prompt)
        upper (:grapheme-upper prompt)
        letter-name? (= :sound->grapheme (:mode prompt))
        hidden? (st/sound-prompt? exercise state)
        audio-label (if letter-name? "Écouter la lettre" "Écouter la consigne")]
    [:div.exercise-prompt
     [:div.prompt-visual
      (when-not hidden?
        [:p.grapheme-display {:lang locale}
         (if upper (str grapheme " · " upper) grapheme)])
      [word-animation-view exercise state]]
     [:p.app-lead (reading/localized-text (:instruction/i18n prompt) locale)]
     (if (st/auto-prompt? state)
       [:p.auto-playback-label
        (if letter-name?
          "Lecture automatique du nom de la lettre"
          "Lecture automatique de la consigne")]
       [audio-button state (reading/prompt-speech-text exercise)
        audio-label (get-in prompt [:audio-asset/id])])
     [voice-input-button exercise state]
     (when-let [msg (voice-status-message (:voice-input-status state))]
       [:p.tts-notice {:role "status"} msg])]))

(defn- choice-view
  ([exercise state choice] (choice-view exercise state choice false))
  ([exercise state choice minimal?]
   (let [cid (:choice/id choice)
         selected? (= cid (:selected-choice state))
         answered? (:answered? state)
         correct? (reading/correct-choice? exercise cid (:response-mode state))
         reveal? (and answered? correct?
                      (or (not (st/retry-lesson? state)) selected?))
         variant (cond reveal? :primary
                       (and answered? selected?) :danger
                       :else :tonal)
         ex-key [(:exercise/id exercise) (:exercise/version exercise)]]
     [button/button {:skin config/component-skin :variant variant :size :lg
                     :class (str "answer-button" (when minimal? " minimal-answer"))
                     :disabled answered?
                     :aria-pressed selected?
                     :on-click #(playback/answer! cid nil ex-key)}
      (reading/choice-label choice (st/current-locale state))])))

(defn- correct-choice [exercise state]
  (let [ids (set (reading/correct-choice-ids exercise (:response-mode state)))]
    (first (filter #(contains? ids (:choice/id %))
                   (st/response-choices exercise state)))))

(defn- feedback-view [exercise state]
  (when (:answered? state)
    (let [correct? (reading/correct-choice? exercise (:selected-choice state)
                                            (:response-mode state))
          correct (correct-choice exercise state)
          expected (get-in exercise [:answer-key :expected])
          lesson (session/current-lesson (:pack state) state)
          retry? (and (:retry-on-error? lesson) (not correct?))
          last? (= (:exercise-index state)
                   (dec (count (:exercise-refs lesson))))]
      [:div.feedback {:data-state (if correct? "correct" "incorrect")
                      :role "status" :aria-live "polite"}
       [:h3 (if correct? "Bravo !" "Pas encore")]
       (if retry?
         [:p "Écoute encore le nom de la lettre, puis réessaie."]
         [:p "Bonne réponse : "
          [:strong (reading/choice-label correct (st/current-locale state))]])
       (when (and expected (not retry?))
         [:p (str "Graphème : " (:grapheme expected)
                  " · Son : " (:phoneme expected))])
       (cond
         retry? [audio-button state (reading/prompt-speech-text exercise)
                 "Réécouter la lettre"
                 (get-in exercise [:prompt :audio-asset/id])]
         (st/auto-mode? state)
         [:p.auto-playback-label "Lecture automatique de la réponse"]
         :else [audio-button state (reading/reference-speech-text exercise)
                "Écouter la réponse"
                (get-in exercise [:answer-key :reference-answer :audio-asset/id])])
       [button/button {:skin config/component-skin :variant :primary :size :lg
                       :class "app-button"
                       :on-click (if retry? #(playback/retry!)
                                     #(playback/advance!))}
        (cond retry? "Réessayer"
              last? "Terminer la leçon"
              :else "Exercice suivant")]])))

(defn- minimal-toolbar [exercise state]
  (let [voice? (and (st/voice-input-available? exercise state)
                    (not (:answered? state)))]
    [:div.minimal-toolbar {:role "group" :aria-label "Mode d’exercice"
                           :class (when voice? "has-voice-input")}
     [button/button {:skin config/component-skin
                     :variant (if (st/sound-mode? state) :tonal :primary)
                     :size :lg :class "minimal-mode-button"
                     :disabled (:answered? state)
                     :aria-pressed (not (st/sound-mode? state))
                     :on-click #(playback/set-response-mode! :grapheme->sound)}
      "Lettres"]
     [button/button {:skin config/component-skin
                     :variant (if (st/sound-mode? state) :primary :tonal)
                     :size :lg :class "minimal-mode-button"
                     :disabled (or (:answered? state)
                                   (not (st/sound-mode-supported? exercise))
                                   (not (st/audio-enabled? state)))
                     :aria-pressed (st/sound-mode? state)
                     :on-click #(playback/set-response-mode! :sound->grapheme)}
      "Son"]
     (when voice? [voice-input-button exercise state])
     [button/button {:skin config/component-skin :variant :tonal :size :lg
                     :class "minimal-icon-button"
                     :aria-label "Quitter le mode immersif"
                     :on-click #(playback/exit-immersive!)}
      "×"]]))

(defn- minimal-prompt-view [exercise state]
  (let [prompt (:prompt exercise)
        sound? (st/sound-mode? state)
        label (if sound? "▶"
                  (str (:grapheme prompt) " · " (:grapheme-upper prompt)))]
    [button/button {:skin config/component-skin :variant :tonal :size :lg
                    :class (if sound? "minimal-sound-prompt" "minimal-grapheme")
                    :aria-label (if sound? "Réécouter le son" "Réécouter le mot")
                    :disabled (and sound? (not (st/audio-enabled? state)))
                    :on-click #(playback/speak-text!
                                (reading/prompt-speech-text exercise)
                                {:asset-id (get-in prompt [:audio-asset/id])})}
     label]))

(defn- minimal-status-view [exercise state]
  (let [failed? (not (contains? #{:idle :speaking} (:tts-status state)))]
    [:div.minimal-status-container
     (when (:answered? state)
       (let [correct? (reading/correct-choice? exercise (:selected-choice state)
                                               (:response-mode state))
             correct (correct-choice exercise state)]
         [:p.sr-only {:role "status" :aria-live "polite"}
          (if correct?
            "Bravo !"
            (str "Pas encore. Bonne réponse : "
                 (reading/choice-label correct (st/current-locale state))))]))
     (when failed? [:p.minimal-status {:role "status"} "Son indisponible"])
     (when (not= :idle (:voice-input-status state))
       [:p.minimal-status {:role "status" :aria-live "polite"}
        (voice-status-message (:voice-input-status state))])
     (when (:fullscreen-error? state)
       [:p.minimal-status {:role "status"} "Plein écran indisponible"])]))

(defn- minimal-exercise-view [exercise state]
  (let [lesson (session/current-lesson (:pack state) state)
        total (count (:exercise-refs lesson))
        last? (= (:exercise-index state) (dec total))]
    [card/card {:skin config/component-skin
                :class "app-status lesson-player minimal-lesson"
                :aria-label (str "Exercice " (inc (:exercise-index state))
                                 " sur " total)
                :data-exercise (inc (:exercise-index state))
                :data-exercise-total total
                :data-response-mode (name (:response-mode state))}
     [minimal-toolbar exercise state]
     [:div.minimal-prompt-visual
      [minimal-prompt-view exercise state]
      [word-animation-view exercise state]]
     [:div.answer-list.minimal-answers {:role "group" :aria-label "Réponses"}
      (for [choice (st/response-choices exercise state)]
        ^{:key (:choice/id choice)} [choice-view exercise state choice true])]
     (when (:answered? state)
       [button/button {:skin config/component-skin :variant :primary :size :lg
                       :class "minimal-next minimal-icon-button"
                       :aria-label (if last? "Terminer la leçon"
                                       "Exercice suivant")
                       :on-click #(playback/advance!)}
        "→"])
     [minimal-status-view exercise state]]))

(defn- minimal-lesson-complete-view [state]
  (let [pack (:pack state)
        lesson (session/current-lesson pack state)
        total (count (:exercise-refs lesson))
        correct (session/correct-count pack state)]
    [card/card {:skin config/component-skin
                :class "app-status lesson-player minimal-lesson"
                :aria-label "Leçon terminée"}
     [:p.minimal-score (str correct " / " total)]
     [:p.sr-only {:role "status"}
      (str "Leçon terminée. " correct " / " total " bonnes réponses.")]
     [:div.minimal-completion-actions
      [button/button {:skin config/component-skin :variant :tonal :size :lg
                      :class "minimal-icon-button"
                      :aria-label "Quitter le mode immersif"
                      :on-click #(playback/exit-immersive!)} "×"]
      [button/button {:skin config/component-skin :variant :tonal :size :lg
                      :class "minimal-icon-button" :aria-label "Recommencer"
                      :on-click #(playback/restart!)} "↻"]
      (when (session/next-lesson-available? pack state)
        [button/button {:skin config/component-skin :variant :primary :size :lg
                        :class "minimal-icon-button"
                        :aria-label "Leçon suivante"
                        :on-click #(playback/next-lesson!)} "→"])]]))

(defn- timer-controls [state]
  (when (session/timer-running? state)
    [:div.timer-controls {:role "group" :aria-label "Contrôles du minuteur"}
     [button/button {:skin config/component-skin :variant :tonal :size :sm
                     :class "app-button secondary"
                     :on-click (if (:timer-paused? state)
                                 #(playback/resume-timer!)
                                 #(playback/pause-timer!))}
      (if (:timer-paused? state) "Reprendre" "Pause")]
     [button/button {:skin config/component-skin :variant :tonal :size :sm
                     :class "app-button secondary"
                     :on-click #(playback/extend-timer! 15000)}
      "+15 s"]]))

(defn- scoreboard-view [state]
  (when (or (st/scoring-rule state) (st/timer-rule state))
    (let [remaining (session/remaining-seconds state)]
      [:div.scoreboard {:aria-label "Score et temps"}
       (when (st/scoring-rule state)
         [:span.score-value {:data-score (:score state)
                             :role "status" :aria-live "polite"}
          (str "Score : " (:score state) " points")])
       (when (and (st/timer-rule state) (some? remaining))
         [:span.timer-value {:data-remaining-ms (:remaining-ms state)
                             :role "timer" :aria-live "off"}
          (str "Temps : " remaining " s"
               (when (:timer-paused? state) " (pause)"))])
       [timer-controls state]])))

(defn- lesson-start-view [state]
  (let [lesson (session/current-lesson (:pack state) state)
        rule (session/effective-rules (:pack state) state)
        total (count (:exercise-refs lesson))]
    [card/card {:skin config/component-skin
                :class "app-status lesson-player lesson-start"
                :data-lesson-start "true"
                :aria-labelledby "lesson-start-title"}
     [immersive-controls state]
     [:p.draft-notice
      "Brouillon d’entraînement local : audio à valider. Aucun crédit ni classement."]
     [:h2 {:id "lesson-start-title"} (lesson-title state)]
     [:p.app-lead (reading/localized-text (:description/i18n lesson)
                                          (st/current-locale state))]
     (when (or (:scoring? rule) (:timer? rule))
       [:ul.lesson-rules
        [:li (str total " exercices"
                  (when (:timer? rule)
                    (str " et " (quot (:time-limit-ms rule) 1000) " secondes"))
                  ".")]
        (when (:scoring? rule)
          [:li (str "+" (:correct-points rule) " par bonne réponse, "
                    (:mistake-points rule) " par erreur.")])
        (when (:scoring? rule)
          [:li (str "+" (:completion-bonus rule) " à la fin et +"
                    (:time-bonus-per-second rule) " par seconde restante.")])])
     [button/button {:skin config/component-skin :variant :primary :size :lg
                     :class "app-button start-lesson-button"
                     :on-click #(playback/start-lesson!)} "Commencer"]]))

(defn- score-breakdown-view [state]
  (when (or (st/scoring-rule state) (st/timer-rule state))
    [:div.score-breakdown
     (when (st/scoring-rule state)
       [:div
        [:p.final-score (str "Score final : " (:score state) " points")]
        [:p (str "Points des réponses : " (:attempt-points state))]
        [:p (str "Bonus de fin : " (:completion-bonus state))]
        [:p (str "Bonus de temps : " (:time-bonus state))]])
     (when (and (st/timer-rule state) (not (st/scoring-rule state)))
       [:p (str "Temps restant : " (session/remaining-seconds state)) " s"])]))

(defn- exercise-heading [exercise]
  (case (get-in exercise [:prompt :mode])
    :sound->grapheme "Retrouve la lettre entendue"
    :word-sound "Identifie le son dans le mot"
    "Associe le graphème au son"))

(defn- standard-exercise-view [state]
  (let [ex (session/current-exercise (:pack state) state)
        lesson (session/current-lesson (:pack state) state)
        total (count (:exercise-refs lesson))
        letter-name? (= :sound->grapheme (get-in ex [:prompt :mode]))]
    [card/card {:skin config/component-skin
                :class (str "app-status lesson-player"
                            (when letter-name? " alphabet-lesson"))
                :aria-labelledby "exercise-title"
                :data-exercise (inc (:exercise-index state))
                :data-exercise-total total
                :data-lesson-id (:lesson/id lesson)}
     [immersive-controls state]
     [:p.draft-notice
      "Brouillon d’entraînement local : audio à valider. Aucun crédit ni classement."]
     [:div.lesson-meta
      [:span (lesson-title state)]
      [:span (str "Exercice " (inc (:exercise-index state)) " / " total)]]
     [scoreboard-view state]
     [:h2 {:id "exercise-title"} (exercise-heading ex)]
     [prompt-view ex state]
     [:div.answer-list {:role "group" :aria-label "Réponses"}
      (for [choice (st/response-choices ex state)]
        ^{:key (:choice/id choice)} [choice-view ex state choice])]
     [tts-notice state]
     [feedback-view ex state]]))

(defn- standard-lesson-complete-view [state]
  (let [pack (:pack state)
        lesson (session/current-lesson pack state)
        total (count (:exercise-refs lesson))
        correct (session/correct-count pack state)
        passed? (session/lesson-passed? pack state)
        expired? (= :expired (:timer-status state))]
    [card/card {:skin config/component-skin :class "app-status lesson-player"
                :aria-labelledby "lesson-complete-title"
                :data-timer-status (:timer-status state)}
     [immersive-controls state]
     [:h2 {:id "lesson-complete-title"}
      (if expired? "Temps écoulé" "Leçon terminée")]
     [:p.lesson-score (str correct " / " total " bonnes réponses")]
     [score-breakdown-view state]
     [:p (cond expired? "Recommence pour améliorer ton score."
               passed? "Objectif atteint !"
               :else "Continue à t’entraîner pour atteindre l’objectif.")]
     [:div.lesson-actions
      [button/button {:skin config/component-skin :variant :tonal :size :lg
                      :class "app-button secondary"
                      :on-click #(playback/restart!)} "Recommencer"]
      (when (session/next-lesson-available? pack state)
        [button/button {:skin config/component-skin :variant :primary :size :lg
                        :class "app-button"
                        :on-click #(playback/next-lesson!)}
         "Leçon suivante"])]]))

(defn practice-view [state]
  (cond
    (= :loading (:status state))
    [card/card {:skin config/component-skin
                :class "app-status lesson-player pack-loading"}
     [:label {:for "pack-load-progress"} "Chargement des leçons françaises…"]
     [:progress#pack-load-progress]]
    (= :error (:status state))
    [card/card {:skin config/component-skin :class "app-status lesson-player"}
     [:div {:role "alert"}
      [:h2 "Impossible de charger les leçons"] [:p (:error state)]
      [button/button {:skin config/component-skin :variant :primary :size :lg
                      :class "app-button" :on-click #(st/retry-load!)}
       "Réessayer"]]]
    (and (st/requires-start? state) (not (:lesson-started? state)))
    [lesson-start-view state]
    (:lesson-complete? state)
    (if (and (st/auto-mode? state) (st/minimal-layout? state))
      [minimal-lesson-complete-view state]
      [standard-lesson-complete-view state])
    :else
    (if (and (st/auto-mode? state) (st/minimal-layout? state))
      [minimal-exercise-view (session/current-exercise (:pack state) state) state]
      [standard-exercise-view state])))
