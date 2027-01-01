(ns app.views.puzzle
  (:require [app.audio :as audio]
            [app.config :as config]
            [app.puzzle-fullscreen :as fs]
            [app.sfx :as sfx]
            [app.state :as st]
            [app.tts :as tts]
            [app.views.puzzle-controls :as controls]
            [app.views.puzzle-stage :as stage]
            [cljs-components.ui.card :as card]
            [cljs.reader :as reader]
            [game.alphabet-puzzle :as puzzle]
            [game.alphabet-schema :as schema]
            [reagent.core :as r]))

(def manifest-url "./assets/puzzles/alphabet-puzzle.edn")

(def ^:private fallback-notice-text
  "Affichage 3D indisponible — bascule automatique en mode SVG.")

(def ^:private min-drag-wrong-px 24.0)

(defonce manifest-state
  (r/atom {:status :idle :manifest nil :error nil}))
(defonce puzzle-state (r/atom nil))
(defonce webgl-notice (r/atom nil))
(defonce last-placed-id (r/atom nil))
(defonce audio-gen (atom 0))
(defonce manifest-gen (atom 0))
(defonce drag-origin (atom nil))
(defonce stage-shell-el (atom nil))
(defonce native-fs-active? (atom false))
(defonce fs-unsub (atom nil))

(defn reset-puzzle-view-state!
  "Reset or seed puzzle view atoms (used by tests and clean restarts)."
  ([] (reset-puzzle-view-state! {}))
  ([{:keys [manifest-state-val puzzle-state-val notice-val placed-val]}]
   (reset! manifest-state
           (or manifest-state-val {:status :idle :manifest nil :error nil}))
   (reset! puzzle-state puzzle-state-val)
   (reset! webgl-notice notice-val)
   (reset! last-placed-id placed-val)
   (reset! drag-origin nil)
   (swap! audio-gen inc)
   (swap! manifest-gen inc)))

