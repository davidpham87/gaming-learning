(ns audio-metadata
  (:import (java.security MessageDigest)
           (java.text Normalizer Normalizer$Form)))

(def audio-prefix "audio-fr-kokoro-")

(defn- hex [bytes]
  (apply str (map #(format "%02x" (bit-and % 0xff)) bytes)))

(defn sha-256 [bytes]
  (hex (.digest (MessageDigest/getInstance "SHA-256") bytes)))

(defn text-bytes [value]
  (.getBytes (Normalizer/normalize (str value) Normalizer$Form/NFC) "UTF-8"))

(defn text-digest [text]
  (sha-256 (text-bytes text)))

(defn prosody-digest [text {:keys [rate emphasis]}]
  (let [payload (if (or rate emphasis)
                  (str text "\u001f" (if (nil? rate) 1 rate) "\u001f"
                       (when emphasis
                         (str (:start-ratio emphasis) ","
                              (:end-ratio emphasis) ","
                              (:gain emphasis))))
                  text)]
    (sha-256 (text-bytes payload))))

(defn audio-id
  ([text]
   (audio-id text nil))
  ([text prosody]
   (str audio-prefix (subs (prosody-digest text prosody) 0 12))))

(defn prompt-prosody [prompt]
  (when (or (contains? prompt :audio-rate)
            (contains? prompt :audio-emphasis))
    {:rate (get prompt :audio-rate 1)
     :emphasis (:audio-emphasis prompt)}))

(defn reference-prosody [reference]
  (when (contains? reference :audio-rate)
    {:rate (:audio-rate reference)}))
