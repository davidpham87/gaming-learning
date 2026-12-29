(ns app.puzzle-render3d-mesh
  "Three.js 0.180.0 geometry, PBR material, texture, and lighting builders."
  (:require ["three" :as three]
            [game.alphabet-webgl-geom :as geom]))

(defn max-anisotropy
  "Return capped texture anisotropy supported by renderer."
  [^js renderer]
  (let [^js caps (.-capabilities renderer)
        supported (if (and caps (fn? (.-getMaxAnisotropy caps)))
                    (.getMaxAnisotropy caps)
                    1)]
    (min 8 (max 1 supported))))

(defn apply-cap-uvs!
  "Rewrite ExtrudeGeometry group 0 cap UVs to normalized board [0..1] coords."
  [^js geo board centroid cfg]
  (let [^js g0 (aget (.-groups geo) 0)
        ^js attrs (.-attributes geo)
        ^js pos (.-position attrs)
        ^js uv (.-uv attrs)
        start (if g0 (.-start g0) 0)
        end (if g0 (+ start (.-count g0)) (.-count pos))]
    (loop [i start]
      (when (< i end)
        (let [lx (.getX pos i)
              lz (.getZ pos i)
              [u v] (geom/local-xz->uv board centroid [lx lz] cfg)]
          (.setXY uv i u v)
          (recur (inc i)))))
    (set! (.-needsUpdate uv) true)
    geo))

(defn build-piece-shape
  "Build CCW three/Shape for a manifest piece centered at its centroid."
  [board piece cfg]
  (let [pts (geom/piece-shape-points board piece cfg)
        ^js shape (three/Shape.)]
    (when (seq pts)
      (let [[x0 y0] (first pts)]
        (.moveTo shape x0 y0)
        (doseq [[x y] (rest pts)]
          (.lineTo shape x y))
        (.closePath shape)))
    shape))

(defn build-piece-geometry
  "Build flat XZ beveled ExtrudeGeometry with inset bevel and exact cap UVs."
  [board piece cfg]
  (let [c (geom/merge-config cfg)
        shape (build-piece-shape board piece c)
        b-size (double (:piece/bevel-size c))
        b-thick (double (:piece/bevel-thickness c))
        ^js geo (three/ExtrudeGeometry.
                 shape
                 #js {:depth (double (:piece/depth c))
                      :bevelEnabled true
                      :bevelThickness b-thick
                      :bevelSize b-size
                      :bevelOffset (- b-size)
                      :bevelSegments (:piece/bevel-segments c)
                      :curveSegments 1})]
    (.rotateX geo (- (/ js/Math.PI 2.0)))
    (.translate geo 0.0 b-thick 0.0)
    (apply-cap-uvs! geo board (:piece/centroid piece) c)))

(defn- draw-wood-fiber!
  [^js ctx size i]
  (let [y (mod (* i 19.7) size)
        amp (+ 2.5 (* 4.5 (js/Math.sin (* i 1.3))))
        alpha (+ 0.025 (* 0.04 (js/Math.abs (js/Math.sin (* i 2.1)))))]
    (set! (.-strokeStyle ctx)
          (if (zero? (mod i 3))
            (str "rgba(255,228,186," alpha ")")
            (str "rgba(68,38,14," alpha ")")))
    (set! (.-lineWidth ctx)
          (+ 1.2 (* 3.2 (js/Math.abs (js/Math.cos (* i 0.9))))))
    (.beginPath ctx)
    (.moveTo ctx 0 y)
    (.bezierCurveTo ctx (* 0.33 size) (+ y amp)
                    (* 0.66 size) (- y amp) size y)
    (.stroke ctx)))

(defn- draw-wood-grain!
  [^js ctx size base-hex]
  (set! (.-fillStyle ctx) (or base-hex "#9e6f41"))
  (.fillRect ctx 0 0 size size)
  (dotimes [i 90]
    (draw-wood-fiber! ctx size i))
  (set! (.-fillStyle ctx) "rgba(58,32,12,0.08)")
  (doseq [py [0 (* 0.5 size)]]
    (.fillRect ctx 0 py size 2)))

