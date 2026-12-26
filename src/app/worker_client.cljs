(ns app.worker-client
  "Thin browser client wrapping cljs-worker.browser with an EDN codec and
   graceful main-thread fallback when Web Workers are unavailable."
  (:require [cljs-worker.browser :as wb]
            [cljs.reader :as reader]))

(def worker-rel-url "./assets/js/worker/compute-worker.js")

(def edn-codec
  {:encode pr-str
   :decode reader/read-string})

(defonce worker-handle (atom nil))

(defn supported? []
  (and (exists? js/Worker)
       (exists? js/document)
       (fn? js/Worker)))

(defn ensure-worker! []
  (when (supported?)
    (or @worker-handle
        (try
          (let [url (wb/resolve-asset-url worker-rel-url)
                h (wb/spawn-worker!
                   {:worker/id :compute
                    :worker/source {:source/type :url :source/url url}
                    :worker/codec edn-codec})]
            (reset! worker-handle h)
            h)
          (catch :default _ nil)))))

(defn terminate! []
  (when-let [h @worker-handle]
    (reset! worker-handle nil)
    (wb/terminate! h)))

(defn request!
  "Sends an RPC request to the compute worker, returning a JS Promise of
   the reply payload. Rejects when workers are unsupported or fail."
  ([op payload] (request! op payload 15000))
  ([op payload timeout-ms]
   (if-let [h (ensure-worker!)]
     (js/Promise.
      (fn [resolve reject]
        (wb/send! h {:op op
                     :payload payload
                     :timeout-ms timeout-ms
                     :on-success #(resolve (:msg/payload %))
                     :on-error #(let [err (:msg/payload %)]
                                  (reject
                                   (js/Error.
                                    (if (map? err)
                                      (or (:error/message err) (pr-str err))
                                      (str err)))))})))
     (js/Promise.reject (js/Error. "Web Worker unavailable")))))

(defn load-and-validate-pack! [rel-url strict?]
  (let [abs-url (wb/resolve-asset-url rel-url)]
    (request! :pack/load-and-validate {:url abs-url :strict? strict?})))

(defn export-diagnostics-json! [snapshot]
  (-> (request! :diagnostics/export-json snapshot)
      (.then :json)))
