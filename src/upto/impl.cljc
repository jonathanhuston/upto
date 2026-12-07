(ns ^:no-doc upto.impl
  "The machinery under upto.core. Not part of the API: anything here can
  change in any release.

  A step is a function of the subject string and a position that returns a
  lazy sequence of [value position] pairs, one pair for each way the step can
  succeed from there. No pairs is failure, one is success, several is a
  generator (Wadler's list of successes).

  Every sequence is built one element at a time with lazy-seq. The chunked
  sequences of map, mapcat and concat would compute up to 32 results when one
  was asked for.")

(defn one
  "The result of a step that succeeds in exactly one way."
  [v i]
  (list [v i]))

(defn fail
  "The step that never succeeds."
  [_ _]
  nil)

(defn map1
  "map, one element at a time."
  [f coll]
  (lazy-seq
    (when-let [coll (seq coll)]
      (cons (f (first coll)) (map1 f (rest coll))))))

(defn- cat2
  "xs followed by the sequence that the function more returns."
  [xs more]
  (lazy-seq
    (if-let [xs (seq xs)]
      (cons (first xs) (cat2 (rest xs) more))
      (more))))

(defn mapcat1
  "mapcat, one element at a time."
  [f coll]
  (lazy-seq
    (when-let [coll (seq coll)]
      (cat2 (f (first coll)) #(mapcat1 f (rest coll))))))

(defn bind
  "The step that runs step and then, for each value it yields, the step that
  f returns for that value, from where step stopped."
  [step f]
  (fn [s i]
    (mapcat1 (fn [[v j]] ((f v) s j)) (step s i))))

(defn yield
  "The step that succeeds once with the value of calling thunk, in place."
  [thunk]
  (fn [_ i] (one (thunk) i)))

(defn- results [step s]
  (when-not (string? s)
    (throw (ex-info "scan needs a string to scan" {:subject s})))
  (step s 0))

(defn run
  "The value of the first result of step on string s, or nil."
  [s step]
  (ffirst (results step s)))

(defn run-all
  "A lazy sequence of the values of every result of step on string s."
  [s step]
  (map1 first (results step s)))

#?(:clj
   (defn expand
     "The code of the step that a binding vector and a body describe."
     [bindings body]
     (when-not (vector? bindings)
       (throw (ex-info "The bindings must be a vector" {:bindings bindings})))
     (when (odd? (count bindings))
       (throw (ex-info "The bindings need an even number of forms" {:bindings bindings})))
     ((fn expand-from [bindings]
        (if (empty? bindings)
          `(yield (fn [] ~@body))
          (let [[b v & more] bindings]
            (cond
              (= b :when)  `(if ~v ~(expand-from more) fail)
              (= b :let)   `(let ~v ~(expand-from more))
              (keyword? b) (throw (ex-info (str "Unknown modifier " b ": use :when or :let")
                                           {:modifier b}))
              :else        `(bind ~v (fn [~b] ~(expand-from more)))))))
      bindings)))
