# upto

String scanning for Clojure in the style of the Icon programming language: a cursor moves
through a string, character sets say what to look for, positions are ordinary values, and when a
guess fails the scan backs up and tries the next one. It is for the everyday job between a
regular expression and a parser: walking through a messy line of text and taking pieces as you
go. It has no dependencies and runs on Clojure, ClojureScript and Babashka.

```clojure
(require '[upto.core :as u])

(u/scan "x = 42"
  [_ (u/tab (u/upto u/letters))    ; go up to the first letter
   k (u/tab (u/many u/letters))    ; take the run of letters
   _ (u/tab (u/upto u/digits))     ; go up to the first digit
   v (u/tab (u/many u/digits))]    ; take the run of digits
  {k (parse-long v)})
;; => {"x" 42}
```

The same scan in Icon, where the idea comes from:

```icon
"x = 42" ? {
   tab(upto(&letters)) & (k := tab(many(&letters))) &
   tab(upto(&digits))  & (v := tab(many(&digits)))
}
```

## Installing

Add upto to `deps.edn` as a git dependency:

```edn
io.github.jonathanhuston/upto {:git/tag "v0.1.0" :git/sha "4c92194"}
```

The tests run on Clojure 1.12, on ClojureScript 1.12 under Node, and on Babashka 1.13.

## A short tour

A scan is a list of **steps**, each tried at the cursor. There are two kinds, as in Icon.

- **Position steps** look ahead and yield a position without moving: `any`, `many`, `upto`,
  `match`, `find`, `bal`, `end`.
- **Matching steps** move the cursor and yield the text they pass over: `tab`, `move`, `lit`,
  `re`.

The usual idiom is the pair: `(u/tab (u/upto ","))` moves up to the next comma,
`(u/tab (u/many u/digits))` takes a run of digits. `scan` binds the value of each step to a name
and returns its body, or `nil` if a step fails.

### Positions are values

Positions lie between characters and count from 0, so they can be handed to `subs`. A position
step can be bound like anything else and used later.

```clojure
(u/scan "key=a=b"
  [i (u/upto "=")
   k (u/tab i)
   _ (u/move 1)
   v (u/tab u/end)]
  [i k v])
;; => [3 "key" "a=b"]
```

### Generators and backtracking

`upto`, `find` and `bal` are generators: they can yield more than one position. `scan-all`
returns every result, lazily.

```clojure
(u/scan-all "banana" [i (u/find "an")] i)
;; => (1 3)
```

When a later step fails, the scan goes back to the last generator and takes its next position.
Here the first dot is the wrong one, because what follows it does not run to the end:

```clojure
(u/scan "archive.tar.gz"
  [stem (u/tab (u/upto "."))
   _    (u/move 1)
   ext  (u/tab (u/many u/letters))
   _    (u/pos u/end)]
  [stem ext])
;; => ["archive.tar" "gz"]
```

### A later step can use an earlier value

The names are ordinary locals. This is what a regular expression cannot do: read a number, then
take that many characters.

```clojure
(u/scan "4:spam3:egg"
  [n (u/tab (u/many u/digits))
   _ (u/lit ":")
   w (u/move (parse-long n))]
  w)
;; => "spam"
```

The earlier value need not be a number. Here `any` takes one quote character, of either kind,
and the text must close with the same one:

```clojure
(u/scan "\"say 'hi'\" ok"
  [q    (u/tab (u/any "\"'"))
   text (u/tab (u/upto q))
   _    (u/lit q)]
  text)
;; => "say 'hi'"
```

(A regex can do this one, with a backreference. It cannot do the counting.)

### Steps of your own

`step` makes one step out of several, with the same bindings as `scan`. As in `for`, `:let`
binds ordinary values and `:when` abandons the attempt if its test is false.

```clojure
(def percent
  (u/step [n (u/tab (u/many u/digits))
           _ (u/lit "%")
           :let [n (parse-long n)]
           :when (<= n 100)]
    n))

(u/scan "85% done" [p percent] p)
;; => 85

(u/scan "850% done" [p percent] p)
;; => nil
```

### Alternatives, options and repetition

`alt` tries steps in order, `opt` lets a step be absent, and `rep` repeats a step until it
fails, collecting the values.

