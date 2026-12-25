(ns app.state
  (:require [app.storage :as storage]
            [app.tts :as tts]
            [app.voice-input :as voice-input]
            [cljs.reader :as reader]
            [learning.cli :as cli]
            [learning.diagnostics :as diagnostics]
            [learning.session :as session]
            [reagent.core :as r]))

(defn initial-state []
  (merge {:status :loading
          :pack nil
          :error nil
          :active-section :learning
          :tts-status :idle
          :tts-supported false
          :tts-voices []
          :immersive? false
          :fullscreen? false
          :fullscreen-error? false
          :response-mode :grapheme->sound
          :voice-input-status :idle
          :diagnostics-conn (diagnostics/create-conn)
          :diagnostics-version 0
          :storage-status :loading
          :storage-error nil
          :external-storage-change? false
          :timer-paused? false
          :rules-by-lesson {}
          :draft-rules session/default-learner-rules
          :rules-error nil}
         (session/start)))

(defonce practice-state (r/atom (initial-state)))
(defonce pack-request-started? (atom false))
(defonce storage-request-started? (atom false))
(defonce storage-watch-cleanup (atom nil))

(defn now-ms []
  (js/Date.now))

(defn new-run-id []
  (if (and (exists? js/crypto) (fn? (.-randomUUID js/crypto)))
    (.randomUUID js/crypto)
    (str "run-" (now-ms) "-" (rand-int 1000000000))))

(defn ensure-run [state timestamp]
  (if (:run-id state)
    state
    (assoc state :run-id (new-run-id) :run-started-at-ms timestamp)))

(defn status-keyword [value]
  (if (keyword? value) value (keyword (str value))))

(defn asset-by-id [state asset-id]
  (some #(when (= asset-id (:asset/id %)) %)
        (get-in state [:pack :assets])))

(defn current-locale [state]
  (or (get-in state [:pack :default-locale]) tts/default-locale))

(defn lesson-rules [state lesson-index]
  (let [lesson-id (get-in state [:pack :lessons lesson-index :lesson/id])]
    (or (get-in state [:rules-by-lesson lesson-id])
        (session/effective-rules (:pack state) {:lesson-index lesson-index}))))

(defn lesson-playback [state]
  (get-in state [:pack :lessons (:lesson-index state) :playback] {}))

(defn immersive-lesson? [state]
  (true? (:immersive? (lesson-playback state))))

(defn minimal-layout? [state]
  (= :minimal (:layout (lesson-playback state))))

(defn auto-mode? [state]
  (and (:immersive? state) (immersive-lesson? state)))

(defn requires-start? [state]
  (or (true? (:requires-start? (lesson-playback state)))
      (session/timer-enabled? (:pack state) state)))

(defn auto-prompt? [state]
  (and (true? (:auto-prompt? (lesson-playback state)))
       (or (auto-mode? state)
           (and (requires-start? state) (:lesson-started? state)))))

(defn auto-reference? [state]
  (and (auto-mode? state) (true? (:auto-reference? (lesson-playback state)))))

(defn auto-advance-ms [state]
  (when (auto-mode? state)
    (:auto-advance-ms (lesson-playback state))))

(defn french-voice [state]
  (when (:tts-supported state)
    (tts/select-voice (:tts-voices state) (current-locale state))))

(defn authored-audio? [state]
  (let [ex (session/current-exercise (:pack state) state)
        p-id (get-in ex [:prompt :audio-asset/id])
        r-id (get-in ex [:answer-key :reference-answer :audio-asset/id])]
    (boolean (or (seq (:media/uri (asset-by-id state p-id)))
                 (seq (:media/uri (asset-by-id state r-id)))))))

(defn audio-enabled? [state]
  (or (authored-audio? state) (some? (french-voice state))))

(defn sound-mode? [state]
  (= :sound->grapheme (:response-mode state)))

(defn sound-prompt? [exercise state]
  (or (sound-mode? state)
      (= :sound->grapheme (get-in exercise [:prompt :mode]))))

(defn retry-lesson? [state]
  (true? (get-in state [:pack :lessons (:lesson-index state) :retry-on-error?])))

(defn sound-mode-supported? [exercise]
  (seq (get-in exercise [:presentation :sound-choices])))

(defn response-choices [exercise state]
  (if (and (sound-mode? state) (sound-mode-supported? exercise))
    (get-in exercise [:presentation :sound-choices])
    (get-in exercise [:response :choices])))

(defn scoring-rule [state]
  (let [rule (session/effective-rules (:pack state) state)]
    (when (:scoring? rule) rule)))

(defn timer-rule [state]
  (let [rule (session/effective-rules (:pack state) state)]
    (when (:timer? rule) rule)))

