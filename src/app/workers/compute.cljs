(ns app.workers.compute
  "Dedicated Web Worker offloading EDN pack parsing, strict Malli/semantic
   validation, and diagnostics JSON serialization off the main UI thread."
  (:require [cljs-worker.server :as ws]
            [cljs.reader :as reader]
            [learning.cli :as cli]))

(def edn-codec
  {:encode pr-str
   :decode reader/read-string})

(defn- stringify-key [k]
  (if (keyword? k)
    (if-let [ns-part (namespace k)]
      (str ns-part "/" (name k))
      (name k))
    (str k)))

(defn preserve-ns-keys [value]
  (cond
    (map? value)
    (into {}
          (map (fn [[k v]] [(stringify-key k) (preserve-ns-keys v)]))
          value)
    (vector? value) (mapv preserve-ns-keys value)
    (set? value) (mapv preserve-ns-keys value)
    (sequential? value) (mapv preserve-ns-keys value)
    (keyword? value) (stringify-key value)
    :else value))

(defn parse-and-validate-pack [edn-text strict?]
  (let [pack (reader/read-string edn-text)
        errors (cli/validation-errors pack {:strict? (boolean strict?)})]
    (if (seq errors)
      {:ok? false :errors (vec errors)}
      {:ok? true :pack pack})))

(defn- handle-load-pack [{:keys [url strict?]} _ctx]
  (-> (js/fetch url)
      (.then (fn [response]
               (if (.-ok response)
                 (.text response)
                 (throw (js/Error. (str "Pack HTTP " (.-status response)))))))
      (.then #(parse-and-validate-pack % strict?))))

(defn- handle-export-json [snapshot _ctx]
  {:json (js/JSON.stringify (clj->js (preserve-ns-keys snapshot)) nil 2)})

(defn ^:export init []
  (ws/serve-worker!
   {:codec edn-codec
    :ready-op :compute/ready
    :ops {:pack/load-and-validate handle-load-pack
          :diagnostics/export-json handle-export-json}}))

(when (and (exists? js/self) (not (exists? js/document)))
  (init))