```clojure
(def signed
  (u/step [sign (u/opt (u/tab (u/any "+-")))
           n    (u/tab (u/many u/digits))]
    (parse-long (str sign n))))

(u/scan "-3,+14,15"
  [n    signed
   more (u/rep (u/step [_ (u/lit ",") n signed] n))]
  (into [n] more))
;; => [-3 14 15]

(u/scan "colour: red" [k (u/alt (u/lit "color") (u/lit "colour"))] k)
;; => "colour"
```

### Balanced text

`bal` is `upto` that skips over anything in brackets.

```clojure
(u/scan "max(a, min(b, c)), d" [x (u/tab (u/bal ","))] x)
;; => "max(a, min(b, c))"
```

### Regular expressions are welcome

`re` matches a pattern at the cursor, for the places where a regex says it best.

```clojure
(u/scan "id-0042 ok" [_ (u/lit "id-") n (u/re #"[0-9]{4}")] n)
;; => "0042"
```

### Things to know

- **Positions count from 0**, as in `subs`. Icon counts from 1, so Icon's `find("an", "banana")`
  gives 2 and 4 where upto gives 1 and 3.
- **A position is an index in UTF-16 code units**, as everywhere in Clojure and ClojureScript
  strings. A character outside the Basic Multilingual Plane counts as two.
- **Failure is `nil`.** There are no error messages, and a body that returns `nil` cannot be told
  from a failed scan.
- **`rep` never backs up.** Like Icon's `while` loop it takes what it can and keeps it. The
  generators back up; repetition does not.
- **`find` is also a function in `clojure.core`**, so require the namespace with an alias.
- **`letters` and `digits` are the unaccented ones**, as in Icon. They are plain Clojure sets;
  for anything else pass your own set or predicate.
- **A character set can be a string**: `(u/upto ",;")` means up to a comma or a semicolon.

Every function has a docstring with examples: `(doc u/bal)`.

## The vocabulary

| Icon | upto | What it does |
|---|---|---|
| `s ? expr` | `(scan s [bindings] body)` | Scans `s`; the first way the steps succeed |
| `every s ? expr` | `(scan-all s [bindings] body)` | Every way the steps succeed, lazily |
| a matching procedure | `(step [bindings] body)` | One step made of several |
| `any(c)` | `(any c)` | The position after one character in `c` |
| `many(c)` | `(many c)` | The position after a run of characters in `c` |
| `upto(c)` | `(upto c)` | Each position before a character in `c` |
| `match(s)` | `(match s)` | The position after `s`, if `s` is here |
| `find(s)` | `(find s)` | Each position where `s` begins |
| `bal(c1, c2, c3)` | `(bal c)`, `(bal c open close)` | `upto`, outside brackets |
| `tab(i)` | `(tab p)` | Moves to a position; yields the text passed over |
| `move(i)` | `(move n)` | Moves `n` characters; yields the text passed over |
| `=s` | `(lit s)` | Passes over the string `s` |
| `pos(i)` | `(pos p)` | Succeeds if the cursor is at `p` |
| `tab(0)`, `pos(0)` | `(tab end)`, `(pos end)` | `end` is the position at the end of the string |
| <code class="language-plaintext highlighter-rouge">e1 &#124; e2</code> | `(alt e1 e2)` | Each alternative in turn |
| `while e` | `(rep e)` | Repeats a step; a vector of its values |
| `e & test` | `:when test` | A test in the middle of a scan |
| `&letters`, `&digits` | `letters`, `digits` | Character sets |
| `'abc'` | `"abc"`, `#{\a \b \c}`, a predicate | A character set |
| | `(opt e)` | A step that may be absent |
| | `(re pattern)` | A regular expression at the cursor |

## Where this comes from

