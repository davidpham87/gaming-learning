(ns copy-sqlite-wasm
  (:require [clojure.java.io :as io]))

(def source-dir "node_modules/@sqlite.org/sqlite-wasm/dist")

(def static-assets
  ["index.mjs"
   "sqlite3-opfs-async-proxy.js"
   "sqlite3-worker1-promiser.mjs"
   "sqlite3-worker1.mjs"
   "sqlite3.wasm"
   "LICENSE.md"
   "bootstrap.mjs"])

(defn- bundler-friendly-asset []
  (let [dir (io/file source-dir)]
    (when-not (.isDirectory dir)
      (throw (ex-info "Missing SQLite WASM dist directory; run npm install"
                      {:source-dir source-dir})))
    (let [files (->> (.listFiles dir)
                     (filter #(and (.isFile %)
                                   (.startsWith (.getName %)
                                                "sqlite3-bundler-friendly-")
                                   (.endsWith (.getName %) ".mjs")))
                     (map #(.getName %))
                     sort)]
      (when-not (= 1 (count files))
        (throw (ex-info "Expected one sqlite3-bundler-friendly-*.mjs asset"
                        {:found (vec files)})))
      (first files))))

(defn- source-file [asset]
  (if (= "bootstrap.mjs" asset)
    (io/file "scripts/sqlite_bootstrap.mjs")
    (io/file source-dir asset)))

(defn- remove-stale-bundler-files! [target current]
  (when (.isDirectory target)
    (doseq [file (.listFiles target)
            :let [name (.getName file)]
            :when (and (.isFile file)
                       (.startsWith name "sqlite3-bundler-friendly-")
                       (not= name current))]
      (io/delete-file file))))

(defn -main [& [output-dir]]
  (let [target (io/file (or output-dir "docs/assets/js/sqlite"))
        bundler-asset (bundler-friendly-asset)
        assets (conj static-assets bundler-asset)]
    (remove-stale-bundler-files! target bundler-asset)
    (doseq [asset assets]
      (let [input (source-file asset)
            output (io/file target asset)]
        (when-not (.isFile input)
          (throw (ex-info "Missing SQLite WASM asset; run npm install first"
                          {:source (.getPath input)})))
        (io/make-parents output)
        (io/copy input output)))
    (println {:sqlite-assets (mapv #(.getPath (io/file target %)) assets)
              :bytes (reduce + (map #(.length (io/file target %)) assets))})))
