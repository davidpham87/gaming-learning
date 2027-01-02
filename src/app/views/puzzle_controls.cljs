(ns app.views.puzzle-controls
  (:require [app.config :as config]
            [cljs-components.ui.button :as button]
            [clojure.string :as str]))

(def ^:private difficulty-modes
  [{:id :discovery :label "Découverte"}
   {:id :intermediate :label "Intermédiaire"}
   {:id :challenge :label "Défi"}])

(def ^:private renderer-modes
  [{:id :webgl :label "3D"}
   {:id :svg :label "2D SVG"}
   {:id :split :label "3D + SVG"}])

(defn puzzle-header
  ([on-back] (puzzle-header "Puzzle Alphabet" on-back))
  ([title on-back]
   [:div.puzzle-header
    [:h2#puzzle-title (or title "Puzzle")]
    [button/button {:skin config/component-skin
                    :variant :tonal :size :sm
                    :class "puzzle-ctrl-btn"
                    :data-puzzle-action "back"
                    :on-click on-back}
     "← Retour"]]))

(defn drag-hint-banner [mode]
  [:p.puzzle-drag-hint
   {:data-drag-hint "true"}
   (if (= :challenge mode)
     "Glisse les pièces où tu veux sur le plateau pour les trier ou les emboîter (R pour tourner)."
     "Glisse les pièces où tu veux sur le plateau pour les trier ou les emboîter.")])

(defn- progress-copy [{:keys [placed-pieces total-pieces
                              placed-letters total-letters]}]
  (if (pos? (or total-letters 0))
    (str placed-pieces " / " total-pieces " pièces · "
         placed-letters " / " total-letters " lettres")
    (str placed-pieces " / " total-pieces " pièces")))

(defn progress-bar [summary]
  (let [{:keys [placed-pieces total-pieces
                placed-letters total-letters won?]} summary
        pct (if (pos? total-pieces)
              (js/Math.round (* 100 (/ placed-pieces total-pieces)))
              0)]
    [:div.puzzle-progress
     {:data-puzzle-progress "true"
      :data-placed-pieces placed-pieces
      :data-total-pieces total-pieces
      :data-placed-letters placed-letters
      :data-total-letters total-letters
      :data-status (if won? "won" "playing")
      :role "status"
      :aria-live "polite"}
     [:span.puzzle-progress-text (progress-copy summary)]
     [:div.puzzle-progress-track {:aria-hidden "true"}
      [:div.puzzle-progress-fill {:style {:width (str pct "%")}}]]]))

(defn- toggle-chip [{:keys [attr id label active? cls on-click]}]
  [button/button (assoc {:skin config/component-skin
                         :variant (if active? :primary :tonal)
                         :size :sm
                         :class (str cls (when active? " is-active"))
                         :aria-pressed active?
                         :on-click on-click}
                        attr (name id))
   label])

(defn mode-selector [mode on-mode]
  [:div.puzzle-group {:role "group" :aria-label "Niveau de difficulté"}
   (for [{:keys [id label]} difficulty-modes]
     ^{:key id}
     [toggle-chip {:attr :data-puzzle-mode :id id :label label
                   :active? (= mode id) :cls "puzzle-mode-btn"
                   :on-click #(on-mode id)}])])

(defn renderer-selector [renderer on-renderer]
  [:div.puzzle-group {:role "group" :aria-label "Mode d’affichage"}
   (for [{:keys [id label]} renderer-modes]
     ^{:key id}
     [toggle-chip {:attr :data-puzzle-renderer :id id :label label
                   :active? (= renderer id) :cls "puzzle-renderer-btn"
                   :on-click #(on-renderer id)}])])

(defn- action-btn [{:keys [action label active? on-click]}]
  [button/button (cond-> {:skin config/component-skin
                          :variant (if active? :primary :tonal)
                          :size :sm
                          :class (str "puzzle-ctrl-btn"
                                      (when active? " is-active"))
                          :data-puzzle-action action
                          :on-click on-click}
                   (some? active?) (assoc :aria-pressed active?))
   label])

(defn- camera-action-btn [state handlers]
  (when (#{:webgl :split} (:puzzle/renderer state))
    (let [top? (= :top (:puzzle/camera-preset state))]
      [action-btn {:action "toggle-camera"
                   :label (if top? "Caméra : Dessus" "Caméra : 3D")
                   :active? top?
                   :on-click (:on-toggle-camera handlers)}])))

(defn- tray-shuffle-label [handlers]
  (or (:shuffle-tray-label handlers) "Mélanger les lettres"))

(defn action-bar [state handlers]
  [:div.puzzle-group {:role "group" :aria-label "Actions du puzzle"}
   [action-btn {:action "fullscreen" :label "Plein écran"
                :active? (boolean (:puzzle/fullscreen? state))
                :on-click (:on-toggle-fullscreen handlers)}]
   [action-btn {:action "shuffle-tray" :label (tray-shuffle-label handlers)
                :on-click (:on-shuffle-tray handlers)}]
   [action-btn {:action "shuffle" :label "Mélanger"
                :on-click (:on-shuffle handlers)}]
   [action-btn {:action "hint" :label "Indice" :on-click (:on-hint handlers)}]
   [action-btn {:action "toggle-hints" :label "Modèle"
                :active? (boolean (:puzzle/show-hints? state))
                :on-click (:on-toggle-hints handlers)}]
   [action-btn {:action "toggle-split-tree" :label "Découpe D&C"
                :active? (boolean (:puzzle/show-split-tree? state))
                :on-click (:on-toggle-split-tree handlers)}]
   [camera-action-btn state handlers]
   (when (= :challenge (:puzzle/mode state))
     [action-btn {:action "rotate" :label "Tourner 90°"
                  :on-click (:on-rotate handlers)}])])

(defn- fs-btn [action aria label on-click]
  [:button.puzzle-fs-btn
   {:type "button" :data-puzzle-action action
    :aria-label aria :on-click on-click}
   label])

(defn fullscreen-overlay-controls [state handlers]
  [:div.puzzle-fs-controls {:role "group" :aria-label "Contrôles plein écran"}
   [fs-btn "shuffle-tray" (tray-shuffle-label handlers)
    "⇄ Mélanger" (:on-shuffle-tray handlers)]
   (when (= :challenge (:puzzle/mode state))
     [fs-btn "rotate" "Tourner la pièce de 90 degrés"
      "↻ 90°" (:on-rotate handlers)])
   [fs-btn "exit-fullscreen" "Quitter le plein écran"
    "✕ Quitter" (:on-exit-fullscreen handlers)]])

(defn- letter-pill-copy [entry]
  (let [upper (:letter/upper entry)
        lower (:letter/lower entry)
        obj (:letter/image-object entry)
        words (:letter/words entry)]
    {:heading (cond-> (if (seq lower) (str upper " " lower) upper)
                (seq obj) (str " — " obj))
     :extra (when (or (nil? obj) (> (count words) 1))
              (str/join " · " words))
     :aria (str "Écouter la lettre " upper
                (when (seq obj) (str ", comme " obj)))}))

(defn- letter-pill [entry on-speak]
  (let [{:keys [heading extra aria]} (letter-pill-copy entry)
        color (or (:letter/cursive-hex entry) "#225786")]
    [:button.puzzle-letter-pill
     {:type "button"
      :data-image-object (:letter/image-object entry)
      :data-audio-phrase (:letter/audio-phrase entry)
      :aria-label aria
      :on-click #(on-speak entry)}
     [:span.puzzle-letter-swatch {:style {:background color}
                                  :aria-hidden "true"}
      (or (:letter/cursive entry) (:letter/upper entry))]
     [:span.puzzle-letter-info
      [:strong heading]
      (when (seq extra) [:small extra])]]))

(defn letter-detail-strip [entries on-speak]
  (when (seq entries)
    [:div.puzzle-letter-strip {:role "group"
                               :aria-label "Détail de la lettre"}
     (for [entry entries]
       ^{:key (:letter/id entry)}
       [letter-pill entry on-speak])]))

(defn victory-banner
  ([summary on-shuffle]
   (victory-banner summary on-shuffle "Bravo ! Alphabet complet !"))
  ([summary on-shuffle title]
   (when (:won? summary)
     [:div.puzzle-victory {:data-puzzle-victory "true"
                           :role "status" :aria-live "polite"}
      [:div.puzzle-victory-copy
       [:strong (or title "Bravo ! Puzzle complet !")]
       [:span (progress-copy summary)]]
      [button/button {:skin config/component-skin
                      :variant :primary :size :sm
                      :class "puzzle-ctrl-btn"
                      :on-click on-shuffle}
       "Rejouer"]])))

(defn- tray-btn-attrs [pid state pstate on-select]
  (let [placed? (= :placed (:piece/status pstate))
        selected? (= pid (:puzzle/selected-id state))
        hinted? (= pid (:puzzle/hint-piece-id state))]
    {:type "button"
     :class (str "puzzle-tray-btn"
                 (when selected? " is-selected")
                 (when hinted? " is-hinted")
                 (when placed? " is-placed"))
     :data-tray-piece (name pid)
     :data-selected (when selected? "true")
     :data-hinted (when hinted? "true")
     :data-rotation (str (or (:piece/rotation pstate) 0))
     :aria-pressed selected?
     :disabled placed?
     :on-click #(on-select pid)}))

(defn- tray-piece-btn [piece state on-select]
  (let [pid (:piece/id piece)
        pstate (get-in state [:puzzle/pieces pid])
        placed? (= :placed (:piece/status pstate))
        rot (or (:piece/rotation pstate) 0)
        challenge? (= :challenge (:puzzle/mode state))]
    [:button (tray-btn-attrs pid state pstate on-select)
     [:span.puzzle-tray-label (:piece/label piece)]
     (when (and challenge? (not placed?) (pos? rot))
       [:span.puzzle-rot-badge (str (* 90 rot) "°")])]))

(defn accessible-tray [manifest state on-select]
  (let [pieces (sort-by #(get-in state [:puzzle/pieces (:piece/id %)
                                        :piece/tray-index] 0)
                        (:puzzle/pieces manifest))]
    [:div.puzzle-access-block
     [:h3.puzzle-access-title "Pièces"]
     [:div.puzzle-tray-grid {:role "group" :aria-label "Pièces du puzzle"}
      (for [piece pieces]
        ^{:key (:piece/id piece)}
        [tray-piece-btn piece state on-select])]]))

(defn- board-slot-btn [piece state on-slot-click]
  (let [pid (:piece/id piece)
        pstate (get-in state [:puzzle/pieces pid])
        filled? (= :placed (:piece/status pstate))
        hinted? (= pid (:puzzle/hint-piece-id state))
        show-label? (or filled? (:puzzle/show-hints? state))
        coord (str (inc (:piece/row piece)) "·" (inc (:piece/col piece)))]
    [:button
     {:type "button"
      :class (str "puzzle-slot-btn"
                  (when filled? " is-filled")
                  (when hinted? " is-hinted"))
      :data-board-slot (name pid)
      :data-slot-filled (if filled? "true" "false")
      :data-hinted (when hinted? "true")
      :aria-label (str "Case " (inc (:piece/row piece)) "-"
                       (inc (:piece/col piece))
                       (when show-label? (str " (" (:piece/label piece) ")")))
      :on-click #(on-slot-click pid)}
     (if show-label? (:piece/label piece) coord)]))

(defn accessible-slots [manifest state on-slot-click]
  (let [rows (or (:puzzle/rows manifest) 5)
        cols (or (:puzzle/cols manifest) 5)]
    [:div.puzzle-access-block
     [:h3.puzzle-access-title (str "Plateau (" rows " × " cols ")")]
     [:div.puzzle-slots-grid {:role "group"
                              :aria-label "Emplacements du plateau"}
      (for [piece (:puzzle/pieces manifest)]
        ^{:key (:piece/id piece)}
        [board-slot-btn piece state on-slot-click])]]))