(defn voice-input-available? [exercise state]
  (let [choices (response-choices exercise state)]
    (boolean
     (and (= :grapheme->sound (:response-mode state))
          (not (:answered? state))
          (voice-input/supported?)
          (seq choices)
          (every? #(seq (:voice-aliases %)) choices)))))

(defn watch-storage! [promise]
  (when promise
    (.then promise
           (fn [status]
             (swap! practice-state
                    (fn [state]
                      (assoc state
                             :storage-status status
                             :storage-error
                             (when (= :memory status)
                               (or (:error @storage/runtime)
                                   (:storage-error state)))
                             :diagnostics-version
                             (inc (:diagnostics-version state)))))))))

(defn persist-transition!
  ([previous next]
   (persist-transition! previous next (now-ms)))
  ([previous next timestamp]
   (let [entities (diagnostics/transition-entities
                   (:pack next) previous next timestamp)]
     (when (or (seq (:runs entities)) (seq (:attempts entities)))
       (diagnostics/transact-entities! (:diagnostics-conn next) entities)
       (swap! practice-state update :diagnostics-version inc)
       (watch-storage! (storage/persist-entities! entities))))))

(defn persist-settings! [lesson-id rules timestamp]
  (watch-storage! (storage/persist-settings! lesson-id rules timestamp)))

(defn- apply-snapshot! [snapshot]
  (let [conn (:diagnostics-conn @practice-state)]
    (when (or (seq (:runs snapshot)) (seq (:attempts snapshot)))
      (diagnostics/restore! conn (:runs snapshot) (:attempts snapshot))))
  (swap! practice-state
         (fn [state]
           (let [settings (merge (:settings snapshot) (:rules-by-lesson state))
                 idx (:lesson-index state)
                 lid (get-in state [:pack :lessons idx :lesson/id])
                 saved (get settings lid)
                 rules (or saved (lesson-rules state idx))
                 inactive? (and (nil? (:run-id state))
                                (empty? (:attempts state))
                                (not (:lesson-started? state)))]
             (cond-> (assoc state
                            :storage-status (:status snapshot)
                            :storage-error (:error snapshot)
                            :rules-by-lesson settings
                            :diagnostics-version
                            (inc (:diagnostics-version state)))
               inactive? (assoc :rules saved :draft-rules rules))))))

(defn init-storage! []
  (when-let [cleanup @storage-watch-cleanup] (cleanup))
  (reset! storage-watch-cleanup
          (storage/watch-external-changes!
           #(swap! practice-state assoc :external-storage-change? true)))
  (when (compare-and-set! storage-request-started? false true)
    (-> (storage/init!)
        (.then apply-snapshot!)
        (.catch (fn [error]
                  (swap! practice-state assoc
                         :storage-status :memory
                         :storage-error (storage/error-message error)))))))

(defn- install-pack! [edn]
  (let [pack (reader/read-string edn)
        errors (cli/validation-errors pack {:strict? true})]
    (if (seq errors)
      (throw (ex-info "French pack validation failed" {:errors errors}))
      (swap! practice-state
             (fn [state]
               (let [lid (get-in pack [:lessons 0 :lesson/id])
                     saved (get-in state [:rules-by-lesson lid])
                     defaults (session/effective-rules pack {:lesson-index 0})]
                 (merge state
                        {:status :ready :pack pack :error nil
                         :response-mode :grapheme->sound
                         :timer-paused? false}
                        (session/start)
                        {:rules saved
                         :draft-rules (or saved defaults)})))))))

(defn load-pack! []
  (-> (js/fetch "./packs/french-foundations.edn")
      (.then (fn [response]
               (if (.-ok response)
                 (.text response)
                 (throw (js/Error. (str "Pack HTTP " (.-status response)))))))
      (.then install-pack!)
      (.catch (fn [error]
                (swap! practice-state assoc
                       :status :error
                       :error (or (.-message error) (str error)))))))

(defn start-pack-load! []
  (when (compare-and-set! pack-request-started? false true)
    (load-pack!)))

(defn retry-load! []
  (reset! pack-request-started? false)
  (swap! practice-state
         (fn [state]
           (let [pack (:pack state)
                 lid (get-in pack [:lessons 0 :lesson/id])
                 saved (get-in state [:rules-by-lesson lid])
                 defaults (session/effective-rules pack {:lesson-index 0})]
             (merge state {:status :loading :error nil
                           :response-mode :grapheme->sound
                           :timer-paused? false}
                    (session/start)
                    {:rules saved
                     :draft-rules (or saved defaults)}))))
  (start-pack-load!))

(defn selected-lesson-state [state lesson-index]
  (let [rules (lesson-rules state lesson-index)]
    (merge state
           (session/start)
           {:lesson-index lesson-index
            :rules rules
            :draft-rules rules
            :response-mode :grapheme->sound
            :timer-paused? false
            :immersive? false
            :fullscreen? false
            :fullscreen-error? false})))

(defn set-section! [section]
  (when (contains? #{:learning :games} section)
    (swap! practice-state assoc :active-section section)))

(defn update-draft-rule! [rule-key value]
  (swap! practice-state
         (fn [state]
           (assoc state
                  :draft-rules (assoc (:draft-rules state) rule-key value)
                  :rules-error nil))))

(defn reset-draft-rules! []
  (swap! practice-state
         (fn [state]
           (let [defaults (session/effective-rules
                           (:pack state) (assoc state :rules nil))]
             (assoc state :draft-rules defaults :rules-error nil)))))

(defn clear-local-data! []
  (let [new-conn (diagnostics/create-conn)]
    (swap! practice-state
           (fn [state]
             (let [defaults (session/effective-rules
                             (:pack state) (assoc state :rules nil))]
               (merge state
                      (session/start)
                      {:diagnostics-conn new-conn
                       :diagnostics-version (inc (:diagnostics-version state))
                       :rules-by-lesson {}
                       :rules nil
                       :draft-rules defaults
                       :timer-paused? false
                       :external-storage-change? false}))))
    (watch-storage! (storage/clear-all!))))

(defn export-diagnostics-json []
  (let [state @practice-state]
    (storage/export-snapshot (:diagnostics-conn state)
                             (:rules-by-lesson state))))
