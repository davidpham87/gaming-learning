(ns learning.content
  (:require [learning.animation :as animation]
            [learning.schema :as schema]))

(def pack-view-keys
  [:schema/version
   :content-pack/id
   :content-pack/version
   :content-pack/slug
   :title/i18n
   :owner/id
   :default-locale
   :supported-locales
   :visibility
   :status
   :license
   :lessons
   :exercises
   :assets
   :difficulty-profiles])

(def exercise-view-keys
  [:schema/version
   :exercise/id
   :exercise/version
   :exercise/type
   :locale
   :prompt
   :response
   :hints
   :presentation
   :difficulty])

(def single-asset-reference-keys
  #{:audio-asset/id :animation-asset/id :static-fallback-asset/id :font/id})

(def vector-asset-reference-keys
  #{:reference-audio-asset/ids})

(defn- issue [code path message details]
  (merge {:code code :path path :message message} details))

(defn- duplicates [values]
  (->> values
       frequencies
       (keep (fn [[value frequency]]
               (when (> frequency 1) value)))
       set))

(defn- duplicate-errors [values path code]
  (mapv (fn [value]
          (issue code path "Duplicate identifier" {:value value}))
        (duplicates values)))

(defn- collect-asset-references* [node path]
  (cond
    (map? node)
    (mapcat (fn [[key value]]
              (let [reference-path (conj path key)]
                (cond
                  (contains? single-asset-reference-keys key)
                  [{:key key :asset/id value :path reference-path}]

                  (contains? vector-asset-reference-keys key)
                  (if (sequential? value)
                    (mapv (fn [[index asset-id]]
                            {:key key
                             :asset/id asset-id
                             :path (conj reference-path index)})
                          (map-indexed vector value))
                    [{:key key :asset/id value :path reference-path}])

                  :else
                  (collect-asset-references* value reference-path))))
            node)

    (sequential? node)
    (mapcat (fn [[index child]]
              (collect-asset-references* child (conj path index)))
            (map-indexed vector node))

    :else
    []))

(defn collect-asset-references [node]
  (collect-asset-references* node []))

(defn- semantic-errors [pack exercise-types]
  (let [exercises (:exercises pack)
        lessons (:lessons pack)
        assets (:assets pack)
        difficulties (:difficulty-profiles pack)
        exercise-keys (set (map (juxt :exercise/id :exercise/version) exercises))
        asset-ids (set (map :asset/id assets))
        difficulty-ids (set (map :difficulty/id difficulties))
        supported-locales (set (:supported-locales pack))
        default-locale (:default-locale pack)
        locale-errors
        (concat
         (when-not (contains? supported-locales default-locale)
           [(issue :unsupported-default-locale
                   [:default-locale]
                   "Default locale must be included in supported locales"
                   {:locale default-locale})])
         (for [[index exercise] (map-indexed vector exercises)
               :when (not (contains? supported-locales (:locale exercise)))]
           (issue :unsupported-locale
                  [:exercises index :locale]
                  "Exercise locale is not supported by the pack"
                  {:locale (:locale exercise)}))
         (for [[exercise-index exercise] (map-indexed vector exercises)
               [hint-index hint] (map-indexed vector (:hints exercise))
               :when (not (contains? supported-locales (:locale hint)))]
           (issue :unsupported-locale
                  [:exercises exercise-index :hints hint-index :locale]
                  "Hint locale is not supported by the pack"
                  {:locale (:locale hint)}))
         (for [[index asset] (map-indexed vector assets)
               :when (and (contains? asset :locale)
                          (not (contains? supported-locales (:locale asset))))]
           (issue :unsupported-locale
                  [:assets index :locale]
                  "Asset locale is not supported by the pack"
                  {:locale (:locale asset)})))
        reference-errors
        (for [[lesson-index lesson] (map-indexed vector lessons)
              [ref-index reference] (map-indexed vector (:exercise-refs lesson))
              :let [exercise-key [(:exercise/id reference) (:exercise/version reference)]]
              :when (not (contains? exercise-keys exercise-key))]
          (issue :missing-exercise
                 [:lessons lesson-index :exercise-refs ref-index]
                 "Lesson reference does not resolve to an exercise version"
                 {:exercise/id (:exercise/id reference)
                  :exercise/version (:exercise/version reference)}))
        difficulty-reference-errors
        (for [[lesson-index lesson] (map-indexed vector lessons)
              [ref-index reference] (map-indexed vector (:exercise-refs lesson))
              :when (and (contains? reference :difficulty/id)
                         (not (contains? difficulty-ids (:difficulty/id reference))))]
          (issue :missing-difficulty
                 [:lessons lesson-index :exercise-refs ref-index :difficulty/id]
                 "Lesson reference does not resolve to a difficulty profile"
                 {:difficulty/id (:difficulty/id reference)}))
        type-errors
        (for [[index exercise] (map-indexed vector exercises)
              :when (not (contains? exercise-types (:exercise/type exercise)))]
          (issue :unregistered-exercise-type
                 [:exercises index :exercise/type]
                 "Exercise type is not registered"
                 {:exercise/type (:exercise/type exercise)}))
        choice-errors
        (for [[index exercise] (map-indexed vector exercises)
              :let [choice-ids (set (map :choice/id (get-in exercise [:response :choices])))]
              choice-id (get-in exercise [:answer-key :choice-ids])
              :when (not (contains? choice-ids choice-id))]
          (issue :missing-choice
                 [:exercises index :answer-key :choice-ids]
                 "Answer key references an unknown choice"
                 {:choice/id choice-id}))
        asset-reference-errors
        (for [{reference-key :key
               asset-id :asset/id
               reference-path :path}
              (collect-asset-references (dissoc pack :assets))
              :when (not (contains? asset-ids asset-id))]
          (issue :missing-asset
                 reference-path
                 "Content references an unknown asset"
                 {:reference/key reference-key :asset/id asset-id}))
        timing-errors
        (for [[exercise-index exercise] (map-indexed vector exercises)
              [hint-index hint] (map-indexed vector (:hints exercise))
              [track-index track] (map-indexed vector (get-in hint [:sync :tracks]))
              :when (> (:start-ms track) (:end-ms track))]
          (issue :invalid-hint-timing
                 [:exercises exercise-index :hints hint-index :sync :tracks track-index]
                 "Hint track starts after it ends"
                 {:start-ms (:start-ms track) :end-ms (:end-ms track)}))
        animation-errors
        (mapcat (fn [[index asset]]
                  (if (= :animation (:asset/kind asset))
                    (if-let [scene (:animation/scene asset)]
                      (animation/scene-errors scene [:assets index :animation/scene])
                      [(issue :animation/missing-scene
                              [:assets index :animation/scene]
                              "Animation assets need an embedded scene"
                              {})])
                    []))
                (map-indexed vector assets))
        position-errors
        (mapcat (fn [[lesson-index lesson]]
                  (duplicate-errors (map :position (:exercise-refs lesson))
                                    [:lessons lesson-index :exercise-refs]
                                    :duplicate-position))
                (map-indexed vector lessons))]
    (vec
     (concat
      (duplicate-errors (map (juxt :exercise/id :exercise/version) exercises)
                        [:exercises]
                        :duplicate-exercise)
      (duplicate-errors (map :lesson/id lessons) [:lessons] :duplicate-lesson)
      (duplicate-errors (map :asset/id assets) [:assets] :duplicate-asset)
      (duplicate-errors (map :difficulty/id difficulties)
                        [:difficulty-profiles]
                        :duplicate-difficulty)
      locale-errors
      reference-errors
      difficulty-reference-errors
      type-errors
      choice-errors
      asset-reference-errors
      timing-errors
      animation-errors
      position-errors))))

(defn validate-pack [pack exercise-types]
  (if-let [explanation (schema/explain schema/content-pack pack)]
    [(issue :schema/invalid
            []
            "Content pack does not match the authoring schema"
            {:explanation explanation})]
    (semantic-errors pack exercise-types)))

(defn valid-pack? [pack exercise-types]
  (empty? (validate-pack pack exercise-types)))

(def forbidden-nested-keys
  #{:answer-key :grading :solution :choice-ids :sound-choice-ids
    :reference-answer :reference-audio-asset/ids})

(defn- forbidden-key? [k]
  (or (contains? forbidden-nested-keys k)
      (and (keyword? k) (= "authoring" (namespace k)))))

(defn- redact-nested [value]
  (cond
    (map? value)
    (reduce-kv (fn [acc k v]
                 (if (forbidden-key? k)
                   acc
                   (assoc acc k (redact-nested v))))
               {}
               value)

    (vector? value)
    (mapv redact-nested value)

    (set? value)
    (into #{} (map redact-nested) value)

    (sequential? value)
    (map redact-nested value)

    :else value))

(defn learner-view [pack]
  (-> (select-keys pack pack-view-keys)
      (assoc :exercises
             (mapv (fn [exercise]
                     (-> (select-keys exercise exercise-view-keys)
                         redact-nested))
                   (:exercises pack)))
      (update :lessons redact-nested)
      (update :assets redact-nested)
      (update :title/i18n redact-nested)
      (update :license redact-nested)
      (cond-> (contains? pack :difficulty-profiles)
        (update :difficulty-profiles redact-nested))))

(defn validate-view [view]
  (if-let [explanation (schema/explain schema/content-pack-view view)]
    [(issue :schema/invalid-view
            []
            "Learner view does not match the redacted schema"
            {:explanation explanation})]
    []))
