(ns app.core-test
  (:require [app.audio :as audio]
            [app.config :as config]
            [app.core :as core]
            [app.tts :as tts]
            [app.voice-input :as voice-input]
            [cljs.test :refer [deftest is]]
            [clojure.string :as str]
            [learning.reading :as reading]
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
                :response {:choices [{:choice/id "wa" :label "/wa/"
                                      :voice-aliases ["wa" "oua"]}
                                     {:choice/id "o" :label "/o/"
                                      :voice-aliases ["o" "eau"]}]}
                :answer-key {:choice-ids ["wa"]
                             :sound-choice-ids ["oi-sound"]
                             :expected {:grapheme "oi" :phoneme "/wa/"}
                             :reference-answer {:text "oi"
                                                :speech-text "moi"
                                                :locale "fr-FR"
                                                :audio-engine :browser-tts}}
                :grading {:method :exact-choice}
                :presentation {:sound-choices [{:choice/id "oi-sound"
                                                :label "oi · OI"
                                                :grapheme "oi"}
                                               {:choice/id "ou-sound"
                                                :label "ou · OU"
                                                :grapheme "ou"}]}}]})

(def authored-pack
  (-> sample-pack
      (assoc-in [:exercises 0 :prompt :audio-asset/id] "prompt-audio")
      (assoc-in [:exercises 0 :answer-key :reference-answer :audio-asset/id]
                "reference-audio")
      (assoc :assets [{:asset/id "prompt-audio"
                       :media/uri "assets/audio/fr/prompt.mp3"}
                      {:asset/id "reference-audio"
                       :media/uri "assets/audio/fr/reference.mp3"}])))

(def animated-pack
  (-> authored-pack
      (assoc-in [:exercises 0 :prompt :example] "moi")
      (assoc-in [:exercises 0 :hints]
                [{:hint/id "hint-ex-oi-word"
                  :animation-asset/id "animation-moi"
                  :audio-asset/id "reference-audio"
                  :locale "fr-FR"
                  :caption/i18n {"fr-FR" {:text "moi"}}
                  :static-fallback-asset/id "fallback-moi"
                  :sync {:master-clock :audio}}])
      (update :assets conj
              {:asset/id "animation-moi"
               :asset/kind :animation
               :asset/role :word-hint
               :duration-ms 1000
               :animation/scene {:version 1
                                 :duration-ms 1000
                                 :background "#ffffff"
                                 :camera-position [0 0 5]
                                 :camera-look-at [0 0 0]
                                 :objects []}}
              {:asset/id "fallback-moi"
               :asset/kind :image
               :asset/role :word-hint-fallback
               :media/uri "assets/animations/fr/moi.svg"})))

(defn ready-state []
  (merge (core/initial-state)
         {:status :ready
          :pack sample-pack
          :tts-supported false
          :tts-voices []}
         (session/start)))

(defn immersive-state []
  (assoc (ready-state) :immersive? true))

(defn minimal-state []
  (assoc-in (immersive-state) [:pack :lessons 0 :playback :layout] :minimal))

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

(deftest minimal-letter-mode-contains-only-essential-learning-content
  (let [html (render-state (minimal-state))]
    (is (str/includes? html "minimal-lesson"))
    (is (str/includes? html "minimal-grapheme"))
    (is (str/includes? html "oi · OI"))
    (is (str/includes? html "/wa/"))
    (is (str/includes? html "Lettres"))
    (is (str/includes? html "Son"))
    (is (not (str/includes? html "Quel son ?")))
    (is (not (str/includes? html "draft-notice")))
    (is (not (str/includes? html "lesson-meta")))
    (is (not (str/includes? html "Associe le graphème")))))

(deftest minimal-sound-mode-hides-the-grapheme-prompt
  (let [state (assoc (minimal-state) :response-mode :sound->grapheme)
        html (render-state state)]
    (is (str/includes? html "minimal-sound-prompt"))
    (is (str/includes? html "Réécouter le son"))
    (is (str/includes? html "oi · OI"))
    (is (str/includes? html "ou · OU"))
    (is (not (str/includes? html "minimal-grapheme")))
    (is (not (str/includes? html "Quel son ?")))
    (is (not (str/includes? html "draft-notice")))))

(deftest letter-modes-render-the-word-animation-and-static-fallback
  (doseq [state [(assoc (ready-state) :pack animated-pack)
                 (assoc (minimal-state) :pack animated-pack)]]
    (let [html (render-state state)]
      (is (str/includes? html "data-animation-id=\"animation-moi\""))
      (is (str/includes? html "word-animation-canvas"))
      (is (str/includes? html "assets/animations/fr/moi.svg"))
      (is (str/includes? html "<figcaption>moi</figcaption>"))
      (is (str/includes? html "oi · OI")))))

