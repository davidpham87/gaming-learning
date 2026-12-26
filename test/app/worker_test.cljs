(ns app.worker-test
  (:require [app.storage-worker :as sw]
            [app.worker-client :as wc]
            [app.workers.compute :as compute]
            [cljs.test :refer [deftest is testing]]))

(deftest edn-codec-round-trips-namespaced-data
  (let [payload {:op :pack/load-and-validate
                 :msg/kind :request
                 :nested {:a/b [1 :two "three"]}}
        encoded ((:encode wc/edn-codec) payload)
        decoded ((:decode compute/edn-codec) encoded)]
    (is (= payload decoded))))

(deftest preserve-ns-keys-stringifies-nested-keywords
  (let [input {:schema/version 1
               :runs [{:run/id "r1" :run/status :completed}]
               :settings {"l1" {:scoring? true}}}]
    (is (= {"schema/version" 1
            "runs" [{"run/id" "r1" "run/status" "completed"}]
            "settings" {"l1" {"scoring?" true}}}
           (compute/preserve-ns-keys input)))))

(deftest parse-and-validate-pack-reports-errors
  (testing "invalid pack fails strict validation"
    (let [res (compute/parse-and-validate-pack "{:schema/version 99}" true)]
      (is (false? (:ok? res)))
      (is (seq (:errors res))))))

(deftest worker-request-rejects-gracefully-without-browser-worker
  (is (false? (wc/supported?)))
  (is (false? (sw/opfs-supported?))))

(deftest sqlite-shallow-codec-translates-envelopes
  (let [wire ((:encode sw/sqlite-codec)
              {:msg/id 7 :msg/op :exec
               :msg/payload {:db-id "db1" :args {:sql "SELECT 1"}}})
        reply ((:decode sw/sqlite-codec)
               #js {"type" "exec" "messageId" 7 "result" #js {"ok" true}})
        ready ((:decode sw/sqlite-codec)
               #js {"type" "sqlite3-api" "result" "worker1-ready"})
        err ((:decode sw/sqlite-codec)
             #js {"type" "error" "messageId" 7 "result" #js {"message" "bad"}})]
    (is (= "exec" (aget wire "type")))
    (is (= 7 (aget wire "messageId")))
    (is (= "db1" (aget wire "dbId")))
    (is (= :reply (:msg/kind reply)))
    (is (= 7 (:msg/reply-to reply)))
    (is (= :event (:msg/kind ready)))
    (is (= :sqlite/sqlite3-api (:msg/op ready)))
    (is (= :error (:msg/kind err)))))
