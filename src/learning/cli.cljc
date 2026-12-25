(ns learning.cli
  (:require [learning.content :as content]
            [learning.registry :as registry]
            [learning.schema :as schema]))

(def default-exercise-types
  #{:reading/grapheme-recognition :math/mental-arithmetic})

(def usage
  (str "Usage: <cli> validate [--strict] <pack.edn>"
       " | <cli> view [--strict] <pack.edn>"
       " | <cli> version"))

(defn- usage-error [message]
  {:error {:code :usage :message message :usage usage}})

(defn- parse-pack-command [command args]
  (let [strict? (and (= 2 (count args)) (= "--strict" (first args)))
        path (cond
               strict? (second args)
               (= 1 (count args)) (first args))]
    (if (and path (not= "--strict" path))
      (cond-> {:command command :path path}
        strict? (assoc :strict? true))
      (usage-error "Invalid arguments"))))

(defn parse-args [args]
  (let [[cmd & rest-args] (vec args)]
    (cond
      (nil? cmd) (usage-error "Missing command")
      (and (= "version" cmd) (empty? rest-args)) {:command :schema/version}
      (= "validate" cmd) (parse-pack-command :pack/validate rest-args)
      (= "view" cmd) (parse-pack-command :pack/view rest-args)
      :else (usage-error "Invalid arguments"))))

(defn- success [value]
  {:ok true :value value})

(defn- failure [code message details]
  {:ok false :error (merge {:code code :message message} details)})

(defn- exercise-types [command]
  (or (:exercise-types command) default-exercise-types))

(defn validation-errors
  ([pack]
   (validation-errors pack {}))
  ([pack {:keys [exercise-types strict?]
          :or {exercise-types default-exercise-types strict? false}}]
   (vec
    (concat (content/validate-pack pack exercise-types)
            (registry/validate-pack pack {:exercise-types exercise-types
                                          :strict? (boolean strict?)})))))

(defn- command-errors [command]
  (validation-errors (:pack command)
                     {:exercise-types (exercise-types command)
                      :strict? (:strict? command)}))

(defn- validate-pack-command [command]
  (let [errors (command-errors command)]
    (if (seq errors)
      (failure :invalid-pack "Content pack validation failed" {:errors errors})
      (success {:valid? true :errors []}))))

(defn- view-pack-command [command]
  (let [errors (command-errors command)]
    (if (seq errors)
      (failure :invalid-pack "Content pack validation failed" {:errors errors})
      (let [view (content/learner-view (:pack command))
            view-errors (content/validate-view view)]
        (if (seq view-errors)
          (failure :invalid-view "Learner view validation failed"
                   {:errors view-errors})
          (success view))))))

(defn execute [command]
  (if-not (map? command)
    (failure :invalid-command "Command must be a map" {})
    (case (:command command)
      :schema/version
      (success {:schema/version schema/version})

      :pack/validate
      (validate-pack-command command)

      :pack/view
      (view-pack-command command)

      (failure :unknown-command "Unknown command" {:command (:command command)}))))

(defn exit-code [result]
  (if (:ok result) 0 1))