(defn make-wood-texture
  "Create procedural sRGB wood-grain CanvasTexture around base-hex."
  [^js renderer base-hex]
  (let [size 512
        ^js canvas (.createElement js/document "canvas")
        ^js ctx (.getContext canvas "2d")]
    (set! (.-width canvas) size)
    (set! (.-height canvas) size)
    (draw-wood-grain! ctx size base-hex)
    (let [^js tex (three/CanvasTexture. canvas)
          ^js rep (.-repeat tex)]
      (set! (.-colorSpace tex) three/SRGBColorSpace)
      (set! (.-wrapS tex) three/RepeatWrapping)
      (set! (.-wrapT tex) three/RepeatWrapping)
      (.set rep 8 8)
      (set! (.-anisotropy tex) (max-anisotropy renderer))
      (set! (.-needsUpdate tex) true)
      tex)))

(defn configure-board-texture!
  "Configure colorSpace, flipY, anisotropy, and clamping on board texture."
  [^js tex ^js renderer]
  (set! (.-colorSpace tex) three/SRGBColorSpace)
  (set! (.-flipY tex) true)
  (set! (.-wrapS tex) three/ClampToEdgeWrapping)
  (set! (.-wrapT tex) three/ClampToEdgeWrapping)
  (set! (.-anisotropy tex) (max-anisotropy renderer))
  (set! (.-needsUpdate tex) true)
  tex)

(defn make-board-texture!
  "Load alphabet-board.webp via TextureLoader with sRGB and anisotropy."
  [^js renderer url on-load on-error]
  (let [^js loader (three/TextureLoader.)
        ^js tex (.load loader
                       url
                       (fn [^js loaded]
                         (configure-board-texture! loaded renderer)
                         (when on-load (on-load loaded)))
                       nil
                       (fn [err]
                         (when on-error (on-error err))))]
    (configure-board-texture! tex renderer)))

(defn- make-piece-materials
  [board ^js board-tex]
  (let [cardboard (or (:board/cardboard-hex board) "#8d7b60")]
    {:top (three/MeshPhysicalMaterial.
           #js {:map board-tex :clearcoat 0.32 :clearcoatRoughness 0.30
                :roughness 0.45 :metalness 0.0})
     :side (three/MeshStandardMaterial.
            #js {:color cardboard :roughness 0.88 :metalness 0.0})
     :side-highlight (three/MeshStandardMaterial.
                      #js {:color "#e5a93c" :emissive "#b45309"
                           :emissiveIntensity 0.35 :roughness 0.62
                           :metalness 0.0})}))

