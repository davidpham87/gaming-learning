(ns app.animation
  (:require ["three" :as three]
            [learning.animation :as model]
            [reagent.core :as r]))

(defn- star-geometry [options]
  (let [shape (three/Shape.)
        points (:points options)
        outer (:outer-radius options)
        inner (:inner-radius options)]
    (dotimes [index (* 2 points)]
      (let [angle (- (/ (* index js/Math.PI) points) (/ js/Math.PI 2))
            radius (if (even? index) outer inner)
            x (* radius (js/Math.cos angle))
            y (* radius (js/Math.sin angle))]
        (if (zero? index)
          (.moveTo shape x y)
          (.lineTo shape x y))))
    (.closePath shape)
    (doto (three/ExtrudeGeometry. shape
                                  #js {:depth (or (:depth options) 0.12)
                                       :bevelEnabled false})
      (.center))))

(defn- build-geometry [descriptor]
  (let [options (:geometry descriptor)]
    (case (:shape descriptor)
      :box (three/BoxGeometry. (nth (:size options) 0)
                               (nth (:size options) 1)
                               (nth (:size options) 2))
      :sphere (three/SphereGeometry. (:radius options)
                                     (or (:width-segments options) 16)
                                     (or (:height-segments options) 12))
      :cylinder (three/CylinderGeometry. (:radius-top options)
                                         (:radius-bottom options)
                                         (:height options)
                                         (or (:radial-segments options) 16))
      :cone (if (pos? (or (:radius-top options) 0))
              (three/CylinderGeometry. (:radius-top options)
                                       (:radius-bottom options)
                                       (:height options)
                                       (or (:radial-segments options) 16))
              (three/ConeGeometry. (:radius-bottom options)
                                   (:height options)
                                   (or (:radial-segments options) 16)))
      :torus (three/TorusGeometry. (:radius options)
                                   (:tube options)
                                   (or (:radial-segments options) 8)
                                   (or (:tubular-segments options) 24)
                                   (or (:arc options) (* 2 js/Math.PI)))
      :octahedron (three/OctahedronGeometry. (:radius options)
                                             (or (:detail options) 0))
      :plane (three/PlaneGeometry. (nth (:size options) 0)
                                   (nth (:size options) 1))
      :circle (three/CircleGeometry. (:radius options)
                                     (or (:segments options) 32))
      :star (star-geometry options)
      (throw (js/Error. (str "Unsupported animation shape " (:shape descriptor)))))))

