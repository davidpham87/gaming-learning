(ns generate-french-audio
  (:require [babashka.json :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.string :as str]
            [pack-edit :as pack])
  (:import (java.security MessageDigest)
           (java.text Normalizer Normalizer$Form)
           (java.nio.file Files StandardCopyOption)
           (javax.sound.sampled AudioSystem)))

(def mediapipe-version "1.5.0")
(def model-repository "litert-community/Kokoro-82M")
(def model-revision "8129e71b215716f408fc459ffc4b39cb98c9b8e0")
(def model-sha-256 "e7b931ee5d4b7104012a838c9eee240d19ea69cb3ca269041a3274f83dbb7fa1")
(def voice-id "ff_siwis")
(def locale "fr-FR")
(def speaking-rate 1)
(def sample-rate-hz 24000)
(def audio-bitrate "64")
(def audio-prefix "audio-fr-kokoro-")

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
  (str audio-prefix (subs (text-digest text) 0 12)))

(defn- run-command! [& args]
  (let [{:keys [exit out err]} (apply shell/sh args)]
    (when-not (zero? exit)
      (throw (ex-info "Audio command failed" {:args args :exit exit :out out :err err})))
    out))

(def lame-version
  (memoize
   (fn []
     (-> (run-command! "lame" "--version") str/split-lines first str/trim))))

(defn- engine-version []
  (str "MediaPipe TextToSpeech " mediapipe-version " / Kokoro-82M INT8 FP16 CPU"))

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
         "  :locale " (pr-str locale) "\n"
         "  :duration-ms " duration "\n"
         "  :media/engine " (pr-str (engine-version)) "\n"
         "  :media/voice " (pr-str voice-id) "\n"
         "  :media/rate " speaking-rate "\n"
         "  :media/sample-rate-hz " sample-rate-hz "\n"
         "  :media/model-repository " (pr-str model-repository) "\n"
         "  :media/model-revision " (pr-str model-revision) "\n"
         "  :media/model-sha-256 " (pr-str model-sha-256) "\n"
         "  :media/encoder " (pr-str (lame-version)) "\n"
         "  :media/encoding " (pr-str (str audio-bitrate " kbps mono")) "\n"
         "  :media/text-sha-256 " (pr-str (text-digest text)) "\n"
         "  :license {:license/id \"license-kokoro-french-draft\"\n"
         "            :license/name \"Kokoro-82M Apache-2.0 generated draft — review required\"\n"
         "            :license/url \"https://huggingface.co/litert-community/Kokoro-82M\"\n"
         "            :attribution \"Kokoro-82M, MediaPipe/LiteRT-LM, and LAME contributors\"\n"
         "            :usage/rights {:private-use true :review-required true :generated-audio true :license \"Apache-2.0\"}}\n"
         "  :upload/status :draft}")))

(defn- model-file []
  (io/file (or (System/getenv "MEDIAPIPE_KOKORO_MODEL")
               (str (io/file (System/getProperty "java.io.tmpdir")
                             "gaming-learning-mediapipe"
                             "kokoro_int8_fp16.litertlm")))))

(defn- python-command []
  (or (System/getenv "MEDIAPIPE_PYTHON") "python"))

(defn- cache-dir []
  (or (System/getenv "MEDIAPIPE_CACHE_DIR")
      (str (io/file (System/getProperty "java.io.tmpdir")
                    "gaming-learning-mediapipe" "cache"))))

(defn- synthesize-all! [texts wav-dir]
  (when-not (.isFile (model-file))
    (throw (ex-info "Kokoro model not found; run scripts/download_mediapipe_tts.sh"
                    {:model (.getAbsolutePath (model-file))})))
  (let [input (io/file wav-dir "input.json")
        payload {"sdk_version" mediapipe-version
                 "model_path" (.getAbsolutePath (model-file))
                 "model_sha256" model-sha-256
                 "voice_id" voice-id
                 "locale" locale
                 "speaking_rate" speaking-rate
                 "sample_rate_hz" sample-rate-hz
                 "cpu_num_threads" 4
                 "cache_dir" (cache-dir)
                 "texts" (mapv (fn [text]
                                 {:id (audio-id text) :text text})
                               texts)}]
    (spit input (json/write-str payload))
    (run-command! (python-command) "scripts/mediapipe_tts.py"
                  (.getAbsolutePath input) wav-dir)))

(defn- generate-audio! [text wav-dir mp3-dir]
  (let [id (audio-id text)
        wav (io/file wav-dir (str id ".wav"))
        mp3 (io/file mp3-dir (str id ".mp3"))]
    (when-not (.isFile wav)
      (throw (ex-info "Synthesized WAV not found" {:wav (.getAbsolutePath wav)})))
    (let [duration (duration-ms wav)]
      (run-command! "lame" "--silent" "-b" audio-bitrate "-m" "m" "-h"
                    (.getAbsolutePath wav) (.getAbsolutePath mp3))
      (asset-edn text mp3 duration))))

