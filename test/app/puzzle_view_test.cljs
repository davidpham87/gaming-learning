(ns app.puzzle-view-test
  (:require [app.audio :as audio]
            [app.config :as config]
            [app.core :as core]
            [app.keyboard :as keyboard]
            [app.playback :as playback]
            [app.state :as st]
            [app.views.puzzle :as puzzle-views]
            [cljs.reader :as reader]
            [cljs.test :refer [deftest is]]
            [clojure.string :as str]
            [game.alphabet-puzzle :as puzzle]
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