(defn- build-material [descriptor]
  (three/MeshStandardMaterial.
   #js {:color (:color descriptor)
        :opacity (or (:opacity descriptor) 1)
        :transparent (contains? descriptor :opacity)
        :metalness (or (:metalness descriptor) 0)
        :roughness (or (:roughness descriptor) 0.72)
        :flatShading (contains? #{:cone :octahedron :star} (:shape descriptor))
        :side (if (contains? #{:plane :circle :star} (:shape descriptor))
                three/DoubleSide
                three/FrontSide)}))

(declare build-node)

(defn- build-children [descriptor]
  (mapv build-node (:children descriptor)))

(defn- build-node [descriptor]
  (let [group? (= :group (:shape descriptor))
        object (if group?
                 (three/Group.)
                 (three/Mesh. (build-geometry descriptor)
                              (build-material descriptor)))
        children (build-children descriptor)]
    (doseq [child children]
      (.add object (:object child)))
    {:object object :descriptor descriptor :children children}))

(defn- set-vector! [target values]
  (.set target (nth values 0) (nth values 1) (nth values 2)))

(defn- apply-transform! [node duration-ms time-ms]
  (let [{:keys [object descriptor children]} node
        transform (model/transform-at descriptor duration-ms time-ms)]
    (set-vector! (.-position object) (:position transform))
    (set-vector! (.-rotation object) (:rotation transform))
    (set-vector! (.-scale object) (:scale transform))
    (doseq [child children]
      (apply-transform! child duration-ms time-ms))))

(defn- dispose-node! [node]
  (let [^js object (:object node)
        ^js geometry (.-geometry object)
        ^js material (.-material object)]
    (when geometry (.dispose geometry))
    (when material
      (if (array? material)
        (doseq [^js entry material] (.dispose entry))
        (.dispose material)))
    (doseq [child (:children node)]
      (dispose-node! child))))

(defn- setup-scene [descriptor transparent?]
  (let [scene (three/Scene.)
        light (three/DirectionalLight. "#ffffff" 2.4)]
    (when-not transparent?
      (set! (.-background scene) (three/Color. (:background descriptor))))
    (.add scene (three/AmbientLight. "#ffffff" 1.65))
    (.set (.-position light) 4 6 8)
    (.add scene light)
    scene))

(defn- setup-camera [descriptor]
  (let [camera (three/PerspectiveCamera. 38 1 0.1 100)
        look (:camera-look-at descriptor)]
    (set-vector! (.-position camera) (:camera-position descriptor))
    (.lookAt camera (three/Vector3. (nth look 0) (nth look 1) (nth look 2)))
    camera))

(defn- render-pos! [^js renderer scene camera nodes duration-ms last-pos pos]
  (when (not= pos @last-pos)
    (reset! last-pos pos)
    (let [time-ms (* (model/playback-phase pos) duration-ms)]
      (doseq [node nodes]
        (apply-transform! node duration-ms time-ms))
      (.render renderer scene camera))))

(defn- render-idle! [^js renderer scene camera nodes duration-ms elapsed-ms]
  (let [t (/ elapsed-ms 1000.0)
        bob (* 0.06 (js/Math.sin (* t 2.1)))
        sway (* 0.16 (js/Math.sin (* t 1.1)))]
    (doseq [node nodes]
      (apply-transform! node duration-ms 0)
      (let [^js obj (:object node)]
        (set! (.-y (.-position obj)) (+ (.-y (.-position obj)) bob))
        (set! (.-y (.-rotation obj)) (+ (.-y (.-rotation obj)) sway))))
    (.render renderer scene camera)))

(defn create-runtime!
  ([container descriptor clock on-error]
   (create-runtime! container descriptor clock on-error {}))
  ([container descriptor clock on-error
    {:keys [subscribe transparent?] :as opts}]
   (let [renderer (three/WebGLRenderer. #js {:antialias true
                                             :alpha (boolean transparent?)
                                             :powerPreference "low-power"})
         scene (setup-scene descriptor transparent?)
         camera (setup-camera descriptor)
         duration-ms (:duration-ms descriptor)
         nodes (mapv build-node (:objects descriptor))
         frame (atom nil)
         disposed? (atom false)
         paused? (atom false)
         last-pos (atom ::unset)
         idle-start (atom nil)
         canvas (.-domElement renderer)
         render! #(render-pos! renderer scene camera nodes duration-ms
                               last-pos %)
         resize! (fn []
                   (let [w (max 1 (or (.-clientWidth container) 160))
                         h (max 1 (or (.-clientHeight container) 160))]
                     (set! (.-aspect camera) (/ w h))
                     (.updateProjectionMatrix camera)
                     (.setSize renderer w h false)
                     (reset! last-pos ::unset)
                     (render! (clock))))
         stop! (fn []
                 (when (some? @frame)
                   (js/cancelAnimationFrame @frame)
                   (reset! frame nil)))
         animate (atom nil)
         cue-id (atom nil)
         schedule! (fn []
                     (when (and (not @disposed?) (not @paused?) (nil? @frame))
                       (reset! frame (js/requestAnimationFrame @animate))))
         update-cue! (fn [pos]
                       (when-let [on-cue (:on-cue opts)]
                         (let [next-cue (:cue/id
                                         (model/active-cue
                                          (:tracks opts) (:current-ms pos)))]
                           (when (not= next-cue @cue-id)
                             (reset! cue-id next-cue)
                             (on-cue next-cue)))))
         observer (when (exists? js/ResizeObserver)
                    (doto (js/ResizeObserver. (fn [_] (resize!)))
                      (.observe container)))
         unsub (atom nil)
         cleanup-events! (fn []
                           (when-let [u @unsub] (u) (reset! unsub nil))
                           (when observer (.disconnect observer)))
         ctx-lost (fn [event]
                    (.preventDefault event)
                    (reset! disposed? true)
                    (stop!)
                    (cleanup-events!)
                    (when (identical? container (.-parentNode canvas))
                      (.removeChild container canvas))
                    (on-error))]
     (when subscribe
       (reset! unsub
               (subscribe (fn [event]
                            (if (= :start event)
                              (schedule!)
                              (do (reset! idle-start nil)
                                  (schedule!)))))))
     (doseq [node nodes] (.add scene (:object node)))
     (.setPixelRatio renderer (min 2 (or (.-devicePixelRatio js/window) 1)))
     (.appendChild container canvas)
     (.addEventListener canvas "webglcontextlost" ctx-lost)
     (reset! animate
             (fn [ts]
               (reset! frame nil)
               (when (and (not @disposed?) (not @paused?))
                 (if-let [pos (clock)]
                   (do (reset! idle-start nil)
                       (render! pos)
                       (update-cue! pos)
                       (schedule!))
                   (let [t0 (or @idle-start (reset! idle-start ts))]
                     (update-cue! nil)
                     (render-idle! renderer scene camera nodes
                                   duration-ms (- ts t0))
                     (schedule!))))))
     (resize!)
     (schedule!)
     {:start! (fn []
                (when-not @disposed?
                  (reset! paused? false)
                  (resize!)
                  (when (or (some? (clock)) (nil? subscribe))
                    (schedule!))))
      :stop! (fn []
               (reset! paused? true)
               (stop!)
               (update-cue! nil))
      :dispose! (fn []
                  (when-not @disposed?
                    (reset! disposed? true)
                    (stop!)
                    (cleanup-events!)
                    (.removeEventListener canvas "webglcontextlost" ctx-lost)
                    (doseq [node nodes] (dispose-node! node))
                    (.dispose renderer)
                    (when (identical? container (.-parentNode canvas))
                      (.removeChild container canvas))))})))

