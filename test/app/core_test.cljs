(ns app.core-test
  (:require [app.audio :as audio]
            [app.config :as config]
            [app.core :as core]
            [app.playback :as playback]
            [app.quests :as app-quests]
            [app.sfx :as sfx]
            [app.state :as st]
            [app.storage :as storage]
            [app.tts :as tts]
            [app.voice-input :as voice-input]
            [cljs.test :refer [deftest is]]
            [clojure.string :as str]
            [learning.diagnostics :as diagnostics]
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

(defn alphabet-exercise [exercise-id letter correct-index]
  (let [letters ["a" "b" "c" "d"]
        speech-text (if (= "b" letter) "bé" letter)]
    {:exercise/id exercise-id
     :exercise/version 1
     :exercise/type :reading/grapheme-recognition
     :locale "fr-FR"
     :prompt {:mode :sound->grapheme
              :grapheme letter
              :grapheme-upper (str/upper-case letter)
              :instruction/i18n {"fr-FR" {:text "Choisis la lettre entendue."}}
              :speech-text speech-text}
     :response {:choices (mapv (fn [index candidate]
                                 {:choice/id (str exercise-id "-choice-" index)
                                  :label (str (str/upper-case candidate) " · " candidate)
                                  :grapheme candidate})
                               (range 4) letters)}
     :answer-key {:choice-ids [(str exercise-id "-choice-" correct-index)]
                  :expected {:grapheme letter :phoneme speech-text}
                  :reference-answer {:text letter
                                     :speech-text speech-text
                                     :locale "fr-FR"
                                     :audio-engine :author-supplied}}
     :grading {:method :exact-choice}}))

(def alphabet-pack
  {:default-locale "fr-FR"
   :lessons [{:lesson/id "lesson-alphabet"
              :title/i18n {"fr-FR" {:text "Les 26 lettres"}}
              :description/i18n {"fr-FR" {:text "Retrouve chaque lettre parmi quatre choix."}}
              :playback {:layout :standard
                         :requires-start? true
                         :auto-prompt? true
                         :auto-reference? false}
              :retry-on-error? true
              :scoring {:correct-points 10
                        :mistake-points -3
                        :completion-bonus 50
                        :time-bonus-per-second 1
                        :time-limit-ms 60000}
              :exercise-refs [{:exercise/id "ex-a" :exercise/version 1 :position 0}
                              {:exercise/id "ex-b" :exercise/version 1 :position 1}]
              :completion-rule {:required-correct 2}}]
   :exercises [(alphabet-exercise "ex-a" "a" 0)
               (alphabet-exercise "ex-b" "b" 1)]})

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

(defn alphabet-state []
  (merge (ready-state) {:pack alphabet-pack} (session/start)))

(defn started-alphabet-state []
  (session/start-lesson alphabet-pack (alphabet-state) 1000))

(defn render-app [theme]
  (server/render-to-static-markup [core/app theme]))

(defn render-state [state]
  (server/render-to-static-markup [core/app :light state]))

(defn unlocked-state [state]
  (assoc state :parent-modal-open? true :parent-unlocked? true))

(deftest semantic-skin-renders-component-library
  (let [locked-html (render-app :dark)
        unlocked-html (render-state (unlocked-state (ready-state)))]
    (is (str/includes? locked-html "data-slot=\"page\""))
    (is (str/includes? locked-html "data-slot=\"main\""))
    (is (str/includes? locked-html "cc-page"))
    (is (str/includes? locked-html "cc-card"))
    (is (str/includes? locked-html "cc-btn"))
    (is (not (str/includes? locked-html "aria-labelledby=\"foundation-title\"")))
    (is (str/includes? unlocked-html "cc-theme-select"))
    (is (str/includes? unlocked-html "aria-labelledby=\"foundation-title\""))
    (is (str/includes? unlocked-html "href=\"./docs/\""))
    (is (str/includes? unlocked-html "Light"))))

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
      (is (str/includes? html "kid-heading"))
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
    (is (str/includes? html ">oi<"))
    (is (str/includes? html "Écouter la consigne"))
    (is (str/includes? html "Commencer en plein écran"))
    (is (str/includes? html "role=\"progressbar\""))
    (is (str/includes? html "lang=\"fr\""))
    (is (not (str/includes? html "draft-notice")))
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

(deftest standard-lessons-render-fullscreen-controls
  (let [standard (assoc-in (ready-state) [:pack :lessons 0 :playback] {})
        html (render-state standard)
        active-html (render-state (assoc standard :immersive? true))]
    (is (str/includes? html "Plein écran"))
    (is (not (str/includes? html "Lecture automatique de la consigne")))
    (is (str/includes? active-html "Quitter le plein écran"))
    (is (str/includes? active-html "lesson-section immersive"))))

(deftest landmarks-progress-and-announcer-render-cleanly
  (let [loading-html (render-state (assoc (st/initial-state)
                                          :announcement "Mode plein écran activé."))
        ready-html (render-state (ready-state))]
    (is (str/includes? loading-html "tabindex=\"-1\""))
    (is (str/includes? loading-html "<progress"))
    (is (str/includes? loading-html "id=\"app-announcer\""))
    (is (str/includes? loading-html "Mode plein écran activé."))
    (is (< (str/index-of ready-html "<h1")
           (str/index-of ready-html "id=\"lesson-player\"")))))

(deftest incorrect-answer-still-speaks-reference-and-schedules-advancement
  (reset! core/practice-state (immersive-state))
  (let [spoken (atom [])
        advancements (atom 0)]
    (with-redefs [tts/speak! (fn [text {:keys [on-end]}]
                               (swap! spoken conj text)
                               (on-end)
                               :speaking)
                  playback/schedule-auto-advance! (fn [] (swap! advancements inc))]
      (core/answer! "o"))
    (is (= ["moi"] @spoken))
    (is (= 1 @advancements))
    (is (:answered? @core/practice-state))
    (is (not (:lesson-complete? @core/practice-state)))))

(deftest correct-answer-advances-immediately-without-reference-or-delay
  (reset! core/practice-state (immersive-state))
  (let [spoken (atom [])
        advancements (atom 0)]
    (with-redefs [tts/speak! (fn [& args] (swap! spoken conj args))
                  playback/schedule-auto-advance! (fn [] (swap! advancements inc))]
      (core/answer! "wa"))
    (is (empty? @spoken))
    (is (zero? @advancements))
    (is (:lesson-complete? @core/practice-state))
    (is (session/current-correct? sample-pack @core/practice-state))))

(deftest manual-correct-answer-completes-without-automatic-playback
  (reset! core/practice-state (ready-state))
  (let [spoken (atom [])
        advancements (atom 0)]
    (with-redefs [tts/speak! (fn [& args] (swap! spoken conj args))
                  playback/schedule-auto-advance! (fn [] (swap! advancements inc))]
      (core/answer! "wa"))
    (is (empty? @spoken))
    (is (zero? @advancements))
    (is (:lesson-complete? @core/practice-state))))

(deftest minimal-letter-mode-contains-only-essential-learning-content
  (let [html (render-state (minimal-state))]
    (is (str/includes? html "minimal-lesson"))
    (is (str/includes? html "minimal-grapheme"))
    (is (str/includes? html "role=\"progressbar\""))
    (is (str/includes? html "oi · OI"))
    (is (str/includes? html ">oi<"))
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
                playback/schedule-auto-advance! (fn [] nil)]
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
                     :tts-voices [])]
    (is (core/authored-audio? state))
    (reset! core/practice-state state)
    (with-redefs [playback/play-prompt! (fn [] nil)]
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
                  playback/schedule-auto-advance! (fn [] (swap! advancements inc))]
      (core/answer! "o")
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
                  playback/schedule-auto-advance! (fn [] (swap! advancements inc))]
      (core/answer! "o"))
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

