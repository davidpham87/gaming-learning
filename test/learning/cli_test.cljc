(ns learning.cli-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.properties :as prop]
            [learning.cli :as cli]
            [learning.generators :as generators]))

(defspec validate-command-accepts-valid-packs 100
  (prop/for-all [pack generators/pack]
    (let [result (cli/execute {:command :pack/validate
                               :pack pack
                               :exercise-types generators/registered-types})]
      (and (:ok result)
           (get-in result [:value :valid?])
           (zero? (cli/exit-code result))))))

(defspec view-command-never-returns-answer-keys 100
  (prop/for-all [pack generators/pack]
    (let [result (cli/execute {:command :pack/view
                               :pack pack
                               :exercise-types generators/registered-types})]
      (and (:ok result)
           (every? #(not (contains? % :answer-key))
                   (get-in result [:value :exercises]))))))

(defspec invalid-pack-returns-errors 100
  (prop/for-all [pack generators/non-empty-pack]
    (let [broken (assoc-in pack [:lessons 0 :exercise-refs 0 :exercise/version] 999)
          result (cli/execute {:command :pack/validate
                               :pack broken
                               :exercise-types generators/registered-types})]
      (and (not (:ok result))
           (= 1 (cli/exit-code result))
           (seq (get-in result [:error :errors]))))))

(deftest argument-parser-supports-the-cli-workflow
  (testing "Validate"
    (is (= {:command :pack/validate :path "pack.edn"}
           (cli/parse-args ["validate" "pack.edn"])))
    (is (= {:command :pack/validate :path "pack.edn" :strict? true}
           (cli/parse-args ["validate" "--strict" "pack.edn"]))))
  (testing "View"
    (is (= {:command :pack/view :path "pack.edn"}
           (cli/parse-args ["view" "pack.edn"])))
    (is (= {:command :pack/view :path "pack.edn" :strict? true}
           (cli/parse-args ["view" "--strict" "pack.edn"]))))
  (testing "Version"
    (is (= {:command :schema/version}
           (cli/parse-args ["version"]))))
  (testing "Usage errors"
    (is (= :usage (get-in (cli/parse-args []) [:error :code])))
    (is (= :usage (get-in (cli/parse-args ["unknown"]) [:error :code])))
    (is (= :usage (get-in (cli/parse-args ["validate"]) [:error :code])))))

(deftest version-command-uses-the-shared-schema-version
  (is (= {:ok true :value {:schema/version 1}}
         (cli/execute {:command :schema/version}))))

(deftest malformed-strict-flags-return-usage-errors
  (doseq [args [["validate" "--strict"]
                ["view" "--strict"]
                ["validate" "pack.edn" "--strict"]
                ["validate" "--strict" "--strict"]]]
    (is (= :usage (get-in (cli/parse-args args) [:error :code])))))

(deftest strict-validation-rejects-reading-without-reference-answer
  (let [pack (generators/make-pack
              [{:schema/version 1
                :exercise/id "ex-read"
                :exercise/version 1
                :exercise/type :reading/grapheme-recognition
                :locale "fr-FR"
                :prompt {}
                :response {}
                :answer-key {}
                :grading {}
                :hints []}])
        codes (set (map :code (cli/validation-errors pack {:strict? true})))]
    (is (empty? (cli/validation-errors pack {:strict? false})))
    (is (contains? codes :reading/missing-reference-answer))
    (is (contains? codes :reading/missing-prompt-speech-text))))