(deftest sound-mode-hides-the-word-animation-with-the-grapheme
  (doseq [state [(assoc (ready-state) :pack animated-pack :response-mode :sound->grapheme)
                 (assoc (minimal-state) :pack animated-pack :response-mode :sound->grapheme)]]
    (let [html (render-state state)]
      (is (not (str/includes? html "data-animation-id")))
      (is (not (str/includes? html "<figcaption>moi</figcaption>"))))))

(deftest sound-mode-uses-alternate-choices-and-answer-ids
  (let [exercise (first (:exercises sample-pack))
        state (assoc (ready-state) :response-mode :sound->grapheme)]
    (is (= ["oi-sound" "ou-sound"]
           (map :choice/id (core/response-choices exercise state))))
    (is (= ["oi-sound"] (reading/correct-choice-ids exercise :sound->grapheme)))
    (is (reading/correct-choice? exercise "oi-sound" :sound->grapheme))
    (is (not (reading/correct-choice? exercise "wa" :sound->grapheme)))))

(deftest sound-mode-answer-scores-with-the-alternate-key
  (reset! core/practice-state
          (assoc (immersive-state) :response-mode :sound->grapheme))
  (with-redefs [tts/speak! (fn [_ {:keys [on-end]}] (on-end) :speaking)
                core/schedule-auto-advance! (fn [] nil)]
    (core/answer! "oi-sound"))
  (is (true? (get-in @core/practice-state [:answers ["ex-oi" 1] :correct?])))
  (is (= "oi-sound" (:selected-choice @core/practice-state))))

