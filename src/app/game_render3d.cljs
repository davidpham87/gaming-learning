(ns app.game-render3d
  (:require ["three" :as three]
            [game.blocks :as blocks]))

(def ^:private max-blocks (+ (* blocks/board-width blocks/board-height) 12))
(def ^:private max-particles 48)

(defn- reduced-motion? []
  (and (exists? js/window) (fn? (.-matchMedia js/window))
       (.-matches (.matchMedia js/window "(prefers-reduced-motion: reduce)"))))

(defn- board->world [x y z]
  [(- x (/ (dec blocks/board-width) 2.0))
   (- (/ (dec blocks/board-height) 2.0) y)
   z])

(defn- make-materials []
  (into {}
        (map (fn [[kind hex]]
               [kind (three/MeshStandardMaterial.
                      #js {:color hex
                           :emissive hex
                           :emissiveIntensity 0.22
                           :metalness 0.28
                           :roughness 0.22})])
             blocks/piece-colors)))

(defn- make-ghost-material []
  (three/MeshStandardMaterial.
   #js {:color "#e2e8f0"
        :emissive "#38bdf8"
        :emissiveIntensity 0.35
        :transparent true
        :opacity 0.22
        :roughness 0.4
        :metalness 0.1}))

(defn- add-lights! [scene]
  (let [hemi (three/HemisphereLight. "#f8fafc" "#1e1b4b" 1.05)
        key (three/DirectionalLight. "#fff7ed" 2.1)
        rim-a (three/DirectionalLight. "#22d3ee" 1.25)
        rim-b (three/DirectionalLight. "#f472b6" 0.85)]
    (.set (.-position key) 6 10 14)
    (.set (.-position rim-a) -10 6 8)
    (.set (.-position rim-b) 10 -6 6)
    (.add scene hemi)
    (.add scene key)
    (.add scene rim-a)
    (.add scene rim-b)))

(defn- add-board-frame! [scene disposables]
  (let [back-geo (three/BoxGeometry. blocks/board-width blocks/board-height 0.2)
        back-mat (three/MeshStandardMaterial.
                  #js {:color "#0f172a" :roughness 0.85 :metalness 0.2
                       :transparent true :opacity 0.92})
        back (three/Mesh. back-geo back-mat)
        rail-geo (three/BoxGeometry. 0.18 (+ blocks/board-height 0.36) 0.5)
        rail-mat (three/MeshStandardMaterial.
                  #js {:color "#38bdf8" :emissive "#0ea5e9"
                       :emissiveIntensity 0.5 :roughness 0.3 :metalness 0.5})
        left-rail (three/Mesh. rail-geo rail-mat)
        right-rail (three/Mesh. rail-geo rail-mat)
        floor-geo (three/BoxGeometry. (+ blocks/board-width 0.36) 0.18 0.5)
        floor-mesh (three/Mesh. floor-geo rail-mat)]
    (.set (.-position back) 0 0 -0.62)
    (.set (.-position left-rail) (- (/ blocks/board-width -2.0) 0.09) 0 0)
    (.set (.-position right-rail) (+ (/ blocks/board-width 2.0) 0.09) 0 0)
    (.set (.-position floor-mesh) 0 (- (/ blocks/board-height -2.0) 0.09) 0)
    (.add scene back)
    (.add scene left-rail)
    (.add scene right-rail)
    (.add scene floor-mesh)
    (swap! disposables into [back-geo back-mat rail-geo rail-mat floor-geo])))

(defn- make-pool [scene geo mat count]
  (mapv (fn [_]
          (let [m (three/Mesh. geo mat)]
            (set! (.-visible m) false)
            (.add scene m)
            m))
        (range count)))

(defn- place-mesh! [^js mesh [x y z] mat]
  (let [[wx wy wz] (board->world x y z)]
    (set! (.-visible mesh) true)
    (set! (.-material mesh) mat)
    (.set (.-position mesh) wx wy wz)))

(defn- spawn-burst! [particles rows]
  (when (and (seq rows) (not (reduced-motion?)))
    (let [row-count (count rows)]
      (dotimes [i (count particles)]
        (let [p (nth particles i)
              row (nth rows (mod i row-count))
              col (mod i blocks/board-width)
              [wx wy _] (board->world col row 0.3)]
          (reset! (:life p) 0.55)
          (reset! (:vx p) (* (- (js/Math.random) 0.5) 8.5))
          (reset! (:vy p) (+ 1.5 (* (js/Math.random) 4.5)))
          (reset! (:vz p) (+ 2.0 (* (js/Math.random) 4.0)))
          (set! (.-visible (:mesh p)) true)
          (.set (.-position (:mesh p)) wx wy 0.35))))))

(defn- update-particles! [particles dt]
  (doseq [p particles]
    (let [life @(:life p)]
      (when (pos? life)
        (let [next-life (- life dt)
              ^js mesh (:mesh p)
              pos (.-position mesh)]
          (reset! (:life p) next-life)
          (if (<= next-life 0)
            (set! (.-visible mesh) false)
            (do
              (set! (.-x pos) (+ (.-x pos) (* @(:vx p) dt)))
              (set! (.-y pos) (+ (.-y pos) (* @(:vy p) dt)))
              (set! (.-z pos) (+ (.-z pos) (* @(:vz p) dt)))
              (swap! (:vy p) - (* 12.0 dt))
              (.setScalar (.-scale mesh) (max 0.1 (* 1.4 next-life))))))))))

