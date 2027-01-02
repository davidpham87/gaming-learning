(ns app.puzzle-view-test
  (:require [app.audio :as audio]
            [app.config :as config]
            [app.core :as core]
            [app.keyboard :as keyboard]
            [app.playback :as playback]
            [app.state :as st]
            [app.tts :as tts]
            [app.views.jigsaw-view :as jv]
            [app.views.puzzle :as puzzle-views]
            [cljs.reader :as reader]
            [cljs.test :refer [async deftest is]]
            [clojure.string :as str]
            [game.alphabet-puzzle :as puzzle]
            [game.alphabet-split :as split]
            [reagent.dom.server :as server]))

(def ^:private fs (js/require "fs"))

(defn- read-edn-file [path]
  (reader/read-string (.readFileSync fs path "utf8")))

(defonce ^:private real-manifest
  (delay (read-edn-file "docs/assets/puzzles/alphabet-puzzle.edn")))

(defonce ^:private real-pack
  (delay (read-edn-file "docs/packs/french-foundations.edn")))

(defn- ready-app-state [section]
  (assoc (st/initial-state)
         :status :ready
         :pack @real-pack
         :base-pack @real-pack
         :active-section section))

(defn- render-puzzle [overrides]
  (server/render-to-static-markup
   [puzzle-views/puzzle-view (ready-app-state :puzzle) overrides]))

(defn- button-tag [html attr-snippet]
  (re-find (re-pattern (str "<button[^>]*?" attr-snippet "[^>]*?>")) html))

(defn- ready-overrides [gs extra]
  (merge {:manifest-state {:status :ready :manifest @real-manifest :error nil}
          :puzzle-state gs
          :webgl-notice nil
          :last-placed-id nil}
         extra))

