(ns app.views.puzzle
  "Alphabet Puzzle instantiation of the reusable app.views.jigsaw-view."
  (:require [app.audio :as audio]
            [app.state :as st]
            [app.tts :as tts]
            [app.views.jigsaw-view :as jv]
            [app.views.puzzle-controls :as controls]))

(def manifest-url "./assets/puzzles/alphabet-puzzle.edn")

(defonce puzzle-store (jv/make-store))
(defonce manifest-state (:manifest-state puzzle-store))
(defonce puzzle-state (:puzzle-state puzzle-store))
(defonce webgl-notice (:webgl-notice puzzle-store))
(defonce last-placed-id (:last-placed-id puzzle-store))
(defonce audio-gen (atom 0))

(defn reset-puzzle-view-state!
  "Reset or seed alphabet puzzle view atoms (used by tests and clean restarts)."
  ([] (reset-puzzle-view-state! {}))
  ([opts]
   (jv/reset-store! puzzle-store opts)
   (swap! audio-gen inc)))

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

(defn- speak-piece-letters! [manifest piece-id]
  (let [entries (piece-letter-entries manifest piece-id)
        pack (st/active-base-pack @st/practice-state)]
    (when (seq entries)
      (play-letters-seq! pack entries))))

(defn- speak-single-letter! [entry]
  (let [pack (st/active-base-pack @st/practice-state)]
    (play-letters-seq! pack [entry])))

(defn- stop-puzzle-audio! []
  (swap! audio-gen inc)
  (audio/stop!)
  (tts/stop!))

(defn- render-letter-detail [manifest gs last-id]
  (let [focus-id (or (:puzzle/selected-id gs)
                     (:puzzle/hint-piece-id gs)
                     last-id)
        entries (piece-letter-entries manifest focus-id)]
    [controls/letter-detail-strip entries speak-single-letter!]))

(def alphabet-puzzle-spec
  "Declarative spec binding the French Alphabet 5x5 puzzle to jigsaw-view."
  {:puzzle/id :french-alphabet-5x5
   :puzzle/title "Puzzle Alphabet"
   :puzzle/manifest-url manifest-url
   :puzzle/victory-title "Bravo ! Alphabet complet !"
   :puzzle/default-renderer :webgl
   :puzzle/on-piece-focus speak-piece-letters!
   :puzzle/on-stop-audio stop-puzzle-audio!
   :puzzle/on-back #(st/set-section! :learning)
   :puzzle/render-detail render-letter-detail})

(defn load-manifest!
  "Fetch, parse, and validate alphabet-puzzle.edn."
  []
  (jv/load-manifest! alphabet-puzzle-spec puzzle-store))

(defn- ensure-manifest-loaded! []
  (jv/ensure-manifest-loaded! alphabet-puzzle-spec puzzle-store))

(defn- handle-puzzle-keydown! [^js e]
  (jv/handle-keydown! puzzle-store e))

(defn puzzle-view
  "Alphabet Puzzle view supporting live mode and injected SSR overrides."
  ([app-state]
   (let [_ app-state]
     [jv/jigsaw-view alphabet-puzzle-spec puzzle-store]))
  ([_app-state overrides]
   [jv/jigsaw-view alphabet-puzzle-spec puzzle-store overrides]))
