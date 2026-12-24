(ns app.storage-test
  (:require [app.storage :as storage]
            [cljs.test :refer [async deftest is]]))

(deftest learner-rules-survive-json-round-trip
  (let [rules {:scoring? true
               :timer? false
               :correct-points 7
               :mistake-points -2
               :completion-bonus 20
               :time-bonus-per-second 0
               :time-limit-ms 15000}]
    (is (= rules (storage/decode-rules (storage/encode-rules rules))))))

(deftest sqlite-row-objects-with-custom-prototypes-are-converted
  (let [row (js/Object.create (js/Object.))]
    (aset row "lesson_id" "lesson-fr")
    (aset row "score" 32)
    (is (= {:lesson_id "lesson-fr" :score 32}
           (storage/row->clj row)))))

(deftest loading-transitions-are-queued-for-sqlite
  (reset! storage/runtime {:status :loading :db nil :pending [] :error nil})
  (let [entities {:runs [] :attempts []}]
    (storage/persist-entities! entities)
    (is (= [[:entities entities]] (:pending @storage/runtime)))))

(deftest sqlite-initialization-failure-has-an-honest-memory-fallback
  (async done
    (reset! storage/runtime {:status :loading :db nil :pending [] :error nil})
    (with-redefs [storage/open-database!
                  (fn [] (js/Promise.reject (js/Error. "WASM blocked")))]
      (-> (storage/init!)
          (.then (fn [snapshot]
                   (is (= :memory (:status snapshot)))
                   (is (= [] (:runs snapshot)))
                   (is (= {} (:settings snapshot)))
                   (is (= "WASM blocked" (:error snapshot)))
                   (is (= :memory (:status @storage/runtime)))
                   (done)))
          (.catch (fn [error]
                    (is false (storage/error-message error))
                    (done)))))))