(defn- sync-meshes! [block-pool ghost-pool mats ghost-mat state]
  (let [board-entries (vec (:board state))
        cur (:current state)
        cur-cells (when cur (blocks/piece-cells cur))
        ghost (when (and cur (= :playing (:status state)))
                (blocks/ghost-piece (:board state) cur))
        ghost-cells (when ghost (blocks/piece-cells ghost))
        idx (atom 0)]
    (doseq [[[x y] kind] board-entries]
      (when (< @idx (count block-pool))
        (place-mesh! (nth block-pool @idx) [x y 0] (get mats kind))
        (swap! idx inc)))
    (doseq [[x y] cur-cells]
      (when (< @idx (count block-pool))
        (place-mesh! (nth block-pool @idx) [x y 0.04] (get mats (:kind cur)))
        (swap! idx inc)))
    (dotimes [i (- (count block-pool) @idx)]
      (set! (.-visible (nth block-pool (+ @idx i))) false))
    (dotimes [i (count ghost-pool)]
      (if-let [[gx gy] (get ghost-cells i)]
        (place-mesh! (nth ghost-pool i) [gx gy -0.08] ghost-mat)
        (set! (.-visible (nth ghost-pool i)) false)))))

(defn- make-particles [scene disposables]
  (let [geo (three/BoxGeometry. 0.28 0.28 0.28)
        mat (three/MeshStandardMaterial.
             #js {:color "#fde047" :emissive "#f59e0b"
                  :emissiveIntensity 0.75 :roughness 0.2})]
    (swap! disposables into [geo mat])
    (mapv (fn [_]
            (let [m (three/Mesh. geo mat)]
              (set! (.-visible m) false)
              (.add scene m)
              {:mesh m :life (atom 0) :vx (atom 0) :vy (atom 0) :vz (atom 0)}))
          (range max-particles))))

(defn- setup-camera []
  (let [cam (three/PerspectiveCamera. 40 0.5 0.1 100)]
    (.set (.-position cam) 0 0.4 29.5)
    (.lookAt cam 0 0 0)
    cam))

(defn create-renderer! [container on-error]
  (let [renderer (three/WebGLRenderer. #js {:antialias true :alpha true
                                            :powerPreference "high-performance"})
        scene (three/Scene.)
        camera (setup-camera)
        disposables (atom [])
        mats (make-materials)
        ghost-mat (make-ghost-material)
        block-geo (three/BoxGeometry. 0.9 0.9 0.82)
        block-pool (make-pool scene block-geo (first (vals mats)) max-blocks)
        ghost-pool (make-pool scene block-geo ghost-mat 4)
        particles (make-particles scene disposables)
        canvas (.-domElement renderer)
        disposed? (atom false)
        frame (atom nil)
        last-ts (atom nil)
        impulse (atom 0)
        resize! (fn []
                  (let [w (max 1 (or (.-clientWidth container) 280))
                        h (max 1 (or (.-clientHeight container) 560))]
                    (set! (.-aspect camera) (/ w h))
                    (.updateProjectionMatrix camera)
                    (.setSize renderer w h false)))
        observer (when (exists? js/ResizeObserver)
                   (doto (js/ResizeObserver. (fn [_] (resize!)))
                     (.observe container)))
        tick! (fn tick [ts]
                (reset! frame nil)
                (when-not @disposed?
                  (let [dt (min 0.05 (if @last-ts (/ (- ts @last-ts) 1000.0) 0.016))]
                    (reset! last-ts ts)
                    (update-particles! particles dt)
                    (when (pos? @impulse)
                      (swap! impulse #(max 0 (- % (* 2.5 dt))))
                      (set! (.-y (.-position camera))
                            (+ 0.4 (* (js/Math.sin (* ts 0.06)) @impulse 0.35))))
                    (.render renderer scene camera)
                    (reset! frame (js/requestAnimationFrame tick)))))
        dispose! (fn []
                   (when-not @disposed?
                     (reset! disposed? true)
                     (when-let [f @frame] (js/cancelAnimationFrame f))
                     (when observer (.disconnect observer))
                     (doseq [m (vals mats)] (.dispose m))
                     (.dispose ghost-mat)
                     (.dispose block-geo)
                     (doseq [d @disposables] (.dispose d))
                     (.dispose renderer)
                     (when (identical? container (.-parentNode canvas))
                       (.removeChild container canvas))))
        ctx-lost (fn [e] (.preventDefault e) (dispose!) (on-error))]
    (set! (.-toneMapping renderer) three/ACESFilmicToneMapping)
    (set! (.-toneMappingExposure renderer) 1.15)
    (.setPixelRatio renderer (min 2 (or (.-devicePixelRatio js/window) 1)))
    (add-lights! scene)
    (add-board-frame! scene disposables)
    (.appendChild container canvas)
    (.addEventListener canvas "webglcontextlost" ctx-lost)
    (resize!)
    (reset! frame (js/requestAnimationFrame tick!))
    {:sync! (fn [state]
              (when-not @disposed?
                (sync-meshes! block-pool ghost-pool mats ghost-mat state)
                (when-let [rows (seq (:last-cleared-rows state))]
                  (spawn-burst! particles (vec rows))
                  (when-not (reduced-motion?) (reset! impulse 0.6)))))
     :dispose! dispose!}))
