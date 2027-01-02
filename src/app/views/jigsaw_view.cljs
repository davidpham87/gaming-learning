(ns app.views.jigsaw-view
  "Reusable, data-driven Reagent jigsaw puzzle controller & view.
  Parameterize with a puzzle-spec map to host any conforming jigsaw puzzle."
  (:require [app.config :as config]
            [app.puzzle-fullscreen :as fs]
            [app.sfx :as sfx]
            [app.state :as st]
            [app.views.puzzle-controls :as controls]
            [app.views.puzzle-stage :as stage]
            [cljs-components.ui.card :as card]
            [cljs.reader :as reader]
            [game.alphabet-schema :as schema]
            [game.jigsaw :as jigsaw]
            [reagent.core :as r]))

(def ^:private fallback-notice-text
  "Affichage 3D indisponible — bascule automatique en mode SVG.")

(def ^:private min-drag-wrong-px 24.0)

(defn make-store
  "Create an isolated set of Reagent/Clojure atoms for a jigsaw instance."
  []
  {:manifest-state (r/atom {:status :idle :manifest nil :error nil})
   :puzzle-state (r/atom nil)
   :webgl-notice (r/atom nil)
   :last-placed-id (r/atom nil)
   :manifest-gen (atom 0)
   :drag-origin (atom nil)
   :stage-shell-el (atom nil)
   :native-fs-active? (atom false)
   :fs-unsub (atom nil)})

(defn reset-store!
  "Reset or seed a jigsaw store map cleanly."
  ([store] (reset-store! store {}))
  ([store {:keys [manifest-state-val puzzle-state-val notice-val placed-val]}]
   (reset! (:manifest-state store)
           (or manifest-state-val {:status :idle :manifest nil :error nil}))
   (reset! (:puzzle-state store) puzzle-state-val)
   (reset! (:webgl-notice store) notice-val)
   (reset! (:last-placed-id store) placed-val)
   (reset! (:drag-origin store) nil)
   (swap! (:manifest-gen store) inc)))

(defn- play-sfx! [sound-key]
  (when (:sfx-enabled? @st/practice-state)
    (sfx/play! sound-key)))

(defn- point-distance [[x1 y1] [x2 y2]]
  (if (and (number? x1) (number? y1) (number? x2) (number? y2))
    (js/Math.hypot (- x2 x1) (- y2 y1))
    0.0))

(defn- announce-placement! [spec manifest state piece-id]
  (let [summary (jigsaw/progress-summary state)
        piece (some #(when (= piece-id (:piece/id %)) %)
                    (:puzzle/pieces manifest))
        label (or (:piece/label piece) "Pièce")
        title (or (:puzzle/title spec) "Puzzle")]
    (st/announce!
     (if (:won? summary)
       (str "Bravo ! " title " terminé !")
       (str label " placée ! " (:placed-pieces summary) " sur "
            (:total-pieces summary) ".")))))

(defn- on-piece-placed! [spec store state piece-id]
  (let [summary (jigsaw/progress-summary state)
        manifest (:manifest @(:manifest-state store))]
    (reset! (:last-placed-id store) piece-id)
    (play-sfx! (if (:won? summary) :fanfare :correct))
    (when-let [f (:puzzle/on-piece-focus spec)]
      (when manifest (f manifest piece-id)))
    (when manifest (announce-placement! spec manifest state piece-id))))

