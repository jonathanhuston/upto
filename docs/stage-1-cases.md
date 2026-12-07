# Stage 1: the seven cases, side by side

7 December 2026. Written for Jonathan to choose the API style, the name, and whether this is
worth a library. All the code below was in `spike/scan/cases.cljc` and was run by the tests.

**Outcome:** Jonathan chose the binding form, the name `upto`, positions from 0, all three
platforms and EPL 2.0. The spike was removed when the library was written; it is in the git
history at commit `51683dd`. The `spike/` paths below refer to that commit.

## What was built

- `spike/scan/spike.cljc`: 276 lines, no dependencies. The steps, a few combinators, and the
  binding form (`scan`, `scan-all`, `step`).
- `spike/scan/capture.cljc`: 44 lines. The capture-map style on the same steps.
- `spike/scan/cases.cljc`: each case as regex, `Matcher`, binding form and capture map.
- `spike/scan/cases_test.cljc`: one test per case asserting that all versions give the same
  answers, plus tests for generators, laziness and a 600,000-character line.
- `spike/icon/cases.icn`: the same cases in Icon, run with Gcon. Its output matches.

The tests pass on the JVM (170 assertions), under Babashka (170) and under Node (129; the
`Matcher` versions exist only on the JVM). The source is the same on all three; the regex step is
the only platform-specific code.

In the code below `s` is the spike, `c` the capture layer and `str` is `clojure.string`.

## The verdicts in one table

| # | Case | Shortest | Clearest | Notes |
|---|---|---|---|---|
| 1 | `key = value` | regex | regex | One line. The library is four. |
| 2 | Every word | regex | regex | `re-seq` is hard to beat. |
| 3 | Length-prefixed fields | library | library | Regex and `Matcher` both need index arithmetic. |
| 4 | CSV line | regex | library | The regex needs a trick and is hard to read. |
| 5 | Top-level arguments | library | library | Regex cannot do it at all past one level. |
| 6 | `host:port` | regex | regex | One line; regex backtracks by itself. |
| 7 | Date with fallback | regex | library | The library version reads as the format. |

Regex wins three outright, the library wins two outright, and two are a trade of length for
clarity. That is roughly what the handoff predicted.

---

## 1. `key = value`

`"  retries = 42  # default"` gives `["retries" 42]`.

Regex:

```clojure
(when-let [[_ k v] (re-find #"([A-Za-z]+)[^0-9]*([0-9]+)" line)]
  [k (parse-long v)])
```

`Matcher`:

```clojure
(let [m (re-matcher #"[A-Za-z]+" line)]
  (when (.find m)
    (let [k (.group m)]
      (.usePattern m #"[0-9]+")
      (when (.find m)
        [k (parse-long (.group m))]))))
```

Binding form:

```clojure
(s/scan line
  [_ (s/tab (s/upto s/letters))
   k (s/tab (s/many s/letters))
   _ (s/tab (s/upto s/digits))
   v (s/tab (s/many s/digits))]
  [k (parse-long v)])
```

Capture map:

```clojure
(c/scan line
  (s/tab (s/upto s/letters))
  (c/as :k (s/tab (s/many s/letters)))
  (s/tab (s/upto s/digits))
  (c/as :v parse-long (s/tab (s/many s/digits))))
;; => {:k "retries", :v 42}
```

**Verdict:** regex wins. This is the warm-up, and the capture map is at its best here.

## 2. Every word in a line

`"It's 10:14, time for tea"` gives `["It" "s" "time" "for" "tea"]`.

Regex:

```clojure
(vec (re-seq #"[A-Za-z]+" line))
```

`Matcher`:

```clojure
(let [m (re-matcher #"[A-Za-z]+" line)]
  (loop [out []]
    (if (.find m)
      (recur (conj out (.group m)))
      out)))
```

Binding form:

```clojure
(s/scan line
  [ws (s/rep (s/step [_ (s/tab (s/upto s/letters))
                      w (s/tab (s/many s/letters))]
               w))]
  ws)
```

Capture map:

```clojure
(c/scan line
  (s/rep (c/in-order
           (s/tab (s/upto s/letters))
           (c/collect :words (s/tab (s/many s/letters))))))
;; => {:words ["It" "s" "time" "for" "tea"]}
```

**Verdict:** regex wins. Icon's two-line `while` loop becomes a `rep` around a `step`, which is
heavier than the original. This case argues for a shorthand, or for leaving it to `re-seq`.

