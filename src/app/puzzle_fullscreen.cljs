(ns app.puzzle-fullscreen
  "Thin browser Fullscreen API adapter with graceful CSS-fullscreen fallback.")

(defn fullscreen-element
  "Returns the active native fullscreen DOM element, or nil."
  []
  (when (exists? js/document)
    (or (.-fullscreenElement js/document)
        (.-webkitFullscreenElement js/document))))

(defn- swallow-promise [res]
  (when (and res (fn? (.-catch res)))
    (.catch res (fn [_] nil))))

(defn enter-native!
  "Best-effort request native browser fullscreen on el; ignores rejections."
  [^js el]
  (when el
    (try
      (cond
        (fn? (.-requestFullscreen el))
        (swallow-promise (.requestFullscreen el))
        (fn? (.-webkitRequestFullscreen el))
        (swallow-promise (.webkitRequestFullscreen el)))
      (catch :default _ nil))))

(defn exit-native!
  "Best-effort exit native browser fullscreen when currently active."
  []
  (when (fullscreen-element)
    (try
      (cond
        (fn? (.-exitFullscreen js/document))
        (swallow-promise (.exitFullscreen js/document))
        (fn? (.-webkitExitFullscreen js/document))
        (swallow-promise (.webkitExitFullscreen js/document)))
      (catch :default _ nil))))

(defn attach-change-listener!
  "Listen for native fullscreenchange transitions. Returns cleanup fn."
  [on-change]
  (if (and (exists? js/document) (fn? (.-addEventListener js/document)))
    (let [handler (fn [_] (on-change (boolean (fullscreen-element))))]
      (.addEventListener js/document "fullscreenchange" handler)
      (.addEventListener js/document "webkitfullscreenchange" handler)
      (fn []
        (.removeEventListener js/document "fullscreenchange" handler)
        (.removeEventListener js/document "webkitfullscreenchange" handler)))
    (fn [] nil)))