(defn- make-board-materials
  [^js board-tex ^js wood-tex]
  {:table (three/MeshStandardMaterial.
           #js {:map wood-tex :roughness 0.84 :metalness 0.0})
   :recess (three/MeshStandardMaterial.
            #js {:color "#7d5530" :roughness 0.90 :metalness 0.0})
   :tray-well (three/MeshStandardMaterial.
               #js {:color "#8a5f36" :roughness 0.88 :metalness 0.0})
   :ghost (three/MeshStandardMaterial.
           #js {:map board-tex :roughness 0.90 :metalness 0.0
                :transparent true :opacity 0.30 :depthWrite false
                :polygonOffset true :polygonOffsetFactor -1})})

(defn make-materials
  "Create color-faithful PBR materials for pieces, wood table, and ghost."
  [board ^js board-tex ^js wood-tex]
  (merge (make-piece-materials board board-tex)
         (make-board-materials board-tex wood-tex)))

(defn- configure-key-shadow!
  [^js key-light]
  (let [^js shadow (.-shadow key-light)
        ^js map-size (.-mapSize shadow)
        ^js cam (.-camera shadow)]
    (set! (.-castShadow key-light) true)
    (.set map-size 2048 2048)
    (set! (.-bias shadow) -0.0004)
    (set! (.-normalBias shadow) 0.02)
    (set! (.-left cam) -14.0)
    (set! (.-right cam) 14.0)
    (set! (.-top cam) 9.0)
    (set! (.-bottom cam) -9.0)
    (set! (.-near cam) 1.0)
    (set! (.-far cam) 38.0)
    (.updateProjectionMatrix cam)))

(defn add-studio-lights!
  "Add pi-calibrated off-axis studio lighting with soft tabletop shadows."
  [^js scene]
  (let [^js hemi (three/HemisphereLight. "#fffaf2" "#b89468" 1.90)
        ^js key-light (three/DirectionalLight. "#fffdf8" 1.28)
        ^js kpos (.-position key-light)
        ^js rim (three/DirectionalLight. "#fff4e4" 0.22)
        ^js rpos (.-position rim)]
    (.set kpos 5.5 12.0 6.5)
    (configure-key-shadow! key-light)
    (.set rpos -6.0 8.0 -5.0)
    (.add scene hemi)
    (.add scene key-light)
    (.add scene rim)
    {:hemi hemi :key key-light :rim rim}))

(defn- make-flat-plane
  ([w h mat y] (make-flat-plane w h mat 0.0 y))
  ([w h mat x y]
   (let [^js geo (three/PlaneGeometry. w h)
         ^js mesh (three/Mesh. geo mat)
         ^js mpos (.-position mesh)]
     (.rotateX geo (- (/ js/Math.PI 2.0)))
     (.set mpos x y 0.0)
     (set! (.-receiveShadow mesh) true)
     {:geo geo :mesh mesh})))

(defn- add-side-tray-mats!
  [^js scene mat ws disposables]
  (let [left (make-flat-plane 6.5 (+ ws 0.6) mat -8.50 0.005)
        right (make-flat-plane 6.5 (+ ws 0.6) mat 8.50 0.005)]
    (.add scene (:mesh left))
    (.add scene (:mesh right))
    (swap! disposables into [(:geo left) (:geo right)])))

(defn build-table-and-board!
  "Add wood tabletop, recessed board frame, side mats, and ghost guide."
  [^js scene mats cfg disposables]
  (let [c (geom/merge-config cfg)
        ws (double (:board/world-size c))
        table (make-flat-plane 96.0 96.0 (:table mats) (:elevation/table c))
        ^js frame-geo (three/BoxGeometry. (+ ws 0.36) 0.006 (+ ws 0.36))
        ^js frame-mesh (three/Mesh. frame-geo (:recess mats))
        ^js fpos (.-position frame-mesh)
        well (make-flat-plane ws ws (:tray-well mats) 0.009)
        ghost (make-flat-plane ws ws (:ghost mats) (:elevation/ghost c))
        ^js ghost-mesh (:mesh ghost)]
    (.set fpos 0.0 0.003 0.0)
    (set! (.-receiveShadow frame-mesh) true)
    (set! (.-visible ghost-mesh) false)
    (doseq [m [(:mesh table) frame-mesh (:mesh well) ghost-mesh]]
      (.add scene m))
    (add-side-tray-mats! scene (:tray-well mats) ws disposables)
    (swap! disposables into [(:geo table) frame-geo (:geo well) (:geo ghost)])
    {:ghost-mesh ghost-mesh}))

(defn build-piece-meshes!
  "Build 25 extruded beveled puzzle piece meshes and add them to scene."
  [^js scene manifest mats cfg disposables]
  (let [board (:puzzle/board manifest)
        top-mat (:top mats)
        side-mat (:side mats)]
    (into {}
          (map (fn [piece]
                 (let [pid (:piece/id piece)
                       geo (build-piece-geometry board piece cfg)
                       ^js mesh (three/Mesh. geo #js [top-mat side-mat])]
                   (set! (.-castShadow mesh) true)
                   (set! (.-receiveShadow mesh) true)
                   (set! (.-userData mesh) #js {:pieceId (name pid)})
                   (.add scene mesh)
                   (swap! disposables conj geo)
                   [pid mesh])))
          (:puzzle/pieces manifest))))

(defn- make-depth-ribbon-mesh
  [{:keys [color floats]} disposables]
  (let [^js geo (three/BufferGeometry.)
        arr (js/Float32Array. (clj->js floats))
        ^js attr (three/Float32BufferAttribute. arr 3)
        ^js mat (three/MeshBasicMaterial.
                 #js {:color color :side three/DoubleSide
                      :transparent true :opacity 0.92 :depthWrite false})
        ^js mesh (three/Mesh. geo mat)]
    (.setAttribute geo "position" attr)
    (swap! disposables into [geo mat])
    mesh))

(defn build-split-tree-group!
  "Build toggleable 3D horizontal ribbon overlay for :puzzle/split-tree."
  [^js scene manifest cfg disposables]
  (let [^js group (three/Group.)
        ribbons (geom/split-tree->ribbons (:puzzle/board manifest)
                                          (:puzzle/split-tree manifest)
                                          cfg)
        by-depth (geom/ribbons-by-depth ribbons)]
    (set! (.-visible group) false)
    (doseq [entry by-depth]
      (when (seq (:floats entry))
        (.add group (make-depth-ribbon-mesh entry disposables))))
    (.add scene group)
    group))
