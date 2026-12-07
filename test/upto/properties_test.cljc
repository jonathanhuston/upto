(ns upto.properties-test
  "Property tests: the position steps against naive implementations, on
  random strings and from random cursor positions."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [clojure.test.check :as tc]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop #?@(:cljs [:include-macros true])]
            [upto.core :as u]))

;; A small alphabet, so that matches, runs and brackets turn up often.
(def ^:private alphabet (vec "ab,()"))

(defn- string-of [min-length max-length]
  (gen/fmap str/join (gen/vector (gen/elements alphabet) min-length max-length)))

(def ^:private text (string-of 0 40))

(def ^:private text-and-cursor
  (gen/bind text (fn [s] (gen/tuple (gen/return s) (gen/choose 0 (count s))))))

(def ^:private chars-of-set (string-of 0 3))

(defn- holds [property]
  (let [result (tc/quick-check 300 property)]
    (is (:pass? result) (pr-str (select-keys result [:shrunk :fail :seed])))))

(defn- positions
  "Every position that position step p yields with the cursor at k."
  [s k p]
  (vec (u/scan-all s [_ (u/tab k) i p] i)))

(defn- in? [char-string ch]
  (str/includes? char-string (str ch)))

(deftest upto-is-every-position-before-a-member
  (holds (prop/for-all [[s k] text-and-cursor, cs chars-of-set]
           (= (filterv #(in? cs (nth s %)) (range k (count s)))
              (positions s k (u/upto cs))))))

(deftest find-is-every-place-the-string-begins
  (holds (prop/for-all [[s k] text-and-cursor, sub (string-of 0 3)]
           (= (filterv #(= sub (subs s % (+ % (count sub))))
                       (range k (inc (- (count s) (count sub)))))
              (positions s k (u/find sub))))))

(deftest many-is-the-end-of-the-longest-run
  (holds (prop/for-all [[s k] text-and-cursor, cs chars-of-set]
           (let [run (count (take-while #(in? cs %) (subs s k)))]
             (= (if (pos? run) [(+ k run)] [])
                (positions s k (u/many cs)))))))

(deftest any-is-one-character
  (holds (prop/for-all [[s k] text-and-cursor, cs chars-of-set]
           (= (if (and (< k (count s)) (in? cs (nth s k))) [(inc k)] [])
              (positions s k (u/any cs))))))

(deftest match-is-starts-with
  (holds (prop/for-all [[s k] text-and-cursor, sub (string-of 0 3)]
           (= (if (str/starts-with? (subs s k) sub) [(+ k (count sub))] [])
              (positions s k (u/match sub))))))

(defn- depths
  "The bracket depth before each character of s, and after the last."
  [s]
  (reductions (fn [depth ch] (case (str ch) "(" (inc depth) ")" (dec depth) depth))
              0
              s))

(deftest bal-is-upto-outside-brackets
  ;; A position counts if its character is in the set, the depth there is
  ;; zero, and the depth has not gone below zero on the way.
  (holds (prop/for-all [[s k] text-and-cursor, cs chars-of-set]
           (let [tail (subs s k)
                 ds   (vec (depths tail))]
             (= (filterv (fn [j]
                           (and (in? cs (nth tail (- j k)))
                                (zero? (ds (- j k)))
                                (not-any? neg? (subvec ds 0 (inc (- j k))))))
                         (range k (count s)))
                (positions s k (u/bal cs)))))))

(deftest tab-splits-and-rejoins
  (holds (prop/for-all [[s k] text-and-cursor]
           (= [(subs s 0 k) (subs s k)]
              (u/scan s [a (u/tab k) b (u/tab u/end)] [a b])))))

(deftest scan-is-the-first-of-scan-all
  (holds (prop/for-all [s text, cs chars-of-set, sub (string-of 1 2)]
           (= (first (u/scan-all s [a (u/tab (u/upto cs))
                                    _ (u/move 1)
                                    b (u/tab (u/find sub))]
                       [a b]))
              (u/scan s [a (u/tab (u/upto cs))
                         _ (u/move 1)
                         b (u/tab (u/find sub))]
                [a b])))))

(deftest rep-takes-as-many-as-there-are
  (holds (prop/for-all [s text, cs chars-of-set]
           (= (vec (map str (take-while #(in? cs %) s)))
              (u/scan s [xs (u/rep (u/tab (u/any cs)))] xs)))))
