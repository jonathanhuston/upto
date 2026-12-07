(ns scan.cases
  "Stage 1 spike: the seven example cases, each written four ways.

    *-regex    regular expressions through clojure.core
    *-matcher  java.util.regex.Matcher through interop (JVM only)
    *-scan     this library, binding form
    *-capture  this library, capture-map form"
  (:require [clojure.string :as str]
            [scan.capture :as c]
            [scan.spike :as s]))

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

(defn kv-scan [line]
  (s/scan line
    [_ (s/tab (s/upto s/letters))
     k (s/tab (s/many s/letters))
     _ (s/tab (s/upto s/digits))
     v (s/tab (s/many s/digits))]
    [k (parse-long v)]))

(defn kv-capture [line]
  (when-let [{:keys [k v]} (c/scan line
                             (s/tab (s/upto s/letters))
                             (c/as :k (s/tab (s/many s/letters)))
                             (s/tab (s/upto s/digits))
                             (c/as :v parse-long (s/tab (s/many s/digits))))]
    [k v]))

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

(defn words-scan [line]
  (s/scan line
    [ws (s/rep (s/step [_ (s/tab (s/upto s/letters))
                        w (s/tab (s/many s/letters))]
                 w))]
    ws))

(defn words-capture [line]
  (get (c/scan line
         (s/rep (c/in-order
                  (s/tab (s/upto s/letters))
                  (c/collect :words (s/tab (s/many s/letters))))))
       :words
       []))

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
  (s/step [n (s/tab (s/many s/digits))
           _ (s/lit ":")
           w (s/move (parse-long n))]
    w))

(defn fields-scan [line]
  (s/scan line
    [fs (s/rep field)
     _  (s/pos s/end)]
    fs))

(defn fields-capture [line]
  (when-let [caps (c/scan line
                    (s/rep (c/in-order
                             (c/as :n parse-long (s/tab (s/many s/digits)))
                             (s/lit ":")
                             (c/collect :fields (c/from #(s/move (:n %))))))
                    (s/pos s/end))]
    (get caps :fields [])))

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
  (s/step [_     (s/lit "\"")
           parts (s/rep (s/alt (s/tab (s/many not-quote))
                               (s/step [_ (s/lit "\"\"")] "\"")))
           _     (s/lit "\"")]
    (apply str parts)))

(def bare (s/tab (s/alt (s/upto ",") s/end)))

(def csv-field (s/alt quoted bare))

(defn csv-scan [line]
  (s/scan line
    [f  csv-field
     fs (s/rep (s/step [_ (s/lit ",")
                        f csv-field]
                 f))
     _  (s/pos s/end)]
    (into [f] fs)))

(def quoted-c
  (c/in-order (s/lit "\"")
              (s/rep (s/alt (s/tab (s/many not-quote)) (s/lit "\"\"")))
              (s/lit "\"")))

(defn- unquoted [[_ parts _]]
  (str/replace (apply str parts) "\"\"" "\""))

(def csv-field-c
  (s/alt (c/collect :fields unquoted quoted-c)
         (c/collect :fields bare)))

(defn csv-capture [line]
  (:fields (c/scan line
             csv-field-c
             (s/rep (c/in-order (s/lit ",") csv-field-c))
             (s/pos s/end))))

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
                 (= ch "(")      (recur (inc depth) from out)
                 (pos? depth)    (recur (if (= ch ")") (dec depth) depth) from out)
                 (= ch ")")      (conj out (arg))
                 :else           (recur depth (.end m) (conj out (arg)))))))))))

(defn args-scan [call]
  (s/scan call
    [_      (s/tab (s/upto "("))
     _      (s/move 1)
     args   (s/rep (s/step [a (s/tab (s/bal ","))
                            _ (s/move 1)]
                     a))
     final  (s/tab (s/bal ")"))]
    (mapv str/trim (conj args final))))

(defn args-capture [call]
  (:args (c/scan call
           (s/tab (s/upto "("))
           (s/move 1)
           (s/rep (c/in-order (c/collect :args str/trim (s/tab (s/bal ",")))
                              (s/move 1)))
           (c/collect :args str/trim (s/tab (s/bal ")"))))))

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

(defn hostport-scan [addr]
  (s/scan addr
    [host (s/tab (s/upto ":"))
     _    (s/move 1)
     port (s/tab (s/many s/digits))
     _    (s/pos s/end)]
    [host (parse-long port)]))

(defn hostport-capture [addr]
  (when-let [{:keys [host port]} (c/scan addr
                                   (c/as :host (s/tab (s/upto ":")))
                                   (s/move 1)
                                   (c/as :port parse-long (s/tab (s/many s/digits)))
                                   (s/pos s/end))]
    [host port]))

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
  (s/step [d (s/re pattern)] (parse-long d)))

(def day   (s/step [d (number #"[0-9]{1,2}") :when (<= 1 d 31)] d))
(def month (s/step [m (number #"[0-9]{1,2}") :when (<= 1 m 12)] m))
(def year  (number #"[0-9]{4}"))

(def day-first
  (s/step [d day, _ (s/lit "/"), m month, _ (s/lit "/"), y year] [y m d]))

(def month-first
  (s/step [m month, _ (s/lit "/"), d day, _ (s/lit "/"), y year] [y m d]))

(defn date-scan [text]
  (s/scan text
    [date (s/alt day-first month-first)
     _    (s/pos s/end)]
    date))

(defn- number-c [k pattern lo hi]
  (c/in-order (c/as k parse-long (s/re pattern))
              (c/check #(<= lo (k %) hi))))

(def day-c   (number-c :d #"[0-9]{1,2}" 1 31))
(def month-c (number-c :m #"[0-9]{1,2}" 1 12))
(def year-c  (c/as :y parse-long (s/re #"[0-9]{4}")))

(defn date-capture [text]
  (when-let [{:keys [y m d]}
             (c/scan text
               (s/alt (c/in-order day-c (s/lit "/") month-c (s/lit "/") year-c)
                      (c/in-order month-c (s/lit "/") day-c (s/lit "/") year-c))
               (s/pos s/end))]
    [y m d]))
