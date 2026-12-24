(ns scripts.pack-edit-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is]]
            [pack-edit :as pack]))

(deftest namespaced-keys-round-trip-on-a-single-line
  (let [text "{:title/i18n {\"fr-FR\" {:text \"Old\"}} :prompt {:speech-text \"a\"}}"
        replacement [{"fr-FR" {:text "New"}}]
        updated (pack/replace-key-values text :title/i18n replacement)]
    (is (= "New" (get-in (edn/read-string updated)
                         [:title/i18n "fr-FR" :text])))
    (is (= "a" (get-in (edn/read-string updated) [:prompt :speech-text])))
    (is (= updated (pack/replace-key-values updated :title/i18n replacement)))))

(deftest namespaced-key-span-reads-the-value-not-the-key
  (let [text "{:title/i18n {\"fr-FR\" {:text \"Alphabet\"}}}\n"
        [start end] (pack/key-value-span text :title/i18n)]
    (is (= {"fr-FR" {:text "Alphabet"}}
           (edn/read-string (subs text start end))))))
