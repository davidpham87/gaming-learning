(ns compare-edn
  (:require [clojure.edn :as edn]))

(defn read-edn-file [path]
  (try
    (edn/read-string (slurp path))
    (catch Exception error
      (throw (ex-info (str "Unable to read " path ": " (.getMessage error))
                      {:path path}
                      error)))))

(defn -main [& [expected-path actual-path]]
  (when-not (and expected-path actual-path)
    (binding [*out* *err*]
      (println "Usage: compare-edn <expected.edn> <actual.edn>"))
    (System/exit 2))
  (try
    (let [expected (read-edn-file expected-path)
          actual (read-edn-file actual-path)]
      (if (= expected actual)
        (println "EDN outputs match:" expected-path actual-path)
        (do
          (binding [*out* *err*]
            (println "EDN outputs differ:" expected-path actual-path))
          (System/exit 1))))
    (catch Exception error
      (binding [*out* *err*]
        (println (.getMessage error)))
      (System/exit 2))))
