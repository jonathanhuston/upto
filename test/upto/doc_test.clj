(ns upto.doc-test
  "Runs the examples in the docstrings and in the README, and checks every
  value written after a `;; =>` marker. JVM only: it reads and evaluates
  text."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [upto.core]
            [upto.examples])
  (:import (java.io PushbackReader StringReader)))

;; ---------------------------------------------------------------------------
;; Reading examples

(defn- segments
  "Splits example text at its `;; =>` markers. Each segment is the code up to
  a marker and the text written after it; code after the last marker comes
  back as a segment with no :expected."
  [text]
  (loop [lines (str/split-lines text), code [], out []]
    (if-let [line (first lines)]
      (if-let [[_ before expected] (re-matches #"(.*?);; => ?(.*)" line)]
        (recur (rest lines) [] (conj out {:code     (str/join "\n" (conj code before))
                                          :expected expected}))
        (recur (rest lines) (conj code line) out))
      (cond-> out
        (some (complement str/blank?) code) (conj {:code (str/join "\n" code)})))))

(defn- forms
  "Every form in the text, read for the JVM."
  [text]
  (let [reader (PushbackReader. (StringReader. text))]
    (->> (repeatedly #(read {:eof ::eof :read-cond :allow :features #{:clj}} reader))
         (take-while #(not= ::eof %))
         doall)))

(defn- check-examples
  "Evaluates the example text in namespace ns, form by form, and checks each
  marked value. Returns the number of values checked."
  [ns text]
  (binding [*ns* ns]
    (reduce (fn [checked {:keys [code expected]}]
              (let [value (reduce (fn [_ form] (eval form)) nil (forms code))]
                (if expected
                  (do (is (= (read-string expected) value)
                          (str "Example:\n" code "\n;; => " expected))
                      (inc checked))
                  checked)))
            0
            (segments text))))

(defn- scratch-ns
  "A new namespace, set up by calling setup with *ns* bound to it."
  [setup]
  (let [ns (create-ns (gensym "upto.doc-scratch-"))]
    (binding [*ns* ns] (setup))
    ns))

;; ---------------------------------------------------------------------------
;; Docstrings

(defn- docstring-examples
  "The indented example lines of a docstring. Prose is indented by two
  spaces at most, examples by four."
  [doc]
  (->> (str/split-lines doc)
       (filter #(or (str/blank? %) (str/starts-with? % "    ")))
       (str/join "\n")))

(deftest docstring-examples-are-right
  (doseq [[sym v] (sort-by key (ns-publics 'upto.core))]
    (testing (str "upto.core/" sym)
      (let [doc (:doc (meta v))]
        (is (string? doc) "has a docstring")
        (when doc
          (let [ns      (scratch-ns #(do (refer 'clojure.core :exclude '[find])
                                         (refer 'upto.core)))
                checked (check-examples ns (docstring-examples doc))]
            (is (pos? checked) "has an example with its value")))))))

(deftest namespace-docstring-example-is-right
  (let [ns (scratch-ns #(refer 'clojure.core))]
    (is (pos? (check-examples ns (docstring-examples (:doc (meta (the-ns 'upto.core)))))))))

;; ---------------------------------------------------------------------------
;; README

(defn- readme-blocks
  "The text of every ```clojure block in the README."
  []
  (map second (re-seq #"(?s)```clojure\n(.*?)```" (slurp (io/file "README.md")))))

(defn- definitions
  "A map from the name of each top-level def or defn in the forms to the
  printed form. The reader names the arguments of #(...) afresh each time,
  so those names are put back to %1, %2 and so on."
  [forms]
  (into {}
        (for [form forms
              :when (and (seq? form) (contains? '#{def defn defn-} (first form)))]
          [(second form) (str/replace (pr-str form) #"p(\d+)__\d+#" "%$1")])))

(deftest readme-examples-are-right
  (let [blocks (readme-blocks)
        ns     (scratch-ns #(refer 'clojure.core))]
    (is (seq blocks) "the README has Clojure examples")
    (is (pos? (reduce + (map #(check-examples ns %) blocks))))))

(deftest readme-cases-are-the-tested-ones
  ;; The README's example cases are evaluated above, but the answers they are
  ;; held to are in upto.examples-test, which runs on every platform. So each
  ;; definition the README shares with upto.examples must be the same code.
  (let [readme   (definitions (mapcat forms (readme-blocks)))
        examples (definitions (forms (slurp (io/file "test/upto/examples.cljc"))))]
    (doseq [[sym printed] examples]
      (testing (str sym)
        (is (contains? readme sym) "is shown in the README")
        (is (= printed (get readme sym)) "is the same in the README")))))