(defn- reduced-motion? []
  (and (exists? js/window) (fn? (.-matchMedia js/window))
       (.-matches (.matchMedia js/window "(prefers-reduced-motion: reduce)"))))

(defn view [props]
  (r/with-let [container (atom nil)
               runtime (atom nil)
               media-listener (atom nil)
               mount-fn (atom nil)
               failed? (r/atom false)
               active-cue (r/atom nil)
               stop! #(when-let [v @runtime] ((:stop! v)))
               cleanup! (fn []
                          (when-let [[q l] @media-listener]
                            (if (fn? (.-removeEventListener q))
                              (.removeEventListener q "change" l)
                              (.removeListener q l)))
                          (reset! media-listener nil)
                          (when-let [v @runtime] ((:dispose! v)))
                          (reset! runtime nil))
               watch-motion! (fn []
                               (when (and @container (nil? @media-listener)
                                          (exists? js/window)
                                          (fn? (.-matchMedia js/window)))
                                 (let [q (.matchMedia
                                          js/window
                                          "(prefers-reduced-motion: reduce)")
                                       l #(if (.-matches %)
                                            (stop!)
                                            (when-let [m @mount-fn] (m)))]
                                   (if (fn? (.-addEventListener q))
                                     (.addEventListener q "change" l)
                                     (.addListener q l))
                                   (reset! media-listener [q l]))))
               mount! (fn []
                        (watch-motion!)
                        (when (and @container
                                   (:animation/scene (:asset props))
                                   (not @failed?)
                                   (not (reduced-motion?)))
                          (if-let [v @runtime]
                            ((:start! v))
                            (try
                              (let [opts {:subscribe (:subscribe props)
                                          :transparent? (:transparent? props)
                                          :tracks (:tracks props)
                                          :on-cue #(reset! active-cue %)}
                                    v (create-runtime!
                                       @container
                                       (:animation/scene (:asset props))
                                       (:clock props)
                                       #(reset! failed? true)
                                       opts)]
                                (reset! runtime v))
                              (catch :default _
                                (reset! failed? true))))))
               ref! (fn [el]
                      (reset! container el)
                      (if el (mount!) (cleanup!)))]
    (reset! mount-fn mount!)
    [:figure.word-animation
     {:class (when @failed? "word-animation-unavailable")
      :data-animation-id (when (not= :mascot (get-in props [:asset :asset/role]))
                           (get-in props [:asset :asset/id]))
      :data-mascot-id (when (= :mascot (get-in props [:asset :asset/role]))
                        (get-in props [:asset :asset/id]))
      :data-active-cue @active-cue}
     [:div.word-animation-canvas {:ref ref! :aria-hidden "true"}]
     (if-let [uri (:fallback-uri props)]
       [:img.word-animation-fallback {:src uri :alt "" :draggable "false"}]
       [:span.word-animation-fallback {:role "img" :aria-label (:word props)}
        (:word props)])
     [:figcaption (:word props)]]
    (finally (cleanup!))))
