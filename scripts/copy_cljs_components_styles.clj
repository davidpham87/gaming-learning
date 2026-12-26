(ns copy-cljs-components-styles
  (:require [clojure.java.io :as io]))

(def styles
  ["tokens.css"
   "semantic.css"
   "semantic_layout.css"
   "semantic_controls.css"
   "semantic_forms_overlays.css"
   "semantic_widgets.css"
   "semantic_data_ux.css"])

(defn copy-style [output-dir style]
  (let [resource (io/resource (str "cljs_components/" style))]
    (when-not resource
      (throw (ex-info "Missing cljs-components stylesheet"
                      {:style style})))
    (let [output (io/file output-dir style)]
      (io/make-parents output)
      (with-open [input (io/input-stream resource)]
        (io/copy input output)))))

(defn -main [& [output-dir]]
  (let [target (or output-dir "docs/assets/cljs-components")]
    (doseq [style styles]
      (copy-style target style))))
