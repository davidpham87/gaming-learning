(ns learning.cli-jvm
  (:require [clojure.edn :as edn]
            [learning.cli :as cli])
  (:gen-class))

(defn- read-pack [path]
  (edn/read-string (slurp path)))

(defn- print-error [message]
  (binding [*out* *err*]
    (println message)))

(defn- print-result [result]
  (binding [*print-namespace-maps* false]
    (prn result)))

(defn run [args]
  (let [command (cli/parse-args args)]
    (cond
      (:error command)
      (do
        (print-error (get-in command [:error :message]))
        (print-error (get-in command [:error :usage]))
        2)

      (= :schema/version (:command command))
      (let [result (cli/execute command)]
        (print-result result)
        (cli/exit-code result))

      :else
      (try
        (let [result (cli/execute (assoc command :pack (read-pack (:path command))))]
          (print-result result)
          (cli/exit-code result))
        (catch Exception error
          (print-error (str "CLI error: " (.getMessage error)))
          2)))))

(defn -main [& args]
  (System/exit (run args)))
