(ns learning.cli-cljs
  (:require ["fs" :as fs]
            [cljs.reader :as edn]
            [learning.cli :as cli]))

(defn- read-pack [path]
  (edn/read-string (fs/readFileSync path "utf8")))

(defn run [args]
  (let [command (cli/parse-args args)]
    (cond
      (:error command)
      (do
        (.error js/console (get-in command [:error :message]))
        (.error js/console (get-in command [:error :usage]))
        2)

      (= :schema/version (:command command))
      (let [result (cli/execute command)]
        (prn result)
        (cli/exit-code result))

      :else
      (try
        (let [result (cli/execute (assoc command :pack (read-pack (:path command))))]
          (prn result)
          (cli/exit-code result))
        (catch :default error
          (.error js/console (str "CLI error: " (.-message error)))
          2)))))

(defn main [& args]
  (set! (.-exitCode js/process) (run args)))
