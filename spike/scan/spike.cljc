(ns scan.spike
  "Stage 1 spike: the smallest implementation that runs the seven example
  cases. It is here to judge the API, not to be the library.

  A state is the string, a position in it and (for the capture style only) a
  map of captures. A step is a function from a state to a lazy sequence of
  [value state] pairs: no pairs is failure, one is success, several is a
  generator. Positions lie between characters and count from 0, as `subs`
  does."
  (:refer-clojure :exclude [find])
  (:require [clojure.string :as str])
  #?(:cljs (:require-macros [scan.spike])))

;; ---------------------------------------------------------------------------
;; Plumbing. Every sequence is built with lazy-seq, one element at a time, so
;; asking for the first result never computes a second (no chunking).

(defn start
  "The state at the beginning of string s. Internal."
  [s]
  {:s s :i 0 :caps {}})

(defn- one [v st] (list [v st]))

(defn- map1 [f coll]
  (lazy-seq
    (when-let [coll (seq coll)]
      (cons (f (first coll)) (map1 f (rest coll))))))

(defn- cat2 [xs more]
  (lazy-seq
    (if-let [xs (seq xs)]
      (cons (first xs) (cat2 (rest xs) more))
      (more))))

(defn- mapcat1 [f coll]
  (lazy-seq
    (when-let [coll (seq coll)]
      (cat2 (f (first coll)) #(mapcat1 f (rest coll))))))

(def fail
  "The step that never succeeds."
  (fn [_] nil))

(defn succeed
  "A step that yields v and does not move."
  [v]
  (fn [st] (one v st)))

(defn bind
  "Runs step, then for each of its values v runs the step (f v) from where
  step stopped. This is what the binding forms expand to."
  [step f]
  (fn [st] (mapcat1 (fn [[v st']] ((f v) st')) (step st))))

;; ---------------------------------------------------------------------------
;; Character sets. A set of characters is any predicate on a character. A
;; string or a single character is accepted wherever a set is, as in Icon.

(defn- cset [c]
  (cond (string? c) (set c)
        (char? c)   #{c}
        :else       c))

(def digits  (set "0123456789"))
(def letters (set "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"))

;; ---------------------------------------------------------------------------
;; Position steps (Icon's analysis functions). They look ahead from the cursor
;; and yield positions. They never move.

(defn any
  "The position after the character at the cursor, if it is in c."
  [c]
  (let [c (cset c)]
    (fn [{:keys [s i] :as st}]
      (when (and (< i (count s)) (c (nth s i)))
        (one (inc i) st)))))

(defn many
  "The position after the longest run of characters in c at the cursor.
  Fails if the run is empty. One result: it never offers a shorter run."
  [c]
  (let [c (cset c)]
    (fn [{:keys [s i] :as st}]
      (let [n (count s)
            j (loop [j i] (if (and (< j n) (c (nth s j))) (recur (inc j)) j))]
        (when (> j i) (one j st))))))

(defn upto
  "Generates each position, from the cursor on, that stands before a
  character in c."
  [c]
  (let [c (cset c)]
    (fn [{:keys [s i] :as st}]
      (let [n (count s)]
        ((fn from [j]
           (lazy-seq
             (loop [j j]
               (cond (>= j n)      nil
                     (c (nth s j)) (cons [j st] (from (inc j)))
                     :else         (recur (inc j))))))
         i)))))

(defn match
  "The position after sub, if sub is at the cursor."
  [sub]
  (fn [{:keys [s i] :as st}]
    (let [j (+ i (count sub))]
      (when (and (<= j (count s)) (= sub (subs s i j)))
        (one j st)))))

(defn find
  "Generates each position, from the cursor on, where sub begins."
  [sub]
  (fn [{:keys [s i] :as st}]
    ((fn from [j]
       (lazy-seq
         (when (<= j (count s))
           (when-let [k (str/index-of s sub j)]
             (cons [k st] (from (inc k)))))))
     i)))

(defn bal
  "Like upto, but only yields a position when the text between the cursor and
  it is balanced: every character in open has its character in close.
  Fails for good once a closer arrives with nothing open."
  ([c] (bal c "(" ")"))
  ([c open close]
   (let [c (cset c), open (cset open), close (cset close)]
     (fn [{:keys [s i] :as st}]
       (let [n (count s)]
         ((fn from [j depth]
            (lazy-seq
              (loop [j j, depth depth]
                (when (< j n)
                  (let [ch     (nth s j)
                        depth' (cond (open ch)  (inc depth)
                                     (close ch) (dec depth)
                                     :else      depth)]
                    (cond
                      (and (zero? depth) (c ch))
                      (cons [j st] (when-not (neg? depth') (from (inc j) depth')))

                      (neg? depth') nil
                      :else         (recur (inc j) depth')))))))
          i 0))))))

(def end
  "The position at the end of the string."
  (fn [st] (one (count (:s st)) st)))

(defn- as-position [p]
  (if (number? p)
    (fn [st] (when (<= 0 p (count (:s st))) (one p st)))
    p))

(defn pos
  "Succeeds if the cursor is at p (a number or a position step), without
  moving. (pos end) tests for the end of the string."
  [p]
  (let [p (as-position p)]
    (fn [st]
      (some (fn [[j _]] (when (= j (:i st)) (one j st))) (p st)))))

;; ---------------------------------------------------------------------------
;; Matching steps. They move the cursor and yield the text passed over.

(defn tab
  "Moves to p, a number or a position step, and yields the text between the
  old position and the new one. Given a generator, offers each position in
  turn: that is the backtracking."
  [p]
  (let [p (as-position p)]
    (fn [{:keys [s i] :as st}]
      (map1 (fn [[j _]] [(subs s (min i j) (max i j)) (assoc st :i j)])
            (p st)))))

(defn move
  "Moves n characters (back, if n is negative) and yields the text passed
  over. Fails if that would leave the string."
  [n]
  (fn [{:keys [s i] :as st}]
    (let [j (+ i n)]
      (when (<= 0 j (count s))
        (one (subs s (min i j) (max i j)) (assoc st :i j))))))

(defn lit
  "Passes over the literal string sub. Icon's =s."
  [sub]
  (tab (match sub)))

(defn re
  "Passes over a match of the regular expression at the cursor and yields
  what re-find would: the match, or a vector if the pattern has groups."
  [pattern]
  (fn [{:keys [s i] :as st}]
    #?(:clj
       (let [m (re-matcher pattern s)]
         (.region m i (count s))
         (when (.lookingAt m)
           (one (re-groups m) (assoc st :i (.end m)))))
       :cljs
       (let [flags (.-flags pattern)
             r     (js/RegExp. (.-source pattern)
                               (if (str/includes? flags "y") flags (str flags "y")))]
         (set! (.-lastIndex r) i)
         (when-let [m (.exec r s)]
           (one (if (== 1 (.-length m)) (aget m 0) (vec m))
                (assoc st :i (.-lastIndex r))))))))

;; ---------------------------------------------------------------------------
;; Combinators.

(defn alt
  "Tries each step in order from the same place. Icon's |."
  [& steps]
  (fn [st] (mapcat1 (fn [step] (step st)) steps)))

(defn opt
  "step, or nil without moving if step fails."
  [step]
  (alt step (succeed nil)))

(defn rep
  "Runs step again and again until it fails or stops moving, and yields the
  vector of its values. Like Icon's while loop it takes the first result each
  time and never backs up, so it is a plain loop however long the string."
  [step]
  (fn [st]
    (loop [acc [], st st]
      (let [[v st'] (first (step st))]
        (if (and st' (not= (:i st') (:i st)))
          (recur (conj acc v) st')
          (one acc st))))))

;; ---------------------------------------------------------------------------
;; The binding form.

(defn- expand [bindings body]
  (if (empty? bindings)
    `(fn [st#] (lazy-seq (list [(do ~@body) st#])))
    (let [[b v & more] bindings]
      (case b
        :when `(if ~v ~(expand more body) fail)
        :let  `(let ~v ~(expand more body))
        `(bind ~v (fn [~b] ~(expand more body)))))))

(defmacro step
  "Builds a step from bindings, as `for` builds a sequence. Each binding is a
  name (or destructuring form) and a step; later steps can use earlier names.
  :when test and :let [bindings] work as in `for`. The step yields body."
  [bindings & body]
  (expand bindings body))

(defn run
  "The value of step's first result on string s, or nil if it fails."
  [step s]
  (ffirst (step (start s))))

(defn run-all
  "A lazy sequence of the values of every result of step on string s."
  [step s]
  (map1 first (step (start s))))

(defmacro scan
  "Scans string s with the bindings (see `step`) and returns body for the
  first way they all succeed, or nil if there is none."
  [s bindings & body]
  `(run (step ~bindings ~@body) ~s))

(defmacro scan-all
  "Like scan, but returns a lazy sequence of body for every way the bindings
  succeed."
  [s bindings & body]
  `(run-all (step ~bindings ~@body) ~s))
