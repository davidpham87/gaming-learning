(ns game.alphabet-objects
  "Canonical mapping between puzzle letters (:A..:Z), illustrated objects on
  each jigsaw piece, and spoken French audio phrases."
  (:require [clojure.string :as str]))

(def ^:private accent-replacements
  {\à "a" \â "a" \ä "a" \á "a"
   \é "e" \è "e" \ê "e" \ë "e"
   \î "i" \ï "i" \í "i"
   \ô "o" \ö "o" \ó "o"
   \ù "u" \û "u" \ü "u" \ú "u"
   \ç "c" \ÿ "y" \ñ "n"
   \œ "oe" \æ "ae"})

(def expected-letter-ids
  [:A :B :C :D :E :F :G :H :I :J :K :L :M
   :N :O :P :Q :R :S :T :U :V :W :X :Y :Z])

(def alphabet-objects
  "Ordered 26-entry mapping from each letter to its puzzle piece, pictured
  objects, primary spoken object, and French TTS spelling."
  [{:letter/id :A :letter/piece-id :p-0-0 :letter/speech-key "a"
    :letter/spoken-name "a" :letter/image-object "avion"
    :letter/words ["abeille" "avion" "arbre"]}
   {:letter/id :B :letter/piece-id :p-0-1 :letter/speech-key "bé"
    :letter/spoken-name "bé" :letter/image-object "baleine"
    :letter/words ["botte" "baleine"]}
   {:letter/id :C :letter/piece-id :p-0-2 :letter/speech-key "cé"
    :letter/spoken-name "cé" :letter/image-object "canard"
    :letter/words ["cerises" "canard" "carotte"]}
   {:letter/id :D :letter/piece-id :p-0-3 :letter/speech-key "dé"
    :letter/spoken-name "dé" :letter/image-object "dauphin"
    :letter/words ["dé" "dauphin"]}
   {:letter/id :E :letter/piece-id :p-0-4 :letter/speech-key "e"
    :letter/spoken-name "e" :letter/image-object "escargot"
    :letter/words ["escargot" "éléphant"]}
   {:letter/id :F :letter/piece-id :p-1-0 :letter/speech-key "effe"
    :letter/spoken-name "èf" :letter/image-object "fromage"
    :letter/words ["feuille" "fromage" "faon"]}
   {:letter/id :G :letter/piece-id :p-1-1 :letter/speech-key "gé"
    :letter/spoken-name "gé" :letter/image-object "girafe"
    :letter/words ["genêt" "grenouille" "girafe"]}
   {:letter/id :H :letter/piece-id :p-1-2 :letter/speech-key "ache"
    :letter/spoken-name "ache" :letter/image-object "hippopotame"
    :letter/words ["hélicoptère" "hippopotame"]}
   {:letter/id :I :letter/piece-id :p-1-3 :letter/speech-key "i"
    :letter/spoken-name "i" :letter/image-object "igloo"
    :letter/words ["iris" "igloo"]}
   {:letter/id :J :letter/piece-id :p-1-4 :letter/speech-key "ji"
    :letter/spoken-name "ji" :letter/image-object "jambon"
    :letter/words ["jambon" "jockey"]}
   {:letter/id :K :letter/piece-id :p-2-0 :letter/speech-key "ka"
    :letter/spoken-name "ka" :letter/image-object "koala"
    :letter/words ["kart" "koala"]}
   {:letter/id :L :letter/piece-id :p-2-1 :letter/speech-key "elle"
    :letter/spoken-name "elle" :letter/image-object "lune"
    :letter/words ["lapin" "lune" "lion"]}
   {:letter/id :M :letter/piece-id :p-2-2 :letter/speech-key "emme"
    :letter/spoken-name "emme" :letter/image-object "mouton"
    :letter/words ["mouton" "marin"]}
   {:letter/id :N :letter/piece-id :p-2-3 :letter/speech-key "enne"
    :letter/spoken-name "enne" :letter/image-object "nuage"
    :letter/words ["nuages" "navet"]}
   {:letter/id :O :letter/piece-id :p-2-4 :letter/speech-key "o"
    :letter/spoken-name "o" :letter/image-object "orange"
    :letter/words ["ours" "orange"]}
   {:letter/id :P :letter/piece-id :p-3-0 :letter/speech-key "pé"
    :letter/spoken-name "pé" :letter/image-object "papillon"
    :letter/words ["papillon" "poire"]}
   {:letter/id :Q :letter/piece-id :p-3-1 :letter/speech-key "ku"
    :letter/spoken-name "ku" :letter/image-object "quai"
    :letter/words ["queue" "quai"]}
   {:letter/id :R :letter/piece-id :p-3-2 :letter/speech-key "erre"
    :letter/spoken-name "erre" :letter/image-object "raisin"
    :letter/words ["raisin" "rat"]}
   {:letter/id :S :letter/piece-id :p-3-3 :letter/speech-key "esse"
    :letter/spoken-name "esse" :letter/image-object "soleil"
    :letter/words ["salade" "soleil"]}
   {:letter/id :T :letter/piece-id :p-3-4 :letter/speech-key "té"
    :letter/spoken-name "té" :letter/image-object "train"
    :letter/words ["train" "tambour"]}
   {:letter/id :U :letter/piece-id :p-4-0 :letter/speech-key "u"
    :letter/spoken-name "u" :letter/image-object "usine"
    :letter/words ["uniforme" "usine"]}
   {:letter/id :V :letter/piece-id :p-4-1 :letter/speech-key "vé"
    :letter/spoken-name "vé" :letter/image-object "vache"
    :letter/words ["vache"]}
   {:letter/id :W :letter/piece-id :p-4-1 :letter/speech-key "double vé"
    :letter/spoken-name "double vé" :letter/image-object "wagon"
    :letter/words ["wagon"]}
   {:letter/id :X :letter/piece-id :p-4-2 :letter/speech-key "ixe"
    :letter/spoken-name "ixe" :letter/image-object "xylophone"
    :letter/words ["xylophone"]}
   {:letter/id :Y :letter/piece-id :p-4-3 :letter/speech-key "i grec"
    :letter/spoken-name "i grec" :letter/image-object "yo-yo"
    :letter/words ["yo-yo" "yacht"]}
   {:letter/id :Z :letter/piece-id :p-4-4 :letter/speech-key "zède"
    :letter/spoken-name "zède" :letter/image-object "zèbre"
    :letter/words ["zèbre"]}])

