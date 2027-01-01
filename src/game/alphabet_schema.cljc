(ns game.alphabet-schema
  "Malli open-map schemas for the alphabet puzzle manifest and game state."
  (:require [malli.core :as m]
            [malli.error :as me]))

(defn finite-number?
  "Returns true when x is a finite number on both JVM Clojure and CLJS."
  [x]
  (and (number? x)
       #?(:clj (let [d (double x)]
                 (and (not (Double/isNaN d))
                      (not (Double/isInfinite d))))
          :cljs (js/Number.isFinite x))))

(defn positive-finite?
  "Returns true when x is a strictly positive finite number."
  [x]
  (and (finite-number? x) (pos? x)))

(def finite-num
  [:and
   [:or :int [:double {:gen/infinite? false :gen/NaN? false}]]
   [:fn {:error/message "must be a finite number"} finite-number?]])

(def pos-num
  [:and
   [:or [:int {:min 1}]
    [:double {:gen/min 0.1 :gen/infinite? false :gen/NaN? false}]]
   [:fn {:error/message "must be a positive finite number"}
    positive-finite?]])

(def non-empty-str
  [:string {:min 1}])

(def hex-color
  [:and {:gen/elements ["#d6cdc1" "#8d7b60" "#9e6f41" "#225786" "#b21b00"]}
   [:string {:min 7 :max 7}]
   [:re #"^#[0-9a-fA-F]{6}$"]])

(def point-2d
  [:tuple finite-num finite-num])

(def rect-2d
  [:tuple finite-num finite-num finite-num finite-num])

(def grid-bounds
  [:tuple [:int {:min 0}] [:int {:min 1}] [:int {:min 0}] [:int {:min 1}]])

(def board-schema
  [:map
   [:board/width pos-num]
   [:board/height pos-num]
   [:board/image-url non-empty-str]
   [:board/source-crop [:tuple :int :int :int :int]]
   [:board/paper-hex hex-color]
   [:board/cardboard-hex hex-color]
   [:board/table-hex hex-color]
   [:board/print-hex hex-color]])

(def split-leaf-schema
  [:map
   [:node/id non-empty-str]
   [:node/bounds grid-bounds]
   [:node/depth [:int {:min 0}]]
   [:node/axis [:= :leaf]]
   [:node/cut-index {:optional true} :nil]
   [:node/seam-points {:optional true} :nil]
   [:node/children {:optional true} :nil]
   [:node/piece-id :keyword]])

(def split-branch-schema
  [:map
   [:node/id non-empty-str]
   [:node/bounds grid-bounds]
   [:node/depth [:int {:min 0}]]
   [:node/axis [:enum :horizontal :vertical]]
   [:node/cut-index [:int {:min 0}]]
   [:node/seam-points [:vector {:min 2 :gen/max 4} point-2d]]
   [:node/children [:tuple [:ref ::split-node] [:ref ::split-node]]]
   [:node/piece-id {:optional true} :nil]])

(def split-tree-schema
  [:schema
   {:registry
    {::split-leaf split-leaf-schema
     ::split-branch split-branch-schema
     ::split-node
     [:multi {:dispatch :node/axis}
      [:leaf [:ref ::split-leaf]]
      [:horizontal [:ref ::split-branch]]
      [:vertical [:ref ::split-branch]]]}}
   ::split-node])

(def edge-schema
  [:map
   [:edge/id non-empty-str]
   [:edge/orientation [:enum :horizontal :vertical]]
   [:edge/row [:int {:min 0}]]
   [:edge/col [:int {:min 0}]]
   [:edge/tab-dir [:enum :up :down :left :right]]
   [:edge/points [:vector {:min 2 :gen/max 5} point-2d]]])

(def sub-split-schema
  [:map
   [:sub/letter :keyword]
   [:sub/bounds rect-2d]
   [:sub/split-y finite-num]])

(def piece-edges-schema
  [:map
   [:top non-empty-str]
   [:right non-empty-str]
   [:bottom non-empty-str]
   [:left non-empty-str]])

(def manifest-piece-schema
  [:map
   [:piece/id :keyword]
   [:piece/row [:int {:min 0}]]
   [:piece/col [:int {:min 0}]]
   [:piece/letters {:optional true} [:vector {:min 1 :gen/max 2} :keyword]]
   [:piece/items {:optional true} [:vector {:gen/max 3} :keyword]]
   [:piece/label non-empty-str]
   [:piece/bbox rect-2d]
   [:piece/centroid point-2d]
   [:piece/area pos-num]
   [:piece/contour [:vector {:min 3 :gen/max 6} point-2d]]
   [:piece/edges piece-edges-schema]
   [:piece/sub-splits {:optional true}
    [:maybe [:vector {:min 1 :gen/max 2} sub-split-schema]]]])

(def letter-schema
  [:map
   [:letter/id :keyword]
   [:letter/upper non-empty-str]
   [:letter/lower {:optional true} [:maybe non-empty-str]]
   [:letter/cursive non-empty-str]
   [:letter/cursive-hex hex-color]
   [:letter/words [:vector {:min 1 :gen/max 3} non-empty-str]]
   [:letter/image-object {:optional true} non-empty-str]
   [:letter/audio-phrase {:optional true} non-empty-str]
   [:letter/piece-id :keyword]
   [:letter/sub-region rect-2d]
   [:letter/audio-id non-empty-str]])

(def manifest-schema
  [:map
   [:puzzle/version [:int {:min 1}]]
   [:puzzle/id :keyword]
   [:puzzle/title {:optional true} non-empty-str]
   [:puzzle/rows [:int {:min 1}]]
   [:puzzle/cols [:int {:min 1}]]
   [:puzzle/board board-schema]
   [:puzzle/split-tree split-tree-schema]
   [:puzzle/edges [:vector {:gen/max 4} edge-schema]]
   [:puzzle/pieces [:vector {:min 1 :gen/max 4} manifest-piece-schema]]
   [:puzzle/letters {:optional true} [:vector {:min 1 :gen/max 4} letter-schema]]])

(def dragging-schema
  [:map
   [:piece/id :keyword]
   [:pointer point-2d]
   [:offset point-2d]
   [:origin-status {:optional true} [:enum :tray :free]]
   [:origin-pos {:optional true} point-2d]])

(def game-piece-schema
  [:map
   [:piece/id :keyword]
   [:piece/status [:enum :tray :free :dragging :placed]]
   [:piece/pos point-2d]
   [:piece/target-pos point-2d]
   [:piece/rotation [:enum 0 1 2 3]]
   [:piece/tray-index [:int {:min 0}]]
   [:piece/z-order {:optional true} [:int {:min 0}]]
   [:piece/letters {:optional true} [:vector {:gen/max 2} :keyword]]])

(def game-state-schema
  [:map
   [:puzzle/mode [:enum :discovery :intermediate :challenge]]
   [:puzzle/renderer [:enum :webgl :svg :split]]
   [:puzzle/seed :int]
   [:puzzle/show-hints? :boolean]
   [:puzzle/show-split-tree? :boolean]
   [:puzzle/fullscreen? {:optional true} :boolean]
   [:puzzle/camera-preset [:enum :angled :top]]
   [:puzzle/selected-id [:maybe :keyword]]
   [:puzzle/dragging [:maybe dragging-schema]]
   [:puzzle/hint-piece-id [:maybe :keyword]]
   [:puzzle/board-size {:optional true} [:tuple pos-num pos-num]]
   [:puzzle/z-counter {:optional true} [:int {:min 0}]]
   [:puzzle/pieces [:map-of {:gen/max 4} :keyword game-piece-schema]]])

(def ^:private manifest-validator
  (m/validator manifest-schema))

(def ^:private manifest-explainer
  (m/explainer manifest-schema))

(def ^:private game-state-validator
  (m/validator game-state-schema))

(def ^:private game-state-explainer
  (m/explainer game-state-schema))

(def ^:private split-tree-validator
  (m/validator split-tree-schema))

(def ^:private split-tree-explainer
  (m/explainer split-tree-schema))

(defn valid-manifest?
  "Returns true if manifest conforms to manifest-schema."
  [manifest]
  (manifest-validator manifest))

(defn explain-manifest
  "Returns humanized Malli errors for manifest, or nil when valid."
  [manifest]
  (some-> (manifest-explainer manifest) me/humanize))

(defn valid-game-state?
  "Returns true if state conforms to game-state-schema."
  [state]
  (game-state-validator state))

(defn explain-game-state
  "Returns humanized Malli errors for state, or nil when valid."
  [state]
  (some-> (game-state-explainer state) me/humanize))

(defn valid-split-tree?
  "Returns true if tree conforms to split-tree-schema."
  [tree]
  (split-tree-validator tree))

(defn explain-split-tree
  "Returns humanized Malli errors for split tree, or nil when valid."
  [tree]
  (some-> (split-tree-explainer tree) me/humanize))
