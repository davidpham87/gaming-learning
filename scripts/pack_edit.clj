(ns pack-edit
  (:require [clojure.edn :as edn]
            [clojure.pprint :as pprint]
            [clojure.string :as str]))

(defn form-end [text start]
  (let [pairs {\( \) \[ \] \{ \}}
        length (count text)]
    (loop [index start
           stack []
           in-string? false
           escaped? false
           in-comment? false]
      (when (>= index length)
        (throw (ex-info "Unclosed EDN form" {:start start})))
      (let [ch (nth text index)]
        (cond
          in-comment?
          (recur (inc index) stack in-string? escaped? (not= \newline ch))

          in-string?
          (cond
            escaped? (recur (inc index) stack true false false)
            (= ch \\) (recur (inc index) stack true true false)
            (= ch \") (recur (inc index) stack false false false)
            :else (recur (inc index) stack true false false))

          (= ch \;) (recur (inc index) stack false false true)
          (= ch \") (recur (inc index) stack true false false)
          (contains? pairs ch) (recur (inc index) (conj stack (pairs ch)) false false false)
          (= ch (peek stack))
          (let [remaining (pop stack)]
            (if (empty? remaining)
              (inc index)
              (recur (inc index) remaining false false false)))
          :else (recur (inc index) stack false false false))))))

(defn- skip-whitespace [text index]
  (loop [index index]
    (if (and (< index (count text))
             (or (Character/isWhitespace (nth text index))
                 (= \, (nth text index))))
      (recur (inc index))
      index)))

(defn- key-label [key]
  (if-let [namespace (namespace key)]
    (str namespace "/" (name key))
    (name key)))

(defn key-value-span [text key]
  (let [pattern (re-pattern (str ":" (key-label key) "\\b"))
        matcher (re-matcher pattern text)]
    (when (.find matcher)
      (let [start (skip-whitespace text (.end matcher))]
        [start (form-end text start)]))))

(defn- replace-span [text [start end] replacement]
  (str (subs text 0 start) replacement (subs text end)))

(defn render-edn [value]
  (binding [pprint/*print-right-margin* 100]
    (str/trimr (with-out-str (pprint/pprint value)))))

(defn- indent-block [text column]
  (let [padding (apply str (repeat column " "))]
    (str/join "\n"
              (map-indexed (fn [index line]
                             (if (zero? index) line (str padding line)))
                           (str/split-lines text)))))

(defn replace-key-values [text key values]
  (let [pattern (re-pattern (str ":" (key-label key) "\\b"))
        spans (loop [offset 0
                     spans []]
                (let [matcher (re-matcher pattern (subs text offset))]
                  (if (.find matcher)
                    (let [value-start (skip-whitespace text (+ offset (.end matcher)))
                          value-end (form-end text value-start)]
                      (recur value-end (conj spans [value-start value-end])))
                    spans)))
        column (fn [[start _]]
                 (- start (inc (or (str/last-index-of text "\n" (dec start)) -1))))]
    (when-not (= (count spans) (count values))
      (throw (ex-info "EDN key count does not match replacements"
                      {:key key :found (count spans) :expected (count values)})))
    (reduce (fn [updated [span value]]
              (replace-span updated span
                            (indent-block (render-edn value) (column span))))
            text
            (reverse (map vector spans values)))))

(defn- child-form-spans [text start end]
  (loop [index (skip-whitespace text (inc start))
         spans []]
    (if (>= index (dec end))
      spans
      (let [end-index (form-end text index)]
        (recur (skip-whitespace text end-index)
               (conj spans [index end-index]))))))

(defn replace-vector-forms [text key keep? new-values]
  (let [span (key-value-span text key)
        [start end] span
        preserved (keep (fn [[form-start form-end]]
                          (let [raw (subs text form-start form-end)
                                value (edn/read-string raw)]
                            (when (keep? value) raw)))
                        (child-form-spans text start end))
        replacement (str "[\n"
                         (str/join "\n" (concat preserved (map render-edn new-values)))
                         "\n]")]
    (replace-span text span replacement)))

(defn replace-assets [text keep? new-assets]
  (let [span (key-value-span text :assets)
        [start end] span
        preserved (keep (fn [[form-start form-end]]
                          (let [raw (subs text form-start form-end)
                                asset (edn/read-string raw)]
                            (when (keep? asset)
                              {:raw raw :asset asset})))
                        (child-form-spans text start end))
        rendered-new (map (fn [asset]
                            (let [raw (if (string? asset) asset (render-edn asset))]
                              {:raw raw
                               :asset (if (string? asset) (edn/read-string asset) asset)}))
                          new-assets)
        kind-order {:audio 0 :animation 1 :image 2}
        entries (map-indexed vector (concat preserved rendered-new))
        sorted (sort-by (fn [[index {:keys [asset]}]]
                          [(get kind-order (:asset/kind asset) 3) index])
                        entries)
        replacement (str "[\n"
                         (str/join "\n" (map (comp :raw second) sorted))
                         "\n]")]
    (replace-span text span replacement)))