(deftest leaving-immersive-restores-the-standard-letter-mode
  (reset! core/practice-state
          (assoc (minimal-state)
                 :tts-supported true
                 :tts-voices [#js {:lang "fr-FR" :name "French" :localService true}]))
  (core/set-response-mode! :sound->grapheme)
  (is (= :sound->grapheme (:response-mode @core/practice-state)))
  (core/exit-immersive!)
  (is (= :grapheme->sound (:response-mode @core/practice-state)))
  (is (false? (:immersive? @core/practice-state))))

(deftest minimal-completion-shows-only-score-and-essential-actions
  (let [answered (session/answer sample-pack (minimal-state) "wa")
        completed (session/advance sample-pack answered)
        html (render-state completed)]
    (is (str/includes? html "minimal-score"))
    (is (str/includes? html "1 / 1"))
    (is (str/includes? html "Recommencer"))
    (is (not (str/includes? html "Objectif atteint")))))

(deftest authored-audio-enables-sound-mode-without-a-device-voice
  (let [state (assoc (minimal-state)
                     :pack authored-pack
                     :tts-supported false
                     :tts-voices [])
        html (render-state state)]
    (is (core/authored-audio? state))
    (is (str/includes? html "Audio intégré à la leçon"))
    (reset! core/practice-state state)
    (with-redefs [core/play-prompt! (fn [] nil)]
      (core/set-response-mode! :sound->grapheme))
    (is (= :sound->grapheme (:response-mode @core/practice-state)))))

(deftest authored-audio-is-preferred-over-browser-tts
  (reset! core/practice-state (assoc (immersive-state) :pack authored-pack))
  (let [played (atom [])
        spoken (atom [])
        advancements (atom 0)
        audio-callbacks (atom nil)]
    (with-redefs [audio/play! (fn [src callbacks]
                                (swap! played conj src)
                                (reset! audio-callbacks callbacks)
                                :speaking)
                  tts/speak! (fn [& args]
                               (swap! spoken conj args)
                               :speaking)
                  core/schedule-auto-advance! (fn [] (swap! advancements inc))]
      (core/answer! "wa")
      ((:on-end @audio-callbacks)))
    (is (= ["assets/audio/fr/reference.mp3"] @played))
    (is (empty? @spoken))
    (is (= 1 @advancements))))

(deftest authored-audio-does-not-require-fallback-text
  (reset! core/practice-state (assoc (ready-state) :pack authored-pack))
  (let [played (atom [])
        spoken (atom [])]
    (with-redefs [audio/play! (fn [src _]
                                (swap! played conj src)
                                :speaking)
                  tts/speak! (fn [& args]
                               (swap! spoken conj args)
                               :speaking)]
      (is (= :speaking (core/speak-text! "" {:asset-id "prompt-audio"}))))
    (is (= ["assets/audio/fr/prompt.mp3"] @played))
    (is (empty? @spoken))))

(deftest asset-ids-without-a-media-uri-do-not-enable-authored-audio
  (let [pack (assoc authored-pack :assets [{:asset/id "prompt-audio"}
                                           {:asset/id "reference-audio"}])
        state (assoc (ready-state) :pack pack)
        errors (atom [])]
    (is (false? (core/authored-audio? state)))
    (reset! core/practice-state state)
    (with-redefs [tts/speak! (fn [& _] :unsupported)]
      (is (= :voice-unavailable
             (core/speak-text! "" {:asset-id "prompt-audio"
                                   :on-error #(swap! errors conj %)}))))
    (is (= [:voice-unavailable] @errors))))

(deftest audio-file-error-falls-back-to-tts-with-one-advancement
  (reset! core/practice-state (assoc (immersive-state) :pack authored-pack))
  (let [spoken (atom [])
        advancements (atom 0)]
    (with-redefs [audio/play! (fn [_ {:keys [on-error]}]
                                (on-error :audio-error)
                                :audio-error)
                  tts/speak! (fn [text {:keys [on-end]}]
                               (swap! spoken conj text)
                               (on-end)
                               :speaking)
                  core/schedule-auto-advance! (fn [] (swap! advancements inc))]
      (core/answer! "wa"))
    (is (= ["moi"] @spoken))
    (is (= 1 @advancements))
    (is (= :idle (:tts-status @core/practice-state)))))

(deftest ambiguous-voice-alternatives-do-not-answer
  (reset! core/practice-state (ready-state))
  (let [callbacks (atom nil)]
    (with-redefs [voice-input/supported? (constantly true)
                  voice-input/start! (fn [options]
                                       (reset! callbacks options)
                                       :listening)]
      (is (= :listening (core/start-voice-input!)))
      ((:on-result @callbacks) ["wa" "o"]))
    (is (false? (:answered? @core/practice-state)))
    (is (nil? (:selected-choice @core/practice-state)))
    (is (= :uncertain (:voice-input-status @core/practice-state)))))

(deftest exact-voice-answer-uses-the-choice-key-and-records-voice-input
  (reset! core/practice-state (ready-state))
  (let [callbacks (atom nil)]
    (with-redefs [voice-input/supported? (constantly true)
                  voice-input/start! (fn [options]
                                       (reset! callbacks options)
                                       :listening)]
      (core/start-voice-input!)
      ((:on-result @callbacks) [" WA! "]))
    (is (:answered? @core/practice-state))
    (is (= "wa" (:selected-choice @core/practice-state)))
    (is (true? (get-in @core/practice-state
                       [:answers ["ex-oi" 1] :correct?])))
    (is (= :voice (get-in @core/practice-state
                          [:answers ["ex-oi" 1] :input/method])))))

(deftest recognition-error-does-not-leave-the-core-listening
  (reset! core/practice-state (ready-state))
  (let [callbacks (atom nil)]
    (with-redefs [voice-input/supported? (constantly true)
                  voice-input/start! (fn [options]
                                       (reset! callbacks options)
                                       :listening)]
      (core/start-voice-input!)
      ((:on-error @callbacks) "not-allowed"))
    (is (= :not-allowed (:voice-input-status @core/practice-state)))
    (is (not= :listening (:voice-input-status @core/practice-state)))))

(deftest microphone-is-only-rendered-for-supported-letter-answers
  (with-redefs [voice-input/supported? (constantly true)]
    (let [standard-html (render-state (ready-state))
          minimal-html (render-state (minimal-state))
          sound-html (render-state (assoc (ready-state)
                                          :response-mode :sound->grapheme))
          answered-html (render-state (session/answer sample-pack (ready-state) "wa"))]
      (is (str/includes? standard-html "Répondre avec ma voix"))
      (is (str/includes? minimal-html "has-voice-input"))
      (is (str/includes? minimal-html "Micro"))
      (is (not (str/includes? sound-html "Répondre avec ma voix")))
      (is (not (str/includes? answered-html "Répondre avec ma voix"))))))

(deftest immersive-exit-aborts-audio-and-recognition
  (reset! core/practice-state (immersive-state))
  (let [stops (atom [])]
    (with-redefs [audio/stop! #(swap! stops conj :audio)
                  voice-input/stop! #(swap! stops conj :voice)
                  tts/stop! #(swap! stops conj :tts)]
      (core/exit-immersive!))
    (is (= [:audio :voice :tts] @stops))))

(deftest navigation-aborts-audio-and-recognition
  (reset! core/practice-state (session/answer sample-pack (ready-state) "wa"))
  (let [stops (atom [])]
    (with-redefs [audio/stop! #(swap! stops conj :audio)
                  voice-input/stop! #(swap! stops conj :voice)
                  tts/stop! #(swap! stops conj :tts)]
      (core/advance!))
    (is (= [:audio :voice :tts] @stops))))
