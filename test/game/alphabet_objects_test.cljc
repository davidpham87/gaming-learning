(ns game.alphabet-objects-test
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [game.alphabet-objects :as ao]
            [game.alphabet-schema :as schema]
            [malli.core :as m]
            [malli.generator :as mg]))

(defn- read-edn-file [path]
  #?(:clj (edn/read-string (slurp path))
     :cljs (edn/read-string
            (.readFileSync (js/require "fs") path "utf8"))))

(def ^:private real-manifest-path "docs/assets/puzzles/alphabet-puzzle.edn")
(def ^:private real-pack-path "docs/packs/french-foundations.edn")

(deftest canonical-mapping-covers-all-26-letters-and-invariants
  (is (= 26 (count ao/alphabet-objects)))
  (is (= ao/expected-letter-ids (mapv :letter/id ao/alphabet-objects)))
  (is (empty? (ao/validate-mapping ao/alphabet-objects)))
  (doseq [entry (vals ao/by-letter)]
    (let [{:letter/keys [id image-object words audio-phrase]} entry]
      (is (ao/starts-with-letter? id image-object)
          (str id " image-object must start with letter"))
      (is (every? #(ao/starts-with-letter? id %) words)
          (str id " all pictured words must start with letter"))
      (is (ao/word-matches-piece? image-object words)
          (str id " image-object must be pictured on the piece"))
      (is (ao/phrase-mentions-object? audio-phrase image-object)
          (str id " audio phrase must state image-object")))))

(deftest real-manifest-and-pack-align-with-canonical-mapping
  (let [manifest (read-edn-file real-manifest-path)
        pack (read-edn-file real-pack-path)
        phrases (ao/letter-speech-phrases)
        alpha-exs (filter #(str/starts-with? (:exercise/id %) "ex-fr-alphabet-")
                          (:exercises pack))]
    (is (schema/valid-manifest? manifest))
    (is (empty? (ao/validate-manifest-letters manifest)))
    (is (= 26 (count alpha-exs)))
    (is (= (set (keys phrases))
           (set (map #(get-in % [:prompt :speech-text]) alpha-exs))))
    (doseq [piece (:puzzle/pieces manifest)]
      (let [expected (mapv :letter/id (get ao/by-piece (:piece/id piece)))]
        (is (= expected (:piece/letters piece)))))))

(def ^:private accent-samples
  {:A ["a" "A" "à" "â" "ä" "avion" "Abeille"]
   :C ["c" "C" "ç" "canard" "Cerises"]
   :E ["e" "E" "é" "è" "ê" "ë" "éléphant" "escargot"]
   :I ["i" "I" "î" "ï" "igloo" "Iris"]
   :O ["o" "O" "ô" "ö" "œuf" "orange"]
   :U ["u" "U" "ù" "û" "ü" "usine"]
   :Y ["y" "Y" "ÿ" "yo-yo" "yacht"]})

(deftest french-diacritics-and-piece-matching-edge-cases
  (testing "accented letters fold cleanly to their base letter"
    (doseq [[lid words] accent-samples
            w words]
      (is (ao/starts-with-letter? lid w)
          (str w " should start with " lid))))
  (testing "singular/plural and hyphenated piece object matching"
    (is (ao/word-matches-piece? "nuage" ["nuages" "navet"]))
    (is (ao/word-matches-piece? "yo-yo" ["yo-yo" "yacht"]))
    (is (ao/word-matches-piece? "yoyo" ["yo-yo" "yacht"]))
    (is (not (ao/word-matches-piece? "fleur" ["feuille" "fromage" "faon"])))
    (is (not (ao/starts-with-letter? :F "baleine")))))

(def ^:private letter-gen (gen/elements ao/expected-letter-ids))
(def ^:private suffix-gen
  (gen/fmap #(apply str %)
            (gen/vector (gen/elements (vec "abcdeéèiourst")) 0 8)))

(defspec starts-with-letter-accepts-matching-and-rejects-other-letters 60
  (prop/for-all [lid letter-gen
                 other letter-gen
                 suffix suffix-gen
                 upper? gen/boolean]
    (let [ch (name lid)
          prefix (if upper? ch (str/lower-case ch))
          word (str prefix suffix)]
      (and (ao/starts-with-letter? lid word)
           (if (= lid other)
             (ao/starts-with-letter? other word)
             (not (ao/starts-with-letter? other word)))))))

(defspec mismatched-object-from-another-letter-is-always-flagged 60
  (prop/for-all [lid letter-gen
                 other letter-gen]
    (let [entry (get ao/by-letter lid)
          other-obj (:letter/image-object (get ao/by-letter other))
          mutated (assoc entry
                         :letter/image-object other-obj
                         :letter/audio-phrase (ao/audio-phrase-for
                                               (assoc entry
                                                      :letter/image-object
                                                      other-obj)))]
      (if (= lid other)
        (empty? (ao/entry-errors mutated))
        (seq (ao/entry-errors mutated))))))

(defspec letter-schema-accepts-generated-entries-with-object-fields 30
  (prop/for-all [entry (mg/generator schema/letter-schema)]
    (m/validate schema/letter-schema
                (assoc entry
                       :letter/image-object "avion"
                       :letter/audio-phrase "a, comme avion"))))
