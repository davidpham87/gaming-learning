(ns app.storage
  (:require [app.storage-worker :as worker]
            [learning.diagnostics :as diagnostics]))

(def schema-version 1)

(def schema-sql
  "PRAGMA foreign_keys = ON;
   CREATE TABLE IF NOT EXISTS gl_runs (
     run_id TEXT PRIMARY KEY,
     lesson_id TEXT NOT NULL,
     pack_id TEXT,
     pack_version INTEGER,
     status TEXT NOT NULL,
     outcome TEXT,
     started_at_ms INTEGER NOT NULL,
     updated_at_ms INTEGER NOT NULL,
     ended_at_ms INTEGER,
     score INTEGER NOT NULL DEFAULT 0,
     attempt_points INTEGER NOT NULL DEFAULT 0,
     correct_count INTEGER NOT NULL DEFAULT 0,
     exercise_count INTEGER NOT NULL DEFAULT 0,
     completion_bonus INTEGER NOT NULL DEFAULT 0,
     time_bonus INTEGER NOT NULL DEFAULT 0,
     remaining_ms INTEGER,
     rules_json TEXT NOT NULL
   );
   CREATE TABLE IF NOT EXISTS gl_attempts (
     attempt_id TEXT PRIMARY KEY,
     run_id TEXT NOT NULL,
     lesson_id TEXT NOT NULL,
     attempt_number INTEGER NOT NULL,
     exercise_id TEXT NOT NULL,
     exercise_version INTEGER NOT NULL,
     choice_id TEXT,
     correct INTEGER NOT NULL,
     input_method TEXT NOT NULL,
     response_mode TEXT NOT NULL,
     points_delta INTEGER NOT NULL DEFAULT 0,
     retry INTEGER NOT NULL DEFAULT 0,
     attempted_at_ms INTEGER NOT NULL,
     UNIQUE(run_id, attempt_number),
     FOREIGN KEY(run_id) REFERENCES gl_runs(run_id) ON DELETE CASCADE
   );
   CREATE TABLE IF NOT EXISTS gl_settings (
     lesson_id TEXT PRIMARY KEY,
     rules_json TEXT NOT NULL,
     updated_at_ms INTEGER NOT NULL
   );
   CREATE INDEX IF NOT EXISTS idx_gl_runs_lesson_started
     ON gl_runs(lesson_id, started_at_ms DESC);
   CREATE INDEX IF NOT EXISTS idx_gl_attempts_run
     ON gl_attempts(run_id);
   CREATE INDEX IF NOT EXISTS idx_gl_attempts_lesson_at
     ON gl_attempts(lesson_id, attempted_at_ms DESC);")

(def run-upsert-sql
  "INSERT INTO gl_runs (
     run_id, lesson_id, pack_id, pack_version, status, outcome,
     started_at_ms, updated_at_ms, ended_at_ms, score, attempt_points,
     correct_count, exercise_count, completion_bonus, time_bonus,
     remaining_ms, rules_json
   ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
   ON CONFLICT(run_id) DO UPDATE SET
     lesson_id=excluded.lesson_id,
     pack_id=excluded.pack_id,
     pack_version=excluded.pack_version,
     status=excluded.status,
     outcome=excluded.outcome,
     started_at_ms=excluded.started_at_ms,
     updated_at_ms=excluded.updated_at_ms,
     ended_at_ms=excluded.ended_at_ms,
     score=excluded.score,
     attempt_points=excluded.attempt_points,
     correct_count=excluded.correct_count,
     exercise_count=excluded.exercise_count,
     completion_bonus=excluded.completion_bonus,
     time_bonus=excluded.time_bonus,
     remaining_ms=excluded.remaining_ms,
     rules_json=excluded.rules_json")

(def attempt-insert-sql
  "INSERT OR IGNORE INTO gl_attempts (
     attempt_id, run_id, lesson_id, attempt_number, exercise_id,
     exercise_version, choice_id, correct, input_method, response_mode,
     points_delta, retry, attempted_at_ms
   ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)")

(def settings-upsert-sql
  "INSERT INTO gl_settings (lesson_id, rules_json, updated_at_ms)
   VALUES (?,?,?)
   ON CONFLICT(lesson_id) DO UPDATE SET
     rules_json=excluded.rules_json,
     updated_at_ms=excluded.updated_at_ms")

(defonce runtime
  (atom {:status :loading :db nil :pending [] :error nil}))

(defn error-message [error]
  (or (.-message error) (str error)))

(defn encode-rules [rules]
  (js/JSON.stringify (clj->js rules)))

(defn decode-rules [json]
  (js->clj (js/JSON.parse json) :keywordize-keys true))

(defn- sqlite-module-url []
  (.-href (js/URL. "assets/js/sqlite/bootstrap.mjs" (.-baseURI js/document))))

(defn- import-sqlite! []
  (if-not (exists? js/document)
    (js/Promise.reject (js/Error. "SQLite requires a browser document"))
    (js/Promise.
     (fn [resolve reject]
       (let [script (.createElement js/document "script")
             cleanup (fn []
                       (when (.-parentNode script)
                         (.removeChild (.-parentNode script) script)))]
         (set! (.-type script) "module")
         (set! (.-src script) (sqlite-module-url))
         (set! (.-onload script)
               (fn []
                 (cleanup)
                 (if-let [initialize (aget js/globalThis "__gamingLearningSqliteInit")]
                   (do
                     (aset js/globalThis "__gamingLearningSqliteInit" nil)
                     (resolve initialize))
                   (reject (js/Error. "SQLite initializer is unavailable")))))
         (set! (.-onerror script)
               (fn []
                 (cleanup)
                 (reject (js/Error. "SQLite module loading failed"))))
         (.appendChild (or (.-head js/document) (.-documentElement js/document))
                       script))))))

(defn open-database! []
  (-> (import-sqlite!)
      (.then (fn [initialize] (initialize)))
      (.then
       (fn [sqlite]
         (let [constructor (aget sqlite "oo1" "JsStorageDb")]
           (when-not constructor
             (throw (js/Error. "SQLite local storage is unavailable")))
           (new constructor "local"))))))

(defn- exec! [db sql bindings]
  (.exec db sql (doto (js/Object.)
                  (aset "bind" (into-array bindings)))))

(defn row->clj [row]
  (into {}
        (map (fn [key] [(keyword key) (aget row key)]))
        (array-seq (js/Object.keys row))))

(defn- query! [db sql]
  (let [rows (.exec db sql (doto (js/Object.)
                             (aset "rowMode" "object")
                             (aset "returnValue" "resultRows")))]
    (mapv row->clj (array-seq rows))))

(defn- keyword-value [value]
  (when (some? value) (keyword value)))

(defn- sql-boolean [value]
  (if (number? value) (not (zero? value)) (true? value)))

(defn- run-bindings [run]
  [(:run/id run)
   (:run/lesson-id run)
   (:run/pack-id run)
   (:run/pack-version run)
   (name (:run/status run))
   (some-> (:run/outcome run) name)
   (:run/started-at-ms run)
   (:run/updated-at-ms run)
   (:run/ended-at-ms run)
   (:run/score run)
   (:run/attempt-points run)
   (:run/correct-count run)
   (:run/exercise-count run)
   (:run/completion-bonus run)
   (:run/time-bonus run)
   (:run/remaining-ms run)
   (encode-rules (:run/rules run))])

(defn- attempt-bindings [attempt]
  [(:attempt/id attempt)
   (:attempt/run-id attempt)
   (:attempt/lesson-id attempt)
   (:attempt/number attempt)
   (:attempt/exercise-id attempt)
   (:attempt/exercise-version attempt)
   (:attempt/choice-id attempt)
   (if (:attempt/correct? attempt) 1 0)
   (name (:attempt/input-method attempt))
   (name (:attempt/response-mode attempt))
   (:attempt/points-delta attempt)
   (if (:attempt/retry? attempt) 1 0)
   (:attempt/at-ms attempt)])

(defn write-entities! [db {:keys [runs attempts]}]
  (.exec db "BEGIN IMMEDIATE")
  (try
    (doseq [run runs]
      (exec! db run-upsert-sql (run-bindings run)))
    (doseq [attempt attempts]
      (exec! db attempt-insert-sql (attempt-bindings attempt)))
    (.exec db "COMMIT")
    (catch :default error
      (.exec db "ROLLBACK")
      (throw error))))

(defn write-settings! [db lesson-id rules now-ms]
  (exec! db settings-upsert-sql
         [lesson-id (encode-rules rules) now-ms]))

(defn- row->run [row]
  {:run/id (:run_id row)
   :run/lesson-id (:lesson_id row)
   :run/pack-id (:pack_id row)
   :run/pack-version (:pack_version row)
   :run/status (keyword-value (:status row))
   :run/outcome (keyword-value (:outcome row))
   :run/started-at-ms (:started_at_ms row)
   :run/updated-at-ms (:updated_at_ms row)
   :run/ended-at-ms (:ended_at_ms row)
   :run/score (:score row)
   :run/attempt-points (:attempt_points row)
   :run/correct-count (:correct_count row)
   :run/exercise-count (:exercise_count row)
   :run/completion-bonus (:completion_bonus row)
   :run/time-bonus (:time_bonus row)
   :run/remaining-ms (:remaining_ms row)
   :run/rules (decode-rules (:rules_json row))})

(defn- row->attempt [row]
  {:attempt/id (:attempt_id row)
   :attempt/run-id (:run_id row)
   :attempt/lesson-id (:lesson_id row)
   :attempt/number (:attempt_number row)
   :attempt/exercise-id (:exercise_id row)
   :attempt/exercise-version (:exercise_version row)
   :attempt/choice-id (:choice_id row)
   :attempt/correct? (sql-boolean (:correct row))
   :attempt/input-method (keyword-value (:input_method row))
   :attempt/response-mode (keyword-value (:response_mode row))
   :attempt/points-delta (:points_delta row)
   :attempt/retry? (sql-boolean (:retry row))
   :attempt/at-ms (:attempted_at_ms row)})

(def max-loaded-runs 200)
(def max-loaded-attempts 1000)

(defn- load-runs [db]
  (mapv row->run
        (query! db (str "SELECT * FROM gl_runs ORDER BY started_at_ms DESC"
                        " LIMIT " max-loaded-runs))))

(defn- load-attempts [db]
  (mapv row->attempt
        (query! db (str "SELECT * FROM gl_attempts ORDER BY attempted_at_ms DESC"
                        " LIMIT " max-loaded-attempts))))

(defn- load-settings [db]
  (into {}
        (map (fn [row]
               [(:lesson_id row) (decode-rules (:rules_json row))]))
        (query! db "SELECT * FROM gl_settings")))

(defn- migrate! [db]
  (.exec db schema-sql)
  (.exec db (str "PRAGMA user_version = " schema-version ";")))

(defn- stringify-key [k]
  (if (keyword? k)
    (if-let [ns-part (namespace k)]
      (str ns-part "/" (name k))
      (name k))
    (str k)))

(defn- preserve-ns-keys [value]
  (cond
    (map? value) (into {} (map (fn [[k v]] [(stringify-key k) (preserve-ns-keys v)])) value)
    (vector? value) (mapv preserve-ns-keys value)
    (set? value) (mapv preserve-ns-keys value)
    (sequential? value) (mapv preserve-ns-keys value)
    (keyword? value) (stringify-key value)
    :else value))

(defn export-snapshot [conn rules-by-lesson]
  (let [runs (diagnostics/recent-runs conn max-loaded-runs)
        attempts (diagnostics/attempt-history conn max-loaded-attempts)]
    (js/JSON.stringify
     (clj->js (preserve-ns-keys
               {:schema/version schema-version
                :exported-at-ms (js/Date.now)
                :runs runs
                :attempts attempts
                :settings rules-by-lesson}))
     nil 2)))

(defn clear-db! [db]
  (.exec db "BEGIN IMMEDIATE")
  (try
    (.exec db "DELETE FROM gl_attempts")
    (.exec db "DELETE FROM gl_runs")
    (.exec db "DELETE FROM gl_settings")
    (.exec db "COMMIT")
    (catch :default error
      (.exec db "ROLLBACK")
      (throw error))))

(defn watch-external-changes! [on-external-change]
  (if-not (and (exists? js/window) (fn? (.-addEventListener js/window)))
    (fn [] nil)
    (let [handler (fn [event]
                    (let [key (.-key event)]
                      (when (or (nil? key)
                                (= key "local")
                                (.includes key "sqlite"))
                        (on-external-change))))]
      (.addEventListener js/window "storage" handler)
      (fn [] (.removeEventListener js/window "storage" handler)))))

(defn- degrade! [error]
  (let [db (:db @runtime)
        mode (:mode @runtime)]
    (when db
      (if (= :opfs-worker mode)
        (worker/close! db)
        (when (.isOpen ^js db) (.close ^js db)))))
  (swap! runtime assoc
         :status :memory
         :mode :memory
         :db nil
         :pending []
         :error (error-message error)))

(defn- worker-write-entities! [conn {:keys [runs attempts]}]
  (let [p (worker/exec! conn "BEGIN IMMEDIATE")]
    (-> (reduce (fn [acc run]
                  (.then acc #(worker/exec! conn run-upsert-sql
                                            {:bind (run-bindings run)})))
                p
                runs)
        ((fn [acc]
           (reduce (fn [a att]
                     (.then a #(worker/exec! conn attempt-insert-sql
                                             {:bind (attempt-bindings att)})))
                   acc
                   attempts)))
        (.then #(worker/exec! conn "COMMIT"))
        (.catch (fn [err]
                  (-> (worker/exec! conn "ROLLBACK")
                      (.catch (fn [_] nil))
                      (.then #(js/Promise.reject err))))))))

(defn- flush-pending! []
  (let [{:keys [db pending mode]} @runtime]
    (swap! runtime assoc :pending [])
    (if (= :opfs-worker mode)
      (reduce (fn [acc [op & args]]
                (.then acc
                       #(case op
                          :entities (worker-write-entities! db (first args))
                          :settings (worker/exec!
                                     db settings-upsert-sql
                                     {:bind [(first args)
                                             (encode-rules (second args))
                                             (nth args 2)]})
                          :clear (worker/exec!
                                  db (str "DELETE FROM gl_attempts;"
                                          "DELETE FROM gl_runs;"
                                          "DELETE FROM gl_settings;")))))
              (js/Promise.resolve nil)
              pending)
      (doseq [[operation & args] pending]
        (case operation
          :entities (write-entities! db (first args))
          :settings (apply write-settings! db args)
          :clear (clear-db! db))))))

(defn- run-storage-op! [sync-fn worker-fn]
  (let [{:keys [status mode db]} @runtime]
    (case status
      :ready
      (if (= :opfs-worker mode)
        (-> (worker-fn db)
            (.then (constantly :ready))
            (.catch (fn [error] (degrade! error) :memory)))
        (try
          (sync-fn db)
          (js/Promise.resolve :ready)
          (catch :default error
            (degrade! error)
            (js/Promise.resolve :memory))))
      (js/Promise.resolve :memory))))

(defn persist-entities! [entities]
  (if (= :loading (:status @runtime))
    (do (swap! runtime update :pending conj [:entities entities])
        (js/Promise.resolve :loading))
    (run-storage-op! #(write-entities! % entities)
                     #(worker-write-entities! % entities))))

(defn persist-settings! [lesson-id rules now-ms]
  (if (= :loading (:status @runtime))
    (do (swap! runtime update :pending conj [:settings lesson-id rules now-ms])
        (js/Promise.resolve :loading))
    (run-storage-op! #(write-settings! % lesson-id rules now-ms)
                     #(worker/exec! % settings-upsert-sql
                                    {:bind [lesson-id (encode-rules rules)
                                            now-ms]}))))

(defn clear-all! []
  (if (= :loading (:status @runtime))
    (do (swap! runtime assoc :pending [[:clear]])
        (js/Promise.resolve :loading))
    (run-storage-op! clear-db!
                     #(worker/exec! % (str "DELETE FROM gl_attempts;"
                                           "DELETE FROM gl_runs;"
                                           "DELETE FROM gl_settings;")))))

(defn- abandon-active-runs! [db now-ms]
  (let [runs (load-runs db)
        restored (mapv #(diagnostics/abandon-interrupted % now-ms) runs)
        changed (vec (keep (fn [[a b]] (when-not (= a b) b))
                           (map vector runs restored)))]
    (when (seq changed)
      (write-entities! db {:runs changed :attempts []}))))

(defn- handle-db-ready! [db]
  (migrate! db)
  (abandon-active-runs! db (js/Date.now))
  (swap! runtime assoc :status :ready :mode :js-storage :db db :error nil)
  (try
    (flush-pending!)
    {:status :ready :mode :js-storage
     :runs (load-runs db)
     :attempts (load-attempts db)
     :settings (load-settings db)
     :error nil}
    (catch :default error
      (degrade! error)
      {:status :memory :mode :memory :runs [] :attempts [] :settings {}
       :error (error-message error)})))

(defn- load-worker-snapshot! [conn]
  (let [runs-sql (str "SELECT * FROM gl_runs ORDER BY started_at_ms DESC"
                      " LIMIT " max-loaded-runs)
        atts-sql (str "SELECT * FROM gl_attempts ORDER BY attempted_at_ms DESC"
                      " LIMIT " max-loaded-attempts)]
    (-> (js/Promise.all
         #js [(worker/query! conn runs-sql)
              (worker/query! conn atts-sql)
              (worker/query! conn "SELECT * FROM gl_settings")])
        (.then (fn [res]
                 (let [runs (mapv (comp row->run row->clj) (aget res 0))
                       atts (mapv (comp row->attempt row->clj) (aget res 1))
                       settings (into {}
                                      (map (fn [r]
                                             (let [m (row->clj r)]
                                               [(:lesson_id m)
                                                (decode-rules (:rules_json m))])))
                                      (aget res 2))]
                   {:status :ready :mode :opfs-worker
                    :runs runs :attempts atts :settings settings :error nil}))))))

(defn- handle-worker-ready! [conn]
  (-> (worker/exec! conn (str schema-sql "PRAGMA user_version = "
                              schema-version ";"))
      (.then (fn [_]
               (swap! runtime assoc :status :ready :mode :opfs-worker
                      :db conn :error nil)
               (flush-pending!)))
      (.then #(load-worker-snapshot! conn))))

(defn- fallback-snapshot [error]
  (degrade! error)
  {:status :memory :mode :memory
   :runs [] :attempts [] :settings {}
   :error (error-message error)})

(defn- init-js-storage! []
  (-> (open-database!)
      (.then (fn [db]
               (try
                 (handle-db-ready! db)
                 (catch :default error
                   (fallback-snapshot error)))))
      (.catch fallback-snapshot)))

(defn init! []
  (swap! runtime assoc :status :loading :mode nil :error nil)
  (if (worker/opfs-supported?)
    (-> (worker/open!)
        (.then handle-worker-ready!)
        (.catch (fn [_] (init-js-storage!))))
    (init-js-storage!)))