(defn- default-mode []
  (let [kid-mode (or (:kid-mode @st/practice-state) :discovery)]
    (if (#{:discovery :intermediate :challenge} kid-mode)
      kid-mode
      :discovery)))

(defn- parse-and-commit-manifest! [spec store edn-text]
  (let [manifest (reader/read-string edn-text)]
    (if (schema/valid-manifest? manifest)
      (let [renderer (or (:puzzle/default-renderer spec) :webgl)]
        (reset! (:manifest-state store)
                {:status :ready :manifest manifest :error nil})
        (when (nil? @(:puzzle-state store))
          (reset! (:puzzle-state store)
                  (jigsaw/init-game manifest {:mode (default-mode)
                                              :renderer renderer}))))
      (throw (ex-info "Manifeste du puzzle invalide"
                      {:errors (schema/explain-manifest manifest)})))))

(defn- commit-manifest-error! [store token ^js err]
  (when (= token @(:manifest-gen store))
    (reset! (:manifest-state store)
            {:status :error :manifest nil
             :error (or (when err (.-message err)) (str err))})))

(defn load-manifest!
  "Fetch, parse, and validate (:puzzle/manifest-url spec) into store."
  [spec store]
  (when (and (exists? js/window) (exists? js/fetch))
    (let [token (swap! (:manifest-gen store) inc)
          url (:puzzle/manifest-url spec)]
      (reset! (:manifest-state store) {:status :loading :manifest nil :error nil})
      (-> (js/fetch url)
          (.then (fn [^js resp]
                   (if (.-ok resp)
                     (.text resp)
                     (throw (js/Error. (str "HTTP " (.-status resp)))))))
          (.then (fn [edn-text]
                   (when (= token @(:manifest-gen store))
                     (parse-and-commit-manifest! spec store edn-text))))
          (.catch #(commit-manifest-error! store token %))))))

(defn ensure-manifest-loaded!
  "Load manifest when idle/error, or initialize game state when ready."
  [spec store]
  (let [{:keys [status manifest]} @(:manifest-state store)
        renderer (or (:puzzle/default-renderer spec) :webgl)]
    (cond
      (contains? #{:idle :error} status) (load-manifest! spec store)
      (and (= :ready status) manifest (nil? @(:puzzle-state store)))
      (reset! (:puzzle-state store)
              (jigsaw/init-game manifest {:mode (default-mode)
                                          :renderer renderer})))))

(defn- focus-piece! [spec store piece-id]
  (when-let [f (:puzzle/on-piece-focus spec)]
    (when-let [m (:manifest @(:manifest-state store))]
      (f m piece-id))))

(defn- cancel-drag! [store]
  (reset! (:drag-origin store) nil)
  (when (and @(:puzzle-state store) (:puzzle/dragging @(:puzzle-state store)))
    (swap! (:puzzle-state store) jigsaw/cancel-drag)))

(defn- handle-drop! [spec store]
  (when-let [cur @(:puzzle-state store)]
    (let [origin @(:drag-origin store)
          end-pt (get-in cur [:puzzle/dragging :pointer])
          {:keys [state event piece-id]} (jigsaw/drop-piece cur)]
      (reset! (:drag-origin store) nil)
      (reset! (:puzzle-state store) state)
      (cond
        (= :placed event) (on-piece-placed! spec store state piece-id)
        (= :free event) (when (> (point-distance origin end-pt) 6.0)
                          (play-sfx! :tap))
        (and (= :returned event)
             (> (point-distance origin end-pt) min-drag-wrong-px))
        (play-sfx! :wrong)))))

(defn- handle-slot-click! [spec store slot-id]
  (when-let [cur @(:puzzle-state store)]
    (when-let [sel (:puzzle/selected-id cur)]
      (let [{:keys [state event]}
            (jigsaw/place-selected-at-slot cur sel slot-id)]
        (reset! (:puzzle-state store) state)
        (case event
          :placed (on-piece-placed! spec store state sel)
          :wrong (play-sfx! :wrong)
          nil)))))

(defn- enter-fs! [store]
  (when @(:puzzle-state store)
    (swap! (:puzzle-state store) jigsaw/set-fullscreen true)
    (fs/enter-native! @(:stage-shell-el store))
    (play-sfx! :tap)))

(defn- exit-fs! [store]
  (fs/exit-native!)
  (when @(:puzzle-state store)
    (swap! (:puzzle-state store) jigsaw/set-fullscreen false)
    (play-sfx! :tap)))

(defn- toggle-fs! [store]
  (if (:puzzle/fullscreen? @(:puzzle-state store))
    (exit-fs! store)
    (enter-fs! store)))

(defn- make-stage-handlers [spec store]
  (let [ps (:puzzle-state store)]
    {:on-pick (fn [pid pt]
                (when @ps
                  (reset! (:drag-origin store) pt)
                  (swap! ps jigsaw/pick-piece pid pt)
                  (play-sfx! :tap)
                  (focus-piece! spec store pid)))
     :on-move (fn [pt] (when @ps (swap! ps jigsaw/move-piece pt)))
     :on-drop #(handle-drop! spec store)
     :on-cancel #(cancel-drag! store)
     :on-slot-click #(handle-slot-click! spec store %)
     :on-placed-click #(focus-piece! spec store %)
     :on-context-lost (fn []
                        (reset! (:webgl-notice store) fallback-notice-text)
                        (when @ps (swap! ps jigsaw/set-renderer :svg)))
     :on-mount-error (fn []
                       (reset! (:webgl-notice store) fallback-notice-text)
                       (when @ps (swap! ps jigsaw/set-renderer :svg)))}))

(defn- toggle-and-tap! [ps f]
  (when @ps
    (swap! ps f)
    (play-sfx! :tap)))

(defn- shuffle-puzzle! [spec store]
  (when @(:puzzle-state store)
    (when-let [f (:puzzle/on-stop-audio spec)] (f))
    (reset! (:last-placed-id store) nil)
    (swap! (:puzzle-state store) jigsaw/reset-game)
    (play-sfx! :tap)))

(defn- shuffle-tray-positions! [spec store]
  (when @(:puzzle-state store)
    (swap! (:puzzle-state store) jigsaw/shuffle-tray)
    (play-sfx! :tap)
    (let [has-letters? (seq (:puzzle/letters
                             (:manifest @(:manifest-state store))))]
      (st/announce! (if (or has-letters? (:puzzle/shuffle-tray-label spec))
                      "Lettres mélangées."
                      "Pièces mélangées.")))))

(defn- hint-puzzle! [spec store]
  (when @(:puzzle-state store)
    (let [s (swap! (:puzzle-state store) jigsaw/apply-hint)]
      (play-sfx! :tap)
      (when-let [hid (:puzzle/hint-piece-id s)]
        (focus-piece! spec store hid)))))

(defn- rotate-selected! [ps]
  (when-let [sel (:puzzle/selected-id @ps)]
    (swap! ps jigsaw/rotate-piece sel)
    (play-sfx! :tap)))

(defn- make-action-handlers [spec store manifest]
  (let [ps (:puzzle-state store)
        tray-label (or (:puzzle/shuffle-tray-label spec)
                       (if (seq (:puzzle/letters manifest))
                         "Mélanger les lettres"
                         "Mélanger les pièces"))]
    {:on-toggle-fullscreen #(toggle-fs! store)
     :on-exit-fullscreen #(exit-fs! store)
     :on-shuffle-tray #(shuffle-tray-positions! spec store)
     :shuffle-tray-label tray-label
     :on-shuffle #(shuffle-puzzle! spec store)
     :on-hint #(hint-puzzle! spec store)
     :on-toggle-hints #(toggle-and-tap! ps jigsaw/toggle-hints)
     :on-toggle-split-tree #(toggle-and-tap! ps jigsaw/toggle-split-tree)
     :on-toggle-camera #(toggle-and-tap! ps jigsaw/toggle-camera-preset)
     :on-rotate #(rotate-selected! ps)}))

(defn- key-ignored? [^js e]
  (or (:parent-modal-open? @st/practice-state)
      (.-metaKey e) (.-ctrlKey e) (.-altKey e)
      (when-let [^js target (.-target e)]
        (contains? #{"INPUT" "TEXTAREA" "SELECT"} (.-tagName target)))))

(defn handle-keydown!
  "Scoped keyboard handler for R (rotate), F (fullscreen), and Escape."
  [store ^js e]
  (let [ps (:puzzle-state store)]
    (when (and @ps (not (key-ignored? e)))
      (case (.-key e)
        ("r" "R") (when (= :challenge (:puzzle/mode @ps))
                    (rotate-selected! ps))
        ("f" "F") (toggle-fs! store)
        "Escape" (cond
                   (:puzzle/dragging @ps)
                   (do (cancel-drag! store)
                       (when (:puzzle/selected-id @ps)
                         (swap! ps jigsaw/select-piece nil)))
                   (:puzzle/fullscreen? @ps) (exit-fs! store)
                   (:puzzle/selected-id @ps)
                   (swap! ps jigsaw/select-piece nil))
        nil))))

(defn- chrome-top [spec store manifest gs summary notice]
  (let [ps (:puzzle-state store)
        acts (make-action-handlers spec store manifest)]
    [:div.puzzle-chrome-top
     [controls/progress-bar summary]
     [:div.puzzle-toolbar
      [controls/mode-selector (:puzzle/mode gs)
       #(when @ps (swap! ps jigsaw/set-mode %) (play-sfx! :tap))]
      [controls/renderer-selector (:puzzle/renderer gs)
       (fn [r]
         (when @ps
           (when (#{:webgl :split} r) (reset! (:webgl-notice store) nil))
           (swap! ps jigsaw/set-renderer r)
           (play-sfx! :tap)))]
      [controls/action-bar gs acts]]
     (when (seq notice)
       [:p.puzzle-notice {:role "status" :data-webgl-fallback "true"} notice])
     [controls/victory-banner summary (:on-shuffle acts)
      (:puzzle/victory-title spec)]
     [controls/drag-hint-banner (:puzzle/mode gs)]]))

(defn- chrome-bottom [spec store manifest gs last-id]
  (let [ps (:puzzle-state store)]
    [:div.puzzle-chrome-bottom
     (when-let [render-detail (:puzzle/render-detail spec)]
       (render-detail manifest gs last-id))
     [:div.puzzle-accessible-panel
      [controls/accessible-tray manifest gs
       (fn [pid]
         (when @ps
           (swap! ps jigsaw/select-piece pid)
           (play-sfx! :tap)
           (focus-piece! spec store pid)))]
      [controls/accessible-slots manifest gs
       #(handle-slot-click! spec store %)]]]))

(defn- ready-body [spec store manifest gs notice last-id]
  (let [summary (jigsaw/progress-summary gs)
        fs? (boolean (:puzzle/fullscreen? gs))
        acts (make-action-handlers spec store manifest)
        set-shell! (fn [el] (reset! (:stage-shell-el store) el) nil)]
    [:div {:class (str "puzzle-body" (when fs? " is-fullscreen"))
           :data-puzzle-fullscreen (if fs? "true" "false")}
     (when-not fs?
       ^{:key "puzzle-chrome-top"}
       [chrome-top spec store manifest gs summary notice])
     ^{:key "puzzle-stage-shell"}
     [:div {:class (str "puzzle-stage-shell" (when fs? " is-fullscreen"))
            :data-stage-fullscreen (if fs? "true" "false")
            :ref set-shell!}
      (when fs? [controls/fullscreen-overlay-controls gs acts])
      [stage/puzzle-stage manifest gs (make-stage-handlers spec store)]]
     (when-not fs?
       ^{:key "puzzle-chrome-bottom"}
       [chrome-bottom spec store manifest gs last-id])]))

(defn- exit-puzzle! [spec store]
  (cancel-drag! store)
  (fs/exit-native!)
  (when @(:puzzle-state store)
    (swap! (:puzzle-state store) jigsaw/set-fullscreen false))
  (when-let [f (:puzzle/on-stop-audio spec)] (f))
  (when-let [b (:puzzle/on-back spec)] (b)))

(defn render-card
  "Render a jigsaw puzzle card from spec, store, and snapshot values."
  [spec store ms gs notice last-id]
  (let [fs? (boolean (and gs (:puzzle/fullscreen? gs)))
        title (or (:puzzle/title spec) "Puzzle")]
    [card/card {:skin config/component-skin
                :class (str "app-status puzzle-view"
                            (when fs? " is-fullscreen"))
                :data-puzzle-view "true"
                :data-puzzle-fullscreen (if fs? "true" "false")
                :lang "fr"
                :aria-labelledby (when-not fs? "puzzle-title")
                :aria-label (when fs? (str title " en plein écran"))}
     (when-not fs?
       [controls/puzzle-header title #(exit-puzzle! spec store)])
     (if (and (= :ready (:status ms)) (:manifest ms) gs)
       [ready-body spec store (:manifest ms) gs notice last-id]
       [stage/puzzle-status-body ms #(load-manifest! spec store)])]))

(defn- on-native-fs-change! [store active?]
  (let [was? @(:native-fs-active? store)]
    (reset! (:native-fs-active? store) active?)
    (when (and was? (not active?) (:puzzle/fullscreen? @(:puzzle-state store)))
      (swap! (:puzzle-state store) jigsaw/set-fullscreen false))))

(defn- mount-listeners! [store]
  (let [kd #(handle-keydown! store %)]
    (when (and (exists? js/window) (fn? (.-addEventListener js/window)))
      (.addEventListener js/window "keydown" kd))
    (reset! (:fs-unsub store)
            (fs/attach-change-listener! #(on-native-fs-change! store %)))
    (fn []
      (when (and (exists? js/window) (fn? (.-removeEventListener js/window)))
        (.removeEventListener js/window "keydown" kd))
      (when-let [unsub @(:fs-unsub store)]
        (reset! (:fs-unsub store) nil)
        (unsub))
      (reset! (:native-fs-active? store) false))))

(defn- scroll-to-top! []
  (when (and (exists? js/window) (fn? (.-scrollTo js/window)))
    (.scrollTo js/window 0 0)))

(defn jigsaw-view
  "Reusable Reagent jigsaw puzzle component for any puzzle-spec data map."
  ([spec store]
   (r/with-let [cleanup! (do (scroll-to-top!)
                             (ensure-manifest-loaded! spec store)
                             (mount-listeners! store))]
     (render-card spec store @(:manifest-state store) @(:puzzle-state store)
                  @(:webgl-notice store) @(:last-placed-id store))
     (finally
       (cancel-drag! store)
       (fs/exit-native!)
       (when-let [f (:puzzle/on-stop-audio spec)] (f))
       (cleanup!))))
  ([spec store overrides]
   (render-card spec store
                (:manifest-state overrides)
                (:puzzle-state overrides)
                (:webgl-notice overrides)
                (:last-placed-id overrides))))
