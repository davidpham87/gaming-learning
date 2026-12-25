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

(defn create-runtime! [container descriptor clock on-error]
  (let [renderer (three/WebGLRenderer. #js {:antialias true
                                            :alpha false
                                            :powerPreference "low-power"})
        scene (three/Scene.)
        camera (three/PerspectiveCamera. 38 1 0.1 100)
        duration-ms (:duration-ms descriptor)
        nodes (mapv build-node (:objects descriptor))
        frame (atom nil)
        disposed? (atom false)
        last-position (atom ::unset)
        canvas (.-domElement renderer)
        resize! (fn []
                  (let [width (max 1 (or (.-clientWidth container) 160))
                        height (max 1 (or (.-clientHeight container) 160))]
                    (set! (.-aspect camera) (/ width height))
                    (.updateProjectionMatrix camera)
                    (.setSize renderer width height false)))
        render-position! (fn [position]
                           (when (not= position @last-position)
                             (reset! last-position position)
                             (let [phase (model/playback-phase position)
                                   time-ms (* phase duration-ms)]
                               (doseq [node nodes]
                                 (apply-transform! node duration-ms time-ms))
                               (.render renderer scene camera))))
        stop! (fn []
                (when (some? @frame)
                  (js/cancelAnimationFrame @frame)
                  (reset! frame nil)))
        animate (atom nil)
        observer (atom nil)
        context-listener (fn [event]
                           (.preventDefault event)
                           (stop!)
                           (when (identical? container (.-parentNode canvas))
                             (.removeChild container canvas))
                           (on-error))]
    (set! (.-background scene) (three/Color. (:background descriptor)))
    (.add scene (three/AmbientLight. "#ffffff" 1.65))
    (let [light (three/DirectionalLight. "#ffffff" 2.4)]
      (.set (.-position light) 4 6 8)
      (.add scene light))
    (doseq [node nodes]
      (.add scene (:object node)))
    (set-vector! (.-position camera) (:camera-position descriptor))
    (.lookAt camera (three/Vector3. (nth (:camera-look-at descriptor) 0)
                                    (nth (:camera-look-at descriptor) 1)
                                    (nth (:camera-look-at descriptor) 2)))
    (.setPixelRatio renderer (min 2 (or (.-devicePixelRatio js/window) 1)))
    (.appendChild container canvas)
    (.addEventListener canvas "webglcontextlost" context-listener)
    (reset! animate
            (fn [time]
              (when-not @disposed?
                (render-position! (clock))
                (reset! frame (js/requestAnimationFrame @animate)))))
    (when (exists? js/ResizeObserver)
      (let [value (js/ResizeObserver. (fn [_] (resize!)))]
        (.observe value container)
        (reset! observer value)))
    (resize!)
    (render-position! (clock))
    {:start! (fn []
               (when (and (not @disposed?) (nil? @frame))
                 (reset! last-position ::unset)
                 (resize!)
                 (render-position! (clock))
                 (reset! frame (js/requestAnimationFrame @animate))))
     :stop! stop!
     :dispose! (fn []
                 (when-not @disposed?
                   (reset! disposed? true)
                   (stop!)
                   (when-let [value @observer] (.disconnect value))
                   (.removeEventListener canvas "webglcontextlost" context-listener)
                   (doseq [node nodes] (dispose-node! node))
                   (.dispose renderer)
                   (when (identical? container (.-parentNode canvas))
                     (.removeChild container canvas))))}))

(defn- reduced-motion? []
  (and (exists? js/window) (fn? (.-matchMedia js/window))
       (.-matches (.matchMedia js/window "(prefers-reduced-motion: reduce)"))))

(defn view [props]
  (r/with-let [container (atom nil)
               runtime (atom nil)
               media-listener (atom nil)
               mount-fn (atom nil)
               failed? (r/atom false)
               stop! (fn []
                       (when-let [value @runtime]
                         ((:stop! value))))
               cleanup! (fn []
                          (when-let [[query listener] @media-listener]
                            (if (fn? (.-removeEventListener query))
                              (.removeEventListener query "change" listener)
                              (.removeListener query listener)))
                          (reset! media-listener nil)
                          (when-let [value @runtime]
                            ((:dispose! value)))
                          (reset! runtime nil))
               mount! (fn []
                        (when (and @container (nil? @media-listener)
                                   (exists? js/window) (fn? (.-matchMedia js/window)))
                          (let [query (.matchMedia js/window "(prefers-reduced-motion: reduce)")
                                listener (fn [event]
                                           (if (.-matches event)
                                             (stop!)
                                             (when-let [mount @mount-fn]
                                               (mount))))]
                            (if (fn? (.-addEventListener query))
                              (.addEventListener query "change" listener)
                              (.addListener query listener))
                            (reset! media-listener [query listener])))
                        (when (and @container
                                   (:animation/scene (:asset props))
                                   (not @failed?)
                                   (not (reduced-motion?)))
                          (if-let [value @runtime]
                            ((:start! value))
                            (try
                              (let [value (create-runtime!
                                           @container (:animation/scene (:asset props))
                                           (:clock props) #(reset! failed? true))]
                                (reset! runtime value)
                                ((:start! value)))
                              (catch :default _
                                (reset! failed? true))))))
               ref! (fn [element]
                      (reset! container element)
                      (if element
                        (mount!)
                        (cleanup!)))]
    (reset! mount-fn mount!)
    [:figure.word-animation
     {:class (when @failed? "word-animation-unavailable")
      :data-animation-id (get-in props [:asset :asset/id])}
     [:div.word-animation-canvas {:ref ref! :aria-hidden "true"}]
     (if-let [uri (:fallback-uri props)]
       [:img.word-animation-fallback {:src uri :alt "" :draggable "false"}]
       [:span.word-animation-fallback {:role "img" :aria-label (:word props)}
        (:word props)])
     [:figcaption (:word props)]]
    (finally (cleanup!))))
