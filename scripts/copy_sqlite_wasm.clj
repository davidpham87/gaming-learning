(ns copy-sqlite-wasm
  (:require [clojure.java.io :as io]))

(def source-dir "node_modules/@sqlite.org/sqlite-wasm/dist")

(def assets
  ["index.mjs"
   "sqlite3-bundler-friendly-CKJF5XEn.mjs"
   "sqlite3-worker1-promiser.mjs"
   "sqlite3-worker1.mjs"
   "sqlite3.wasm"
   "LICENSE.md"
   "bootstrap.mjs"])

(defn- source-file [asset]
  (if (= "bootstrap.mjs" asset)
    (io/file "scripts/sqlite_bootstrap.mjs")
    (io/file source-dir asset)))

(defn -main [& [output-dir]]
  (let [target (io/file (or output-dir "docs/assets/js/sqlite"))]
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
