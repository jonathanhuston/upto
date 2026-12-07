(ns upto.examples
  "The seven example cases of the README, each written three ways:

    *-regex    regular expressions through clojure.core
    *-matcher  java.util.regex.Matcher through interop (JVM only)
    (no suffix) upto

  The README shows these definitions; upto.doc-test checks that the two
  have not drifted apart."
  (:require [clojure.string :as str]
            [upto.core :as u]))

;; ---------------------------------------------------------------------------
;; 1. key = value        "  retries = 42  # default"  =>  ["retries" 42]

(defn kv-regex [line]
  (when-let [[_ k v] (re-find #"([A-Za-z]+)[^0-9]*([0-9]+)" line)]
    [k (parse-long v)]))

#?(:clj
   (defn kv-matcher [^String line]
     (let [m (re-matcher #"[A-Za-z]+" line)]
       (when (.find m)
         (let [k (.group m)]
           (.usePattern m #"[0-9]+")
           (when (.find m)
             [k (parse-long (.group m))]))))))

(defn kv [line]
  (u/scan line
    [_ (u/tab (u/upto u/letters))
     k (u/tab (u/many u/letters))
     _ (u/tab (u/upto u/digits))
     v (u/tab (u/many u/digits))]
    [k (parse-long v)]))

;; ---------------------------------------------------------------------------
;; 2. Every word in a line     "It's 10:14, time for tea"
;;                             =>  ["It" "s" "time" "for" "tea"]

(defn words-regex [line]
  (vec (re-seq #"[A-Za-z]+" line)))

#?(:clj
   (defn words-matcher [^String line]
     (let [m (re-matcher #"[A-Za-z]+" line)]
       (loop [out []]
         (if (.find m)
           (recur (conj out (.group m)))
           out)))))

(def word
  (u/step [_ (u/tab (u/upto u/letters))
           w (u/tab (u/many u/letters))]
    w))

(defn words [line]
  (u/scan line [ws (u/rep word)] ws))

;; ---------------------------------------------------------------------------
;; 3. Length-prefixed fields     "4:spam3:egg"  =>  ["spam" "egg"]

(defn fields-regex [line]
  (loop [remaining line, out []]
    (if (empty? remaining)
      out
      (when-let [[prefix n] (re-find #"^([0-9]+):" remaining)]
        (let [from (count prefix)
              to   (+ from (parse-long n))]
          (when (<= to (count remaining))
            (recur (subs remaining to) (conj out (subs remaining from to)))))))))

#?(:clj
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
                     (recur to (conj out (subs line from to))))))))))))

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

;; ---------------------------------------------------------------------------
;; 4. A CSV line with quoted fields and doubled quotes
;;      a,"b,c","say ""hi""",,d  =>  ["a" "b,c" "say \"hi\"" "" "d"]

(defn csv-regex [line]
  ;; Every field is made to follow a comma, or an empty first field is lost.
  (mapv (fn [[_ quoted bare]]
          (if quoted (str/replace quoted "\"\"" "\"") bare))
        (re-seq #",(?:\"((?:[^\"]|\"\")*)\"|([^,]*))" (str "," line))))

#?(:clj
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
                   (= \, (.charAt line at)) (recur (inc at) out))))))))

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

;; ---------------------------------------------------------------------------
;; 5. Top-level arguments     "f(a, g(b, c), d)"  =>  ["a" "g(b, c)" "d"]

(defn args-regex [call]
  ;; Java regex cannot recurse. This handles one level of nesting and no more.
  (when-let [[_ inside] (re-find #"\((.*)\)" call)]
    (mapv str/trim (re-seq #"(?:[^,()]|\([^()]*\))+" inside))))

#?(:clj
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
                 :else        (recur depth (.end m) (conj out (arg)))))))))))

(defn args [call]
  (u/scan call
    [_     (u/tab (u/upto "("))
     _     (u/move 1)
     args  (u/rep (u/step [a (u/tab (u/bal ","))
                           _ (u/move 1)]
                    a))
     final (u/tab (u/bal ")"))]
    (mapv str/trim (conj args final))))

;; ---------------------------------------------------------------------------
;; 6. A split that depends on what follows
;;      "fe80::1:8080"  =>  ["fe80::1" 8080]

(defn hostport-regex [addr]
  (when-let [[_ host port] (re-matches #"(.*):([0-9]+)" addr)]
    [host (parse-long port)]))

#?(:clj
   (defn hostport-matcher [^String addr]
     (let [m (re-matcher #":([0-9]+)\z" addr)]
       (when (.find m)
         [(subs addr 0 (.start m)) (parse-long (.group m 1))]))))

(defn hostport [addr]
  (u/scan addr
    [host (u/tab (u/upto ":"))
     _    (u/move 1)
     port (u/tab (u/many u/digits))
     _    (u/pos u/end)]
    [host (parse-long port)]))

;; ---------------------------------------------------------------------------
;; 7. A value checked mid-scan, with a fallback to a second format
;;      "07/12/2026"  =>  [2026 12 7]    day first
;;      "12/25/2026"  =>  [2026 12 25]   25 is no month, so month first

(defn date-regex [text]
  (when-let [[_ a b y] (re-matches #"([0-9]{1,2})/([0-9]{1,2})/([0-9]{4})" text)]
    (let [a (parse-long a), b (parse-long b), y (parse-long y)]
      (cond (and (<= 1 a 31) (<= 1 b 12)) [y b a]
            (and (<= 1 a 12) (<= 1 b 31)) [y a b]))))

#?(:clj
   (defn date-matcher [^String text]
     (let [m (re-matcher #"([0-9]{1,2})/([0-9]{1,2})/([0-9]{4})" text)]
       (when (.matches m)
         (let [a (parse-long (.group m 1))
               b (parse-long (.group m 2))
               y (parse-long (.group m 3))]
           (cond (and (<= 1 a 31) (<= 1 b 12)) [y b a]
                 (and (<= 1 a 12) (<= 1 b 31)) [y a b]))))))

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