(defn resolve-letter-audio
  "Resolve a manifest letter entry to {:uri :duration-ms :speech-text} via
  the 2-hop chain :letter/audio-id -> pack :exercises -> pack :assets."
  [pack letter-entry]
  (let [ex-id (:letter/audio-id letter-entry)
        ex (some #(when (= ex-id (:exercise/id %)) %) (:exercises pack))
        asset-id (get-in ex [:prompt :audio-asset/id])
        asset (some #(when (= asset-id (:asset/id %)) %) (:assets pack))]
    {:uri (:media/uri asset)
     :duration-ms (:duration-ms asset)
     :speech-text (or (:letter/audio-phrase letter-entry)
                      (get-in ex [:prompt :speech-text])
                      (:letter/upper letter-entry))}))

(defn piece-letter-entries
  "Return ordered manifest letter entries belonging to piece-id."
  [manifest piece-id]
  (when (and manifest piece-id)
    (let [piece (some #(when (= piece-id (:piece/id %)) %)
                      (:puzzle/pieces manifest))
          by-id (into {} (map (juxt :letter/id identity))
                      (:puzzle/letters manifest))]
      (vec (keep by-id (:piece/letters piece))))))

(defn- play-sfx! [sound-key]
  (when (:sfx-enabled? @st/practice-state)
    (sfx/play! sound-key)))

(defn- play-one-letter! [pack entry token on-next]
  (let [{:keys [uri duration-ms speech-text]}
        (resolve-letter-audio pack entry)
        fallback #(when (= token @audio-gen)
                    (tts/speak! speech-text {:on-end on-next}))]
    (if (seq uri)
      (let [res (audio/play! uri {:duration-ms duration-ms
                                  :on-end on-next
                                  :on-error (fn [_] (fallback))})]
        (when (= :unsupported res) (fallback)))
      (fallback))))

(defn play-letters-seq!
  "Play manifest letter entries sequentially, chaining :on-end callbacks."
  [pack entries]
  (let [token (swap! audio-gen inc)]
    (audio/stop!)
    (tts/stop!)
    (letfn [(step [remaining]
              (when (and (= token @audio-gen) (seq remaining))
                (play-one-letter! pack (first remaining) token
                                  #(step (rest remaining)))))]
      (step entries))))

(defn- speak-piece-letters! [piece-id]
  (when-let [manifest (:manifest @manifest-state)]
    (let [entries (piece-letter-entries manifest piece-id)
          pack (st/active-base-pack @st/practice-state)]
      (when (seq entries)
        (play-letters-seq! pack entries)))))

(defn- speak-single-letter! [entry]
  (let [pack (st/active-base-pack @st/practice-state)]
    (play-letters-seq! pack [entry])))

(defn- stop-puzzle-audio! []
  (swap! audio-gen inc)
  (audio/stop!)
  (tts/stop!))

(defn- point-distance [[x1 y1] [x2 y2]]
  (if (and (number? x1) (number? y1) (number? x2) (number? y2))
    (js/Math.hypot (- x2 x1) (- y2 y1))
    0.0))

(defn- announce-placement! [manifest state piece-id]
  (let [summary (puzzle/progress-summary state)
        piece (some #(when (= piece-id (:piece/id %)) %)
                    (:puzzle/pieces manifest))
        label (or (:piece/label piece) "Pièce")]
    (st/announce!
     (if (:won? summary)
       "Bravo ! Puzzle Alphabet terminé !"
       (str label " placée ! " (:placed-pieces summary) " sur "
            (:total-pieces summary) ".")))))

(defn- on-piece-placed! [state piece-id]
  (let [summary (puzzle/progress-summary state)]
    (reset! last-placed-id piece-id)
    (play-sfx! (if (:won? summary) :fanfare :correct))
    (speak-piece-letters! piece-id)
    (when-let [m (:manifest @manifest-state)]
      (announce-placement! m state piece-id))))

(defn- handle-pick! [piece-id pointer-pos]
  (when @puzzle-state
    (reset! drag-origin pointer-pos)
    (swap! puzzle-state puzzle/pick-piece piece-id pointer-pos)
    (play-sfx! :tap)
    (speak-piece-letters! piece-id)))

(defn- handle-move! [pointer-pos]
  (when @puzzle-state
    (swap! puzzle-state puzzle/move-piece pointer-pos)))

(defn- handle-drop! []
  (when-let [cur @puzzle-state]
    (let [origin @drag-origin
          end-pt (get-in cur [:puzzle/dragging :pointer])
          {:keys [state event piece-id]} (puzzle/drop-piece cur)]
      (reset! drag-origin nil)
      (reset! puzzle-state state)
      (cond
        (= :placed event) (on-piece-placed! state piece-id)
        (and (= :returned event)
             (> (point-distance origin end-pt) min-drag-wrong-px))
        (play-sfx! :wrong)))))

(defn- handle-cancel-drag! []
  (reset! drag-origin nil)
  (when (and @puzzle-state (:puzzle/dragging @puzzle-state))
    (swap! puzzle-state puzzle/cancel-drag)))

(defn- handle-tray-select! [piece-id]
  (when @puzzle-state
    (swap! puzzle-state puzzle/select-piece piece-id)
    (play-sfx! :tap)
    (speak-piece-letters! piece-id)))

(defn- handle-slot-click! [slot-id]
  (when-let [cur @puzzle-state]
    (when-let [sel (:puzzle/selected-id cur)]
      (let [{:keys [state event]}
            (puzzle/place-selected-at-slot cur sel slot-id)]
        (reset! puzzle-state state)
        (case event
          :placed (on-piece-placed! state sel)
          :wrong (play-sfx! :wrong)
          nil)))))

(defn- handle-hint! []
  (when @puzzle-state
    (let [next-s (swap! puzzle-state puzzle/apply-hint)]
      (play-sfx! :tap)
      (when-let [hid (:puzzle/hint-piece-id next-s)]
        (speak-piece-letters! hid)))))

(defn- handle-shuffle! []
  (when @puzzle-state
    (stop-puzzle-audio!)
    (reset! last-placed-id nil)
    (swap! puzzle-state puzzle/reset-game)
    (play-sfx! :tap)))

(defn- handle-rotate! []
  (when-let [cur @puzzle-state]
    (when-let [sel (:puzzle/selected-id cur)]
      (swap! puzzle-state puzzle/rotate-piece sel)
      (play-sfx! :tap))))

(defn- handle-mode! [mode]
  (when @puzzle-state
    (swap! puzzle-state puzzle/set-mode mode)
    (play-sfx! :tap)))

(defn- handle-renderer! [renderer]
  (when @puzzle-state
    (when (#{:webgl :split} renderer)
      (reset! webgl-notice nil))
    (swap! puzzle-state puzzle/set-renderer renderer)
    (play-sfx! :tap)))

(defn- handle-toggle-hints! []
  (when @puzzle-state
    (swap! puzzle-state puzzle/toggle-hints)
    (play-sfx! :tap)))

(defn- handle-toggle-split-tree! []
  (when @puzzle-state
    (swap! puzzle-state puzzle/toggle-split-tree)
    (play-sfx! :tap)))

(defn- handle-toggle-camera! []
  (when @puzzle-state
    (swap! puzzle-state puzzle/toggle-camera-preset)
    (play-sfx! :tap)))

(defn- handle-enter-fullscreen! []
  (when @puzzle-state
    (swap! puzzle-state puzzle/set-fullscreen true)
    (fs/enter-native! @stage-shell-el)
    (play-sfx! :tap)))

(defn- handle-exit-fullscreen! []
  (fs/exit-native!)
  (when @puzzle-state
    (swap! puzzle-state puzzle/set-fullscreen false)
    (play-sfx! :tap)))

(defn- handle-toggle-fullscreen! []
  (if (:puzzle/fullscreen? @puzzle-state)
    (handle-exit-fullscreen!)
    (handle-enter-fullscreen!)))

(defn- handle-back! []
  (handle-cancel-drag!)
  (fs/exit-native!)
  (when @puzzle-state (swap! puzzle-state puzzle/set-fullscreen false))
  (stop-puzzle-audio!)
  (st/set-section! :learning))

(defn- handle-webgl-fallback! []
  (reset! webgl-notice fallback-notice-text)
  (when @puzzle-state
    (swap! puzzle-state puzzle/set-renderer :svg)))

(defn- parse-and-commit-manifest! [edn-text]
  (let [manifest (reader/read-string edn-text)]
    (if (schema/valid-manifest? manifest)
      (let [kid-mode (or (:kid-mode @st/practice-state) :discovery)
            mode (if (#{:discovery :intermediate :challenge} kid-mode)
                   kid-mode
                   :discovery)]
        (reset! manifest-state {:status :ready :manifest manifest :error nil})
        (when (nil? @puzzle-state)
          (reset! puzzle-state
                  (puzzle/init-game manifest {:mode mode :renderer :webgl}))))
      (throw (ex-info "Manifeste du puzzle invalide"
                      {:errors (schema/explain-manifest manifest)})))))

(defn- commit-manifest-error! [token ^js err]
  (when (= token @manifest-gen)
    (reset! manifest-state
            {:status :error
             :manifest nil
             :error (or (when err (.-message err)) (str err))})))

(defn load-manifest!
  "Fetch, parse, and validate alphabet-puzzle.edn."
  []
  (when (and (exists? js/window) (exists? js/fetch))
    (let [token (swap! manifest-gen inc)]
      (reset! manifest-state {:status :loading :manifest nil :error nil})
      (-> (js/fetch manifest-url)
          (.then (fn [^js resp]
                   (if (.-ok resp)
                     (.text resp)
                     (throw (js/Error. (str "HTTP " (.-status resp)))))))
          (.then (fn [edn-text]
                   (when (= token @manifest-gen)
                     (parse-and-commit-manifest! edn-text))))
          (.catch #(commit-manifest-error! token %))))))

(defn- ensure-manifest-loaded! []
  (let [{:keys [status manifest]} @manifest-state]
    (cond
      (contains? #{:idle :error} status) (load-manifest!)
      (and (= :ready status) manifest (nil? @puzzle-state))
      (let [kid-mode (or (:kid-mode @st/practice-state) :discovery)
            mode (if (#{:discovery :intermediate :challenge} kid-mode)
                   kid-mode :discovery)]
        (reset! puzzle-state
                (puzzle/init-game manifest {:mode mode :renderer :webgl}))))))

(defn- puzzle-key-ignored? [^js e]
  (or (:parent-modal-open? @st/practice-state)
      (.-metaKey e) (.-ctrlKey e) (.-altKey e)
      (when-let [^js target (.-target e)]
        (contains? #{"INPUT" "TEXTAREA" "SELECT"} (.-tagName target)))))

(defn- handle-puzzle-keydown! [^js e]
  (when (and @puzzle-state (not (puzzle-key-ignored? e)))
    (case (.-key e)
      ("r" "R") (when (= :challenge (:puzzle/mode @puzzle-state))
                  (handle-rotate!))
      ("f" "F") (handle-toggle-fullscreen!)
      "Escape" (cond
                 (:puzzle/dragging @puzzle-state)
                 (do (handle-cancel-drag!)
                     (when (:puzzle/selected-id @puzzle-state)
                       (swap! puzzle-state puzzle/select-piece nil)))
                 (:puzzle/fullscreen? @puzzle-state)
                 (handle-exit-fullscreen!)
                 (:puzzle/selected-id @puzzle-state)
                 (swap! puzzle-state puzzle/select-piece nil))
      nil)))

(def ^:private stage-handlers
  {:on-pick handle-pick!
   :on-move handle-move!
   :on-drop handle-drop!
   :on-cancel handle-cancel-drag!
   :on-slot-click handle-slot-click!
   :on-placed-click speak-piece-letters!
   :on-context-lost handle-webgl-fallback!
   :on-mount-error handle-webgl-fallback!})

(defn- active-letter-entries [manifest gs last-id]
  (let [focus-id (or (:puzzle/selected-id gs)
                     (:puzzle/hint-piece-id gs)
                     last-id)]
    (piece-letter-entries manifest focus-id)))

(def ^:private action-handlers
  {:on-toggle-fullscreen handle-toggle-fullscreen!
   :on-exit-fullscreen handle-exit-fullscreen!
   :on-shuffle handle-shuffle!
   :on-hint handle-hint!
   :on-toggle-hints handle-toggle-hints!
   :on-toggle-split-tree handle-toggle-split-tree!
   :on-toggle-camera handle-toggle-camera!
   :on-rotate handle-rotate!})

(defn- puzzle-chrome-top [gs summary notice]
  [:div.puzzle-chrome-top
   [controls/progress-bar summary]
   [:div.puzzle-toolbar
    [controls/mode-selector (:puzzle/mode gs) handle-mode!]
    [controls/renderer-selector (:puzzle/renderer gs) handle-renderer!]
    [controls/action-bar gs action-handlers]]
   (when (seq notice)
     [:p.puzzle-notice {:role "status" :data-webgl-fallback "true"} notice])
   [controls/victory-banner summary handle-shuffle!]
   [controls/drag-hint-banner (:puzzle/mode gs)]])

(defn- puzzle-chrome-bottom [manifest gs last-id]
  [:div.puzzle-chrome-bottom
   [controls/letter-detail-strip (active-letter-entries manifest gs last-id)
    speak-single-letter!]
   [:div.puzzle-accessible-panel
    [controls/accessible-tray manifest gs handle-tray-select!]
    [controls/accessible-slots manifest gs handle-slot-click!]]])

(defn- set-stage-shell! [el]
  (reset! stage-shell-el el)
  nil)

(defn- puzzle-ready-body [manifest gs notice last-id]
  (let [summary (puzzle/progress-summary gs)
        fs? (boolean (:puzzle/fullscreen? gs))]
    [:div {:class (str "puzzle-body" (when fs? " is-fullscreen"))
           :data-puzzle-fullscreen (if fs? "true" "false")}
     (when-not fs?
       ^{:key "puzzle-chrome-top"}
       [puzzle-chrome-top gs summary notice])
     ^{:key "puzzle-stage-shell"}
     [:div {:class (str "puzzle-stage-shell" (when fs? " is-fullscreen"))
            :data-stage-fullscreen (if fs? "true" "false")
            :ref set-stage-shell!}
      (when fs?
        [controls/fullscreen-overlay-controls gs action-handlers])
      [stage/puzzle-stage manifest gs stage-handlers]]
     (when-not fs?
       ^{:key "puzzle-chrome-bottom"}
       [puzzle-chrome-bottom manifest gs last-id])]))

(defn- render-puzzle-card [ms gs notice last-id]
  (let [fs? (boolean (and gs (:puzzle/fullscreen? gs)))]
    [card/card {:skin config/component-skin
                :class (str "app-status puzzle-view"
                            (when fs? " is-fullscreen"))
                :data-puzzle-view "true"
                :data-puzzle-fullscreen (if fs? "true" "false")
                :lang "fr"
                :aria-labelledby (when-not fs? "puzzle-title")
                :aria-label (when fs? "Puzzle Alphabet en plein écran")}
     (when-not fs? [controls/puzzle-header handle-back!])
     (if (and (= :ready (:status ms)) (:manifest ms) gs)
       [puzzle-ready-body (:manifest ms) gs notice last-id]
       [stage/puzzle-status-body ms load-manifest!])]))

(defn- on-native-fs-change! [active?]
  (let [was? @native-fs-active?]
    (reset! native-fs-active? active?)
    (when (and was? (not active?) (:puzzle/fullscreen? @puzzle-state))
      (swap! puzzle-state puzzle/set-fullscreen false))))

(defn- attach-puzzle-listeners! []
  (when (and (exists? js/window) (fn? (.-addEventListener js/window)))
    (.addEventListener js/window "keydown" handle-puzzle-keydown!))
  (reset! fs-unsub (fs/attach-change-listener! on-native-fs-change!)))

(defn- detach-puzzle-listeners! []
  (when (and (exists? js/window) (fn? (.-removeEventListener js/window)))
    (.removeEventListener js/window "keydown" handle-puzzle-keydown!))
  (when-let [unsub @fs-unsub]
    (reset! fs-unsub nil)
    (unsub))
  (reset! native-fs-active? false))

(defn- scroll-to-top! []
  (when (and (exists? js/window) (fn? (.-scrollTo js/window)))
    (.scrollTo js/window 0 0)))

(defn puzzle-view
  "Main Alphabet Puzzle view supporting live mode and injected SSR overrides."
  ([app-state]
   (r/with-let [_ (do (scroll-to-top!)
                      (ensure-manifest-loaded!)
                      (attach-puzzle-listeners!))]
     (let [_ app-state]
       (render-puzzle-card @manifest-state @puzzle-state
                           @webgl-notice @last-placed-id))
     (finally
       (handle-cancel-drag!)
       (fs/exit-native!)
       (stop-puzzle-audio!)
       (detach-puzzle-listeners!))))
  ([_app-state overrides]
   (render-puzzle-card (:manifest-state overrides)
                       (:puzzle-state overrides)
                       (:webgl-notice overrides)
                       (:last-placed-id overrides))))