## 3. Length-prefixed fields

`"4:spam3:egg"` gives `["spam" "egg"]`; `"4:spa"` gives `nil`.

Regex:

```clojure
(loop [remaining line, out []]
  (if (empty? remaining)
    out
    (when-let [[prefix n] (re-find #"^([0-9]+):" remaining)]
      (let [from (count prefix)
            to   (+ from (parse-long n))]
        (when (<= to (count remaining))
          (recur (subs remaining to) (conj out (subs remaining from to))))))))
```

`Matcher`:

```clojure
(let [m (re-matcher #"([0-9]+):" line)
      n (count line)]
  (loop [at 0, out []]
    (if (= at n)
      out
      (do (.region m at n)
          (when (.lookingAt m)
            (let [from (.end m)
                  to   (+ from (parse-long (.group m 1)))]
              (when (<= to n)
                (recur to (conj out (subs line from to))))))))))
```

Binding form:

```clojure
(def field
  (s/step [n (s/tab (s/many s/digits))
           _ (s/lit ":")
           w (s/move (parse-long n))]
    w))

(s/scan line
  [fs (s/rep field)
   _  (s/pos s/end)]
  fs)
```

Capture map:

```clojure
(c/scan line
  (s/rep (c/in-order
           (c/as :n parse-long (s/tab (s/many s/digits)))
           (s/lit ":")
           (c/collect :fields (c/from #(s/move (:n %))))))
  (s/pos s/end))
;; => {:n 3, :fields ["spam" "egg"]}
```

**Verdict:** the library wins clearly, and the binding form wins over the capture map. The
capture map needs `from` to reach an earlier value, and the scratch key `:n` leaks into the
result.

## 4. A CSV line with quoted fields and doubled quotes

`a,"b,c","say ""hi""",,d` gives `["a" "b,c" "say \"hi\"" "" "d"]`.

Regex:

```clojure
;; Every field is made to follow a comma, or an empty first field is lost.
(mapv (fn [[_ quoted bare]]
        (if quoted (str/replace quoted "\"\"" "\"") bare))
      (re-seq #",(?:\"((?:[^\"]|\"\")*)\"|([^,]*))" (str "," line)))
```

`Matcher`:

```clojure
(let [m (re-matcher #"\"((?:[^\"]|\"\")*)\"|[^,]*" line)
      n (count line)]
  (loop [at 0, out []]
    (.region m at n)
    (when (.lookingAt m)
      (let [quoted (.group m 1)
            out    (conj out (if quoted
                               (str/replace quoted "\"\"" "\"")
                               (.group m)))
            at     (.end m)]
        (cond (= at n)                 out
              (= \, (.charAt line at)) (recur (inc at) out))))))
```

Binding form:

```clojure
(def not-quote #(not= % \"))

(def quoted
  (s/step [_     (s/lit "\"")
           parts (s/rep (s/alt (s/tab (s/many not-quote))
                               (s/step [_ (s/lit "\"\"")] "\"")))
           _     (s/lit "\"")]
    (apply str parts)))

(def bare (s/tab (s/alt (s/upto ",") s/end)))

(def csv-field (s/alt quoted bare))

(s/scan line
  [f  csv-field
   fs (s/rep (s/step [_ (s/lit ",")
                      f csv-field]
               f))
   _  (s/pos s/end)]
  (into [f] fs))
```

Capture map:

```clojure
(def quoted-c
  (c/in-order (s/lit "\"")
              (s/rep (s/alt (s/tab (s/many not-quote)) (s/lit "\"\"")))
              (s/lit "\"")))

(defn- unquoted [[_ parts _]]
  (str/replace (apply str parts) "\"\"" "\""))

(def csv-field-c
  (s/alt (c/collect :fields unquoted quoted-c)
         (c/collect :fields bare)))

(c/scan line
  csv-field-c
  (s/rep (c/in-order (s/lit ",") csv-field-c))
  (s/pos s/end))
;; => {:fields ["a" "b,c" "say \"hi\"" "" "d"]}
```

**Verdict:** the regex is shortest, but it only works with a comma glued to the front of the
line, and few people could read it cold. The binding form is three times as long and says what a
field is. On a line that is not CSV (`"a"b,c`) the three give three different answers; the test
suite records that.

## 5. Top-level arguments