(defn fold-accents-lower
  "Lowercase s and fold common French diacritics to ASCII equivalents."
  [s]
  (when (string? s)
    (apply str (map #(get accent-replacements % %) (str/lower-case s)))))

(defn normalize-word
  "Normalize a French object word for accent/hyphen-insensitive comparison."
  [s]
  (some-> s fold-accents-lower (str/replace #"[\s-]+" "")))

(defn starts-with-letter?
  "True when word starts with letter-id (accent- and case-insensitive)."
  [letter-id word]
  (let [target (some-> letter-id name fold-accents-lower)
        folded (fold-accents-lower (str/trim (or word "")))]
    (boolean (and (seq target)
                  (seq folded)
                  (str/starts-with? folded target)))))

(defn word-matches-piece?
  "True when image-object depicts one of the piece's illustrated words
  (allowing singular/plural -s and hyphen normalization)."
  [image-object words]
  (let [obj (normalize-word image-object)]
    (boolean
     (and (seq obj)
          (some (fn [w]
                  (let [nw (normalize-word w)]
                    (or (= obj nw)
                        (= (str obj "s") nw)
                        (= obj (str nw "s")))))
                words)))))

(defn audio-phrase-for
  "Build the French spoken phrase for a letter entry, naming its image object."
  [{:letter/keys [spoken-name speech-key image-object spoken-object]}]
  (str (or spoken-name speech-key)
       ", comme "
       (or spoken-object image-object)))

(def by-letter
  "Map of :letter/id -> canonical mapping entry with :letter/audio-phrase."
  (into {}
        (map (fn [entry]
               [(:letter/id entry)
                (assoc entry :letter/audio-phrase (audio-phrase-for entry))]))
        alphabet-objects))

(def by-piece
  "Map of :piece/id -> vector of canonical letter entries on that piece."
  (reduce (fn [acc entry]
            (let [full (get by-letter (:letter/id entry))]
              (update acc (:letter/piece-id entry) (fnil conj []) full)))
          {}
          alphabet-objects))

(defn letter-speech-phrases
  "Map of pack :speech-text key -> French audio phrase for all 26 letters."
  []
  (into {}
        (map (fn [entry]
               [(:letter/speech-key entry) (audio-phrase-for entry)]))
        alphabet-objects))

(defn phrase-mentions-object?
  "True when audio-phrase explicitly states image-object after 'comme'."
  [audio-phrase image-object]
  (let [phrase (normalize-word audio-phrase)
        obj (normalize-word image-object)]
    (boolean (and (seq phrase)
                  (seq obj)
                  (str/includes? phrase (str "comme" obj))))))

(defn entry-errors
  "Return a vector of invariant violation strings for a single letter entry."
  [{:letter/keys [id image-object words audio-phrase] :as entry}]
  (let [phrase (or audio-phrase (audio-phrase-for entry))]
    (cond-> []
      (not (starts-with-letter? id image-object))
      (conj (str id ": image-object " (pr-str image-object)
                 " does not start with " (name id)))
      (not (word-matches-piece? image-object words))
      (conj (str id ": image-object " (pr-str image-object)
                 " is not in piece words " (pr-str words)))
      (not (every? #(starts-with-letter? id %) words))
      (conj (str id ": some piece words do not start with " (name id)
                 " in " (pr-str words)))
      (not (phrase-mentions-object? phrase image-object))
      (conj (str id ": audio phrase " (pr-str phrase)
                 " does not state " (pr-str image-object))))))

(defn validate-mapping
  "Validate a collection of letter-object entries. Returns a vector of errors."
  [entries]
  (let [ids (mapv :letter/id entries)
        missing (remove (set ids) expected-letter-ids)
        extra (remove (set expected-letter-ids) ids)]
    (cond-> (vec (mapcat entry-errors entries))
      (seq missing) (conj (str "Missing letters: " (pr-str (vec missing))))
      (seq extra) (conj (str "Unexpected letters: " (pr-str (vec extra))))
      (not= (count ids) (count (distinct ids)))
      (conj "Duplicate letter ids in mapping"))))

(defn- manifest-entry-errors [entry]
  (let [id (:letter/id entry)
        canon (get by-letter id)]
    (cond-> (entry-errors entry)
      (nil? canon)
      (conj (str "Unknown manifest letter: " id))
      (and canon (not= (:letter/piece-id canon) (:letter/piece-id entry)))
      (conj (str id ": piece-id mismatch"))
      (and canon
           (not= (:letter/image-object canon) (:letter/image-object entry)))
      (conj (str id ": image-object mismatch"))
      (and canon
           (not= (:letter/audio-phrase canon) (:letter/audio-phrase entry)))
      (conj (str id ": audio-phrase mismatch")))))

(defn validate-manifest-letters
  "Validate :puzzle/letters in an alphabet puzzle manifest against by-letter."
  [manifest]
  (let [letters (:puzzle/letters manifest)
        ids (set (map :letter/id letters))
        missing (vec (remove ids expected-letter-ids))]
    (cond-> (vec (mapcat manifest-entry-errors letters))
      (seq missing)
      (conj (str "Manifest missing letters: " (pr-str missing))))))
