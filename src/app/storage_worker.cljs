(ns app.storage-worker
  "OPFS SQLite WASM Web Worker adapter built on cljs-worker.browser's
   shallow JS codec for @sqlite.org/sqlite-wasm sqlite3-worker1.mjs."
  (:require [cljs-worker.browser :as wb]))

(def worker-rel-url "./assets/js/sqlite/sqlite3-worker1.mjs")
(def opfs-filename "file:gaming-learning.sqlite3?vfs=opfs")

(defn opfs-supported? []
  (boolean
   (and (exists? js/Worker)
        (exists? js/document)
        (true? (.-crossOriginIsolated js/globalThis))
        (exists? js/navigator)
        (.-storage js/navigator)
        (fn? (.-getDirectory (.-storage js/navigator))))))

(defn- to-wire-msg [{:msg/keys [id op payload]}]
  (let [msg #js {"type" (name op)
                 "messageId" id}]
    (when-let [db-id (:db-id payload)]
      (aset msg "dbId" db-id))
    (when-let [args (:args payload)]
      (aset msg "args" (clj->js args)))
    msg))

(defn- from-wire-msg [^js raw]
  (let [t (.-type raw)
        mid (.-messageId raw)
        kind (cond
               (= "error" t) :error
               (some? mid) :reply
               :else :event)]
    {:msg/op (keyword "sqlite" (or t "event"))
     :msg/kind kind
     :msg/reply-to mid
     :msg/payload raw
     :msg/done? (not= kind :event)}))

(def sqlite-codec
  (wb/make-shallow-js-codec
   {:to-wire to-wire-msg
    :from-wire from-wire-msg}))

(defn send-op! [handle op payload]
  (js/Promise.
   (fn [resolve reject]
     (wb/send! handle
               {:op op
                :payload payload
                :timeout-ms 15000
                :on-success #(resolve (:msg/payload %))
                :on-error #(let [raw (:msg/payload %)
                                 res (and raw (aget raw "result"))]
                             (reject
                              (js/Error.
                               (or (and res (aget res "message"))
                                   (str raw)))))}))))

(defn- await-ready! [handle ready-state]
  (js/Promise.
   (fn [resolve reject]
     (let [timer (js/setTimeout
                  #(reject (js/Error. "SQLite worker ready timeout"))
                  10000)]
       (swap! ready-state assoc
              :resolve (fn [] (js/clearTimeout timer) (resolve handle))
              :reject (fn [err] (js/clearTimeout timer) (reject err)))
       (when (:ready? @ready-state)
         (js/clearTimeout timer)
         (resolve handle))))))

(defn- on-worker-event [ready-state evt]
  (let [^js raw (:msg/payload evt)]
    (when (and (= :sqlite/sqlite3-api (:msg/op evt))
               (= "worker1-ready" (and raw (aget raw "result"))))
      (swap! ready-state assoc :ready? true)
      (when-let [r (:resolve @ready-state)] (r)))))

(defn open! []
  (if-not (opfs-supported?)
    (js/Promise.reject (js/Error. "OPFS SQLite worker unavailable"))
    (let [ready-state (atom {:ready? false})
          url (wb/resolve-asset-url worker-rel-url)
          handle (wb/spawn-worker!
                  {:worker/id :sqlite-opfs
                   :worker/source {:source/type :url :source/url url}
                   :worker/module? true
                   :worker/codec sqlite-codec
                   :worker/on-event #(on-worker-event ready-state %)})]
      (-> (await-ready! handle ready-state)
          (.then #(send-op! % :open {:args {:filename opfs-filename}}))
          (.then (fn [^js resp]
                   {:handle handle
                    :db-id (or (aget resp "dbId")
                               (some-> (aget resp "result") (aget "dbId")))}))
          (.catch (fn [err]
                    (wb/terminate! handle)
                    (js/Promise.reject err)))))))

(defn exec!
  ([conn sql] (exec! conn sql nil))
  ([{:keys [handle db-id]} sql opts]
   (send-op! handle :exec {:db-id db-id
                           :args (merge {:sql sql} opts)})))

(defn query! [conn sql]
  (-> (exec! conn sql {:rowMode "object" :returnValue "resultRows"})
      (.then (fn [^js resp]
               (let [rows (some-> (aget resp "result") (aget "resultRows"))]
                 (if rows (array-seq rows) []))))))

(defn close! [{:keys [handle db-id]}]
  (when handle
    (-> (send-op! handle :close {:db-id db-id})
        (.catch (fn [_] nil))
        (.then #(wb/terminate! handle)))))