`"f(a, g(b, c), d)"` gives `["a" "g(b, c)" "d"]`.

Regex, correct for one level of nesting only:

```clojure
(when-let [[_ inside] (re-find #"\((.*)\)" call)]
  (mapv str/trim (re-seq #"(?:[^,()]|\([^()]*\))+" inside)))
```

`Matcher`, used as a tokenizer with a hand-kept depth:

```clojure
(let [m (re-matcher #"\(" call)]
  (when (.find m)
    (.usePattern m #"[(),]")
    (loop [depth 0, from (.end m), out []]
      (when (.find m)
        (let [ch  (.group m)
              arg #(str/trim (subs call from (.start m)))]
          (cond
            (= ch "(")   (recur (inc depth) from out)
            (pos? depth) (recur (if (= ch ")") (dec depth) depth) from out)
            (= ch ")")   (conj out (arg))
            :else        (recur depth (.end m) (conj out (arg)))))))))
```

Binding form:

```clojure
(s/scan call
  [_     (s/tab (s/upto "("))
   _     (s/move 1)
   args  (s/rep (s/step [a (s/tab (s/bal ","))
                         _ (s/move 1)]
                  a))
   final (s/tab (s/bal ")"))]
  (mapv str/trim (conj args final)))
```

Capture map:

```clojure
(c/scan call
  (s/tab (s/upto "("))
  (s/move 1)
  (s/rep (c/in-order (c/collect :args str/trim (s/tab (s/bal ",")))
                     (s/move 1)))
  (c/collect :args str/trim (s/tab (s/bal ")"))))
;; => {:args ["a" "g(b, c)" "d"]}
```

**Verdict:** the library wins clearly. On `f(a, g(h(b), c), d)` the regex returns
`["a" "g" "h(b)" "c" "d"]`; the other versions are right. `bal` is the one piece of Icon here
that nothing else in Clojure offers. Both library styles read well.

## 6. A split that depends on what follows

`"fe80::1:8080"` gives `["fe80::1" 8080]`.

Regex:

```clojure
(when-let [[_ host port] (re-matches #"(.*):([0-9]+)" addr)]
  [host (parse-long port)])
```

`Matcher`:

```clojure
(let [m (re-matcher #":([0-9]+)\z" addr)]
  (when (.find m)
    [(subs addr 0 (.start m)) (parse-long (.group m 1))]))
```

Binding form:

```clojure
(s/scan addr
  [host (s/tab (s/upto ":"))
   _    (s/move 1)
   port (s/tab (s/many s/digits))
   _    (s/pos s/end)]
  [host (parse-long port)])
```

Capture map:

```clojure
(c/scan addr
  (c/as :host (s/tab (s/upto ":")))
  (s/move 1)
  (c/as :port parse-long (s/tab (s/many s/digits)))
  (s/pos s/end))
;; => {:host "fe80::1", :port 8080}
```

**Verdict:** regex wins. The library version shows the backtracking working (`upto` offers each
colon until the rest is digits to the end), but regex does the same by itself in one line.

## 7. A value checked mid-scan, with a fallback

`"07/12/2026"` gives `[2026 12 7]` (day first). `"12/25/2026"` gives `[2026 12 25]`: 25 is no
month, so the scan falls back to month first. `"25/13/2026"` gives `nil`.

Regex:

```clojure
(when-let [[_ a b y] (re-matches #"([0-9]{1,2})/([0-9]{1,2})/([0-9]{4})" text)]
  (let [a (parse-long a), b (parse-long b), y (parse-long y)]
    (cond (and (<= 1 a 31) (<= 1 b 12)) [y b a]
          (and (<= 1 a 12) (<= 1 b 31)) [y a b])))
```

`Matcher`:

```clojure
(let [m (re-matcher #"([0-9]{1,2})/([0-9]{1,2})/([0-9]{4})" text)]
  (when (.matches m)
    (let [a (parse-long (.group m 1))
          b (parse-long (.group m 2))
          y (parse-long (.group m 3))]
      (cond (and (<= 1 a 31) (<= 1 b 12)) [y b a]
            (and (<= 1 a 12) (<= 1 b 31)) [y a b]))))
```

Binding form, with the regex step for the fixed-width digits:

```clojure
(defn number [pattern]
  (s/step [d (s/re pattern)] (parse-long d)))

(def day   (s/step [d (number #"[0-9]{1,2}") :when (<= 1 d 31)] d))
(def month (s/step [m (number #"[0-9]{1,2}") :when (<= 1 m 12)] m))
(def year  (number #"[0-9]{4}"))

(def day-first
  (s/step [d day, _ (s/lit "/"), m month, _ (s/lit "/"), y year] [y m d]))

(def month-first
  (s/step [m month, _ (s/lit "/"), d day, _ (s/lit "/"), y year] [y m d]))

(s/scan text
  [date (s/alt day-first month-first)
   _    (s/pos s/end)]
  date)
```

Capture map:

```clojure
(defn- number-c [k pattern lo hi]
  (c/in-order (c/as k parse-long (s/re pattern))
              (c/check #(<= lo (k %) hi))))

(def day-c   (number-c :d #"[0-9]{1,2}" 1 31))
(def month-c (number-c :m #"[0-9]{1,2}" 1 12))
(def year-c  (c/as :y parse-long (s/re #"[0-9]{4}")))

(c/scan text
  (s/alt (c/in-order day-c (s/lit "/") month-c (s/lit "/") year-c)
         (c/in-order month-c (s/lit "/") day-c (s/lit "/") year-c))
  (s/pos s/end))
;; => {:d 7, :m 12, :y 2026}
```

**Verdict:** the regex is shorter because both formats happen to share one shape, so the logic
moves into a `cond` after the match. The binding form is longer and reads as the two formats.
With a third format of a different shape the regex version would need a second pattern and the
library version one more line.

---

## Binding form or capture map

The binding form, on this evidence.

- **Dependent steps.** Case 3 is the reason regex is not enough. The binding form does it with an
  ordinary local; the capture map needs `from` and leaves a scratch key in the result.
- **Values that are not strings.** Building a value from parts (case 4) is the body of a `step`.
  The capture map needs a transforming function passed to `as` or `collect`, and positional
  destructuring of `in-order`'s vector.
- **Guards.** `:when` in the binding vector against a separate `check` step.
- **Size.** The capture layer adds five names (`as`, `collect`, `in-order`, `from`, `check`). The
  binding form adds three (`scan`, `scan-all`, `step`) and borrows `:when` and `:let` from `for`.
- **In the capture map's favour:** it has no macros, and cases 1, 5 and 6 read slightly better
  in it. If only one style ships, those do not outweigh case 3.

## What the spike showed about the design

1. **A form that builds a step was needed in five of the seven cases** (`s/step`). The handoff's
   proposal had only the forms that run a scan.
2. **Repetition that never backs up was enough for every case**, and it handled a
   600,000-character line as a plain loop. No backtracking repetition was written.
3. **`:when` covered the mid-scan check.** No separate guard combinator was needed.
4. **A string works as a character set**, as in Icon: `(s/upto ",")`. Without that the cases were
   noisier.
5. **The end of the string became a position**: `(s/tab s/end)` takes the rest and
   `(s/pos s/end)` tests for it. That replaces Icon's `tab(0)` and `pos(0)`.
6. **The spike has 26 public names against a target of fifteen.** The cases never used `any`,
   `opt`, `succeed` or `fail` directly; `start`, `bind`, `run` and `run-all` are plumbing; `match`
   is only used through `lit`.
7. **clj-kondo cannot follow the binding forms** without a configuration (26 false errors on the
   spike). The handoff already plans to ship one in Stage 4.
8. **Case 2 is clumsy.** Icon's most famous two-liner takes a `rep` around a `step`. Worth a
   thought before Stage 2.

## The difference from what exists

From Scout the difference is real: Scout has a cursor and regex and nothing else, runs only on
the JVM, and could not express cases 3, 5 or 6 without the same hand-written loops as `Matcher`.

From the combinator libraries it is narrower than the handoff says (see `prior-art.md`). Kern,
Parsatron and Parsesso each already have a binding form where a later parser uses an earlier
value, and Parsesso runs on all three platforms. What is left is Icon's vocabulary, positions as
values, generators that backtrack without being asked, `bal`, and the small size. Cases 5 and 6
are where that shows. The cases were not written in Parsesso.

## Decisions for Jonathan

1. Is the difference worth a library?
2. Binding form or capture map?
3. The name.
4. Positions from 0 (as built) or from 1?
5. All three platforms? (They work today from one source.)
6. Licence, and GitHub only or Clojars too.
7. Two or three strings from your own work that were awkward with regex.
