(ns app.views.mascot
  (:require [app.animation :as animation]
            [app.audio :as audio]))

(def buddy-scene
  {:version 1
   :duration-ms 3000
   :background "#fef3c7"
   :camera-position [0 0.4 4.2]
   :camera-look-at [0 0.1 0]
   :objects
   [{:shape :group
     :position [0 0 0]
     :children
     [{:shape :sphere
       :color "#60a5fa"
       :geometry {:radius 0.85 :width-segments 18 :height-segments 14}
       :position [0 -0.1 0]}
      {:shape :cone
       :color "#f59e0b"
       :geometry {:radius-bottom 0.55 :height 0.7 :radial-segments 16}
       :position [0 0.95 0]}
      {:shape :star
       :color "#fde047"
       :geometry {:points 5 :outer-radius 0.32 :inner-radius 0.14 :depth 0.1}
       :position [0 -0.05 0.82]}]}]})

(def buddy-asset
  {:asset/id "mascot-buddy"
   :asset/kind :animation
   :asset/role :mascot
   :duration-ms 3000
   :animation/scene buddy-scene})

(defn mascot-badge []
  [:div.mascot-badge {:aria-hidden "true"}
   [animation/view {:asset buddy-asset
                    :word "🌟"
                    :clock (constantly nil)
                    :subscribe audio/add-listener!
                    :transparent? true}]])
