(ns generate-french-audio
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.string :as str])
  (:import (java.security MessageDigest)
           (java.text Normalizer Normalizer$Form)
           (javax.sound.sampled AudioSystem)))

(def speech-rate 145)

(def speech-pattern
  #"(?m)^(\s*):speech-text(\s+)(\"(?:[^\"\\\\]|\\\\.)*\")(?:\s+:audio-asset/id\s+\"[^\"]+\")?")

(defn- hex [bytes]
  (apply str (map #(format "%02x" (bit-and % 0xff)) bytes)))

(defn- sha-256 [bytes]
  (hex (.digest (MessageDigest/getInstance "SHA-256") bytes)))

(defn- text-bytes [text]
  (.getBytes (Normalizer/normalize text Normalizer$Form/NFC) "UTF-8"))

(defn- text-digest [text]
  (sha-256 (text-bytes text)))

(defn- audio-id [text]
  (str "audio-fr-" (subs (text-digest text) 0 12)))

(defn- run-command! [& args]
  (let [{:keys [exit out err]} (apply shell/sh args)]
    (when-not (zero? exit)
      (throw (ex-info "Audio command failed" {:args args :exit exit :out out :err err})))
    out))

(defn- engine-version []
  (-> (run-command! "espeak-ng" "--version") str/split-lines first str/trim))

(defn- add-audio-ids [text]
  (str/replace text speech-pattern
               (fn [[_ indent whitespace speech]]
                 (str indent ":speech-text" whitespace speech
                      " :audio-asset/id " (pr-str (audio-id (edn/read-string speech)))))))

(defn- speech-texts [text]
  (distinct (map #(edn/read-string (nth % 3)) (re-seq speech-pattern text))))

(defn- duration-ms [file]
  (let [format (AudioSystem/getAudioFileFormat file)]
    (Math/round (* 1000.0 (/ (.getFrameLength format)
                             (.getFrameRate (.getFormat format)))))))

(defn- asset-edn [text file duration]
  (let [id (audio-id text)
        bytes (java.nio.file.Files/readAllBytes (.toPath file))]
    (str "{:schema/version 1\n"
         "  :asset/id " (pr-str id) "\n"
         "  :asset/kind :audio\n"
         "  :asset/role :speech\n"
         "  :media/mime \"audio/mpeg\"\n"
         "  :media/bytes " (count bytes) "\n"
         "  :media/sha-256 " (pr-str (sha-256 bytes)) "\n"
         "  :media/uri " (pr-str (str "assets/audio/fr/" id ".mp3")) "\n"
         "  :locale \"fr-FR\"\n"
         "  :duration-ms " duration "\n"
         "  :media/engine " (pr-str (engine-version)) "\n"
         "  :media/voice \"fr-fr\"\n"
         "  :media/rate " speech-rate "\n"
         "  :media/text-sha-256 " (pr-str (text-digest text)) "\n"
         "  :license {:license/id \"license-generated-french-draft\"\n"
         "            :license/name \"Generated draft audio — review required\"\n"
         "            :license/url \"https://github.com/espeak-ng/espeak-ng\"\n"
         "            :attribution \"eSpeak NG and LAME contributors\"\n"
         "            :usage/rights {:private-use true :review-required true :generated-audio true}}\n"
         "  :upload/status :draft}")))

(defn- generate-audio! [text output-dir]
  (let [id (audio-id text)
        wav (java.io.File/createTempFile "french-audio-" ".wav")
        mp3 (io/file output-dir (str id ".mp3"))]
    (try
      (run-command! "espeak-ng" "-v" "fr-fr" "-s" (str speech-rate)
            "-w" (.getAbsolutePath wav) text)
      (let [duration (duration-ms wav)]
        (io/delete-file mp3 true)
        (run-command! "lame" "--silent" "-b" "32" "-m" "m" "-h"
              (.getAbsolutePath wav) (.getAbsolutePath mp3))
        (asset-edn text mp3 duration))
      (finally
        (io/delete-file wav true)))))

(defn- clean-generated-files! [output-dir]
  (doseq [file (file-seq output-dir)
          :when (and (.isFile file)
                     (str/starts-with? (.getName file) "audio-fr-")
                     (str/ends-with? (.getName file) ".mp3"))]
    (io/delete-file file)))

(defn- replace-assets [text assets]
  (let [start (.indexOf text " :assets [")
        end (.indexOf text " :difficulty-profiles" start)]
    (when (or (neg? start) (neg? end))
      (throw (ex-info "Pack asset section not found" {})))
    (str (subs text 0 start)
         " :assets [\n"
         (str/join "\n" assets)
         "\n]\n"
         (subs text end))))

(defn- write-provenance! [output-dir text-count]
  (spit (io/file output-dir "LICENSE.md")
        (str "# Generated French draft audio\n\n"
             "These MP3 files are generated from the pack's prompt and reference text with "
             (engine-version) " and LAME 3.100. Voice: `fr-fr`; rate: " speech-rate ".\n\n"
             "The audio is synthetic and remains a draft until a French reviewer approves "
             "pronunciation and curriculum mappings. Review engine and output licensing before publication.\n\n"
             "Each asset records its source-text SHA-256, file SHA-256, byte length, duration, "
             "engine, voice, and rate in `docs/packs/french-foundations.edn`. "
             "Asset IDs are derived from the normalized source text.\n\n"
             "Regenerate from the repository root:\n\n"
             "```bash\n"
             "clojure -M:scripts -m generate-french-audio\n"
             "```\n\n"
             "Requires `espeak-ng` and `lame` on PATH. This run generated "
             text-count " unique audio files.\n")))

(defn -main [& [pack-path]]
  (let [pack-file (io/file (or pack-path "docs/packs/french-foundations.edn"))
        output-dir (io/file "docs/assets/audio/fr")
        text (-> (slurp pack-file)
                 (str/replace ":audio-engine :browser-tts"
                              ":audio-engine :author-supplied")
                 add-audio-ids)
        texts (speech-texts text)]
    (.mkdirs output-dir)
    (clean-generated-files! output-dir)
    (let [assets (mapv #(generate-audio! % output-dir) texts)
          updated (replace-assets text assets)]
      (spit pack-file updated)
      (write-provenance! output-dir (count texts))
      (println {:audio-files (count texts)
                :bytes (reduce + (map #(.length (io/file output-dir (str (audio-id %) ".mp3"))) texts))
                :pack (str pack-file)}))))
