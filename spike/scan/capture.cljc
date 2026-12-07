(ns scan.capture
  "Stage 1 spike: the capture-map style, on top of the same steps as
  scan.spike. A scan is a list of steps; steps wrapped in `as` or `collect`
  store their values under a key, and the scan returns the map."
  (:require [scan.spike :as s]))

(defn- store [step f]
  (s/bind step (fn [v] (fn [st] (list [v (update st :caps f v)])))))

(defn as
  "Runs step and stores its value (or f of its value) under key k."
  ([k step] (as k identity step))
  ([k f step] (store step (fn [caps v] (assoc caps k (f v))))))

(defn collect
  "Runs step and appends its value (or f of its value) to the vector under k."
  ([k step] (collect k identity step))
  ([k f step] (store step (fn [caps v] (update caps k (fnil conj []) (f v))))))

(defn in-order
  "Runs the steps one after another and yields the vector of their values."
  [& steps]
  (reduce (fn [so-far step]
            (s/bind so-far (fn [vs] (s/bind step (fn [v] (s/succeed (conj vs v)))))))
          (s/succeed [])
          steps))

(defn from
  "The step that f returns when given the captures so far. This is how a step
  depends on an earlier value."
  [f]
  (fn [st] ((f (:caps st)) st)))

(defn check
  "Succeeds if pred is true of the captures so far."
  [pred]
  (fn [st] (when (pred (:caps st)) (list [nil st]))))

(defn scan
  "Scans string s with the steps in order and returns the map of captures for
  the first way they all succeed, or nil if there is none."
  [s & steps]
  (when-let [[_ st] (first ((apply in-order steps) (s/start s)))]
    (:caps st)))