(defn- clean-generated-files! [output-dir]
  (doseq [file (file-seq output-dir)
          :when (and (.isFile file)
                     (str/starts-with? (.getName file) "audio-fr-")
                     (str/ends-with? (.getName file) ".mp3"))]
    (io/delete-file file)))

(defn- replace-assets [text assets]
  (pack/replace-assets text
                       #(not= :audio (:asset/kind %))
                       assets))

(defn- refresh-word-hint-audio [text]
  (let [current (edn/read-string text)
        hints (mapv (fn [exercise]
                      (mapv (fn [hint]
                              (if (= (:hint/id hint)
                                     (str "hint-" (:exercise/id exercise) "-word"))
                                (assoc hint :audio-asset/id
                                       (get-in exercise
                                               [:answer-key :reference-answer :audio-asset/id]))
                                hint))
                            (:hints exercise)))
                    (:exercises current))]
    (pack/replace-key-values text :hints hints)))

(defn- write-provenance! [output-dir text-count]
  (spit (io/file output-dir "LICENSE.md")
        (str "# Generated French draft audio\n\n"
             "These MP3 files are generated locally from the pack's prompt and reference text with "
             (engine-version) ". Voice: `" voice-id "`; locale: `" locale
             "`; speaking rate: " speaking-rate ". Output is 24 kHz mono PCM encoded with "
             (lame-version) " at " audio-bitrate " kbit/s.\n\n"
             "Model: `" model-repository "` at revision `" model-revision "`. "
             "Model SHA-256: `" model-sha-256 "`. The model and SDK are downloaded locally; "
             "synthesis makes no cloud inference requests. Kokoro weights and the runtime are Apache-2.0; "
             "review bundled lexicon and encoder notices before publication.\n\n"
             "The audio remains a draft until a French reviewer approves pronunciation and curriculum "
             "mappings. Neural synthesis reduces robotic artifacts but does not replace listening review.\n\n"
             "Each asset records its source-text SHA-256, file SHA-256, byte length, duration, engine, "
             "voice, rate, model revision, and encoder in `docs/packs/french-foundations.edn`. "
             "Engine-specific asset IDs prevent stale audio caches.\n\n"
             "Download the pinned SDK and model, then regenerate from the repository root:\n\n"
             "```bash\n"
             "scripts/download_mediapipe_tts.sh\n"
             "export MEDIAPIPE_PYTHON=/tmp/gaming-learning-mediapipe-venv/bin/python\n"
             "export MEDIAPIPE_KOKORO_MODEL=/tmp/gaming-learning-mediapipe/kokoro_int8_fp16.litertlm\n"
             "clojure -M:scripts -m generate-french-audio\n"
             "```\n\n"
             "Requires `lame` on PATH. The 295 MB model is intentionally not committed to Git. "
             "This run generated " text-count " unique audio files.\n")))

(defn- temp-dir! [prefix]
  (str (Files/createTempDirectory prefix
                                   (make-array java.nio.file.attribute.FileAttribute 0))))

(defn- delete-tree! [root]
  (doseq [file (reverse (file-seq (io/file root)))]
    (io/delete-file file true)))

(defn- publish-audio! [mp3-dir output-dir]
  (.mkdirs output-dir)
  (clean-generated-files! output-dir)
  (doseq [source (file-seq (io/file mp3-dir))
          :when (.isFile source)]
    (let [target (io/file output-dir (.getName source))]
      (Files/move (.toPath source) (.toPath target)
                  (into-array java.nio.file.CopyOption
                              [StandardCopyOption/REPLACE_EXISTING])))))

(defn -main [& [pack-path]]
  (let [pack-file (io/file (or pack-path "docs/packs/french-foundations.edn"))
        output-dir (io/file "docs/assets/audio/fr")
        text (-> (slurp pack-file)
                 (str/replace ":audio-engine :browser-tts"
                              ":audio-engine :author-supplied")
                 add-audio-ids)
        texts (speech-texts text)
        wav-dir (temp-dir! "french-mediapipe-wav-")
        mp3-dir (temp-dir! "french-mediapipe-mp3-")]
    (try
      (synthesize-all! texts wav-dir)
      (let [assets (mapv #(generate-audio! % wav-dir mp3-dir) texts)
            updated (refresh-word-hint-audio (replace-assets text assets))
            bytes (reduce + 0
                           (map (fn [text]
                                  (.length (io/file mp3-dir
                                                    (str (audio-id text) ".mp3"))))
                                texts))]
        (publish-audio! mp3-dir output-dir)
        (spit pack-file updated)
        (write-provenance! output-dir (count texts))
        (println {:audio-files (count texts)
                  :bytes bytes
                  :pack (str pack-file)}))
      (finally
        (delete-tree! wav-dir)
        (delete-tree! mp3-dir)))))
