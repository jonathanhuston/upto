(ns scan.cases-test
  "Each case: the expected answers, and that every version gives them.
  The Matcher versions exist only on the JVM."
  (:require [clojure.test :refer [deftest is testing]]
            [scan.cases :as cases]
            [scan.spike :as s]))

(defn- agree
  "Checks that every version maps each input to its expected value."
  [versions expectations]
  (doseq [[input expected] expectations
          [label f]        versions]
    (testing (str label " on " (pr-str input))
      (is (= expected (f input))))))

(deftest key-value
  (agree (merge {"regex" cases/kv-regex "scan" cases/kv-scan "capture" cases/kv-capture}
                #?(:clj {"matcher" cases/kv-matcher}))
         {"x = 42"                    ["x" 42]
          "  retries = 42  # default" ["retries" 42]
          "timeout: 30s"              ["timeout" 30]
          "no number here"            nil
          "1234"                      nil
          ""                          nil}))

(deftest every-word
  (agree (merge {"regex" cases/words-regex "scan" cases/words-scan "capture" cases/words-capture}
                #?(:clj {"matcher" cases/words-matcher}))
         {"It's 10:14, time for tea" ["It" "s" "time" "for" "tea"]
          "one"                      ["one"]
          "  --  42  "               []
          ""                         []}))

(deftest length-prefixed-fields
  (agree (merge {"regex" cases/fields-regex "scan" cases/fields-scan "capture" cases/fields-capture}
                #?(:clj {"matcher" cases/fields-matcher}))
         {"4:spam3:egg"     ["spam" "egg"]
          "0:5:a:b:c1:x"    ["" "a:b:c" "x"]
          "11:hello world"  ["hello world"]
          ""                []
          "4:spa"           nil
          "4:spam3"         nil
          "spam"            nil}))

(deftest csv-line
  (agree (merge {"regex" cases/csv-regex "scan" cases/csv-scan "capture" cases/csv-capture}
                #?(:clj {"matcher" cases/csv-matcher}))
         {"a,\"b,c\",\"say \"\"hi\"\"\",,d" ["a" "b,c" "say \"hi\"" "" "d"]
          "a,b,c"                           ["a" "b" "c"]
          ",a,"                             ["" "a" ""]
          "\"\""                            [""]
          "\"\"\"\",x"                      ["\"" "x"]
          ""                                [""]}))

(deftest csv-line-malformed
  ;; The versions part ways on a line that is not CSV. Recorded, not hidden.
  (let [line "\"a\"b,c"]
    (is (= ["a" "c"] (cases/csv-regex line)))
    (is (= ["\"a\"b" "c"] (cases/csv-scan line)))
    #?(:clj (is (nil? (cases/csv-matcher line))))))

(deftest top-level-arguments
  (agree (merge {"regex" cases/args-regex "scan" cases/args-scan "capture" cases/args-capture}
                #?(:clj {"matcher" cases/args-matcher}))
         {"f(a, g(b, c), d)" ["a" "g(b, c)" "d"]
          "max(1, 2)"        ["1" "2"]
          "f(x)"             ["x"]})
  (testing "two levels of nesting: the regex version cannot follow"
    (let [call     "f(a, g(h(b), c), d)"
          expected ["a" "g(h(b), c)" "d"]]
      (is (= expected (cases/args-scan call)))
      (is (= expected (cases/args-capture call)))
      #?(:clj (is (= expected (cases/args-matcher call))))
      (is (not= expected (cases/args-regex call)))))
  (testing "unbalanced text fails"
    (is (nil? (cases/args-scan "f(a, g(b, c")))))

(deftest host-and-port
  (agree (merge {"regex" cases/hostport-regex "scan" cases/hostport-scan "capture" cases/hostport-capture}
                #?(:clj {"matcher" cases/hostport-matcher}))
         {"fe80::1:8080"   ["fe80::1" 8080]
          "localhost:80"   ["localhost" 80]
          ":443"           ["" 443]
          "localhost"      nil
          "localhost:"     nil
          "localhost:http" nil}))

(deftest date-with-fallback
  (agree (merge {"regex" cases/date-regex "scan" cases/date-scan "capture" cases/date-capture}
                #?(:clj {"matcher" cases/date-matcher}))
         {"07/12/2026"  [2026 12 7]
          "12/25/2026"  [2026 12 25]
          "7/1/2026"    [2026 1 7]
          "25/13/2026"  nil
          "07/12/26"    nil
          "07/12/20261" nil
          "07-12-2026"  nil}))

(deftest generators
  (testing "find offers every occurrence, counted from 0"
    (is (= [1 3] (s/scan-all "banana" [i (s/find "an")] i))))
  (testing "a later step can use a position as a value"
    (is (= ["key" "a=b"] (s/scan "key=a=b" [i (s/upto "=")
                                           k (s/tab i)
                                           _ (s/move 1)
                                           v (s/tab s/end)]
                           [k v]))))
  (testing "tab over a generator offers each split in turn"
    (is (= [["a" "b:c"] ["a:b" "c"]]
           (s/scan-all "a:b:c" [l (s/tab (s/upto ":"))
                               _ (s/move 1)
                               r (s/tab s/end)]
             [l r])))))

(deftest first-result-does-no-extra-work
  (let [looked (atom 0)
        vowel  (fn [ch] (swap! looked inc) (#{\a \e \i \o \u} ch))]
    (is (= "b" (s/scan "banana" [x (s/tab (s/upto vowel))] x)))
    (is (= 2 @looked) "looked at b and a, and no further")))

(deftest long-input-does-not-overflow
  (let [n    200000
        line (apply str (repeat n "ab "))]
    (is (= n (count (cases/words-scan line))))))