(deftest immersive-exit-preserves-running-timer
  (reset! core/practice-state
          (assoc (immersive-state) :timer-status :running :deadline-ms 99999))
  (let [canceled (atom 0)]
    (with-redefs [playback/cancel-countdown! #(swap! canceled inc)]
      (core/exit-immersive!))
    (is (zero? @canceled))))

(deftest navigation-aborts-audio-and-recognition
  (reset! core/practice-state (session/answer sample-pack (ready-state) "wa"))
  (let [stops (atom [])]
    (with-redefs [audio/stop! #(swap! stops conj :audio)
                  voice-input/stop! #(swap! stops conj :voice)
                  tts/stop! #(swap! stops conj :tts)]
      (core/advance!))
    (is (= [:audio :voice :tts] @stops))))

(deftest alphabet-start-screen-gates-prompt-and-choices
  (let [state (alphabet-state)
        html (render-state state)]
    (is (str/includes? html "data-lesson-start=\"true\""))
    (is (str/includes? html "Commencer"))
    (is (str/includes? html "60 secondes"))
    (is (str/includes? html "+10 par bonne réponse"))
    (is (str/includes? html "-3 par erreur"))
    (is (not (str/includes? html "answer-button")))
    (is (not (str/includes? html "grapheme-display")))
    (is (not (core/auto-prompt? state)))
    (is (core/auto-prompt? (started-alphabet-state)))))

(deftest start-button-starts-the-deadline-and-auto-prompt
  (reset! core/practice-state (alphabet-state))
  (let [countdowns (atom 0)
        prompts (atom 0)]
    (with-redefs [st/now-ms (constantly 1000)
                  playback/start-countdown! (fn [] (swap! countdowns inc))
                  playback/play-prompt! (fn [] (swap! prompts inc))]
      (core/start-lesson!))
    (is (= 1 @countdowns))
    (is (= 1 @prompts))
    (is (:lesson-started? @core/practice-state))
    (is (= 61000 (:deadline-ms @core/practice-state)))
    (is (= 60000 (:remaining-ms @core/practice-state)))
    (is (= "lesson-alphabet"
           (get-in @core/practice-state [:pack :lessons 0 :lesson/id])))))

(deftest alphabet-prompt-hides-the-grapheme-and-renders-four-choices
  (let [html (render-state (started-alphabet-state))]
    (is (str/includes? html "Retrouve la lettre entendue"))
    (is (str/includes? html "Lecture automatique du nom de la lettre"))
    (is (not (str/includes? html "grapheme-display")))
    (is (= 4 (count (re-seq #"answer-button" html))))
    (is (str/includes? html "A · a"))
    (is (str/includes? html "D · d"))))

(deftest alphabet-retry-preserves-penalty-without-revealing-the-answer
  (reset! core/practice-state (started-alphabet-state))
  (with-redefs [st/now-ms (constantly 2000)]
    (core/answer! "ex-a-choice-1"))
  (let [wrong @core/practice-state
        html (render-state wrong)]
    (is (= -3 (:score wrong)))
    (is (= 1 (count (:attempts wrong))))
    (is (:answered? wrong))
    (is (str/includes? html "Réessayer"))
    (is (str/includes? html "Réécouter la lettre"))
    (is (not (str/includes? html "Bonne réponse")))
    (is (not (str/includes? html "Graphème :")))
    (with-redefs [playback/play-prompt! (fn [] nil)]
      (core/retry!)))
  (let [retried @core/practice-state]
    (is (not (:answered? retried)))
    (is (nil? (:selected-choice retried)))
    (is (= -3 (:score retried)))
    (is (= 1 (count (:attempts retried))))
    (is (= 0 (:exercise-index retried)))))

(deftest alphabet-correct-answer-advances-and-plays-the-next-prompt
  (reset! core/practice-state (started-alphabet-state))
  (let [prompts (atom 0)
        spoken (atom [])
        advancements (atom 0)]
    (with-redefs [st/now-ms (constantly 3000)
                  playback/play-prompt! (fn [] (swap! prompts inc))
                  tts/speak! (fn [& args] (swap! spoken conj args))
                  playback/schedule-auto-advance! (fn [] (swap! advancements inc))]
      (core/answer! "ex-a-choice-0"))
    (is (= 1 (:exercise-index @core/practice-state)))
    (is (not (:answered? @core/practice-state)))
    (is (= 10 (:score @core/practice-state)))
    (is (= 1 @prompts))
    (is (empty? @spoken))
    (is (zero? @advancements))))

(deftest stale-choice-from-the-previous-exercise-is-ignored
  (reset! core/practice-state (started-alphabet-state))
  (with-redefs [st/now-ms (constantly 3000)
                playback/play-prompt! (fn [] nil)]
    (core/answer! "ex-a-choice-0" nil ["ex-a" 1]))
  (let [advanced @core/practice-state]
    (is (= 1 (:exercise-index advanced)))
    (with-redefs [st/now-ms (constantly 3001)]
      (core/answer! "ex-a-choice-0" nil ["ex-a" 1]))
    (is (= advanced @core/practice-state))
    (is (= 10 (:score @core/practice-state)))
    (is (= 1 (count (:attempts @core/practice-state))))))

(deftest alphabet-completion-renders-the-score-breakdown
  (let [started (started-alphabet-state)
        wrong (session/answer alphabet-pack started "ex-a-choice-1" nil nil 2000)
        retried (session/retry alphabet-pack wrong)
        first-correct (session/answer alphabet-pack retried "ex-a-choice-0" nil nil 3000)
        second (session/advance alphabet-pack first-correct 3000)
        second-correct (session/answer alphabet-pack second "ex-b-choice-1" nil nil 4500)
        completed (session/advance alphabet-pack second-correct 4500)
        html (render-state completed)]
    (is (= 124 (:score completed)))
    (is (str/includes? html "Score final : 124 points"))
    (is (str/includes? html "Points des réponses : 17"))
    (is (str/includes? html "Bonus de fin : 50"))
    (is (str/includes? html "Bonus de temps : 57"))))

(deftest alphabet-expiry-and-restart-render-the-correct-state
  (let [expired (session/tick alphabet-pack (started-alphabet-state) 61000)
        html (render-state expired)]
    (is (str/includes? html "Temps écoulé"))
    (is (str/includes? html "Score final : 0 points"))
    (is (str/includes? html "Bonus de fin : 0"))
    (is (str/includes? html "Bonus de temps : 0")))
  (reset! core/practice-state
          (session/tick alphabet-pack (started-alphabet-state) 61000))
  (core/restart!)
  (is (= :ready (:status @core/practice-state)))
  (is (some? (:pack @core/practice-state)))
  (is (not (:lesson-started? @core/practice-state)))
  (is (= :idle (:timer-status @core/practice-state)))
  (is (zero? (:score @core/practice-state)))
  (is (str/includes? (render-state @core/practice-state) "data-lesson-start")))

(deftest every-lesson-is-directly-selectable
  (let [lessons (mapv (fn [index]
                        (-> (first (:lessons sample-pack))
                            (assoc :lesson/id (str "lesson-" index))
                            (assoc :title/i18n
                                   {"fr-FR" {:text (str "Leçon " index)}})))
                      (range 4))
        pack (assoc sample-pack :lessons lessons)
        state (assoc (ready-state) :pack pack)
        html (render-state state)]
    (doseq [index (range 4)]
      (is (str/includes? html (str "data-lesson-id=\"lesson-" index "\"")))
      (is (str/includes? html (str "Leçon " index))))
    (reset! core/practice-state state)
    (core/select-lesson! 3)
    (is (= 3 (:lesson-index @core/practice-state)))
    (is (= "lesson-3" (get-in @core/practice-state
                              [:pack :lessons 3 :lesson/id])))
    (is (empty? (:attempts @core/practice-state)))
    (is (nil? (:run-id @core/practice-state)))))

(deftest custom-timer-gates-the-first-lesson-and-renders-score-controls
  (let [rules (assoc session/default-learner-rules
                     :scoring? true :timer? true :time-limit-ms 5000)
        state (assoc (ready-state) :rules rules :draft-rules rules)
        started (session/start-lesson sample-pack state 1000)
        html (render-state (unlocked-state started))]
    (is (core/requires-start? state))
    (is (str/includes? (render-state state) "data-lesson-start"))
    (is (str/includes? (render-state state) "5 secondes"))
    (is (str/includes? html "Score : 0 points"))
    (is (str/includes? html "Temps : 5 s"))
    (is (str/includes? html "data-rules-form"))))

(deftest applying-rules-restarts-and-persists-the-selected-lesson
  (reset! core/practice-state (ready-state))
  (let [rules (assoc session/default-learner-rules
                     :scoring? true
                     :timer? false
                     :correct-points 7
                     :mistake-points -2
                     :completion-bonus 20)
        saved (atom nil)]
    (swap! core/practice-state assoc :draft-rules rules)
    (with-redefs [storage/persist-settings!
                  (fn [lesson-id value _]
                    (reset! saved [lesson-id value])
                    (js/Promise.resolve :ready))]
      (core/apply-rules! #js {:preventDefault (fn [] nil)}))
    (is (= rules (:rules @core/practice-state)))
    (is (= rules (:draft-rules @core/practice-state)))
    (is (= ["lesson-fr" rules] @saved))
    (is (= rules (get-in @core/practice-state [:rules-by-lesson "lesson-fr"])))
    (is (zero? (:score @core/practice-state)))
    (is (nil? (:run-id @core/practice-state)))))

(deftest answers-are-recorded-in-datascript-and-sent-to-storage
  (reset! core/practice-state (ready-state))
  (let [persisted (atom nil)]
    (with-redefs [st/new-run-id (constantly "run-test")
                  st/now-ms (constantly 2000)
                  storage/persist-entities!
                  (fn [entities]
                    (reset! persisted entities)
                    (js/Promise.resolve :ready))]
      (core/answer! "o" :choice))
    (is (= "run-test" (:run-id @core/practice-state)))
    (is (= 1 (count (:attempts @persisted))))
    (is (= 1 (count (:runs @persisted))))
    (is (false? (get-in @persisted [:attempts 0 :attempt/correct?])))
    (is (= 1 (:attempts (diagnostics/overall
                         (:diagnostics-conn @core/practice-state)))))
    (let [parent-html (render-state (unlocked-state @core/practice-state))]
      (is (str/includes? parent-html "Dernières réponses"))
      (is (str/includes? parent-html "Erreur")))))

(deftest sqlite-fallback-is-visible-and-diagnostics-remain-usable
  (let [state (unlocked-state (assoc (ready-state)
                                     :storage-status :memory
                                     :storage-error "WASM blocked"))
        html (render-state state)]
    (is (str/includes? html "data-storage-status=\"memory\""))
    (is (str/includes? html "ne survivront pas au rechargement"))
    (is (str/includes? html "WASM blocked"))
    (is (str/includes? html "Tes progrès"))))

(deftest stale-voice-result-does-not-clobber-new-exercise
  (reset! st/practice-state (started-alphabet-state))
  (let [callbacks (atom nil)]
    (with-redefs [voice-input/supported? (constantly true)
                  st/voice-input-available? (constantly true)
                  voice-input/start! (fn [opts]
                                       (reset! callbacks opts)
                                       :listening)]
      (playback/start-voice-input!))
    (swap! st/practice-state assoc :exercise-index 1 :voice-input-status :idle)
    ((:on-result @callbacks) ["inconnu"])
    (is (= :idle (:voice-input-status @st/practice-state)))
    (is (false? (:answered? @st/practice-state)))))

(deftest pause-resume-and-extend-timer-update-remaining-time
  (reset! st/practice-state (started-alphabet-state))
  (with-redefs [st/now-ms (constantly 11000)
                playback/start-countdown! (fn [] nil)]
    (playback/pause-timer!)
    (is (true? (:timer-paused? @st/practice-state)))
    (is (nil? (:deadline-ms @st/practice-state)))
    (is (= 50000 (:remaining-ms @st/practice-state)))
    (playback/extend-timer! 15000)
    (is (= 65000 (:remaining-ms @st/practice-state)))
    (is (nil? (:deadline-ms @st/practice-state)))
    (let [past-old-deadline (session/answer alphabet-pack
                                            @st/practice-state
                                            "ex-a-choice-0" nil nil 999999)]
      (is (not= :expired (:timer-status past-old-deadline))))
    (playback/resume-timer!)
    (is (false? (:timer-paused? @st/practice-state)))
    (is (= 76000 (:deadline-ms @st/practice-state)))))

(deftest games-section-is-separated-from-learning
  (let [html (render-state (assoc (ready-state) :active-section :games))]
    (is (str/includes? html "data-game-blocks=\"true\""))
    (is (str/includes? html "Blocs 3D"))
    (is (str/includes? html "Musique"))
    (is (not (str/includes? html "id=\"lesson-player\"")))))

(deftest parent-gate-blocks-parent-tools-until-solved
  (reset! st/practice-state (ready-state))
  (st/open-parent-modal!)
  (let [locked-html (render-state @st/practice-state)]
    (is (str/includes? locked-html "data-parent-gate=\"true\""))
    (is (not (str/includes? locked-html "data-diagnostics=\"true\"")))
    (is (not (str/includes? locked-html "data-rules-form=\"true\""))))
  (st/update-parent-gate-input! "99")
  (st/submit-parent-gate! nil)
  (is (false? (:parent-unlocked? @st/practice-state)))
  (is (true? (get-in @st/practice-state [:parent-gate :error?])))
  (st/update-parent-gate-input! "12")
  (st/submit-parent-gate! nil)
  (is (true? (:parent-unlocked? @st/practice-state)))
  (let [open-html (render-state @st/practice-state)]
    (is (str/includes? open-html "data-parent-unlocked=\"true\""))
    (is (str/includes? open-html "data-diagnostics=\"true\""))
    (is (str/includes? open-html "data-rules-form=\"true\""))))

(deftest clear-history-requires-confirmation
  (reset! st/practice-state (unlocked-state (ready-state)))
  (st/request-clear-data!)
  (let [html (render-state @st/practice-state)]
    (is (true? (:confirm-clear? @st/practice-state)))
    (is (str/includes? html "data-confirm-clear=\"true\""))
    (is (str/includes? html "Confirmer")))
  (st/cancel-clear-data!)
  (is (false? (:confirm-clear? @st/practice-state))))

(deftest celebration-beat-plays-sfx-and-sets-celebrating
  (reset! st/practice-state (ready-state))
  (let [played (atom [])]
    (with-redefs [playback/celebration-delay-ms (constantly 500)
                  sfx/play! (fn [k] (swap! played conj k) true)]
      (playback/answer! "wa")
      (is (true? (:celebrating? @st/practice-state)))
      (is (= [:fanfare] @played))
      (is (str/includes? (render-state @st/practice-state)
                         "data-celebrating=\"true\""))
      (playback/cancel-celebration!))))

(deftest error-scaffolding-dims-tried-retries-directly-and-hints
  (reset! st/practice-state (started-alphabet-state))
  (with-redefs [st/now-ms (constantly 2000)
                playback/play-prompt! (fn [] nil)]
    (playback/answer! "ex-a-choice-1")
    (let [s1 @st/practice-state
          h1 (render-state s1)]
      (is (= -3 (:score s1)))
      (is (str/includes? h1 "data-score=\"0\""))
      (is (str/includes? h1 "data-tried=\"true\""))
      (is (not (str/includes? h1 "data-hint=\"true\""))))
    (playback/retry-and-answer! "ex-a-choice-2" :choice nil)
    (let [s2 @st/practice-state
          h2 (render-state s2)]
      (is (= -6 (:score s2)))
      (is (= 2 (:wrong-attempts-count s2)))
      (is (str/includes? h2 "data-hint=\"true\"")))
    (playback/retry-and-answer! "ex-a-choice-0" :choice nil)
    (is (= 1 (:exercise-index @st/practice-state)))
    (is (empty? (:wrong-choice-ids @st/practice-state)))
    (is (zero? (:wrong-attempts-count @st/practice-state)))))

(deftest kid-star-rating-thresholds
  (is (= 0 (st/star-rating 0)))
  (is (= 1 (st/star-rating 0.4)))
  (is (= 2 (st/star-rating 0.75)))
  (is (= 3 (st/star-rating 0.95))))

(deftest discovery-vs-challenge-phonics-labels
  (let [d-html (render-state (assoc (ready-state) :kid-mode :discovery))
        c-html (render-state (assoc (ready-state) :kid-mode :challenge))]
    (is (str/includes? d-html ">oi<"))
    (is (str/includes? c-html ">/wa/<"))))

(deftest quest-pills-and-select-quest-slice-active-pack
  (let [refs (mapv (fn [i] {:exercise/id "ex-oi" :exercise/version 1 :position i})
                   (range 12))
        big-pack (assoc-in sample-pack [:lessons 0 :exercise-refs] refs)]
    (reset! st/practice-state
            (assoc (ready-state) :pack big-pack :base-pack big-pack))
    (let [html (render-state @st/practice-state)]
      (is (str/includes? html "Quête 1"))
      (is (str/includes? html "Quête 2"))
      (is (str/includes? html "Tout")))
    (app-quests/select-quest! 0 1)
    (is (= 1 (:quest-index @st/practice-state)))
    (is (= 6 (count (get-in @st/practice-state [:pack :lessons 0 :exercise-refs]))))))

(deftest mistake-review-requeues-missed-exercises
  (reset! st/practice-state (ready-state))
  (let [s1 (session/answer sample-pack @st/practice-state "o")]
    (reset! st/practice-state s1)
    (is (true? (app-quests/start-mistake-review!)))
    (is (true? (:review-mode? @st/practice-state)))
    (is (= 1 (count (get-in @st/practice-state [:pack :lessons 0 :exercise-refs]))))
    (is (false? (:answered? @st/practice-state)))))

(deftest toybox-unlocks-solved-word-hints
  (let [conn (diagnostics/create-conn)
        entities {:runs [{:run/id "r1" :run/lesson-id "lesson-fr"
                          :run/status :completed :run/score 10
                          :run/attempt-points 10 :run/completion-bonus 0
                          :run/time-bonus 0 :run/correct-count 1
                          :run/exercise-count 1 :run/started-at-ms 1000}]
                  :attempts [{:attempt/id "a1" :attempt/run-id "r1"
                              :attempt/lesson-id "lesson-fr"
                              :attempt/exercise-id "ex-oi"
                              :attempt/exercise-version 1
                              :attempt/choice-id "wa"
                              :attempt/correct? true
                              :attempt/number 1
                              :attempt/at-ms 1001}]}]
    (diagnostics/transact-entities! conn entities)
    (let [state (assoc (ready-state)
                       :pack animated-pack
                       :base-pack animated-pack
                       :diagnostics-conn conn
                       :active-section :toybox)
          html (render-state state)]
      (is (str/includes? html "data-toybox=\"true\""))
      (is (str/includes? html "1 / 1"))
      (is (str/includes? html "data-unlocked=\"true\""))
      (is (str/includes? html "data-toy-stage=\"animation-moi\"")))))

(deftest math-practice-renders-dots-and-grades-french-keypad
  (reset! st/practice-state (assoc (ready-state) :kid-mode :discovery))
  (st/open-math!)
  (let [html (render-state @st/practice-state)]
    (is (str/includes? html "data-math-practice=\"true\""))
    (is (str/includes? html "math-dots-hint"))
    (is (str/includes? html "Clavier numérique"))
    (is (str/includes? html "Vérifier")))
  (st/math-submit! "3")
  (is (= 1 (get-in @st/practice-state [:math-session :index]))))
