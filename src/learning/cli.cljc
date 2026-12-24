(ns learning.cli
  (:require [learning.content :as content]
            [learning.reading :as reading]
            [learning.schema :as schema]))

(def default-exercise-types
  #{:reading/grapheme-recognition :math/mental-arithmetic})

(def usage
  "Usage: <cli> validate <pack.edn> | <cli> view <pack.edn> | <cli> version")

(defn- usage-error [message]
  {:error {:code :usage :message message :usage usage}})

(defn parse-args [args]
  (let [arguments (vec args)]
    (cond
      (= ["version"] arguments)
      {:command :schema/version}

      (and (= 2 (count arguments)) (= "validate" (first arguments)))
      {:command :pack/validate :path (second arguments)}

      (and (= 2 (count arguments)) (= "view" (first arguments)))
      {:command :pack/view :path (second arguments)}

      (empty? arguments)
      (usage-error "Missing command")

      :else
      (usage-error "Invalid arguments"))))

(defn- success [value]
  {:ok true :value value})

(defn- failure [code message details]
  {:ok false :error (merge {:code code :message message} details)})

(defn- exercise-types [command]
  (or (:exercise-types command) default-exercise-types))

(defn- validation-errors [command]
  (let [pack (:pack command)]
    (concat (content/validate-pack pack (exercise-types command))
            (reading/pack-errors pack))))

(defn- validate-pack-command [command]
  (let [errors (validation-errors command)]
    (if (seq errors)
      (failure :invalid-pack "Content pack validation failed" {:errors errors})
      (success {:valid? true :errors []}))))

(defn- view-pack-command [command]
  (let [errors (validation-errors command)]
    (if (seq errors)
      (failure :invalid-pack "Content pack validation failed" {:errors errors})
      (let [view (content/learner-view (:pack command))
            view-errors (content/validate-view view)]
        (if (seq view-errors)
          (failure :invalid-view "Learner view validation failed" {:errors view-errors})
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
