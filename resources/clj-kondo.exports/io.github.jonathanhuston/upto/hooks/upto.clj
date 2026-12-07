(ns hooks.upto
  "Teaches clj-kondo the binding forms of upto.core. Their bindings are those
  of clojure.core/for, :when and :let included, so each form is shown to
  clj-kondo as a for."
  (:require [clj-kondo.hooks-api :as api]))

(defn- as-for
  "The node for (for bindings (do body...)), or for (do body...) if there
  are no bindings."
  [bindings body]
  (let [body (api/list-node (list* (api/token-node 'do) body))]
    (if (seq (:children bindings))
      (api/list-node (list (api/token-node 'clojure.core/for) bindings body))
      body)))

(defn step
  "(step [bindings] body...)"
  [{:keys [node]}]
  (let [[_ bindings & body] (:children node)]
    (when (and bindings (api/vector-node? bindings))
      {:node (as-for bindings body)})))

(defn scan
  "(scan s [bindings] body...) and (scan-all s [bindings] body...)"
  [{:keys [node]}]
  (let [[_ s bindings & body] (:children node)]
    (when (and s bindings (api/vector-node? bindings))
      {:node (api/list-node (list (api/token-node 'do) s (as-for bindings body)))})))
