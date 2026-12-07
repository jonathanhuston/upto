(ns upto.core
  "String scanning in the style of the Icon programming language: a cursor
  moving through a string, character sets, positions as values, and
  backtracking when a guess fails.

    (require '[upto.core :as u])

    (u/scan \"x = 42\"
      [_ (u/tab (u/upto u/letters))
       k (u/tab (u/many u/letters))
       _ (u/tab (u/upto u/digits))
       v (u/tab (u/many u/digits))]
      {k (parse-long v)})
    ;; => {\"x\" 42}

  Everything here is a step: something that is tried at the cursor and
  succeeds in no way, one way or several ways. There are two kinds, as in
  Icon.

  Position steps look ahead from the cursor and yield a position without
  moving: any, many, upto, match, find, bal and end.

  Matching steps move the cursor and yield the text they pass over: tab,
  move, lit and re.

  The usual idiom is the pair: (tab (upto \",\")), (tab (many digits)). When a
  later step fails, the scan goes back to the last step that had another
  result to offer and carries on from there.

  Positions lie between characters and count from 0, as in subs: 0 is before
  the first character and (count s) is after the last. Icon counts from 1.
  A position is an index in UTF-16 code units, as everywhere in Clojure and
  ClojureScript strings.

  A character set is any predicate on a character: a Clojure set, a function,
  or one of letters and digits. A string stands for the set of its characters
  and a single character for itself.

  How a step is represented is not part of the API. Build steps from the
  functions here and combine them with step, alt, opt and rep."
  (:refer-clojure :exclude [find])
  (:require [clojure.string :as str]
            [upto.impl :as impl])
  #?(:cljs (:require-macros [upto.core])))

;; ---------------------------------------------------------------------------
;; Character sets

(def digits
  "The set of the characters 0 to 9. An ordinary Clojure set, so it can be
  extended.

    (scan \"room 101\" [_ (tab (upto digits)) n (tab (many digits))] n)   ;; => \"101\"
    (scan \"3.14 m\" [n (tab (many (conj digits \\.)))] n)               ;; => \"3.14\""
  (set "0123456789"))

(def letters
  "The set of the 52 unaccented letters a to z and A to Z, as Icon's &letters.
  An ordinary Clojure set, so it can be extended. For letters in the Unicode
  sense pass a predicate of your own.

    (scan \"total: 8\" [k (tab (many letters))] k)                  ;; => \"total\"
    (scan \"max_len = 8\" [k (tab (many (into letters \"_\")))] k)   ;; => \"max_len\""
  (set "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"))

(defn- char-set
  "The predicate for a character set given as a string, a character or a
  predicate."
  [c]
  (cond
    (string? c) (let [chars (set c)] (fn [ch] (contains? chars ch)))
    (char? c)   (fn [ch] (= ch c))
    (ifn? c)    c
    :else       (throw (ex-info "Not a character set: give a set, a predicate, a string or a character"
                                {:value c}))))

(defn- char-at [s i]
  #?(:clj  (.charAt ^String s (int i))
     :cljs (.charAt s i)))

;; ---------------------------------------------------------------------------
;; Position steps: look ahead, yield a position, do not move.

(defn any
  "A position step. Yields the position after the character at the cursor if
  that character is in the set c, and fails otherwise.

    (scan \"+12\" [sign (tab (any \"+-\"))] sign)   ;; => \"+\"
    (scan \"12\"  [sign (tab (any \"+-\"))] sign)   ;; => nil"
  [c]
  (let [in-set? (char-set c)]
    (fn [s i]
      (when (and (< i (count s)) (in-set? (char-at s i)))
        (impl/one (inc i) i)))))

(defn many
  "A position step. Yields the position after the longest run of characters
  in the set c at the cursor, and fails if there is no such character there.
  It yields one position only: it never offers a shorter run.

  This is Icon's many, a run of characters from a set. To repeat a step, see
  rep.

    (scan \"2026-12-07\" [year (tab (many digits))] year)   ;; => \"2026\""
  [c]
  (let [in-set? (char-set c)]
    (fn [s i]
      (let [n (count s)
            j (loop [j i]
                (if (and (< j n) (in-set? (char-at s j)))
                  (recur (inc j))
                  j))]
        (when (> j i)
          (impl/one j i))))))

(defn upto
  "A position step and a generator. Yields each position, from the cursor
  on, that stands before a character in the set c: the nearest first, and
  the next whenever what follows fails.

    (scan \"name: Ada\" [k (tab (upto \":\"))] k)   ;; => \"name\"
    (scan-all \"a,b,c\" [i (upto \",\")] i)         ;; => (1 3)"
  [c]
  (let [in-set? (char-set c)]
    (fn [s i]
      (let [n (count s)]
        ((fn from [j]
           (lazy-seq
             (loop [j j]
               (cond
                 (>= j n)                nil
                 (in-set? (char-at s j)) (cons [j i] (from (inc j)))
                 :else                   (recur (inc j))))))
         i)))))

(defn match
  "A position step. Yields the position after the string sub if sub is at
  the cursor, and fails otherwise. (lit sub) is (tab (match sub)).

    (scan \"https://x\" [i (match \"https\")] i)   ;; => 5"
  [sub]
  (let [len (count sub)]
    (fn [s i]
      (let [j (+ i len)]
        (when (and (<= j (count s)) (= sub (subs s i j)))
          (impl/one j i))))))

(defn find
  "A position step and a generator. Yields each position, from the cursor
  on, where the string sub begins: the nearest first, and the next whenever
  what follows fails. Occurrences may overlap.

  The name is also in clojure.core, so require this namespace with an alias.

    (scan-all \"banana\" [i (find \"an\")] i)             ;; => (1 3)
    (scan \"a -> b\" [left (tab (find \" -> \"))] left)   ;; => \"a\""
  [sub]
  (fn [s i]
    ((fn from [j]
       (lazy-seq
         (when (<= j (count s))
           (when-let [k (str/index-of s sub j)]
             (cons [k i] (from (inc k)))))))
     i)))

(defn bal
  "A position step and a generator. Like upto, but yields a position only
  if the text between the cursor and that position is balanced: every
  character from the set open has been closed by one from the set close.
  The brackets are ( and ) unless given. Once a closing character arrives
  with nothing open, there are no more positions.

  All opening characters count alike, and so do all closing ones: bal does
  not check that a [ is closed by a ] and not by a ).

    (scan \"f(x, y), z\" [a (tab (bal \",\"))] a)             ;; => \"f(x, y)\"
    (scan \"[1, [2, 3]], 4\" [a (tab (bal \",\" \"[\" \"]\"))] a)   ;; => \"[1, [2, 3]]\""
  ([c] (bal c "(" ")"))
  ([c open close]
   (let [in-set? (char-set c)
         open?   (char-set open)
         close?  (char-set close)]
     (fn [s i]
       (let [n (count s)]
         ((fn from [j depth]
            (lazy-seq
              (loop [j j, depth depth]
                (when (< j n)
                  (let [ch    (char-at s j)
                        after (cond (open? ch)  (inc depth)
                                    (close? ch) (dec depth)
                                    :else       depth)]
                    (cond
                      (and (zero? depth) (in-set? ch))
                      (cons [j i] (when-not (neg? after) (from (inc j) after)))

                      (neg? after) nil
                      :else        (recur (inc j) after)))))))
          i 0))))))

(def end
  "A position step. Yields the position at the end of the string.

    (scan \"key=a=b\" [_ (tab (upto \"=\")) _ (move 1) v (tab end)] v)   ;; => \"a=b\"
    (scan \"42\"  [n (tab (many digits)) _ (pos end)] n)               ;; => \"42\"
    (scan \"42x\" [n (tab (many digits)) _ (pos end)] n)               ;; => nil"
  (fn [s i] (impl/one (count s) i)))

(defn- position-step
  "The position step for p: p itself, or the step that yields the number p
  if p is a position in the string."
  [p]
  (cond
    (integer? p) (fn [s i] (when (<= 0 p (count s)) (impl/one p i)))
    (fn? p)      p
    :else        (throw (ex-info "Not a position: give a number or a position step such as (upto \",\")"
                                 {:value p}))))

(defn- position
  "j, checked to be a position."
  [j]
  (when-not (integer? j)
    (throw (ex-info "tab and pos take position steps, such as (upto \",\"), which yield numbers. This step yielded something else"
                    {:value j})))
  j)

(defn pos
  "Succeeds, without moving, if the cursor is at the position p. p is a number
  or a position step. Yields the position. (pos end) tests for the end of
  the string and (pos 0) for the beginning.

    (scan \"42\"  [n (tab (many digits)) _ (pos end)] n)   ;; => \"42\"
    (scan \"42x\" [n (tab (many digits)) _ (pos end)] n)   ;; => nil"
  [p]
  (let [p (position-step p)]
    (fn [s i]
      (when (some (fn [[j _]] (= (position j) i)) (p s i))
        (impl/one i i)))))

;; ---------------------------------------------------------------------------
;; Matching steps: move the cursor, yield the text passed over.

(defn tab
  "A matching step. Moves the cursor to the position p and yields the text
  between the old position and the new one. p is a number or a position
  step. If the position step is a generator, tab offers each of its
  positions in turn: when a later step fails, the cursor goes to the next
  one. Moving backwards is allowed; a number outside the string fails.

    (scan \"name: Ada\" [k (tab (upto \":\"))] k)   ;; => \"name\"
    (scan \"name: Ada\" [k (tab 4)] k)            ;; => \"name\"

    ;; the first colon is the wrong one, so tab moves on to the second
    (scan \"a:b:80\" [host (tab (upto \":\"))
                    _    (move 1)
                    port (tab (many digits))
                    _    (pos end)]
      [host port])
    ;; => [\"a:b\" \"80\"]"
  [p]
  (let [p (position-step p)]
    (fn [s i]
      (impl/map1 (fn [[j _]]
                   (let [j (position j)]
                     [(subs s (min i j) (max i j)) j]))
                 (p s i)))))

(defn move
  "A matching step. Moves the cursor n characters, backwards if n is
  negative, and yields the text passed over. Fails if that would leave the
  string.

    (scan \"4:spam\" [n (tab (many digits))
                    _ (move 1)
                    w (move (parse-long n))]
      w)
    ;; => \"spam\""
  [n]
  (fn [s i]
    (let [j (+ i n)]
      (when (<= 0 j (count s))
        (impl/one (subs s (min i j) (max i j)) j)))))

(defn lit
  "A matching step. Passes over the string sub if it is at the cursor and
  yields it; fails otherwise. Icon writes this =sub.

    (scan \"v1.2\" [_ (lit \"v\") n (tab end)] n)   ;; => \"1.2\""
  [sub]
  (tab (match sub)))

(defn re
  "A matching step. Passes over a match of the regular expression at the
  cursor and yields what re-find would: the matched text, or a vector of the
  match and its groups if the pattern has groups. The match must begin at
  the cursor. It yields the one match the regex engine prefers and never
  offers another.

  The pattern sees the whole string, so ^ means the beginning of the string
  and not the cursor, and a look-behind can look behind the cursor.

    (scan \"id-0042\" [_ (lit \"id-\") n (re #\"[0-9]{4}\")] n)       ;; => \"0042\"
    (scan \"10:14\" [[_ h m] (re #\"([0-9]+):([0-9]+)\")] [h m])   ;; => [\"10\" \"14\"]"
  [pattern]
  #?(:clj
     (fn [s i]
       (let [m (re-matcher pattern s)]
         (doto m
           (.region i (count s))
           (.useAnchoringBounds false)
           (.useTransparentBounds true))
         (when (.lookingAt m)
           (impl/one (re-groups m) (.end m)))))
     :cljs
     (let [flags  (.-flags pattern)
           sticky (js/RegExp. (.-source pattern)
                              (if (str/includes? flags "y") flags (str flags "y")))]
       (fn [s i]
         (set! (.-lastIndex sticky) i)
         (when-let [m (.exec sticky s)]
           (impl/one (if (== 1 (.-length m)) (aget m 0) (vec m))
                     (.-lastIndex sticky)))))))

;; ---------------------------------------------------------------------------
;; Combinators

(defn alt
  "Tries each step in turn from the same place: every result of the first,
  then every result of the second, and so on. Icon writes this with |.
  Works on position steps and on matching steps alike.

    (scan \"yes\" [w (alt (lit \"no\") (lit \"yes\"))] w)   ;; => \"yes\"

    ;; up to the next comma or, failing that, to the end
    (scan \"a,b\" [x (tab (alt (upto \",\") end))] x)    ;; => \"a\"
    (scan \"ab\"  [x (tab (alt (upto \",\") end))] x)    ;; => \"ab\""
  [& steps]
  (fn [s i]
    (impl/mapcat1 (fn [step] (step s i)) steps)))

(defn opt
  "Tries step and, if it fails, succeeds anyway with nil and without moving.

    (scan \"-5\" [sign (opt (lit \"-\")) n (tab (many digits))] [sign n])   ;; => [\"-\" \"5\"]
    (scan \"5\"  [sign (opt (lit \"-\")) n (tab (many digits))] [sign n])   ;; => [nil \"5\"]"
  [step]
  (alt step (fn [_ i] (impl/one nil i))))

(defn rep
  "Runs step over and over until it fails or stops moving the cursor, and
  yields the vector of its values, which is empty if step failed at once.
  It always succeeds.

  Like Icon's while loop, rep takes the first result of step each time and
  never goes back to try a shorter repetition. It is a plain loop, so the
  length of the string does not matter.

    (scan \"1,2,3\"
      [n  (tab (many digits))
       ns (rep (step [_ (lit \",\") n (tab (many digits))] n))]
      (into [n] ns))
    ;; => [\"1\" \"2\" \"3\"]"
  [step]
  (fn [s i]
    (loop [values [], i i]
      (let [[v j :as result] (first (step s i))]
        (if (and result (not= j i))
          (recur (conj values v) j)
          (impl/one values i))))))

;; ---------------------------------------------------------------------------
;; The binding forms

#?(:clj
   (defmacro step
     "Makes one step out of several, written as for writes a sequence. Each
  binding is a name (or a destructuring form) and a step. The steps run in
  order, each from where the one before stopped, and a later step can use
  the names bound before it. As in for, :when test abandons this attempt if
  test is false and :let [name value ...] binds ordinary values. The new
  step yields the value of body.

  When any step fails, the scan goes back to the most recent step with
  another result to offer and continues from there.

    (def word (step [_ (tab (upto letters))
                     w (tab (many letters))]
                w))
    (scan \"-- tea, please\" [a word b word] [a b])   ;; => [\"tea\" \"please\"]

    ;; a later step uses an earlier value
    (def field (step [n (tab (many digits))
                      _ (lit \":\")
                      w (move (parse-long n))]
                 w))
    (scan \"4:spam3:egg\" [fields (rep field)] fields)   ;; => [\"spam\" \"egg\"]

    ;; a check in the middle
    (def month (step [m (tab (many digits))
                      :let [m (parse-long m)]
                      :when (<= 1 m 12)]
                 m))
    (scan \"13\" [m month] m)   ;; => nil"
     {:arglists '([bindings & body])}
     [bindings & body]
     (impl/expand bindings body)))

#?(:clj
   (defmacro scan
     "Scans the string s. The bindings are those of step: names and steps, with
  :when and :let. Returns the value of body for the first way all the steps
  succeed, or nil if there is none. The scan starts at the beginning of s
  and need not reach the end; add (pos end) to insist that it does.

  A body that returns nil cannot be told from a failed scan.

    (scan \"x = 42\"
      [_ (tab (upto letters))
       k (tab (many letters))
       _ (tab (upto digits))
       v (tab (many digits))]
      {k (parse-long v)})
    ;; => {\"x\" 42}

    (scan \"x = ?\" [_ (tab (upto digits))] :found)   ;; => nil"
     {:arglists '([s bindings & body])}
     [s bindings & body]
     `(impl/run ~s ~(impl/expand bindings body))))

#?(:clj
   (defmacro scan-all
     "Like scan, but returns a lazy sequence of the value of body for every way
  the steps succeed, in the order the scan finds them. Nothing is computed
  until it is asked for.

    (scan-all \"banana\" [i (find \"an\")] i)   ;; => (1 3)

    (scan-all \"a:b:c\" [left  (tab (upto \":\"))
                       _     (move 1)
                       right (tab end)]
      [left right])
    ;; => ([\"a\" \"b:c\"] [\"a:b\" \"c\"])"
     {:arglists '([s bindings & body])}
     [s bindings & body]
     `(impl/run-all ~s ~(impl/expand bindings body))))