**SNOBOL.** Between 1962 and 1967 David J. Farber, Ralph Griswold and Ivan P. Polonsky, at Bell
Laboratories, developed SNOBOL, a series of languages for working with strings. In the last of
them, SNOBOL4, a pattern is a first-class value: it can be stored, passed around and built out
of other patterns. ([SNOBOL](https://en.wikipedia.org/wiki/SNOBOL))

**Icon.** Griswold moved to the University of Arizona in 1971. After an intermediate language,
SL5, he began a new design in 1977, which became Icon and was first released in 1979.
([Icon](https://en.wikipedia.org/wiki/Icon_(programming_language)),
[the Icon site](https://www2.cs.arizona.edu/icon/)) Icon kept SNOBOL's idea that an expression
succeeds or fails, and its backtracking, inside a language with conventional control structures.
In place of a pattern language it has string scanning: a subject, a position in it, and a
handful of functions that are ordinary generators, so that matching text and the rest of the
program are the same kind of code. The reference is Griswold and Griswold, *The Icon Programming
Language* (third edition, 1996), which
[the Icon site offers as a PDF](https://www2.cs.arizona.edu/icon/lb3.htm); chapters 3 and 18
are the ones on scanning. The Griswolds told the story themselves in "History of the Icon
programming language", written for the second
[History of Programming Languages conference](https://en.wikipedia.org/wiki/History_of_Programming_Languages_(conference))
in 1993.

**Afterwards.** The proposal that gave Python its generators,
[PEP 255](https://peps.python.org/pep-0255/), points to Icon as "a novel language where every
expression is a generator". [Unicon](https://en.wikipedia.org/wiki/Unicon_(programming_language))
descends from Icon and continues it.

**To Clojure.** In 1985 Philip Wadler published
["How to replace failure by a list of successes"](https://doi.org/10.1007/3-540-15975-4_33):
in a lazy functional language, anything that may fail or backtrack can return a list of results
instead, empty for failure. Its references include Griswold's paper on how Icon evaluates
expressions. That is all upto is underneath. A step returns a lazy sequence of the ways it can
succeed, and Clojure's laziness does the backtracking.

## The examples

Seven jobs, each done three ways: with a regular expression, with `java.util.regex.Matcher`
through interop, and with upto. The tests check that the three give the same answers. The
verdicts are meant honestly; regex wins several.

| # | Case | Shortest | Clearest |
|---|---|---|---|
| 1 | `key = value` | regex | regex |
| 2 | Every word in a line | regex | regex |
| 3 | Length-prefixed fields | upto | upto |
| 4 | A CSV line | regex | upto |
| 5 | Top-level arguments | upto | upto |
| 6 | `host:port` | regex | regex |
| 7 | A date in two formats | regex | upto |

The code below assumes:

```clojure
(require '[clojure.string :as str]
         '[upto.core :as u])
```

### 1. `key = value`

Regex:

```clojure
(defn kv-regex [line]
  (when-let [[_ k v] (re-find #"([A-Za-z]+)[^0-9]*([0-9]+)" line)]
    [k (parse-long v)]))
```

`Matcher`:

```clojure
(defn kv-matcher [^String line]
  (let [m (re-matcher #"[A-Za-z]+" line)]
    (when (.find m)
      (let [k (.group m)]
        (.usePattern m #"[0-9]+")
        (when (.find m)
          [k (parse-long (.group m))])))))
```

upto:

```clojure
(defn kv [line]
  (u/scan line
    [_ (u/tab (u/upto u/letters))
     k (u/tab (u/many u/letters))
     _ (u/tab (u/upto u/digits))
     v (u/tab (u/many u/digits))]
    [k (parse-long v)]))

(kv "  retries = 42  # default")
;; => ["retries" 42]
```

**Verdict:** regex. This is one pattern, and one pattern is what regex is for.

### 2. Every word in a line

Regex:

```clojure
(defn words-regex [line]
  (vec (re-seq #"[A-Za-z]+" line)))
```

`Matcher`:

```clojure
(defn words-matcher [^String line]
  (let [m (re-matcher #"[A-Za-z]+" line)]
    (loop [out []]
      (if (.find m)
        (recur (conj out (.group m)))
        out))))
```

upto:

```clojure
(def word
  (u/step [_ (u/tab (u/upto u/letters))
           w (u/tab (u/many u/letters))]
    w))

(defn words [line]
  (u/scan line [ws (u/rep word)] ws))

(words "It's 10:14, time for tea")
;; => ["It" "s" "time" "for" "tea"]
```

**Verdict:** regex. `re-seq` is hard to beat. This is Icon's best-known loop, and in Icon it is
two lines; here it needs a `step` and a `rep`.

### 3. Length-prefixed fields

Each field is a count, a colon, and that many characters.

Regex:

```clojure
(defn fields-regex [line]
  (loop [remaining line, out []]
    (if (empty? remaining)
      out
      (when-let [[prefix n] (re-find #"^([0-9]+):" remaining)]
        (let [from (count prefix)
              to   (+ from (parse-long n))]
          (when (<= to (count remaining))
            (recur (subs remaining to) (conj out (subs remaining from to)))))))))
```

`Matcher`:

```clojure
(defn fields-matcher [^String line]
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
                  (recur to (conj out (subs line from to)))))))))))
```

upto:

```clojure
(def field
  (u/step [n (u/tab (u/many u/digits))
           _ (u/lit ":")
           w (u/move (parse-long n))]
    w))

(defn fields [line]
  (u/scan line
    [fs (u/rep field)
     _  (u/pos u/end)]
    fs))

(fields "4:spam3:egg")
;; => ["spam" "egg"]

(fields "4:spa")
;; => nil
```

**Verdict:** upto. A regex cannot count, so the regex and `Matcher` versions are loops with
index arithmetic. The upto version says what a field is.

### 4. A CSV line with quoted fields and doubled quotes

Regex:

```clojure
(defn csv-regex [line]
  ;; Every field is made to follow a comma, or an empty first field is lost.
  (mapv (fn [[_ quoted bare]]
          (if quoted (str/replace quoted "\"\"" "\"") bare))
        (re-seq #",(?:\"((?:[^\"]|\"\")*)\"|([^,]*))" (str "," line))))
```

`Matcher`:

```clojure
(defn csv-matcher [^String line]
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
                (= \, (.charAt line at)) (recur (inc at) out)))))))
```

upto:

```clojure
(def not-quote #(not= % \"))

(def quoted
  (u/step [_     (u/lit "\"")
           parts (u/rep (u/alt (u/tab (u/many not-quote))
                               (u/step [_ (u/lit "\"\"")] "\"")))
           _     (u/lit "\"")]
    (apply str parts)))

(def bare (u/tab (u/alt (u/upto ",") u/end)))

(def csv-field (u/alt quoted bare))

(defn csv [line]
  (u/scan line
    [f  csv-field
     fs (u/rep (u/step [_ (u/lit ",")
                        f csv-field]
                 f))
     _  (u/pos u/end)]
    (into [f] fs)))

(csv "a,\"b,c\",\"say \"\"hi\"\"\",,d")
;; => ["a" "b,c" "say \"hi\"" "" "d"]
```

**Verdict:** the regex is the shortest, but it only works with a comma glued to the front of the
line, and it is hard to read cold. The upto version is three times as long and says what a field
is. On a line that is not CSV, such as `"a"b,c`, the three versions give three different
answers. For real CSV files use a CSV library.

### 5. The top-level arguments of a call

Regex, right for one level of nesting only:

```clojure
(defn args-regex [call]
  ;; Java regex cannot recurse. This handles one level of nesting and no more.
  (when-let [[_ inside] (re-find #"\((.*)\)" call)]
    (mapv str/trim (re-seq #"(?:[^,()]|\([^()]*\))+" inside))))
```

`Matcher`, used as a tokenizer with a depth kept by hand:

```clojure
(defn args-matcher [^String call]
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
              :else        (recur depth (.end m) (conj out (arg))))))))))
```

upto:

```clojure
(defn args [call]
  (u/scan call
    [_     (u/tab (u/upto "("))
     _     (u/move 1)
     args  (u/rep (u/step [a (u/tab (u/bal ","))
                           _ (u/move 1)]
                    a))
     final (u/tab (u/bal ")"))]
    (mapv str/trim (conj args final))))

(args "f(a, g(b, c), d)")
;; => ["a" "g(b, c)" "d"]

(args "f(a, g(h(b), c), d)")
;; => ["a" "g(h(b), c)" "d"]

(args-regex "f(a, g(h(b), c), d)")
;; => ["a" "g" "h(b)" "c" "d"]
```

**Verdict:** upto. Java's regular expressions cannot follow nesting to any depth, and the
`Matcher` version is a small hand-written parser. `bal` does the counting.

### 6. A split that depends on what follows

A host that may contain colons, then a colon and a port.

Regex:

```clojure
(defn hostport-regex [addr]
  (when-let [[_ host port] (re-matches #"(.*):([0-9]+)" addr)]
    [host (parse-long port)]))
```

`Matcher`:

```clojure
(defn hostport-matcher [^String addr]
  (let [m (re-matcher #":([0-9]+)\z" addr)]
    (when (.find m)
      [(subs addr 0 (.start m)) (parse-long (.group m 1))])))
```

upto:

```clojure
(defn hostport [addr]
  (u/scan addr
    [host (u/tab (u/upto ":"))
     _    (u/move 1)
     port (u/tab (u/many u/digits))
     _    (u/pos u/end)]
    [host (parse-long port)]))

(hostport "fe80::1:8080")
;; => ["fe80::1" 8080]
```

**Verdict:** regex. `upto` offers each colon in turn until the rest is digits to the end, which
shows the backtracking at work, but a regex backtracks by itself and does this in one line.

### 7. A value checked mid-scan, with a fallback

A date written day first, or month first when that is the only reading that makes sense.

Regex:

```clojure
(defn date-regex [text]
  (when-let [[_ a b y] (re-matches #"([0-9]{1,2})/([0-9]{1,2})/([0-9]{4})" text)]
    (let [a (parse-long a), b (parse-long b), y (parse-long y)]
      (cond (and (<= 1 a 31) (<= 1 b 12)) [y b a]
            (and (<= 1 a 12) (<= 1 b 31)) [y a b]))))
```

`Matcher`:

```clojure
(defn date-matcher [^String text]
  (let [m (re-matcher #"([0-9]{1,2})/([0-9]{1,2})/([0-9]{4})" text)]
    (when (.matches m)
      (let [a (parse-long (.group m 1))
            b (parse-long (.group m 2))
            y (parse-long (.group m 3))]
        (cond (and (<= 1 a 31) (<= 1 b 12)) [y b a]
              (and (<= 1 a 12) (<= 1 b 31)) [y a b])))))
```

upto, with `re` for the fixed-width digits:

```clojure
(defn number [pattern]
  (u/step [d (u/re pattern)] (parse-long d)))

(def day   (u/step [d (number #"[0-9]{1,2}") :when (<= 1 d 31)] d))
(def month (u/step [m (number #"[0-9]{1,2}") :when (<= 1 m 12)] m))
(def year  (number #"[0-9]{4}"))

(def day-first
  (u/step [d day, _ (u/lit "/"), m month, _ (u/lit "/"), y year] [y m d]))

(def month-first
  (u/step [m month, _ (u/lit "/"), d day, _ (u/lit "/"), y year] [y m d]))

(defn date [text]
  (u/scan text
    [d (u/alt day-first month-first)
     _ (u/pos u/end)]
    d))

(date "07/12/2026")
;; => [2026 12 7]

(date "12/25/2026")
;; => [2026 12 25]

(date "25/13/2026")
;; => nil
```

**Verdict:** the regex is shorter, because both formats happen to have the same shape and the
logic can move into a `cond` after the match. The upto version reads as the two formats, and a
third format of a different shape would be one more line.

## When not to use this

- **For a single well-known pattern, use a regex.** Cases 1, 2 and 6 above.
- **For a real language, use a parser.** [Instaparse](https://github.com/Engelberg/instaparse)
  takes a grammar; [Kern](https://github.com/blancas/kern),
  [Parsatron](https://github.com/youngnh/parsatron) and
  [Parsesso](https://github.com/strojure/parsesso) are parser combinators with error messages.
  upto has no error messages and no grammar, and is not meant to grow them.
- **For megabytes of input, measure first.** Every result is a small allocation, and `tab`
  copies the text it passes over, so a scan that backs up many times across a long string is
  slow. upto is for lines.

## Prior art

- **[Icon](https://www2.cs.arizona.edu/icon/)** itself. upto is its scanning vocabulary and
  nothing else of the language.
- **[Scout](https://github.com/davidsantiago/scout)** (2012) is the closest Clojure library: an
  immutable scanner holding a string and a position, driven by regular expressions, much like
  Ruby's `StringScanner`. It has the cursor but no character sets, generators or backtracking,
  and runs on the JVM only.
- **Kern, Parsatron and Parsesso** are Parsec-style parser combinators. Each already has a
  binding form in which a later parser uses an earlier value (`bind`, `let->>`, `p/for`), and
  Parsesso runs on the same three platforms as upto. They produce one result and commit to a
  choice unless told to try again. Underneath, upto is a parser-combinator core too. What it
  adds is Icon's way of using one: positions as values, generators that back up without being
  asked, `bal`, and a size you can read in a sitting.
- **Regex and `Matcher`** are the baseline, and upto works with them through `re`.

## clj-kondo

`scan`, `scan-all` and `step` are macros. upto ships a clj-kondo configuration that explains
them, which clj-kondo can copy into your project:

```bash
clj-kondo --lint "$(clojure -Spath)" --copy-configs --skip-lint
```

## Development

```bash
clojure -Srepro -M:test
```

```bash
clojure -Srepro -M:test:cljs && node target/cljs/tests.js
```

```bash
bb test
```

The JVM run also evaluates every example in this README and in the docstrings.

## Licence

Copyright © 2026 Jonathan Huston.

Distributed under the [Eclipse Public License 2.0](LICENSE).
