(ns app.puzzle-render3d
  "Thin Three.js 0.180.0 WebGL lifecycle and raycast interaction adapter."
  (:require ["three" :as three]
            [app.puzzle-render3d-mesh :as mesh3d]
            [game.alphabet-webgl-geom :as geom]))

(defn- reduced-motion? []
  (boolean
   (when (and (exists? js/window) (fn? (.-matchMedia js/window)))
     (let [^js mq (.matchMedia js/window "(prefers-reduced-motion: reduce)")]
       (and mq (.-matches mq))))))

(defn- host-dimensions [^js host-el]
  (let [w (or (.-clientWidth host-el) 0)
        h (or (.-clientHeight host-el) 0)]
    [(if (pos? w) w 640)
     (if (pos? h) h 480)]))

(defn- create-renderer []
  (let [^js renderer (three/WebGLRenderer.
                      #js {:antialias true
                           :alpha false
                           :preserveDrawingBuffer true
                           :powerPreference "high-performance"})
        ^js sm (.-shadowMap renderer)
        dpr (min 2 (or (and (exists? js/window) (.-devicePixelRatio js/window))
                       1))]
    (.setPixelRatio renderer dpr)
    (set! (.-outputColorSpace renderer) three/SRGBColorSpace)
    (set! (.-toneMapping renderer) three/NeutralToneMapping)
    (set! (.-toneMappingExposure renderer) 1.03)
    (set! (.-enabled sm) true)
    (set! (.-type sm) three/PCFSoftShadowMap)
    renderer))

(defn- configure-canvas! [^js canvas preset]
  (let [^js style (.-style canvas)]
    (.setAttribute canvas "data-puzzle-webgl" "true")
    (.setAttribute canvas "data-webgl-ready" "false")
    (.setAttribute canvas "data-camera-preset" (name preset))
    (set! (.-width style) "100%")
    (set! (.-height style) "100%")
    (set! (.-display style) "block")
    (set! (.-touchAction style) "none")
    (set! (.-webkitUserSelect style) "none")
    (set! (.-userSelect style) "none")
    (set! (.-cursor style) "grab")))