(defn- win-all-pieces [gs]
  (reduce (fn [acc pid]
            (let [s1 (puzzle/select-piece acc pid)
                  r (get-in s1 [:puzzle/pieces pid :piece/rotation] 0)
                  s2 (nth (iterate #(puzzle/rotate-piece % pid) s1)
                          (mod (- 4 r) 4))]
              (:state (puzzle/place-selected-at-slot s2 pid pid))))
          gs
          (keys (:puzzle/pieces gs))))

(deftest home-and-parent-puzzle-entry-points
  (let [home-html (server/render-to-static-markup
                   [core/app :light (ready-app-state :learning)])
        parent-html (server/render-to-static-markup
                     [core/app :light
                      (assoc (ready-app-state :learning)
                             :parent-modal-open? true
                             :parent-unlocked? true)])]
    (is (= 1 (count (re-seq #"data-open-puzzle=\"true\"" home-html))))
    (is (= 1 (count (re-seq #"data-open-puzzle=\"true\"" parent-html))))
    (is (str/includes? home-html "Puzzle Alphabet"))
    (is (str/includes? parent-html "Jouer au Puzzle Alphabet"))))

(deftest puzzle-section-routing-and-loading-gate
  (st/set-section! :puzzle)
  (is (= :puzzle (:active-section @st/practice-state)))
  (st/set-section! :learning)
  (let [loading-html (render-puzzle
                      {:manifest-state {:status :loading :manifest nil}
                       :puzzle-state nil})
        error-html (render-puzzle
                    {:manifest-state {:status :error :manifest nil
                                      :error "HTTP 500"}
                     :puzzle-state nil})]
    (is (str/includes? loading-html "data-puzzle-view=\"true\""))
    (is (str/includes? loading-html "Chargement du puzzle Alphabet"))
    (is (not (str/includes? loading-html "data-puzzle-progress")))
    (is (not (str/includes? loading-html "data-tray-piece")))
    (is (str/includes? error-html "Réessayer"))))

(deftest puzzle-section-hides-lesson-player-and-kid-header
  (let [puzzle-html (server/render-to-static-markup
                     [core/app :light (ready-app-state :puzzle)])
        home-html (server/render-to-static-markup
                   [core/app :light (ready-app-state :learning)])]
    (is (str/includes? puzzle-html "data-puzzle-view=\"true\""))
    (is (not (str/includes? puzzle-html "id=\"lesson-player\"")))
    (is (not (str/includes? puzzle-html "kid-home-header")))
    (is (str/includes? home-html "kid-home-header"))))

(deftest three-difficulty-modes-and-rotate-always-enabled
  (let [base (puzzle/init-game @real-manifest {:mode :discovery :seed 7})
        disc-html (render-puzzle (ready-overrides base {}))
        inter-html (render-puzzle
                    (ready-overrides (puzzle/set-mode base :intermediate) {}))
        chal-html (render-puzzle
                   (ready-overrides (puzzle/set-mode base :challenge) {}))]
    (doseq [h [disc-html inter-html chal-html]]
      (is (str/includes? h "data-puzzle-mode=\"discovery\""))
      (is (str/includes? h "data-puzzle-mode=\"intermediate\""))
      (is (str/includes? h "data-puzzle-mode=\"challenge\"")))
    (is (not (str/includes? disc-html "data-puzzle-action=\"rotate\"")))
    (is (not (str/includes? inter-html "data-puzzle-action=\"rotate\"")))
    (is (str/includes? chal-html "data-puzzle-action=\"rotate\""))
    (let [rot-tag (button-tag chal-html "data-puzzle-action=\"rotate\"")]
      (is (some? rot-tag))
      (is (not (str/includes? rot-tag "disabled"))))))

(deftest webgl-svg-and-split-renderers-and-fallback-notice
  (let [base (puzzle/init-game @real-manifest {:mode :discovery :seed 11})
        w-html (render-puzzle (ready-overrides base {}))
        s-html (render-puzzle
                (ready-overrides (puzzle/set-renderer base :svg)
                                 {:webgl-notice "Bascule SVG"}))
        sp-html (render-puzzle
                 (ready-overrides (puzzle/set-renderer base :split) {}))]
    (is (str/includes? w-html "puzzle-webgl-host"))
    (is (str/includes? w-html "data-puzzle-action=\"toggle-camera\""))
    (is (not (str/includes? w-html "data-puzzle-svg=\"true\"")))
    (is (str/includes? s-html "data-puzzle-svg=\"true\""))
    (is (str/includes? s-html "data-webgl-fallback=\"true\""))
    (is (not (str/includes? s-html "data-puzzle-action=\"toggle-camera\"")))
    (is (str/includes? sp-html "puzzle-stage is-split"))
    (is (str/includes? sp-html "puzzle-webgl-host"))
    (is (str/includes? sp-html "data-puzzle-svg=\"true\""))))

(deftest accessible-tray-slots-and-vw-letter-detail
  (let [base (puzzle/init-game @real-manifest {:mode :discovery :seed 3})
        s1 (:state (puzzle/place-selected-at-slot
                    (puzzle/select-piece base :p-0-0) :p-0-0 :p-0-0))
        s2 (puzzle/select-piece s1 :p-4-1)
        html (render-puzzle (ready-overrides s2 {}))]
    (is (= 25 (count (re-seq #"data-tray-piece=\"p-\d-\d\"" html))))
    (is (= 25 (count (re-seq #"data-board-slot=\"p-\d-\d\"" html))))
    (is (str/includes? (button-tag html "data-tray-piece=\"p-0-0\"")
                       "disabled"))
    (is (not (str/includes? (button-tag html "data-tray-piece=\"p-0-1\"")
                            "disabled")))
    (is (not (str/includes? (button-tag html "data-board-slot=\"p-0-0\"")
                            "disabled")))
    (is (str/includes?
         html "data-board-slot=\"p-0-0\" data-slot-filled=\"true\""))
    (is (str/includes? html "vache"))
    (is (str/includes? html "wagon"))
    (is (not (str/includes? html "V nil")))))

(deftest victory-banner-renders-only-when-won
  (let [base (puzzle/init-game @real-manifest {:mode :discovery :seed 5})
        playing-html (render-puzzle (ready-overrides base {}))
        won-state (win-all-pieces base)
        won-html (render-puzzle (ready-overrides won-state {}))]
    (is (str/includes? playing-html "data-status=\"playing\""))
    (is (not (str/includes? playing-html "data-puzzle-victory=\"true\"")))
    (is (str/includes? won-html "data-status=\"won\""))
    (is (str/includes? won-html "data-placed-pieces=\"25\""))
    (is (str/includes? won-html "data-placed-letters=\"26\""))
    (is (str/includes? won-html "data-puzzle-victory=\"true\""))
    (is (str/includes? won-html "25 / 25 pièces · 26 / 26 lettres"))))

(deftest two-hop-french-letter-audio-resolves-all-26-letters
  (let [pack @real-pack
        letters (:puzzle/letters @real-manifest)]
    (is (= 26 (count letters)))
    (doseq [entry letters]
      (let [{:keys [uri speech-text]}
            (puzzle-views/resolve-letter-audio pack entry)]
        (is (string? uri) (str "Missing uri for " (:letter/id entry)))
        (is (str/starts-with? uri "assets/audio/fr/audio-fr-kokoro-"))
        (is (str/ends-with? uri ".mp3"))
        (is (.existsSync fs (str "docs/" uri))
            (str "Missing MP3 on disk: docs/" uri))
        (is (seq speech-text))))))

(deftest vw-shared-piece-chains-two-mp3-playbacks
  (let [played (atom [])
        pending-end (atom nil)
        entries (puzzle-views/piece-letter-entries @real-manifest :p-4-1)]
    (is (= [:V :W] (mapv :letter/id entries)))
    (with-redefs [audio/play! (fn [uri opts]
                                (swap! played conj uri)
                                (reset! pending-end (:on-end opts))
                                :speaking)]
      (puzzle-views/play-letters-seq! @real-pack entries)
      (is (= 1 (count @played)))
      (@pending-end)
      (is (= 2 (count @played)))
      (is (not= (first @played) (second @played))))))

(deftest global-keyboard-shortcuts-do-not-leak-into-puzzle
  (let [prompt-calls (atom 0)
        answer-calls (atom 0)
        prevented (atom 0)
        fake-evt (fn [k]
                   #js {:key k :metaKey false :ctrlKey false :altKey false
                        :target #js {:tagName "DIV"}
                        :preventDefault #(swap! prevented inc)})
        handler #'keyboard/handle-keydown!]
    (with-redefs [playback/play-prompt! #(swap! prompt-calls inc)
                  playback/answer! (fn [& _] (swap! answer-calls inc))]
      (reset! st/practice-state (ready-app-state :puzzle))
      (handler (fake-evt " "))
      (handler (fake-evt "1"))
      (is (zero? @prompt-calls))
      (is (zero? @answer-calls))
      (is (zero? @prevented)))))

(deftest unstyled-skin-has-no-cc-class-leaks-on-puzzle
  (let [base (puzzle/init-game @real-manifest {:mode :discovery :seed 9})]
    (with-redefs [config/component-skin :unstyled]
      (let [html (render-puzzle (ready-overrides base {}))]
        (is (str/includes? html "data-puzzle-view=\"true\""))
        (is (not (str/includes? html "cc-card")))
        (is (not (str/includes? html "cc-btn")))))))

(deftest live-atom-seeding-and-scoped-puzzle-keys
  (let [gs (puzzle/select-piece
            (puzzle/init-game @real-manifest {:mode :challenge :seed 13})
            :p-0-0)
        init-rot (get-in gs [:puzzle/pieces :p-0-0 :piece/rotation])
        fake-evt (fn [k]
                   #js {:key k :metaKey false :ctrlKey false :altKey false
                        :target #js {:tagName "DIV"}})
        handler #'puzzle-views/handle-puzzle-keydown!]
    (try
      (puzzle-views/reset-puzzle-view-state!
       {:manifest-state-val {:status :ready :manifest @real-manifest :error nil}
        :puzzle-state-val gs})
      (handler (fake-evt "r"))
      (is (= (mod (inc init-rot) 4)
             (get-in @puzzle-views/puzzle-state
                     [:puzzle/pieces :p-0-0 :piece/rotation])))
      (handler (fake-evt "Escape"))
      (is (nil? (:puzzle/selected-id @puzzle-views/puzzle-state)))
      (finally
        (puzzle-views/reset-puzzle-view-state!)))))

(defn- make-fake-key-evt [k opts]
  #js {:key k
       :metaKey (boolean (:meta opts))
       :ctrlKey (boolean (:ctrl opts))
       :altKey (boolean (:alt opts))
       :target #js {:tagName (or (:tag opts) "DIV")}})

(deftest puzzle-keydown-ignores-modifiers-inputs-modal-and-cancels-drag
  (let [gs0 (puzzle/init-game @real-manifest {:mode :challenge :seed 13})
        gs-drag (puzzle/pick-piece gs0 :p-0-0 [100.0 100.0])
        rot0 (get-in gs-drag [:puzzle/pieces :p-0-0 :piece/rotation])
        handler #'puzzle-views/handle-puzzle-keydown!]
    (try
      (reset! st/practice-state (ready-app-state :puzzle))
      (puzzle-views/reset-puzzle-view-state! {:puzzle-state-val gs-drag})
      (doseq [opts [{:meta true} {:ctrl true} {:alt true}
                    {:tag "INPUT"} {:tag "TEXTAREA"} {:tag "SELECT"}]]
        (handler (make-fake-key-evt "r" opts))
        (handler (make-fake-key-evt "Escape" opts)))
      (swap! st/practice-state assoc :parent-modal-open? true)
      (handler (make-fake-key-evt "r" {}))
      (handler (make-fake-key-evt "Escape" {}))
      (swap! st/practice-state assoc :parent-modal-open? false)
      (is (= rot0 (get-in @puzzle-views/puzzle-state
                          [:puzzle/pieces :p-0-0 :piece/rotation])))
      (is (= :p-0-0 (get-in @puzzle-views/puzzle-state
                            [:puzzle/dragging :piece/id])))
      (handler (make-fake-key-evt "Escape" {}))
      (is (nil? (:puzzle/dragging @puzzle-views/puzzle-state)))
      (is (nil? (:puzzle/selected-id @puzzle-views/puzzle-state)))
      (is (= :tray (get-in @puzzle-views/puzzle-state
                           [:puzzle/pieces :p-0-0 :piece/status])))
      (finally
        (swap! st/practice-state assoc :parent-modal-open? false)
        (puzzle-views/reset-puzzle-view-state!)))))

(deftest puzzle-keydown-non-challenge-ignores-rotate
  (let [handler #'puzzle-views/handle-puzzle-keydown!]
    (try
      (reset! st/practice-state (ready-app-state :puzzle))
      (doseq [mode [:discovery :intermediate]]
        (let [gs (puzzle/select-piece
                  (puzzle/init-game @real-manifest {:mode mode :seed 5})
                  :p-0-0)]
          (puzzle-views/reset-puzzle-view-state! {:puzzle-state-val gs})
          (handler (make-fake-key-evt "r" {}))
          (handler (make-fake-key-evt "R" {}))
          (is (zero? (get-in @puzzle-views/puzzle-state
                             [:puzzle/pieces :p-0-0 :piece/rotation])))))
      (finally
        (puzzle-views/reset-puzzle-view-state!)))))

(deftest audio-fallback-cross-stop-and-unmount-cancellation
  (let [events (atom [])
        pending (atom nil)
        entries (puzzle-views/piece-letter-entries @real-manifest :p-4-1)
        stop-fn #'puzzle-views/stop-puzzle-audio!]
    (with-redefs [audio/stop! #(swap! events conj :audio-stop)
                  tts/stop! #(swap! events conj :tts-stop)
                  tts/speak! (fn [txt _] (swap! events conj [:tts txt]))
                  audio/play! (fn [uri opts]
                                (swap! events conj [:audio uri])
                                (reset! pending opts)
                                :speaking)]
      (puzzle-views/play-letters-seq! @real-pack entries)
      (is (= [:audio-stop :tts-stop] (take 2 @events)))
      (stop-fn)
      ((:on-end @pending))
      (is (= 1 (count (filter #(= :audio (first %))
                              (filter vector? @events)))))
      (puzzle-views/play-letters-seq! @real-pack [(first entries)])
      ((:on-error @pending) :err)
      (is (some #(= :tts (first %)) (filter vector? @events))))
    (let [tts-calls (atom 0)]
      (with-redefs [audio/stop! (fn [])
                    tts/stop! (fn [])
                    audio/play! (fn [_ _] :unsupported)
                    tts/speak! (fn [_ _] (swap! tts-calls inc))]
        (puzzle-views/play-letters-seq! @real-pack [(first entries)])
        (is (= 1 @tts-calls))))))

(defn- make-fetch-resp [ok? status body]
  (js/Promise.resolve
   #js {:ok ok? :status status :text #(js/Promise.resolve body)}))

(defn- install-mock-fetch! [fetch-fn]
  (let [g js/globalThis
        orig-win (aget g "window")
        orig-fetch (aget g "fetch")]
    (when (nil? orig-win) (aset g "window" #js {}))
    (aset g "fetch" fetch-fn)
    (fn []
      (if (nil? orig-win)
        (js-delete g "window")
        (aset g "window" orig-win))
      (if (nil? orig-fetch)
        (js-delete g "fetch")
        (aset g "fetch" orig-fetch)))))

(defn- deferred-promise []
  (let [box (atom {})
        p (js/Promise. (fn [res rej]
                         (swap! box assoc :resolve res :reject rej)))]
    (assoc @box :promise p)))

(defn- run-manifest-error-steps! [queue raw-edn]
  (-> (do (reset! queue [(make-fetch-resp false 500 "")])
          (puzzle-views/load-manifest!))
      (.then (fn []
               (is (= :error (:status @puzzle-views/manifest-state)))
               (is (str/includes? (:error @puzzle-views/manifest-state) "500"))
               (reset! queue [(make-fetch-resp true 200 "{:broken")])
               (puzzle-views/load-manifest!)))
      (.then (fn []
               (is (= :error (:status @puzzle-views/manifest-state)))
               (reset! queue [(make-fetch-resp true 200 "{:puzzle/version 1}")])
               (puzzle-views/load-manifest!)))
      (.then (fn []
               (is (= :error (:status @puzzle-views/manifest-state)))
               (reset! queue [(make-fetch-resp true 200 raw-edn)])
               (#'puzzle-views/ensure-manifest-loaded!)))))

(deftest load-manifest-errors-recovery-and-stale-race
  (async done
    (let [raw-edn (.readFileSync fs "docs/assets/puzzles/alphabet-puzzle.edn"
                                 "utf8")
          queue (atom [])
          restore! (install-mock-fetch!
                    (fn [_]
                      (let [p (first @queue)]
                        (swap! queue subvec 1)
                        p)))
          stale (deferred-promise)]
      (puzzle-views/reset-puzzle-view-state!)
      (-> (run-manifest-error-steps! queue raw-edn)
          (.then (fn []
                   (is (= :ready (:status @puzzle-views/manifest-state)))
                   (is (some? @puzzle-views/puzzle-state))
                   (reset! queue [(:promise stale)
                                  (make-fetch-resp true 200 raw-edn)])
                   (puzzle-views/load-manifest!)
                   (puzzle-views/load-manifest!)))
          (.then (fn []
                   (is (= :ready (:status @puzzle-views/manifest-state)))
                   ((:reject stale) (js/Error. "stale-timeout"))
                   (js/Promise. (fn [r _] (js/setTimeout r 0)))))
          (.then (fn []
                   (is (= :ready (:status @puzzle-views/manifest-state)))
                   (is (nil? (:error @puzzle-views/manifest-state)))
                   (restore!)
                   (puzzle-views/reset-puzzle-view-state!)
                   (done)))
          (.catch (fn [e]
                    (restore!)
                    (puzzle-views/reset-puzzle-view-state!)
                    (is (nil? e))
                    (done)))))))

(deftest fullscreen-mode-hides-chrome-and-keeps-stage-only
  (let [base (puzzle/init-game @real-manifest {:mode :discovery :seed 7})
        normal-html (render-puzzle (ready-overrides base {}))
        fs-webgl (render-puzzle
                  (ready-overrides (puzzle/set-fullscreen base true) {}))
        fs-svg (render-puzzle
                (ready-overrides (-> base
                                     (puzzle/set-renderer :svg)
                                     (puzzle/set-fullscreen true))
                                 {}))]
    (is (str/includes? normal-html "data-puzzle-action=\"fullscreen\""))
    (is (str/includes? normal-html "data-puzzle-action=\"shuffle-tray\""))
    (is (str/includes? normal-html "Mélanger les lettres"))
    (is (str/includes? normal-html "data-puzzle-progress=\"true\""))
    (is (str/includes? fs-webgl "data-puzzle-fullscreen=\"true\""))
    (is (str/includes? fs-webgl "data-puzzle-action=\"shuffle-tray\""))
    (is (str/includes? fs-webgl "data-puzzle-action=\"exit-fullscreen\""))
    (is (str/includes? fs-webgl "puzzle-webgl-host"))
    (is (not (str/includes? fs-webgl "data-puzzle-progress")))
    (is (not (str/includes? fs-webgl "puzzle-accessible-panel")))
    (is (not (str/includes? fs-webgl "puzzle-toolbar")))
    (is (str/includes? fs-svg "data-puzzle-svg=\"true\""))
    (is (not (str/includes? fs-svg "puzzle-header")))))

(deftest fullscreen-f-and-escape-key-shortcuts
  (let [gs (puzzle/init-game @real-manifest {:mode :discovery :seed 9})
        handler #'puzzle-views/handle-puzzle-keydown!]
    (try
      (reset! st/practice-state (ready-app-state :puzzle))
      (puzzle-views/reset-puzzle-view-state! {:puzzle-state-val gs})
      (handler (make-fake-key-evt "f" {}))
      (is (true? (:puzzle/fullscreen? @puzzle-views/puzzle-state)))
      (handler (make-fake-key-evt "Escape" {}))
      (is (false? (:puzzle/fullscreen? @puzzle-views/puzzle-state)))
      (finally
        (puzzle-views/reset-puzzle-view-state!)))))

(deftest reusable-jigsaw-view-hosts-non-alphabet-puzzle
  (let [res (game.alphabet-split/divide-and-conquer-split
             {:grid/rows 2 :grid/cols 3 :grid/width 1200 :grid/height 800
              :grid/seed 5 :grid/tab-amplitude 0.1})
        manifest {:puzzle/version 1 :puzzle/id :shapes-2x3
                  :puzzle/title "Puzzle Formes"
                  :puzzle/rows 2 :puzzle/cols 3
                  :puzzle/board {:board/width 1200 :board/height 800
                                 :board/image-url "./assets/shapes.webp"
                                 :board/source-crop [0 0 1200 800]
                                 :board/paper-hex "#f5efe6"
                                 :board/cardboard-hex "#8d7b60"
                                 :board/table-hex "#9e6f41"
                                 :board/print-hex "#225786"}
                  :puzzle/split-tree (:split/tree res)
                  :puzzle/edges (:split/edges res)
                  :puzzle/pieces
                  (mapv #(-> (dissoc % :piece/letters)
                             (assoc :piece/label (name (:piece/id %))))
                        (:split/pieces res))}
        gs (puzzle/init-game manifest {:mode :discovery :renderer :svg})
        spec {:puzzle/id :shapes-2x3 :puzzle/title "Puzzle Formes"
              :puzzle/victory-title "Bravo Formes !"}
        store (app.views.jigsaw-view/make-store)
        html (server/render-to-static-markup
              [app.views.jigsaw-view/jigsaw-view spec store
               {:manifest-state {:status :ready :manifest manifest :error nil}
                :puzzle-state gs}])]
    (is (str/includes? html "Puzzle Formes"))
    (is (str/includes? html "Mélanger les pièces"))
    (is (str/includes? html "Plateau (2 × 3)"))
    (is (str/includes? html "0 / 6 pièces"))
    (is (not (str/includes? html "lettres")))))