(defn- all-placed? [state]
  (let [pcs (vals (:puzzle/pieces state))]
    (and (seq pcs)
         (nil? (:puzzle/dragging state))
         (every? #(= :placed (:piece/status %)) pcs))))

(defn- apply-camera!
  ([^js camera preset aspect] (apply-camera! camera preset aspect false))
  ([^js camera preset aspect won?]
   (let [{:keys [position target up fov near far]}
         (geom/camera-params preset aspect won?)
         [px py pz] position
         [tx ty tz] target
         [ux uy uz] up
         ^js cam-up (.-up camera)
         ^js cam-pos (.-position camera)]
     (set! (.-fov camera) fov)
     (set! (.-aspect camera) aspect)
     (set! (.-near camera) near)
     (set! (.-far camera) far)
     (.set cam-up ux uy uz)
     (.set cam-pos px py pz)
     (.lookAt camera tx ty tz)
     (.updateProjectionMatrix camera))))

(defn- render-now! [ctx]
  (when (and (not @(:disposed? ctx))
             (not @(:context-lost? ctx)))
    (let [^js renderer (:renderer ctx)
          ^js scene (:scene ctx)
          ^js camera (:camera ctx)]
      (.render renderer scene camera))))

(defn- schedule-render! [ctx]
  (when (and (not @(:disposed? ctx))
             (not @(:context-lost? ctx))
             (nil? @(:raf-id ctx)))
    (reset! (:raf-id ctx)
            (js/requestAnimationFrame
             (fn [_]
               (reset! (:raf-id ctx) nil)
               (when-not @(:disposed? ctx)
                 (render-now! ctx)))))))

(defn- apply-piece-transform! [^js mesh mats xf]
  (let [[px py pz] (:position xf)
        s (double (:scale xf))
        side-mat (if (:highlighted? xf) (:side-highlight mats) (:side mats))
        ^js mpos (.-position mesh)
        ^js mrot (.-rotation mesh)
        ^js mscale (.-scale mesh)
        ^js mat-arr (.-material mesh)]
    (.set mpos px py pz)
    (set! (.-y mrot) (double (:rotation-y xf)))
    (.setScalar mscale s)
    (when (and mat-arr (not= (aget mat-arr 1) side-mat))
      (aset mat-arr 1 side-mat))))

(defn- sync-pieces! [ctx state]
  (let [manifest (:manifest ctx)
        board (:puzzle/board manifest)
        state-pieces (:puzzle/pieces state)
        meshes (:piece-meshes ctx)
        mats (:materials ctx)
        cfg (:config ctx)]
    (doseq [mp (:puzzle/pieces manifest)]
      (when-let [mesh (get meshes (:piece/id mp))]
        (let [sp (get state-pieces (:piece/id mp))
              xf (geom/piece-world-transform board mp sp state cfg)]
          (apply-piece-transform! mesh mats xf))))))

(defn- sync-overlays! [ctx state]
  (let [^js ghost (:ghost-mesh ctx)
        ^js split-group (:split-group ctx)]
    (set! (.-visible ghost) (boolean (:puzzle/show-hints? state)))
    (set! (.-visible split-group) (boolean (:puzzle/show-split-tree? state)))))

(defn- set-camera-preset-impl! [ctx preset]
  (when-not @(:disposed? ctx)
    (let [norm (if (= preset :top) :top :angled)
          ^js canvas (:canvas ctx)
          ^js camera (:camera ctx)
          [w h] (host-dimensions (:host-el ctx))
          aspect (/ (double w) (double (max 1 h)))]
      (reset! (:camera-preset ctx) norm)
      (.setAttribute canvas "data-camera-preset" (name norm))
      (apply-camera! camera norm aspect (all-placed? @(:state ctx)))
      (render-now! ctx))))

(defn- release-drag-pointer! [ctx pid]
  (let [^js canvas (:canvas ctx)]
    (reset! (:drag-pointer ctx) nil)
    (reset! (:drag-offset ctx) [0.0 0.0])
    (when canvas
      (set! (.-cursor (.-style canvas)) "grab")
      (when (some? pid)
        (try (.releasePointerCapture canvas pid)
             (catch :default _))))))

(defn- sync-state! [ctx state]
  (when (and state (not @(:disposed? ctx)))
    (let [prev-won? (all-placed? @(:state ctx))
          next-won? (all-placed? state)
          wanted (:puzzle/camera-preset state)]
      (reset! (:state ctx) state)
      (when (and (some? @(:drag-pointer ctx)) (nil? (:puzzle/dragging state)))
        (release-drag-pointer! ctx @(:drag-pointer ctx)))
      (when (or (and wanted (not= wanted @(:camera-preset ctx)))
                (not= prev-won? next-won?))
        (set-camera-preset-impl! ctx (or wanted @(:camera-preset ctx))))
      (sync-pieces! ctx state)
      (sync-overlays! ctx state)
      (render-now! ctx))))

(defn- pointer->ndc [^js canvas ^js e ^js out-vec2]
  (let [^js rect (.getBoundingClientRect canvas)
        w (max 1.0 (.-width rect))
        h (max 1.0 (.-height rect))
        nx (- (* 2.0 (/ (- (.-clientX e) (.-left rect)) w)) 1.0)
        ny (- 1.0 (* 2.0 (/ (- (.-clientY e) (.-top rect)) h)))]
    (.set out-vec2 nx ny)
    out-vec2))

(defn- raycast-world-pt [ctx ^js e elevation]
  (let [^js raycaster (:raycaster ctx)
        ^js ndc (pointer->ndc (:canvas ctx) e (:ndc ctx))
        ^js plane (:drag-plane ctx)
        ^js hit (:hit-vec ctx)]
    (.setFromCamera raycaster ndc (:camera ctx))
    (.setComponents plane 0.0 1.0 0.0 (- (double elevation)))
    (when (.intersectPlane (.-ray raycaster) plane hit)
      [(.-x hit) (.-y hit) (.-z hit)])))

(defn- raycast-plane [ctx ^js e elevation]
  (when-let [wpt (raycast-world-pt ctx e elevation)]
    (geom/world->board-px (:puzzle/board (:manifest ctx)) wpt (:config ctx))))

(defn- meshes-by-placed [ctx placed?]
  (let [state-pieces (:puzzle/pieces @(:state ctx))]
    (clj->js
     (keep (fn [[pid mesh]]
             (let [p? (= :placed (get-in state-pieces [pid :piece/status]))]
               (when (= placed? p?) mesh)))
           (:piece-meshes ctx)))))

(defn- hit-piece-id [ctx ^js e placed?]
  (let [^js raycaster (:raycaster ctx)
        ndc (pointer->ndc (:canvas ctx) e (:ndc ctx))
        _ (.setFromCamera raycaster ndc (:camera ctx))
        meshes (meshes-by-placed ctx placed?)
        ^js hits (.intersectObjects raycaster meshes false)]
    (when (pos? (.-length hits))
      (let [^js ud (.-userData (.-object (aget hits 0)))
            raw (when ud (aget ud "pieceId"))]
        (when raw (keyword raw))))))

(defn- find-movable-piece-id [ctx ^js e]
  (or (hit-piece-id ctx e false)
      (let [cfg (:config ctx)]
        (when-let [[wx _ wz] (raycast-world-pt ctx e (:elevation/tray cfg))]
          (geom/nearest-tray-piece-id @(:state ctx) [wx wz] cfg 0.98)))))

(defn- piece-board-center [ctx pid]
  (when-let [^js mesh (get (:piece-meshes ctx) pid)]
    (let [^js p (.-position mesh)]
      (geom/world->board-px (:puzzle/board (:manifest ctx))
                            [(.-x p) (.-y p) (.-z p)]
                            (:config ctx)))))

(defn- pick-piece-id! [ctx ^js e pid]
  (let [^js canvas (:canvas ctx)
        bpt (raycast-plane ctx e (:elevation/dragging (:config ctx)))
        center (piece-board-center ctx pid)
        off (if (and bpt center)
              (geom/clamp-drag-offset [(- (first center) (first bpt))
                                       (- (second center) (second bpt))] 180.0)
              [0.0 0.0])
        pick-pt (if bpt
                  [(+ (first bpt) (first off)) (+ (second bpt) (second off))]
                  center)]
    (.preventDefault e)
    (reset! (:drag-pointer ctx) (.-pointerId e))
    (reset! (:drag-offset ctx) off)
    (set! (.-cursor (.-style canvas)) "grabbing")
    (try (.setPointerCapture canvas (.-pointerId e)) (catch :default _))
    (when (and pick-pt (:on-pick (:callbacks ctx)))
      ((:on-pick (:callbacks ctx)) pid pick-pt))))

(defn- click-board-slot! [ctx ^js e]
  (when-let [bpt (raycast-plane ctx e 0.0)]
    (when-let [slot (geom/nearest-slot-id (:manifest ctx) bpt)]
      (.preventDefault e)
      (when-let [cb (:on-slot-click (:callbacks ctx))]
        (cb slot)))))

(defn- primary-pointer-event? [^js e]
  (or (nil? (.-button e)) (zero? (.-button e))))

(defn- cancel-drag!
  ([ctx] (cancel-drag! ctx nil))
  ([ctx ^js e]
   (when-let [pid @(:drag-pointer ctx)]
     (let [eid (when e (.-pointerId e))]
       (when (or (nil? eid) (= eid pid))
         (release-drag-pointer! ctx pid)
         (let [cbs (:callbacks ctx)]
           (when-let [cb (or (:on-cancel cbs) (:on-drop cbs))]
             (cb))))))))

(defn- handle-pointer-down! [ctx ^js e]
  (when (and (not @(:disposed? ctx))
             (nil? @(:drag-pointer ctx))
             (primary-pointer-event? e))
    (if-let [pid (find-movable-piece-id ctx e)]
      (pick-piece-id! ctx e pid)
      (if (:puzzle/selected-id @(:state ctx))
        (click-board-slot! ctx e)
        (when-let [placed-id (hit-piece-id ctx e true)]
          (when-let [cb (:on-placed-click (:callbacks ctx))]
            (cb placed-id)))))))

(defn- handle-drag-move! [ctx ^js e]
  (when (and (not @(:disposed? ctx))
             (some? @(:drag-pointer ctx))
             (= (.-pointerId e) @(:drag-pointer ctx)))
    (when-let [bpt (raycast-plane ctx e (:elevation/dragging (:config ctx)))]
      (let [[ox oy] @(:drag-offset ctx)
            adj [(+ (first bpt) ox) (+ (second bpt) oy)]]
        (when-let [cb (:on-move (:callbacks ctx))]
          (cb adj))))))

(defn- handle-hover-move! [ctx ^js e]
  (when (and (not @(:disposed? ctx)) (nil? @(:drag-pointer ctx)))
    (let [^js style (.-style (:canvas ctx))
          cursor (cond
                   (find-movable-piece-id ctx e) "grab"
                   (or (:puzzle/selected-id @(:state ctx))
                       (hit-piece-id ctx e true)) "pointer"
                   :else "default")]
      (when (not= cursor (.-cursor style))
        (set! (.-cursor style) cursor)))))

(defn- handle-pointer-up! [ctx ^js e]
  (when-not @(:disposed? ctx)
    (when-let [pid @(:drag-pointer ctx)]
      (let [eid (when e (.-pointerId e))]
        (when (or (nil? eid) (= eid pid))
          (release-drag-pointer! ctx pid)
          (when-let [cb (:on-drop (:callbacks ctx))]
            (cb)))))))

(defn- handle-context-lost! [ctx ^js e]
  (when-not @(:disposed? ctx)
    (let [^js canvas (:canvas ctx)]
      (.preventDefault e)
      (cancel-drag! ctx)
      (reset! (:context-lost? ctx) true)
      (.setAttribute canvas "data-webgl-ready" "false")
      (when-let [id @(:raf-id ctx)]
        (js/cancelAnimationFrame id)
        (reset! (:raf-id ctx) nil))
      (when-let [cb (:on-context-lost (:callbacks ctx))]
        (cb)))))

(defn- handle-context-restored! [ctx _]
  (when-not @(:disposed? ctx)
    (let [^js canvas (:canvas ctx)]
      (reset! (:context-lost? ctx) false)
      (doseq [^js tex (:textures ctx)]
        (when tex (set! (.-needsUpdate tex) true)))
      (render-now! ctx)
      (when @(:tex-ready? ctx)
        (.setAttribute canvas "data-webgl-ready" "true")))))

(defn- attach-listeners! [ctx]
  (let [^js canvas (:canvas ctx)
        pairs [["pointerdown" #(handle-pointer-down! ctx %)]
               ["pointermove" #(handle-hover-move! ctx %)]
               ["pointerup" #(handle-pointer-up! ctx %)]
               ["pointercancel" #(cancel-drag! ctx %)]
               ["lostpointercapture" #(cancel-drag! ctx %)]
               ["webglcontextlost" #(handle-context-lost! ctx %)]
               ["webglcontextrestored" #(handle-context-restored! ctx %)]]]
    (doseq [[ev handler] pairs]
      (.addEventListener canvas ev handler))
    pairs))

(defn- attach-win-listeners! [ctx]
  (when (exists? js/window)
    (let [pairs [["pointermove" #(handle-drag-move! ctx %)]
                 ["pointerup" #(handle-pointer-up! ctx %)]
                 ["pointercancel" #(cancel-drag! ctx %)]
                 ["blur" (fn [_] (cancel-drag! ctx))]]]
      (doseq [[ev handler] pairs]
        (.addEventListener js/window ev handler))
      pairs)))

(defn- handle-resize! [ctx]
  (when-not @(:disposed? ctx)
    (let [^js renderer (:renderer ctx)
          ^js camera (:camera ctx)
          [w h] (host-dimensions (:host-el ctx))
          aspect (/ (double w) (double (max 1 h)))]
      (.setSize renderer w h false)
      (apply-camera! camera @(:camera-preset ctx) aspect
                     (all-placed? @(:state ctx)))
      (if (reduced-motion?)
        (render-now! ctx)
        (schedule-render! ctx)))))

(defn- attach-resize-observer! [ctx]
  (when (exists? js/ResizeObserver)
    (let [^js host-el (:host-el ctx)
          ^js ro (js/ResizeObserver. (fn [_] (handle-resize! ctx)))]
      (.observe ro host-el)
      ro)))

(defn- dispose-resources! [ctx]
  (doseq [^js obj @(:disposables ctx)]
    (when (and obj (fn? (.-dispose obj))) (.dispose obj)))
  (doseq [[_ ^js mat] (:materials ctx)]
    (when (and mat (fn? (.-dispose mat))) (.dispose mat)))
  (doseq [^js tex (:textures ctx)]
    (when (and tex (fn? (.-dispose tex))) (.dispose tex)))
  (when-let [^js k (:key (:lights ctx))]
    (when-let [^js shadow (.-shadow k)]
      (when-let [^js sm (.-map shadow)]
        (.dispose sm)))))

(defn- remove-listeners! [ctx]
  (let [^js canvas (:canvas ctx)]
    (doseq [[ev handler] (:listeners ctx)]
      (.removeEventListener canvas ev handler))
    (when (exists? js/window)
      (doseq [[ev handler] (:win-listeners ctx)]
        (.removeEventListener js/window ev handler)))))

(defn- dispose-ctx! [ctx]
  (when-not @(:disposed? ctx)
    (cancel-drag! ctx)
    (reset! (:disposed? ctx) true)
    (when-let [id @(:raf-id ctx)]
      (js/cancelAnimationFrame id)
      (reset! (:raf-id ctx) nil))
    (when-let [^js ro (:resize-observer ctx)] (.disconnect ro))
    (let [^js canvas (:canvas ctx)
          ^js renderer (:renderer ctx)
          ^js host-el (:host-el ctx)]
      (.setAttribute canvas "data-webgl-ready" "false")
      (remove-listeners! ctx)
      (dispose-resources! ctx)
      (.dispose renderer)
      (when (= (.-parentNode canvas) host-el)
        (.removeChild host-el canvas)))))

(defn- make-scene-objects [^js renderer manifest opts cfg disposables]
  (let [^js scene (three/Scene.)
        board (:puzzle/board manifest)
        url (or (:board-image-url opts) (:board/image-url board))
        wood-tex (mesh3d/make-wood-texture renderer (:board/table-hex board))
        board-tex (mesh3d/make-board-texture! renderer url
                                              (:on-texture-ready opts)
                                              (:on-texture-error opts))
        mats (mesh3d/make-materials board board-tex wood-tex)
        lights (mesh3d/add-studio-lights! scene)
        table-info (mesh3d/build-table-and-board! scene mats cfg disposables)
        meshes (mesh3d/build-piece-meshes! scene manifest mats cfg disposables)
        split-grp (mesh3d/build-split-tree-group! scene manifest cfg
                                                  disposables)]
    (set! (.-background scene) (three/Color. (or (:board/table-hex board)
                                                 "#9e6f41")))
    {:scene scene :materials mats :textures [board-tex wood-tex]
     :lights lights :ghost-mesh (:ghost-mesh table-info)
     :piece-meshes meshes :split-group split-grp}))

(defn- mark-webgl-ready! [ctx]
  (when (and (not @(:disposed? ctx)) (not @(:context-lost? ctx)))
    (let [^js top-mat (:top (:materials ctx))
          ^js ghost-mat (:ghost (:materials ctx))
          ^js canvas (:canvas ctx)]
      (set! (.-needsUpdate top-mat) true)
      (set! (.-needsUpdate ghost-mat) true)
      (render-now! ctx)
      (.setAttribute canvas "data-webgl-ready" "true"))))

(defn- mark-webgl-error! [ctx]
  (when-not @(:disposed? ctx)
    (let [^js canvas (:canvas ctx)]
      (.setAttribute canvas "data-webgl-ready" "false"))))

(defn- build-base-ctx [^js host-el opts]
  (let [cfg (geom/merge-config (:config opts))
        init-state (:state opts)
        preset (or (:puzzle/camera-preset init-state) :angled)
        [w h] (host-dimensions host-el)
        ^js renderer (create-renderer)
        ^js camera (three/PerspectiveCamera. 42.0 (/ (double w) (max 1.0 h))
                                             0.1 200.0)]
    {:host-el host-el :renderer renderer :canvas (.-domElement renderer)
     :camera camera :manifest (:manifest opts) :config cfg
     :disposables (atom []) :callbacks opts :state (atom init-state)
     :camera-preset (atom preset) :disposed? (atom false)
     :context-lost? (atom false) :tex-ready? (atom false)
     :raf-id (atom nil) :drag-pointer (atom nil) :drag-offset (atom [0.0 0.0])
     :raycaster (three/Raycaster.) :ndc (three/Vector2.)
     :drag-plane (three/Plane.) :hit-vec (three/Vector3.)}))

(defn- setup-dom-and-camera! [ctx]
  (let [^js host-el (:host-el ctx)
        ^js canvas (:canvas ctx)
        ^js renderer (:renderer ctx)
        ^js camera (:camera ctx)
        [w h] (host-dimensions host-el)
        preset @(:camera-preset ctx)]
    (configure-canvas! canvas preset)
    (.setSize renderer w h false)
    (apply-camera! camera preset (/ (double w) (double (max 1 h)))
                   (all-placed? @(:state ctx)))
    (.appendChild host-el canvas)
    (assoc ctx
           :listeners (attach-listeners! ctx)
           :win-listeners (attach-win-listeners! ctx)
           :resize-observer (attach-resize-observer! ctx))))

(defn- texture-callbacks [base ctx-box]
  {:on-texture-ready
   (fn [_]
     (when-not @(:disposed? base)
       (reset! (:tex-ready? base) true)
       (when-let [c @ctx-box] (mark-webgl-ready! c))))
   :on-texture-error
   (fn [_]
     (when-not @(:disposed? base)
       (reset! (:tex-ready? base) false)
       (when-let [c @ctx-box] (mark-webgl-error! c))))})

(defn mount!
  "Mount Three.js 3D puzzle renderer into host-el."
  [^js host-el opts]
  (let [base (build-base-ctx host-el opts)
        ctx-box (atom nil)
        tex-opts (merge opts (texture-callbacks base ctx-box))
        objs (make-scene-objects (:renderer base) (:manifest base) tex-opts
                                 (:config base) (:disposables base))
        ctx (setup-dom-and-camera! (merge base objs))]
    (reset! ctx-box ctx)
    (when-let [s (:state opts)] (sync-state! ctx s))
    (when @(:tex-ready? base) (mark-webgl-ready! ctx))
    {:sync! #(sync-state! ctx %)
     :set-camera-preset! #(set-camera-preset-impl! ctx %)
     :dispose! #(dispose-ctx! ctx)}))
